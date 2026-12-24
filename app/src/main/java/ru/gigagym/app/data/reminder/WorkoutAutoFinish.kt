package ru.gigagym.app.data.reminder

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.gigagym.app.GigaGymApp
import ru.gigagym.app.MainActivity
import ru.gigagym.app.R
import ru.gigagym.app.data.health.HealthConnectExporter
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.util.concurrent.TimeUnit

/** Чистые правила расчёта таймаута и времени автозавершения забытой тренировки. */
object WorkoutAutoFinishPolicy {
    const val MIN_TIMEOUT_MINUTES = 15
    const val MAX_TIMEOUT_MINUTES = 720
    const val DEFAULT_TIMEOUT_MINUTES = 60
    const val FINISH_GRACE_MILLIS = 2L * 60_000L
    private const val MIN_SCHEDULE_DELAY_MILLIS = 15_000L

    val presetMinutes: List<Int> = listOf(30, 60, 90, 120)

    fun clampTimeoutMinutes(minutes: Int): Int =
        minutes.coerceIn(MIN_TIMEOUT_MINUTES, MAX_TIMEOUT_MINUTES)

    /** Последний момент активности: самый свежий подход или время старта сессии. */
    fun lastActivityMillis(startedAt: Long, setLoggedAtMillis: List<Long>): Long =
        setLoggedAtMillis.maxOrNull()?.coerceAtLeast(startedAt) ?: startedAt

    fun shouldAutoFinish(nowMillis: Long, lastActivityMillis: Long, timeoutMinutes: Int): Boolean {
        val thresholdMillis = clampTimeoutMinutes(timeoutMinutes) * 60_000L
        return (nowMillis - lastActivityMillis) >= thresholdMillis
    }

    fun remainingDelayMillis(nowMillis: Long, lastActivityMillis: Long, timeoutMinutes: Int): Long {
        val base = minOf(lastActivityMillis, nowMillis)
        val deadline = base + clampTimeoutMinutes(timeoutMinutes) * 60_000L
        return (deadline - nowMillis).coerceAtLeast(MIN_SCHEDULE_DELAY_MILLIS)
    }

    /**
     * Время окончания забытой тренировки: 2 минуты после последнего подхода
     * (не позже [nowMillis] и не раньше [startedAt]), чтобы длительность в истории
     * оставалась реальной, а не раздувалась до многих часов.
     */
    fun resolvedFinishedAtMillis(startedAt: Long, lastActivityMillis: Long, nowMillis: Long): Long =
        (lastActivityMillis + FINISH_GRACE_MILLIS)
            .coerceAtMost(nowMillis)
            .coerceAtLeast(startedAt)
}

/** Результат проверки активной тренировки на автозавершение. */
sealed interface AutoFinishOutcome {
    data object Disabled : AutoFinishOutcome
    data object NoActiveSession : AutoFinishOutcome
    data class Rescheduled(val delayMillis: Long) : AutoFinishOutcome
    data class Finished(
        val sessionId: Long,
        val title: String,
        val workingSets: Int,
        val finishedAt: Long,
    ) : AutoFinishOutcome

    data class DiscardedEmpty(val sessionId: Long, val title: String) : AutoFinishOutcome
}

/**
 * Автоматически завершает активную тренировку, если пользователь забыл нажать
 * «Завершить» и не записывал новых подходов дольше заданного таймаута.
 * Работает и в фоне через WorkManager, и немедленно при возврате в приложение.
 */
