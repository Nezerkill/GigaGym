package ru.gigagym.app.data.update

import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val NOW = 1_700_000_000_000L
private const val HOUR = 3_600_000L
private const val DAY = 86_400_000L

private val RELEASE_1_1 = ReleaseInfo(
    versionName = "1.1",
    tag = "v1.1",
    pageUrl = "https://github.com/Nezerkill/GigaGym/releases/tag/v1.1",
    apkUrl = "https://example.com/GigaGym-1.1.apk",
    apkName = "GigaGym-1.1.apk",
    apkSize = 100L,
    apkDigest = "sha256:abc",
)

private val RELEASE_1_0 = ReleaseInfo(
    versionName = "1.0",
    tag = "v1.0",
    pageUrl = "https://github.com/Nezerkill/GigaGym/releases/tag/v1.0",
    apkUrl = "https://example.com/GigaGym-1.0.apk",
    apkName = "GigaGym-1.0.apk",
    apkSize = 90L,
    apkDigest = null,
)

private class FakeStore(
    var lastCheck: Long = 0L,
    var cached: ReleaseInfo? = null,
) : UpdateStore {
    var savedLastCheck: Long? = null
    var savedRelease: ReleaseInfo? = null
    var clearCalls = 0

    override fun lastCheckMillis(): Long = lastCheck

    override fun saveLastCheck(millis: Long) {
        lastCheck = millis
        savedLastCheck = millis
    }

    override fun cachedRelease(): ReleaseInfo? = cached

    override fun saveRelease(release: ReleaseInfo) {
        cached = release
        savedRelease = release
    }

    override fun clearRelease() {
        cached = null
        clearCalls++
    }
}

private class FakeSource(
    var result: ReleaseInfo? = null,
    var error: Throwable? = null,
    var suspendForever: Boolean = false,
) : ReleaseSource {
    var calls = 0

    override suspend fun latest(): ReleaseInfo? {
        calls++
        if (suspendForever) awaitCancellation()
        error?.let { throw it }
        return result
    }
}

private class FakeDownloader(
    var error: Throwable? = null,
    var suspendForever: Boolean = false,
    var writeBeforeError: Boolean = false,
    /** Сколько байт записать; null — ровно apkSize из релиза. */
    var writtenBytes: Int? = null,
) : ApkDownloader {
    var calls = 0
    var destination: File? = null

    override suspend fun download(
        release: ReleaseInfo,
        destination: File,
        onProgress: (bytes: Long, totalBytes: Long?) -> Unit,
    ) {
        calls++
        this.destination = destination
        destination.parentFile?.mkdirs()
        if (suspendForever) {
            destination.writeText("partial")
            awaitCancellation()
        }
        error?.let {
            if (writeBeforeError) destination.writeText("broken")
            throw it
        }
        val size = writtenBytes ?: release.apkSize.toInt().coerceAtLeast(1)
        destination.writeBytes(ByteArray(size))
        // Паузы дают планировщику доставить промежуточные состояния
        // коллектору: StateFlow склеивает синхронные обновления.
        onProgress(50L, 100L)
        delay(10)
        onProgress(100L, 100L)
        delay(10)
    }
}

private class FakeVerifier(
    var result: ApkVerification = ApkVerification.Valid,
) : ApkVerifier {
    var calls = 0
    var verifiedFile: File? = null

    override fun verify(file: File, release: ReleaseInfo): ApkVerification {
        calls++
        verifiedFile = file
        return result
    }
}

