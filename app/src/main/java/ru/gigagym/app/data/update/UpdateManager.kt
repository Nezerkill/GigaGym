package ru.gigagym.app.data.update

import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

private const val NO_CONNECTION_MESSAGE = "Нет подключения к интернету"
private const val NOTHING_TO_INSTALL_MESSAGE = "Сначала скачай обновление"
private const val TRUNCATED_DOWNLOAD_MESSAGE = "Загрузка обновления неполная"
private const val DEFAULT_CHECK_INTERVAL_MILLIS = 86_400_000L

/**
 * Машина состояний проверки и установки обновлений.
 *
 * Все сетевые и файловые операции выполняются в [scope]; одновременно может
 * идти только одна операция. Состояние доступно через [state].
 */
class UpdateManager(
    private val scope: CoroutineScope,
    private val source: ReleaseSource,
    private val store: UpdateStore,
    private val downloader: ApkDownloader,
    private val verifier: ApkVerifier,
    private val installer: ApkInstaller,
    private val installedVersionName: String,
    private val updateDir: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val checkIntervalMillis: Long = DEFAULT_CHECK_INTERVAL_MILLIS,
) : UpdateController {

    private val lock = Any()
    private var job: Job? = null
    private var cancellingJob: Job? = null
    private var downloadFile: File? = null
    @Volatile
    private var knownRelease: ReleaseInfo? = null

    private val _state: MutableStateFlow<UpdateState>

    init {
        val cached = store.cachedRelease()
        val cachedIsNewer = cached != null && compareVersions(cached.versionName, installedVersionName) == 1
        knownRelease = if (cachedIsNewer) cached else null
        if (!cachedIsNewer) {
            runCatching { clearUpdateDir() }
        }
        val lastCheck = store.lastCheckMillis()
        _state = MutableStateFlow(
            when {
                cachedIsNewer -> UpdateState.Available(cached!!)
                lastCheck > 0L -> UpdateState.UpToDate(lastCheck)
                else -> UpdateState.Idle
            },
        )
    }

    override val state: StateFlow<UpdateState> = _state.asStateFlow()

    override fun checkNow() {
        startOperation { doCheck(manual = true) }
    }

    /**
     * Проверяет обновления, если с последней проверки прошло не меньше
     * [checkIntervalMillis]. Ошибки не показываются пользователю.
     */
    suspend fun checkInBackground() {
        if (now() - store.lastCheckMillis() < checkIntervalMillis) return
        startOperation { doCheck(manual = false) }
    }

    override fun downloadUpdate() {
        val current = _state.value as? UpdateState.Available ?: return
        startDownload(current.release)
    }

    override fun cancelDownload() {
        var activeJob: Job? = null
        synchronized(lock) {
            val downloading = _state.value as? UpdateState.Downloading ?: return
            val currentJob = job ?: return
            if (!currentJob.isActive) return
            activeJob = currentJob
            cancellingJob = currentJob
            job = null
            downloadFile?.delete()
            downloadFile = null
            _state.value = UpdateState.Available(downloading.release)
        }
        activeJob?.cancel()
    }

    override fun retry() {
        val error = _state.value as? UpdateState.Error ?: return
        when (error.retry) {
            RetryAction.CHECK -> checkNow()
            RetryAction.DOWNLOAD -> {
                val release = knownRelease ?: return
                startDownload(release)
            }
        }
    }

    override fun installNow(): InstallLaunch {
        val current = _state.value as? UpdateState.ReadyToInstall
            ?: return InstallLaunch.Failed(NOTHING_TO_INSTALL_MESSAGE)
        return installer.install(current.file)
    }

    override fun openReleasePage(): Boolean {
        val release = when (val current = _state.value) {
            is UpdateState.Available -> current.release
            is UpdateState.Downloading -> current.release
            is UpdateState.ReadyToInstall -> current.release
            else -> knownRelease
        } ?: return false
        return installer.openReleasePage(release.pageUrl)
    }

    private suspend fun doCheck(manual: Boolean) {
        val previous = _state.value
        val checkedAt = now()
        _state.value = UpdateState.Checking

        val release = try {
            source.latest()
        } catch (error: CancellationException) {
            // Отменённая проверка не должна оставлять экран в «Проверяем…».
            _state.value = previous
            throw error
        } catch (error: Exception) {
            _state.value = if (manual) {
                UpdateState.Error(
                    error.userMessage("Не удалось проверить обновления"),
                    RetryAction.CHECK,
                )
            } else {
                previous
            }
            // Время сохраняем только после успешного ответа: иначе сетевая
            // ошибка откладывала бы повторную тихую проверку на сутки.
            return
        }

        store.saveLastCheck(checkedAt)

        if (release == null || compareVersions(release.versionName, installedVersionName) != 1) {
            knownRelease = null
            store.clearRelease()
            _state.value = UpdateState.UpToDate(checkedAt)
        } else {
            knownRelease = release
            store.saveRelease(release)
            _state.value = UpdateState.Available(release)
        }
    }

    private fun startDownload(release: ReleaseInfo) {
        startOperation { doDownload(release) }
    }

    private suspend fun doDownload(release: ReleaseInfo) {
        val active = currentCoroutineContext()[Job]
        val destination = File(updateDir, "GigaGym-${release.versionName}.apk")
        synchronized(lock) {
            downloadFile = destination
        }
        clearUpdateDir()
        updateIfActive(active) {
            _state.value = UpdateState.Downloading(
                release = release,
                bytes = 0L,
                totalBytes = release.apkSize.takeIf { it > 0L },
            )
        }

        try {
            downloader.download(release, destination) { bytes, total ->
                updateIfActive(active) {
                    _state.value = UpdateState.Downloading(release, bytes, total)
                }
            }
            // Без Content-Length транспорт не может заметить обрыв, а digest
            // GitHub отдаёт не всегда. Размер ассета из API закрывает эту дыру
            // до проверки APK.
            if (release.apkSize > 0L && destination.length() != release.apkSize) {
                throw UpdateException(TRUNCATED_DOWNLOAD_MESSAGE)
            }
            when (val verification = verifier.verify(destination, release)) {
                ApkVerification.Valid -> {
                    updateIfActive(active) {
                        _state.value = UpdateState.ReadyToInstall(release, destination)
                    }
                }
                is ApkVerification.Invalid -> {
                    destination.delete()
                    updateIfActive(active) {
                        _state.value = UpdateState.Error(verification.message, RetryAction.DOWNLOAD)
                    }
                }
            }
        } catch (error: CancellationException) {
            // Отмена на уровне scope (выход из приложения) или cancelDownload()
            // не должна оставлять недокачанный файл на диске.
            synchronized(lock) {
                destination.delete()
                if (downloadFile === destination) downloadFile = null
            }
            throw error
        } catch (error: Exception) {
            destination.delete()
            updateIfActive(active) {
                _state.value = UpdateState.Error(
                    error.userMessage("Не удалось скачать обновление"),
                    RetryAction.DOWNLOAD,
                )
            }
        } finally {
            synchronized(lock) {
                if (downloadFile === destination) downloadFile = null
            }
        }
    }

    /** Запускает [block], если другая операция ещё не выполняется. */
    private fun startOperation(block: suspend () -> Unit) {
        synchronized(lock) {
            if (job?.isActive == true) return
            val previous = cancellingJob
            cancellingJob = null
            // LAZY: поле [job] должно быть заполнено до первого шага операции,
            // иначе updateIfActive не увидит текущую операцию на unconfined
            // диспетчере и потеряет первые обновления состояния.
            val newJob = scope.launch(start = CoroutineStart.LAZY) {
                val active = currentCoroutineContext()[Job]
                try {
                    previous?.join()
                    block()
                } finally {
                    synchronized(lock) {
                        if (job === active) job = null
                    }
                }
            }
            job = newJob
            newJob.start()
        }
    }

    /**
     * Обновляет состояние, только если операция [active] всё ещё актуальна.
     * После отмены загрузки поле [job] уже указывает на другую операцию.
     */
    private fun updateIfActive(active: Job?, update: () -> Unit) {
        synchronized(lock) {
            if (job === active) update()
        }
    }

    private fun clearUpdateDir() {
        updateDir.mkdirs()
        updateDir.listFiles()?.forEach { file ->
            if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                file.delete()
            }
        }
    }

    private fun Throwable.userMessage(fallback: String): String = when (this) {
        is UpdateException -> message ?: fallback
        is IOException -> NO_CONNECTION_MESSAGE
        else -> fallback
    }
}
