package ru.gigagym.app.data.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.net.toUri
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.gigagym.app.GigaGymApp
import ru.gigagym.app.data.settings.AppSettings
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** Результат выполнения локального автобэкапа в SAF-папку. */
sealed interface AutoBackupOutcome {
    data class Success(val fileName: String, val pruned: Int) : AutoBackupOutcome
    data class Failure(val message: String) : AutoBackupOutcome
}

/**
 * Управляет периодическим локальным резервным копированием в выбранную пользователем
 * папку через Storage Access Framework (SAF) без облака и телеметрии.
 */
class AutoBackupManager(
    context: Context,
    private val settings: AppSettings,
    private val backup: BackupManager,
) {
    private val appContext = context.applicationContext

    /** Сохраняет выбранную SAF-папку с постоянным правом чтения/записи и включает расписание. */
    fun setFolder(uri: Uri): Boolean {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val persisted = runCatching {
            appContext.contentResolver.takePersistableUriPermission(uri, flags)
            true
        }.getOrDefault(false)
        settings.update {
            it.copy(
                autoBackupTreeUri = uri.toString(),
                autoBackupEnabled = true,
                autoBackupLastError = if (persisted) "" else "Система не закрепила доступ к папке",
            )
        }
        syncSchedule()
        return persisted
    }

    fun setEnabled(enabled: Boolean) {
        settings.update { it.copy(autoBackupEnabled = enabled) }
        syncSchedule()
    }

    fun setIntervalDays(days: Int) {
        settings.update { it.copy(autoBackupIntervalDays = days.coerceIn(1, 30)) }
        syncSchedule()
    }

    fun setKeepCount(count: Int) {
        settings.update { it.copy(autoBackupKeepCount = count.coerceIn(1, 30)) }
    }

    fun syncSchedule() {
        val current = settings.current
        val wm = runCatching { WorkManager.getInstance(appContext) }.getOrNull() ?: return
        if (!current.autoBackupEnabled || current.autoBackupTreeUri.isBlank()) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val interval = current.autoBackupIntervalDays.coerceIn(1, 30).toLong()
        val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(interval, TimeUnit.DAYS)
            .build()
        wm.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    /** Пишет JSON-бэкап в выбранную SAF-папку и удаляет самые старые автобэкапы сверх лимита. */
    suspend fun runNow(): AutoBackupOutcome = withContext(Dispatchers.IO) {
        val current = settings.current
        if (current.autoBackupTreeUri.isBlank()) {
            val msg = "Сначала выбери папку для автобэкапа"
            settings.update { it.copy(autoBackupLastError = msg) }
            return@withContext AutoBackupOutcome.Failure(msg)
        }
        val treeUri = runCatching { current.autoBackupTreeUri.toUri() }.getOrNull()
            ?: return@withContext recordError("Некорректный адрес папки")
        val dir = DocumentFile.fromTreeUri(appContext, treeUri)
        if (dir == null || !dir.isDirectory || !dir.canWrite()) {
            return@withContext recordError("Нет доступа к папке — выбери её заново")
        }

        val payload = runCatching { backup.exportJson(current) }.getOrElse {
            return@withContext recordError("Ошибка формирования бэкапа: ${it.message}")
        }
        val fileName = autoFileName()
        val created = dir.createFile("application/json", fileName)
            ?: return@withContext recordError("Не удалось создать файл в выбранной папке")

        val written = runCatching {
            appContext.contentResolver.openOutputStream(created.uri)?.use { out ->
                out.write(payload.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: error("Поток записи недоступен")
        }
        if (written.isFailure) {
            runCatching { created.delete() }
            return@withContext recordError("Не удалось записать файл: ${written.exceptionOrNull()?.message}")
        }

        val pruned = pruneOldBackups(dir, current.autoBackupKeepCount.coerceIn(1, 30))
        settings.update {
            it.copy(
                autoBackupLastEpochMillis = System.currentTimeMillis(),
                autoBackupLastError = "",
            )
        }
        AutoBackupOutcome.Success(fileName = created.name ?: fileName, pruned = pruned)
    }

    private fun recordError(message: String): AutoBackupOutcome.Failure {
        settings.update { it.copy(autoBackupLastError = message) }
        return AutoBackupOutcome.Failure(message)
    }

    private fun pruneOldBackups(dir: DocumentFile, keepCount: Int): Int {
        val candidates = dir.listFiles()
            .filter { it.isFile && (it.name?.startsWith(FILE_PREFIX) == true) && (it.name?.endsWith(".json") == true) }
        val toDeleteNames = selectBackupsToPrune(
            files = candidates.mapNotNull { file ->
                val name = file.name ?: return@mapNotNull null
                name to file.lastModified()
            },
            keepCount = keepCount,
        ).toSet()
        if (toDeleteNames.isEmpty()) return 0
        var deleted = 0
        candidates.forEach { file ->
            if (file.name in toDeleteNames && runCatching { file.delete() }.getOrDefault(false)) {
                deleted++
            }
        }
        return deleted
    }

    companion object {
        const val WORK_NAME = "gigagym_auto_backup"
        const val FILE_PREFIX = "gigagym-auto-"
        private val FILE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss")

        fun autoFileName(now: LocalDateTime = LocalDateTime.now()): String =
            "$FILE_PREFIX${now.format(FILE_FORMAT)}.json"

        /**
         * Чистая функция ротации: из списка `(имя, lastModified)` возвращает имена файлов,
         * которые нужно удалить, оставляя [keepCount] самых свежих (при равном времени — лексикографически новее).
         */
        fun selectBackupsToPrune(
            files: List<Pair<String, Long>>,
            keepCount: Int,
        ): List<String> {
            val safeKeep = keepCount.coerceAtLeast(1)
            if (files.size <= safeKeep) return emptyList()
            val sortedNewestFirst = files.sortedWith(
                compareByDescending<Pair<String, Long>> { it.second }
                    .thenByDescending { it.first },
            )
            return sortedNewestFirst.drop(safeKeep).map { it.first }
        }
    }
}

/** Фоновый worker для периодического автобэкапа в выбранную SAF-папку. */
class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? GigaGymApp ?: return Result.failure()
        return when (val outcome = app.container.autoBackup.runNow()) {
            is AutoBackupOutcome.Success -> Result.success()
            is AutoBackupOutcome.Failure -> {
                Log.w("AutoBackupWorker", "Auto-backup skipped/failed: ${outcome.message}")
                Result.success()
            }
        }
    }
}
