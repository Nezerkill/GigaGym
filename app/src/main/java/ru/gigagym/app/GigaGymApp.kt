package ru.gigagym.app

import android.app.Application
import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import ru.gigagym.app.data.backup.AutoBackupManager
import ru.gigagym.app.data.backup.BackupManager
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.health.HealthConnectExporter
import ru.gigagym.app.data.db.Migrations
import ru.gigagym.app.data.media.PhotoStore
import ru.gigagym.app.data.nutrition.GeminiKeyStore
import ru.gigagym.app.data.reminder.NotificationChannels
import ru.gigagym.app.data.reminder.ReminderScheduler
import ru.gigagym.app.data.reminder.GoalReminderScheduler
import ru.gigagym.app.data.reminder.PrefsRestTimerStore
import ru.gigagym.app.data.reminder.RestTimer
import ru.gigagym.app.data.reminder.RestTimerController
import ru.gigagym.app.data.reminder.WorkoutAutoFinishManager
import ru.gigagym.app.data.reminder.WorkoutStatusNotifier
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.data.update.AndroidApkInstaller
import ru.gigagym.app.data.update.AndroidApkVerifier
import ru.gigagym.app.data.update.GitHubReleaseSource
import ru.gigagym.app.data.update.HttpApkDownloader
import ru.gigagym.app.data.update.SharedPreferencesUpdateStore
import ru.gigagym.app.data.update.UpdateManager
import ru.gigagym.app.data.update.UrlConnectionHttpTransport
import java.io.File

class AppContainer(context: Context) {

    val settings = AppSettings(context)

    val database: AppDatabase = Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
        .addMigrations(*Migrations.ALL)
        .build()

    private var sessionActivityHandler: () -> Unit = {}

    val repository = GymRepository(
        db = database,
        settings = settings,
        onDataChanged = {
            ru.gigagym.app.ui.widget.WidgetUpdater.request(context)
        },
        onSessionActivity = {
            sessionActivityHandler()
        },
    )
    val photos = PhotoStore(context)
    val reminders = ReminderScheduler(context, settings)
    val goalReminders = GoalReminderScheduler(context, repository)
    val backup: BackupManager = BackupManager(
        db = database,
        photos = photos,
        onApplySettings = { imported ->
            settings.applyImported(imported)
        },
        onImported = {
            restTimer.skip()
            workoutNotifier.hide()
            reminders.reschedule()
            goalReminders.rescheduleAll(clearDelivered = true)
            autoFinish.syncScheduleAsync()
            autoBackup.syncSchedule()
            ru.gigagym.app.ui.widget.WidgetUpdater.request(context)
        },
        catalogLock = repository.seedMutex,
    )
    val autoBackup: AutoBackupManager = AutoBackupManager(context, settings, backup)
    val health = HealthConnectExporter(context, repository)

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val restTimer = RestTimer(
        scope = scope,
        host = RestTimerController(context, reminders),
        store = PrefsRestTimerStore(context),
    )
    val workoutNotifier = WorkoutStatusNotifier(context)
    val autoFinish = WorkoutAutoFinishManager(
        context = context,
        repository = repository,
        settings = settings,
        restTimer = restTimer,
        workoutNotifier = workoutNotifier,
        health = health,
        scope = scope,
    )
    val geminiKeys = GeminiKeyStore(context)

    private val http = UrlConnectionHttpTransport()
    val updates = UpdateManager(
        scope = scope,
        source = GitHubReleaseSource(http),
        store = SharedPreferencesUpdateStore(context),
        downloader = HttpApkDownloader(http),
        verifier = AndroidApkVerifier(context),
        installer = AndroidApkInstaller(context),
        installedVersionName = BuildConfig.VERSION_NAME,
        updateDir = File(context.cacheDir, "updates"),
    )

    init {
        sessionActivityHandler = { autoFinish.syncScheduleAsync() }
        autoBackup.syncSchedule()
        autoFinish.syncScheduleAsync()
        scope.launch { updates.checkInBackground() }
        scope.launch {
            repository.ensureCatalogSeeded()
            settings.update { current ->
                if (current.programStartEpochDay == 0L) {
                    current.copy(programStartEpochDay = java.time.LocalDate.now().toEpochDay())
                } else {
                    current
                }
            }
        }
    }
}

class GigaGymApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // Каналы должны существовать до AppContainer: RestTimer.restore() может
        // сразу восстановить ongoing-уведомление активного отдыха.
        NotificationChannels.ensure(this)
        container = AppContainer(this)
    }
}
