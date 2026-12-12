package ru.gigagym.app.ui.settings

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import ru.gigagym.app.data.nutrition.GeminiKeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.backup.BackupManager
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.health.HealthConnectExporter
import ru.gigagym.app.data.media.PhotoStore
import ru.gigagym.app.data.reminder.ReminderScheduler
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.data.update.InstallLaunch
import ru.gigagym.app.data.update.ReleaseInfo
import ru.gigagym.app.data.update.UpdateController
import ru.gigagym.app.data.update.UpdateState

private val RELEASE = ReleaseInfo(
    versionName = "1.1",
    tag = "v1.1",
    pageUrl = "https://github.com/Nezerkill/GigaGym/releases/tag/v1.1",
    apkUrl = "https://github.com/Nezerkill/GigaGym/releases/download/v1.1/GigaGym-1.1.apk",
    apkName = "GigaGym-1.1.apk",
    apkSize = 100L,
)

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    private var db: AppDatabase? = null

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        db?.close()
    }

    @Test
    fun `exposes the controller update state`() = runTest {
        val updates = FakeUpdateController(UpdateState.Available(RELEASE))

        val viewModel = viewModel(updates)

        assertEquals(UpdateState.Available(RELEASE), viewModel.update.value)
    }

    @Test
    fun `forwards update actions to the controller`() = runTest {
        val updates = FakeUpdateController()
        val viewModel = viewModel(updates)

        viewModel.checkUpdates()
        viewModel.downloadUpdate()
        viewModel.cancelUpdateDownload()
        viewModel.retryUpdate()

        assertEquals(1, updates.checkCount)
        assertEquals(1, updates.downloadCount)
        assertEquals(1, updates.cancelCount)
        assertEquals(1, updates.retryCount)
    }

    @Test
    fun `release page returns the controller result`() = runTest {
        val updates = FakeUpdateController()
        val viewModel = viewModel(updates)

        updates.openResult = false
        assertFalse(viewModel.openReleasePage())

        updates.openResult = true
        assertTrue(viewModel.openReleasePage())
        assertEquals(2, updates.openCount)
    }

    @Test
    fun `permission required install shows a hint`() = runTest {
        val updates = FakeUpdateController()
        updates.installResult = InstallLaunch.PermissionRequired
        val viewModel = viewModel(updates)
        val messages = collectMessages(viewModel)

        viewModel.installUpdate()
        advanceUntilIdle()

        assertEquals(
            listOf("Разреши установку из этого источника и нажми ещё раз"),
            messages,
        )
    }

    @Test
    fun `failed install shows the controller message`() = runTest {
        val updates = FakeUpdateController()
        updates.installResult = InstallLaunch.Failed("Не удалось запустить установщик")
        val viewModel = viewModel(updates)
        val messages = collectMessages(viewModel)

        viewModel.installUpdate()
        advanceUntilIdle()

        assertEquals(listOf("Не удалось запустить установщик"), messages)
    }

    @Test
    fun `started install stays silent`() = runTest {
        val updates = FakeUpdateController()
        updates.installResult = InstallLaunch.Started
        val viewModel = viewModel(updates)
        val messages = collectMessages(viewModel)

        viewModel.installUpdate()
        advanceUntilIdle()

        assertTrue(messages.isEmpty())
    }

    private fun kotlinx.coroutines.test.TestScope.collectMessages(
        viewModel: SettingsViewModel,
    ): List<String> {
        val messages = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            viewModel.messages.toList(messages)
        }
        return messages
    }

    private fun kotlinx.coroutines.test.TestScope.viewModel(
        updates: UpdateController,
    ): SettingsViewModel {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val context = ApplicationProvider.getApplicationContext<Context>()
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        db = database
        val settings = AppSettings(context)
        val repository = GymRepository(database, settings)
        return SettingsViewModel(
            repository = repository,
            settings = settings,
            reminders = ReminderScheduler(context, settings),
            backup = BackupManager(database, PhotoStore(context)),
            health = HealthConnectExporter(context, repository),
            context = context,
            updates = updates,
            geminiKeys = GeminiKeyStore(context),
        )
    }

    private class FakeUpdateController(
        initial: UpdateState = UpdateState.Idle,
    ) : UpdateController {
        override val state = MutableStateFlow(initial)

        var checkCount = 0
        var downloadCount = 0
        var cancelCount = 0
        var retryCount = 0
        var openCount = 0
        var installResult: InstallLaunch = InstallLaunch.Started
        var openResult = true

        override fun checkNow() {
            checkCount++
        }

        override fun downloadUpdate() {
            downloadCount++
        }

        override fun cancelDownload() {
            cancelCount++
        }

        override fun retry() {
            retryCount++
        }

        override fun installNow(): InstallLaunch = installResult

        override fun openReleasePage(): Boolean {
            openCount++
            return openResult
        }
    }
}