private class FakeInstaller(
    var launch: InstallLaunch = InstallLaunch.Started,
    var pageOpened: Boolean = true,
) : ApkInstaller {
    var installedFile: File? = null
    var openedUrl: String? = null

    override fun install(file: File): InstallLaunch {
        installedFile = file
        return launch
    }

    override fun openReleasePage(url: String): Boolean {
        openedUrl = url
        return pageOpened
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private var lastUpdateDir: File? = null

    /** Scope'ы вне runTest: их задачи не мешают завершению теста, но чистятся в конце. */
    private val externalScopes = mutableListOf<CoroutineScope>()

    @After
    fun cancelExternalScopes() {
        externalScopes.forEach { it.cancel() }
    }

    private fun TestScope.manager(
        store: FakeStore = FakeStore(),
        source: FakeSource = FakeSource(result = RELEASE_1_1),
        downloader: FakeDownloader = FakeDownloader(),
        verifier: FakeVerifier = FakeVerifier(),
        installer: FakeInstaller = FakeInstaller(),
        installedVersion: String = "1.0",
        now: () -> Long = { NOW },
        checkIntervalMillis: Long = DAY,
    ): UpdateManager {
        val updateDir = tempFolder.newFolder()
        lastUpdateDir = updateDir
        // Отдельный scope на планировщике теста: advanceUntilIdle продвигает
        // сетевые/дисковые операции и delay внутри них. backgroundScope для
        // этого не подходит — его задачи не выполняются по advanceUntilIdle.
        val managerScope = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        externalScopes += managerScope
        return UpdateManager(
            scope = managerScope,
            source = source,
            store = store,
            downloader = downloader,
            verifier = verifier,
            installer = installer,
            installedVersionName = installedVersion,
            updateDir = updateDir,
            now = now,
            checkIntervalMillis = checkIntervalMillis,
        )
    }

    private fun TestScope.collectStates(manager: UpdateManager): List<UpdateState> {
        val states = mutableListOf<UpdateState>()
        val collectorScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher(testScheduler))
        externalScopes += collectorScope
        collectorScope.launch { manager.state.toList(states) }
        return states
    }

    @Test
    fun `cached newer release is available on construction`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_1)
        val source = FakeSource(result = RELEASE_1_1)

        val manager = manager(store = store, source = source)

        assertEquals(UpdateState.Available(RELEASE_1_1), manager.state.value)
        assertEquals(0, source.calls)
    }

    @Test
    fun `no cache and no check is idle`() = runTest {
        val manager = manager(store = FakeStore())

        assertEquals(UpdateState.Idle, manager.state.value)
    }

    @Test
    fun `check timestamp without cache becomes up to date`() = runTest {
        val manager = manager(store = FakeStore(lastCheck = 123L))

        assertEquals(UpdateState.UpToDate(123L), manager.state.value)
    }

    @Test
    fun `invalid cached version is ignored`() = runTest {
        val invalid = RELEASE_1_1.copy(versionName = "beta")

        val manager = manager(store = FakeStore(lastCheck = 42L, cached = invalid))

        assertEquals(UpdateState.UpToDate(42L), manager.state.value)
    }

    @Test
    fun `auto check is skipped within 24 hours`() = runTest {
        val store = FakeStore(lastCheck = NOW - 23 * HOUR)
        val source = FakeSource(result = RELEASE_1_1)

        val manager = manager(store = store, source = source)
        manager.checkInBackground()
        advanceUntilIdle()

        assertEquals(0, source.calls)
        assertEquals(UpdateState.UpToDate(NOW - 23 * HOUR), manager.state.value)
    }

    @Test
    fun `auto check after 24 hours caches a newer release`() = runTest {
        val store = FakeStore(lastCheck = NOW - 25 * HOUR)
        val source = FakeSource(result = RELEASE_1_1)

        val manager = manager(store = store, source = source)
        manager.checkInBackground()
        advanceUntilIdle()

        assertEquals(1, source.calls)
        assertEquals(UpdateState.Available(RELEASE_1_1), manager.state.value)
        assertEquals(RELEASE_1_1, store.savedRelease)
        assertEquals(NOW, store.savedLastCheck)
    }

    @Test
    fun `manual check bypasses the throttle`() = runTest {
        val store = FakeStore(lastCheck = NOW)
        val source = FakeSource(result = RELEASE_1_1)

        val manager = manager(store = store, source = source)
        manager.checkNow()
        advanceUntilIdle()

        assertEquals(1, source.calls)
        assertEquals(UpdateState.Available(RELEASE_1_1), manager.state.value)
    }

    @Test
    fun `equal release becomes up to date and clears the cache`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_0)
        val source = FakeSource(result = RELEASE_1_0)

        val manager = manager(store = store, source = source, installedVersion = "1.0")
        manager.checkNow()
        advanceUntilIdle()

        assertEquals(UpdateState.UpToDate(NOW), manager.state.value)
        assertEquals(1, store.clearCalls)
        assertNull(store.cached)
    }

    @Test
    fun `auto failure keeps the cached available state and stays silent`() = runTest {
        val store = FakeStore(lastCheck = NOW - 25 * HOUR, cached = RELEASE_1_1)
        val source = FakeSource(error = ConnectException("offline"))

        val manager = manager(store = store, source = source)
        val states = collectStates(manager)
        manager.checkInBackground()
        advanceUntilIdle()

        assertEquals(1, source.calls)
        assertEquals(UpdateState.Available(RELEASE_1_1), manager.state.value)
        assertTrue(states.none { it is UpdateState.Error })
        // Неудачная проверка не сдвигает время: иначе повтор будет только через сутки.
        assertNull(store.savedLastCheck)
        assertEquals(NOW - 25 * HOUR, store.lastCheck)
    }

    @Test
    fun `failed auto check can retry immediately instead of waiting a day`() = runTest {
        val store = FakeStore(lastCheck = NOW - 25 * HOUR)
        val source = FakeSource(error = ConnectException("offline"))
        val manager = manager(store = store, source = source)

        manager.checkInBackground()
        advanceUntilIdle()
        assertEquals(1, source.calls)

        source.error = null
        source.result = RELEASE_1_1
        manager.checkInBackground()
        advanceUntilIdle()

        assertEquals(2, source.calls)
        assertEquals(UpdateState.Available(RELEASE_1_1), manager.state.value)
        assertEquals(NOW, store.savedLastCheck)
    }

    @Test
    fun `manual connection failure shows a retryable check error`() = runTest {
        val source = FakeSource(error = UnknownHostException("offline"))

        val manager = manager(source = source)
        manager.checkNow()
        advanceUntilIdle()

        assertEquals(
            UpdateState.Error("Нет подключения к интернету", RetryAction.CHECK),
            manager.state.value,
        )
    }

    @Test
    fun `manual failure keeps the update exception message`() = runTest {
        val message = "GitHub временно ограничил проверку обновлений, попробуй позже"
        val source = FakeSource(error = UpdateException(message))

        val manager = manager(source = source)
        manager.checkNow()
        advanceUntilIdle()

        assertEquals(UpdateState.Error(message, RetryAction.CHECK), manager.state.value)
    }

    @Test
    fun `cancelled check is not reported as an error`() = runTest {
        val source = FakeSource(error = CancellationException("cancelled"))

        val manager = manager(source = source)
        val states = collectStates(manager)
        manager.checkNow()
        advanceUntilIdle()

        assertTrue(states.none { it is UpdateState.Error })
        // Проверка не должна навсегда оставить «Проверяем…».
        assertEquals(UpdateState.Idle, manager.state.value)
    }

    @Test
    fun `unexpected check failure uses a generic message`() = runTest {
        val source = FakeSource(error = IllegalStateException("bug"))

        val manager = manager(source = source)
        manager.checkNow()
        advanceUntilIdle()

        assertEquals(
            UpdateState.Error("Не удалось проверить обновления", RetryAction.CHECK),
            manager.state.value,
        )
    }

    @Test
    fun `download reports progress and reaches ready to install`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_1)
        val downloader = FakeDownloader()
        val verifier = FakeVerifier()

        val manager = manager(store = store, downloader = downloader, verifier = verifier)
        val states = collectStates(manager)
        manager.downloadUpdate()
        advanceUntilIdle()

        val expectedFile = File(lastUpdateDir, "GigaGym-1.1.apk")
        assertEquals(UpdateState.ReadyToInstall(RELEASE_1_1, expectedFile), manager.state.value)
        assertEquals(expectedFile, downloader.destination)
        assertEquals(expectedFile, verifier.verifiedFile)
        assertTrue(expectedFile.exists())
        assertTrue(states.any { it is UpdateState.Downloading })
        assertTrue(states.filterIsInstance<UpdateState.Downloading>().any { it.bytes == 100L })
    }

    @Test
    fun `truncated download is rejected before verification`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_1)
        val downloader = FakeDownloader(writtenBytes = 50)
        val verifier = FakeVerifier()

        val manager = manager(store = store, downloader = downloader, verifier = verifier)
        manager.downloadUpdate()
        advanceUntilIdle()

        val error = manager.state.value as UpdateState.Error
        assertEquals("Загрузка обновления неполная", error.message)
        assertEquals(RetryAction.DOWNLOAD, error.retry)
        assertEquals(0, verifier.calls)
        assertFalse(downloader.destination!!.exists())
    }

    @Test
    fun `invalid apk blocks install and deletes the file`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_1)
        val downloader = FakeDownloader()
        val verifier = FakeVerifier(ApkVerification.Invalid("APK повреждён"))
        val installer = FakeInstaller()

        val manager = manager(store = store, downloader = downloader, verifier = verifier, installer = installer)
        manager.downloadUpdate()
        advanceUntilIdle()

        val error = manager.state.value as UpdateState.Error
        assertEquals("APK повреждён", error.message)
        assertEquals(RetryAction.DOWNLOAD, error.retry)
        assertFalse(downloader.destination!!.exists())
        assertEquals(
            InstallLaunch.Failed("Сначала скачай обновление"),
            manager.installNow(),
        )
    }

    @Test
    fun `download connection failure deletes the file and offers retry`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_1)
        val downloader = FakeDownloader(error = IOException("boom"), writeBeforeError = true)

        val manager = manager(store = store, downloader = downloader)
        manager.downloadUpdate()
        advanceUntilIdle()

        assertEquals(
            UpdateState.Error("Нет подключения к интернету", RetryAction.DOWNLOAD),
            manager.state.value,
        )
        assertFalse(downloader.destination!!.exists())
    }

    @Test
    fun `unexpected download failure uses a generic message`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_1)
        val downloader = FakeDownloader(error = IllegalStateException("bug"))

        val manager = manager(store = store, downloader = downloader)
        manager.downloadUpdate()
        advanceUntilIdle()

        assertEquals(
            UpdateState.Error("Не удалось скачать обновление", RetryAction.DOWNLOAD),
            manager.state.value,
        )
    }

    @Test
    fun `cancel download returns to available and removes the partial file`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_1)
        val downloader = FakeDownloader(suspendForever = true)
        val manager = manager(store = store, downloader = downloader)
        val states = collectStates(manager)

        manager.downloadUpdate()
        advanceUntilIdle()

        val partial = downloader.destination!!
        assertTrue(partial.exists())
        assertTrue(manager.state.value is UpdateState.Downloading)

        manager.cancelDownload()
        advanceUntilIdle()

        assertEquals(UpdateState.Available(RELEASE_1_1), manager.state.value)
        assertFalse(partial.exists())
        assertTrue(states.none { it is UpdateState.Error })
    }

    @Test
    fun `repeated checks do not start a second request`() = runTest {
        val source = FakeSource(suspendForever = true)
        val manager = manager(source = source)

        manager.checkNow()
        advanceUntilIdle()
        manager.checkNow()
        advanceUntilIdle()

        assertEquals(1, source.calls)
    }

    @Test
    fun `repeated downloads do not start a second download`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_1)
        val downloader = FakeDownloader(suspendForever = true)
        val manager = manager(store = store, downloader = downloader)

        manager.downloadUpdate()
        advanceUntilIdle()
        manager.downloadUpdate()
        advanceUntilIdle()

        assertEquals(1, downloader.calls)
    }

    @Test
    fun `install and release page actions delegate to the installer`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_1)
        val installer = FakeInstaller(launch = InstallLaunch.PermissionRequired)
        val manager = manager(store = store, installer = installer)

        manager.downloadUpdate()
        advanceUntilIdle()
        val ready = manager.state.value as UpdateState.ReadyToInstall

        assertEquals(InstallLaunch.PermissionRequired, manager.installNow())
        assertEquals(ready.file, installer.installedFile)
        assertTrue(manager.openReleasePage())
        assertEquals(RELEASE_1_1.pageUrl, installer.openedUrl)
    }

    @Test
    fun `install before download fails with a hint`() = runTest {
        val manager = manager(store = FakeStore())

        assertEquals(
            InstallLaunch.Failed("Сначала скачай обновление"),
            manager.installNow(),
        )
    }

    @Test
    fun `release page is not opened without a known release`() = runTest {
        val installer = FakeInstaller()
        val manager = manager(store = FakeStore(), installer = installer)

        assertFalse(manager.openReleasePage())
        assertNull(installer.openedUrl)
    }

    @Test
    fun `retry repeats a failed check`() = runTest {
        val source = FakeSource(error = IOException("offline"))
        val manager = manager(source = source)

        manager.checkNow()
        advanceUntilIdle()
        assertTrue(manager.state.value is UpdateState.Error)

        source.error = null
        source.result = RELEASE_1_1
        manager.retry()
        advanceUntilIdle()

        assertEquals(2, source.calls)
        assertEquals(UpdateState.Available(RELEASE_1_1), manager.state.value)
    }

    @Test
    fun `retry repeats a failed download`() = runTest {
        val store = FakeStore(lastCheck = NOW, cached = RELEASE_1_1)
        val downloader = FakeDownloader()
        val verifier = FakeVerifier(ApkVerification.Invalid("APK повреждён"))
        val manager = manager(store = store, downloader = downloader, verifier = verifier)

        manager.downloadUpdate()
        advanceUntilIdle()
        assertTrue(manager.state.value is UpdateState.Error)

        verifier.result = ApkVerification.Valid
        manager.retry()
        advanceUntilIdle()

        assertEquals(2, downloader.calls)
        assertTrue(manager.state.value is UpdateState.ReadyToInstall)
    }
}