class WorkoutAutoFinishManager(
    context: Context,
    private val repository: GymRepository,
    private val settings: AppSettings,
    private val restTimer: RestTimer? = null,
    private val workoutNotifier: WorkoutStatusNotifier? = null,
    private val health: HealthConnectExporter? = null,
    private val scope: CoroutineScope? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    private val scheduleWork: (Long?) -> Unit = defaultScheduler(context.applicationContext),
    private val notifyFinished: (title: String, workingSets: Int) -> Unit =
        defaultNotifier(context.applicationContext),
) {
    private val mutex = Mutex()

    fun syncScheduleAsync() {
        scope?.launch { checkAndSync() }
    }

    /**
     * Проверяет активную тренировку: завершает её при истечении таймаута или
     * перепланирует фоновую проверку на оставшееся время.
     */
    suspend fun checkAndSync(fromWorker: Boolean = false): AutoFinishOutcome = mutex.withLock {
        val currentSettings = settings.current
        if (!currentSettings.autoFinishEnabled) {
            if (!fromWorker) scheduleWork(null)
            return@withLock AutoFinishOutcome.Disabled
        }
        val active = repository.activeSessionOnce()
        if (active == null) {
            if (!fromWorker) scheduleWork(null)
            return@withLock AutoFinishOutcome.NoActiveSession
        }

        val now = clock()
        val lastActivity = WorkoutAutoFinishPolicy.lastActivityMillis(
            startedAt = active.session.startedAt,
            setLoggedAtMillis = active.sets.map { it.loggedAt },
        )
        val timeoutMinutes = WorkoutAutoFinishPolicy.clampTimeoutMinutes(currentSettings.autoFinishMinutes)

        if (!WorkoutAutoFinishPolicy.shouldAutoFinish(now, lastActivity, timeoutMinutes)) {
            val delay = WorkoutAutoFinishPolicy.remainingDelayMillis(now, lastActivity, timeoutMinutes)
            scheduleWork(delay)
            return@withLock AutoFinishOutcome.Rescheduled(delay)
        }

        val finishedAt = WorkoutAutoFinishPolicy.resolvedFinishedAtMillis(
            startedAt = active.session.startedAt,
            lastActivityMillis = lastActivity,
            nowMillis = now,
        )
        val workingSets = active.workingSets.size
        val kept = repository.finishSession(
            sessionId = active.session.id,
            note = active.session.note,
            feeling = active.session.feeling,
            finishedAt = finishedAt,
        )
        restTimer?.skip()
        workoutNotifier?.hide()
        // Если вызвано изнутри WorkoutAutoFinishWorker, cancelUniqueWork отменил бы
        // корутину текущего воркера прямо перед экспортом в Health Connect и уведомлением.
        if (!fromWorker) scheduleWork(null)

        if (kept) {
            if (currentSettings.healthAutoExport) {
                try {
                    health?.exportIfGranted()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
            }
            try {
                notifyFinished(active.session.title, workingSets)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
            }
            AutoFinishOutcome.Finished(
                sessionId = active.session.id,
                title = active.session.title,
                workingSets = workingSets,
                finishedAt = finishedAt,
            )
        } else {
            AutoFinishOutcome.DiscardedEmpty(
                sessionId = active.session.id,
                title = active.session.title,
            )
        }
    }

    companion object {
        const val WORK_NAME = "gigagym_workout_auto_finish"
        private const val NOTIFICATION_AUTO_FINISH = 2004
        private const val REQ_AUTO_FINISH_OPEN = 2004
        private const val ACTION_OPEN_AUTO_FINISHED = "ru.gigagym.app.OPEN_AUTO_FINISHED"

        private fun defaultScheduler(appContext: Context): (Long?) -> Unit = { delayMillis ->
            val wm = runCatching { WorkManager.getInstance(appContext) }.getOrNull()
            if (wm != null) {
                if (delayMillis == null) {
                    wm.cancelUniqueWork(WORK_NAME)
                } else {
                    val request = OneTimeWorkRequestBuilder<WorkoutAutoFinishWorker>()
                        .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                        .build()
                    wm.enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request)
                }
            }
        }

        @SuppressLint("MissingPermission") // canPost() проверяет POST_NOTIFICATIONS и настройки канала.
        private fun defaultNotifier(appContext: Context): (String, Int) -> Unit = { title, workingSets ->
            if (NotificationChannels.canPost(appContext)) {
                val openIntent = PendingIntent.getActivity(
                    appContext,
                    REQ_AUTO_FINISH_OPEN,
                    Intent(appContext, MainActivity::class.java).apply {
                        action = ACTION_OPEN_AUTO_FINISHED
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                NotificationManagerCompat.from(appContext).notify(
                    NOTIFICATION_AUTO_FINISH,
                    NotificationCompat.Builder(appContext, NotificationChannels.TRAINING)
                        .setSmallIcon(R.drawable.ic_notification)
                        .setContentTitle("Тренировка завершена автоматически")
                        .setContentText("$title · ${workingSets.plural(Plurals.sets)} сохранено")
                        .setContentIntent(openIntent)
                        .setAutoCancel(true)
                        .build(),
                )
            }
        }
    }
}

/** Фоновый worker для автозавершения забытой тренировки после таймаута бездействия. */
class WorkoutAutoFinishWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? GigaGymApp ?: return Result.failure()
        app.container.autoFinish.checkAndSync(fromWorker = true)
        return Result.success()
    }
}
