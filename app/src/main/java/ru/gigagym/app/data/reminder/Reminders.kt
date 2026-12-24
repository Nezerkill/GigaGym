package ru.gigagym.app.data.reminder

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import ru.gigagym.app.GigaGymApp
import ru.gigagym.app.MainActivity
import ru.gigagym.app.R
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object NotificationChannels {
    const val TRAINING = "training_reminders"
    const val REST = "rest_timer"
    const val REST_COUNTDOWN = "rest_timer_countdown"
    const val GOAL_REVIEW = "goal_review"
    const val WORKOUT_STATUS = "workout_status"

    fun ensure(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(TRAINING, "Напоминания о тренировке", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Сообщения в дни тренировок"
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(REST, "Таймер отдыха", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Сигнал об окончании отдыха между подходами"
                enableVibration(true)
            },
        )
        // Тихий канал для уведомления-отсчёта: перепостановка не озвучивается.
        manager.createNotificationChannel(
            NotificationChannel(REST_COUNTDOWN, "Отдых — таймер", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Обратный отсчёт отдыха между подходами"
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(GOAL_REVIEW, "Проверка целей", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Напоминания о проверке активных целей"
            },
        )
        manager.createNotificationChannel(
            NotificationChannel(
                WORKOUT_STATUS,
                "Активная тренировка",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Постоянное уведомление, пока идёт тренировка"
                setShowBadge(false)
            },
        )
    }

    fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }
}

/** Pure date and identity rules shared by scheduling and unit tests. */
object GoalReminderSchedule {
    fun nextReminderEpochDay(
        enabled: Boolean,
        status: String,
        startEpochDay: Long,
        lastReviewedEpochDay: Long?,
        intervalDays: Int,
        lastDeliveredEpochDay: Long? = null,
    ): Long? {
        if (!enabled || status != "ACTIVE" || intervalDays <= 0) return null
        val baseline = maxOfNotNull(startEpochDay, lastReviewedEpochDay, lastDeliveredEpochDay)
        return baseline + intervalDays
    }

    fun triggerDateTime(epochDay: Long): LocalDateTime =
        LocalDate.ofEpochDay(epochDay).atTime(LocalTime.of(9, 0))

    /** The decimal ID is embedded in the URI, so no hash collision can merge alarms. */
    fun identityUri(goalId: Long): String = "gigagym://goal-reminder/$goalId"

    fun staleGoalIds(scheduledGoalIds: Set<Long>, existingGoalIds: Set<Long>): Set<Long> =
        scheduledGoalIds - existingGoalIds

    private fun maxOfNotNull(first: Long, vararg values: Long?): Long =
        values.filterNotNull().fold(first, ::maxOf)
}

class GoalReminderScheduler(
    private val context: Context,
    private val repository: GymRepository,
) {
    private val alarmManager: AlarmManager
        get() = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
    private val delivered = context.getSharedPreferences(PREFS_GOAL_REMINDERS, Context.MODE_PRIVATE)
    private val trackingLock = Any()

    fun schedule(goal: GoalEntity) {
        delivered.edit { remove(deliveredKey(goal.id)) }
        scheduleStoredGoal(goal)
    }

    fun cancel(goalId: Long) {
        alarmManager.cancel(alarmIntent(goalId))
        NotificationManagerCompat.from(context).cancel(notificationTag(goalId), NOTIFICATION_GOAL_REVIEW)
        delivered.edit { remove(deliveredKey(goalId)) }
        forgetGoalId(goalId)
    }

    /** Rebuilds alarms after boot/import/reset; clears stale post-delivery cursors when [clearDelivered] is true. */
    suspend fun rescheduleAll(clearDelivered: Boolean = false) {
        val goals = repository.goalsOnce()
        val existingIds = goals.mapTo(mutableSetOf()) { it.id }
        GoalReminderSchedule.staleGoalIds(trackedGoalIds(), existingIds).forEach(::cancel)
        if (clearDelivered) {
            synchronized(trackingLock) {
                val keysToRemove = delivered.all.keys.filter { it.startsWith("delivered_") }
                if (keysToRemove.isNotEmpty()) {
                    delivered.edit { keysToRemove.forEach(::remove) }
                }
            }
        }
        goals.forEach(::scheduleStoredGoal)
    }

    private fun scheduleStoredGoal(goal: GoalEntity) {
        val triggerEpochDay = GoalReminderSchedule.nextReminderEpochDay(
            enabled = goal.remindersEnabled,
            status = goal.status,
            startEpochDay = goal.startEpochDay,
            lastReviewedEpochDay = goal.lastReviewedEpochDay,
            intervalDays = goal.reminderIntervalDays,
            lastDeliveredEpochDay = delivered.getLong(deliveredKey(goal.id), Long.MIN_VALUE)
                .takeIf { it != Long.MIN_VALUE },
        )
        val pendingIntent = alarmIntent(goal.id)
        if (triggerEpochDay == null) {
            alarmManager.cancel(pendingIntent)
            NotificationManagerCompat.from(context).cancel(notificationTag(goal.id), NOTIFICATION_GOAL_REVIEW)
            forgetGoalId(goal.id)
            return
        }
        rememberGoalId(goal.id)
        val triggerMillis = GoalReminderSchedule.triggerDateTime(triggerEpochDay)
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            .coerceAtLeast(System.currentTimeMillis() + 1_000L)
        scheduleAlarmSafe(alarmManager, AlarmManager.RTC_WAKEUP, triggerMillis, pendingIntent, context)
    }

    private fun alarmIntent(goalId: Long): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, GoalReminderReceiver::class.java)
            .setAction(ACTION_GOAL_REVIEW)
            .setData(GoalReminderSchedule.identityUri(goalId).toUri())
            .putExtra(EXTRA_GOAL_ID, goalId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun deliveredKey(goalId: Long) = "delivered_$goalId"

    private fun trackedGoalIds(): Set<Long> = synchronized(trackingLock) {
        delivered.getStringSet(KEY_SCHEDULED_GOAL_IDS, emptySet()).orEmpty()
            .mapNotNull(String::toLongOrNull)
            .toSet()
    }

    private fun rememberGoalId(goalId: Long) = synchronized(trackingLock) {
        val ids = delivered.getStringSet(KEY_SCHEDULED_GOAL_IDS, emptySet()).orEmpty().toMutableSet()
        ids += goalId.toString()
        delivered.edit { putStringSet(KEY_SCHEDULED_GOAL_IDS, ids) }
    }

    private fun forgetGoalId(goalId: Long) = synchronized(trackingLock) {
        val ids = delivered.getStringSet(KEY_SCHEDULED_GOAL_IDS, emptySet()).orEmpty().toMutableSet()
        ids -= goalId.toString()
        delivered.edit { putStringSet(KEY_SCHEDULED_GOAL_IDS, ids) }
    }

    private fun notificationTag(goalId: Long) = "goal_reminder_$goalId"

    @SuppressLint("MissingPermission") // canPost() проверяет POST_NOTIFICATIONS и настройки канала.
    suspend fun onReminderFired(goalId: Long) {
        val goal = repository.goalWithCriteriaOnce(goalId)?.goal
        if (goal == null || !goal.remindersEnabled || goal.status != "ACTIVE") {
            cancel(goalId)
            return
        }
        delivered.edit { putLong(deliveredKey(goalId), LocalDate.now().toEpochDay()) }
        scheduleStoredGoal(goal)
        if (NotificationChannels.canPost(context)) {
            NotificationManagerCompat.from(context).notify(
                notificationTag(goalId),
                NOTIFICATION_GOAL_REVIEW,
                NotificationCompat.Builder(context, NotificationChannels.GOAL_REVIEW)
                    .setSmallIcon(R.drawable.ic_notification)
                    .setContentTitle("Пора проверить цель")
                    .setContentText(goal.title)
                    .setContentIntent(openGoalIntent(context, goalId))
                    .setAutoCancel(true)
                    .build(),
            )
        }
    }

    companion object {
        const val ACTION_GOAL_REVIEW = "ru.gigagym.app.GOAL_REVIEW"
        const val EXTRA_GOAL_ID = "goal_id"
        private const val PREFS_GOAL_REMINDERS = "goal_reminder_delivery"
        private const val KEY_SCHEDULED_GOAL_IDS = "scheduled_goal_ids"
    }
}

internal suspend fun runGoalReminderWork(
    work: suspend () -> Unit,
    onFailure: (Exception) -> Unit,
    finish: () -> Unit,
) {
    try {
        work()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        runCatching { onFailure(failure) }
    } finally {
        finish()
    }
}

class GoalReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != GoalReminderScheduler.ACTION_GOAL_REVIEW) return
        val goalId = intent.getLongExtra(GoalReminderScheduler.EXTRA_GOAL_ID, -1L)
        if (goalId <= 0L) return
        val pending = goAsync()
        val app = context.applicationContext as GigaGymApp
        CoroutineScope(Dispatchers.IO).launch {
            runGoalReminderWork(
                work = { app.container.goalReminders.onReminderFired(goalId) },
                onFailure = { Log.e("GoalReminderReceiver", "Unable to process reminder for goal $goalId", it) },
                finish = pending::finish,
            )
        }
    }
}

/**
 * Пауза действует до дня [pausedUntilEpochDay] не включительно: в сам этот день
 * напоминания уже возобновляются. Иначе «пауза на N дней» длилась бы N+1 день.
 * `0` означает, что паузы нет.
 */
internal fun isReminderPauseActive(pausedUntilEpochDay: Long, todayEpochDay: Long): Boolean =
    pausedUntilEpochDay > todayEpochDay

class ReminderScheduler(
    private val context: Context,
    private val settings: AppSettings,
) {
    private val alarmManager: AlarmManager get() = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun reschedule() {
        cancelTraining()
        val state = settings.state.value
        if (!state.remindersEnabled) return
        if (state.reminderDays.isEmpty()) return
        scheduleNextTraining()
    }

    fun scheduleNextTraining() {
        val state = settings.state.value
        if (!state.remindersEnabled || state.reminderDays.isEmpty()) return
        val now = LocalDateTime.now()
        // Запас 60 с защищает от повторного срабатывания, если AlarmManager доставил
        // напоминание на несколько миллисекунд раньше назначенного времени.
        val minTrigger = now.plusSeconds(60)
        val today = now.toLocalDate()
        val startDate = if (isReminderPauseActive(state.remindersPausedUntilEpochDay, today.toEpochDay())) {
            LocalDate.ofEpochDay(state.remindersPausedUntilEpochDay)
        } else {
            today
        }
        var target: LocalDateTime? = null
        for (offset in 0..7) {
            val date = startDate.plusDays(offset.toLong())
            if (date.dayOfWeek.value !in state.reminderDays) continue
            val candidate = date.atTime(
                state.reminderHour.coerceIn(0, 23),
                state.reminderMinute.coerceIn(0, 59),
            )
            if (candidate.isAfter(minTrigger)) {
                target = candidate
                break
            }
        }
        val whenToFire = target ?: return
        val millis = whenToFire.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        scheduleAlarmSafe(alarmManager, AlarmManager.RTC_WAKEUP, millis, trainingIntent(), context)
    }

    fun cancelTraining() {
        alarmManager.cancel(trainingIntent())
    }

    fun pauseUntil(date: LocalDate?) {
        settings.update {
            it.copy(remindersPausedUntilEpochDay = date?.toEpochDay() ?: 0L)
        }
        reschedule()
    }

    /**
     * Настройки сигналов отдыха из общих настроек приложения: вибрация и
     * уведомления отдыха. Читаются в момент показа, поэтому переключатель
     * действует сразу, без пересоздания сервисов.
     */
    fun restAlertPreferences(): RestAlertPreferences = settings.current.let {
        RestAlertPreferences(
            vibrationEnabled = it.vibrationEnabled,
            notificationEnabled = it.restNotificationEnabled,
        )
    }

    /**
     * Отложенный сигнал об окончании отдыха: работает, даже если экран погас.
     * Дедлайн считается по монотонным часам, как и таймер отдыха, поэтому
     * перевод времени или часового пояса не сдвигает сигнал.
     */
    fun scheduleRest(seconds: Int, exerciseName: String) {
        if (seconds <= 0) return
        val trigger = SystemClock.elapsedRealtime() + seconds * 1000L
        scheduleAlarmSafe(
            alarmManager,
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            trigger,
            restIntent(exerciseName),
            context,
        )
    }

    fun cancelRest() {
        alarmManager.cancel(restIntent(""))
    }

    private fun trainingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQ_TRAINING,
        Intent(context, ReminderReceiver::class.java).setAction(ACTION_TRAINING),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun restIntent(exerciseName: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQ_REST,
        Intent(context, RestTimerReceiver::class.java)
            .setAction(ACTION_REST)
            .putExtra(EXTRA_EXERCISE, exerciseName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val ACTION_TRAINING = "ru.gigagym.app.TRAINING_REMINDER"
        const val ACTION_REST = "ru.gigagym.app.REST_FINISHED"
        const val ACTION_REST_SKIP = "ru.gigagym.app.REST_SKIP"
        const val EXTRA_EXERCISE = "exercise"
        private const val REQ_TRAINING = 1001
        private const val REQ_REST = 1002
        internal const val REQ_REST_SKIP = 1003
    }
}

class ReminderReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission") // canPost() проверяет POST_NOTIFICATIONS и настройки канала.
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ReminderScheduler.ACTION_TRAINING) return
        val pending = goAsync()
        val app = context.applicationContext as GigaGymApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val today = LocalDate.now()
                val settingsState = app.container.settings.current
                val shouldShow = settingsState.remindersEnabled &&
                    !isReminderPauseActive(settingsState.remindersPausedUntilEpochDay, today.toEpochDay()) &&
                    today.dayOfWeek.value in settingsState.reminderDays
                if (shouldShow && NotificationChannels.canPost(context)) {
                    val templates = app.container.repository.templatesOnce()
                    val title = templates.firstOrNull { it.dayOfWeek == today.dayOfWeek.value }?.name
                        ?: "Ближайшая тренировка ждёт"
                    NotificationManagerCompat.from(context).notify(
                        NOTIFICATION_TRAINING,
                        NotificationCompat.Builder(context, NotificationChannels.TRAINING)
                            .setSmallIcon(R.drawable.ic_notification)
                            .setContentTitle("Сегодня тренировка")
                            .setContentText(title)
                            .setContentIntent(openAppIntent(context))
                            .setAutoCancel(true)
                            .build(),
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("ReminderReceiver", "Failed to show training reminder", failure)
            } finally {
                runCatching { app.container.reminders.reschedule() }
                pending.finish()
            }
        }
    }
}

class RestTimerReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission") // canPost() проверяет POST_NOTIFICATIONS и настройки канала.
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val app = context.applicationContext as GigaGymApp
        when (action) {
            ReminderScheduler.ACTION_REST_SKIP -> app.container.restTimer.skip()
            ReminderScheduler.ACTION_REST -> {
                // Сначала сбрасываем состояние: finalize всегда снимает
                // уведомление-отсчёт, даже без права на уведомления. Финальное
                // уведомление постим после, иначе оно тут же было бы удалено.
                if (!app.container.restTimer.onAlarmFired()) return
                val alerts = app.container.reminders.restAlertPreferences()
                if (alerts.shouldPostNotification(NotificationChannels.canPost(context))) {
                    val exercise = intent.getStringExtra(ReminderScheduler.EXTRA_EXERCISE).orEmpty()
                    val text = if (exercise.isBlank()) "Можно начинать следующий подход" else "Пора вернуться: $exercise"
                    // Тот же id, что у отсчёта: финишное уведомление заменяет его.
                    NotificationManagerCompat.from(context).notify(
                        NOTIFICATION_REST,
                        NotificationCompat.Builder(context, NotificationChannels.REST)
                            .setSmallIcon(R.drawable.ic_notification)
                            .setContentTitle("Отдых закончился")
                            .setContentText(text)
                            .setContentIntent(openWorkoutIntent(context))
                            // Выключенная вибрация гасит и звук канала: сигнал остаётся визуальным.
                            .setSilent(!alerts.vibrationEnabled)
                            .setAutoCancel(true)
                            .build(),
                    )
                }
            }
        }
    }
}

/**
 * Реализация RestTimerHost: будильник — через AlarmManager (ReminderScheduler),
 * отсчёт — ongoing-уведомление с системным хронометром обратного отсчёта,
 * видимое на экране блокировки. Отсчёт рисует система, тики приложения не нужны.
 */
class RestTimerController(
    private val context: Context,
    private val scheduler: ReminderScheduler,
) : RestTimerHost {
    override fun scheduleAlarm(seconds: Int, exerciseName: String) {
        scheduler.scheduleRest(seconds, exerciseName)
    }

    override fun cancelAlarm() {
        scheduler.cancelRest()
    }

    @SuppressLint("MissingPermission") // canPost() проверяет POST_NOTIFICATIONS и настройки канала.
    override fun showCountdown(remaining: Int, total: Int, exerciseName: String?) {
        val alerts = scheduler.restAlertPreferences()
        if (!alerts.shouldPostNotification(NotificationChannels.canPost(context))) {
            // Настройку могли выключить посреди отдыха: убираем оставшийся отсчёт.
            hideCountdown()
            return
        }
        val text = exerciseName?.takeIf { it.isNotBlank() } ?: "Следующий подход"
        val skipIntent = PendingIntent.getBroadcast(
            context,
            ReminderScheduler.REQ_REST_SKIP,
            Intent(context, RestTimerReceiver::class.java).setAction(ReminderScheduler.ACTION_REST_SKIP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        NotificationManagerCompat.from(context).notify(
            NOTIFICATION_REST,
            NotificationCompat.Builder(context, NotificationChannels.REST_COUNTDOWN)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle("Отдых")
                .setContentText(text)
                .setContentIntent(openWorkoutIntent(context))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(System.currentTimeMillis() + remaining * 1000L)
                .addAction(0, "Пропустить", skipIntent)
                .build(),
        )
    }

    override fun hideCountdown() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_REST)
    }
}

/** Последний рабочий подход активной сессии, который можно быстро повторить из шторки. */
internal fun lastRepeatableSet(session: SessionWithData): SetLogEntity? {
    val activeExerciseIds = session.sessionExercises
        .filterNot { it.isSkipped }
        .mapTo(mutableSetOf()) { it.id }
    return session.workingSets
        .filter { set ->
            val seId = set.sessionExerciseId
            seId == null || seId in activeExerciseIds
        }
        .maxWithOrNull(compareBy<SetLogEntity>({ it.loggedAt }, { it.id }))
}

/**
 * Постоянное уведомление активной тренировки: видно и вне экрана, обновляется
 * по прогрессу подходов. Поддерживает быстрые действия прямо из шторки:
 * повтор последнего подхода («+1 подход») и завершение тренировки.
 */
class WorkoutStatusNotifier(private val context: Context) {

    @SuppressLint("MissingPermission") // canPost() проверяет POST_NOTIFICATIONS и настройки канала.
    fun show(title: String, text: String, canRepeatLastSet: Boolean = false) {
        if (!NotificationChannels.canPost(context)) return
        val builder = NotificationCompat.Builder(context, NotificationChannels.WORKOUT_STATUS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openWorkoutIntent(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_WORKOUT)
        if (canRepeatLastSet) {
            builder.addAction(0, "+1 подход", repeatSetIntent(context))
            builder.addAction(0, "Завершить", finishWorkoutIntent(context))
        }
        NotificationManagerCompat.from(context).notify(NOTIFICATION_WORKOUT, builder.build())
    }

    fun hide() {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_WORKOUT)
    }

    private fun repeatSetIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQ_WORKOUT_REPEAT,
        Intent(context, WorkoutNotificationActionReceiver::class.java)
            .setAction(ACTION_WORKOUT_REPEAT_SET),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun finishWorkoutIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQ_WORKOUT_FINISH,
        Intent(context, WorkoutNotificationActionReceiver::class.java)
            .setAction(ACTION_WORKOUT_FINISH),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        const val ACTION_WORKOUT_REPEAT_SET = "ru.gigagym.app.WORKOUT_REPEAT_SET"
        const val ACTION_WORKOUT_FINISH = "ru.gigagym.app.WORKOUT_FINISH"
        private const val REQ_WORKOUT_REPEAT = 2010
        private const val REQ_WORKOUT_FINISH = 2011
        private const val NOTIFICATION_WORKOUT = 2003
    }
}

/** Обрабатывает быстрые кнопки из уведомления активной тренировки («+1 подход», «Завершить»). */
class WorkoutNotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != WorkoutStatusNotifier.ACTION_WORKOUT_REPEAT_SET &&
            action != WorkoutStatusNotifier.ACTION_WORKOUT_FINISH
        ) {
            return
        }
        val pending = goAsync()
        val app = context.applicationContext as GigaGymApp
        app.container.scope.launch {
            try {
                actionMutex.withLock {
                    when (action) {
                        WorkoutStatusNotifier.ACTION_WORKOUT_REPEAT_SET -> {
                            val active = app.container.repository.activeSessionOnce()
                            if (active == null) {
                                app.container.workoutNotifier.hide()
                                return@withLock
                            }
                            val last = lastRepeatableSet(active)
                            if (last == null) {
                                val planned = active.sessionExercises
                                    .filterNot { it.isSkipped }
                                    .sumOf { it.plannedSets }
                                app.container.workoutNotifier.show(
                                    title = active.session.title.ifBlank { "Тренировка" },
                                    text = "Подходов: 0 из $planned",
                                    canRepeatLastSet = false,
                                )
                                return@withLock
                            }
                            val nextNumber = (
                                active.workingSets
                                    .filter { it.sessionExerciseId == last.sessionExerciseId && it.exerciseId == last.exerciseId }
                                    .maxOfOrNull { it.setNumber } ?: 0
                                ) + 1
                            val loggedId = app.container.repository.logSet(
                                sessionId = active.session.id,
                                sessionExerciseId = last.sessionExerciseId,
                                exerciseId = last.exerciseId,
                                setNumber = nextNumber,
                                weightKg = last.weightKg,
                                reps = last.reps,
                                rir = last.rir,
                                isWarmup = false,
                                durationSeconds = last.durationSeconds,
                                distanceMeters = last.distanceMeters,
                            )
                            if (loggedId <= 0L) {
                                app.container.workoutNotifier.hide()
                                return@withLock
                            }
                            val updated = app.container.repository.activeSessionOnce()
                            if (updated == null) {
                                app.container.workoutNotifier.hide()
                                return@withLock
                            }
                            val activeItems = updated.orderedExercises.filterNot { it.isSkipped }
                            val planned = activeItems.sumOf { it.plannedSets }
                            val done = updated.workingSets.size
                            val currentSe = activeItems.firstOrNull { it.id == last.sessionExerciseId }
                            val partnerSe = currentSe?.supersetGroup?.let { group ->
                                val groupItems = activeItems.filter { it.supersetGroup == group }
                                val currentCount = updated.workingSets.count { it.sessionExerciseId == currentSe.id }
                                groupItems.firstOrNull { partner ->
                                    partner.id != currentSe.id &&
                                        updated.workingSets.count { it.sessionExerciseId == partner.id } < partner.plannedSets &&
                                        updated.workingSets.count { it.sessionExerciseId == partner.id } < currentCount
                                }
                            }
                            val hasRemainingSets = activeItems.any { item ->
                                updated.workingSets.count { it.sessionExerciseId == item.id } < item.plannedSets
                            }
                            val partnerName = partnerSe?.let { app.container.repository.exerciseById(it.exerciseId)?.name }
                            val statusText = if (partnerName != null) {
                                "Подходов: $done из $planned · далее: $partnerName"
                            } else {
                                "Подходов: $done из $planned"
                            }
                            app.container.workoutNotifier.show(
                                title = updated.session.title.ifBlank { "Тренировка" },
                                text = statusText,
                                canRepeatLastSet = true,
                            )
                            if (partnerSe == null && hasRemainingSets) {
                                val templateRest = updated.session.templateId?.let { tid ->
                                    app.container.repository.template(tid)?.items
                                        ?.firstOrNull { it.exerciseId == last.exerciseId }?.restSeconds
                                }
                                val exercise = app.container.repository.exerciseById(last.exerciseId)
                                app.container.restTimer.start(
                                    seconds = templateRest ?: exercise?.restSeconds ?: 90,
                                    exerciseName = exercise?.name.orEmpty(),
                                )
                            }
                        }

                        WorkoutStatusNotifier.ACTION_WORKOUT_FINISH -> {
                            val active = app.container.repository.activeSessionOnce()
                            if (active == null) {
                                app.container.workoutNotifier.hide()
                                return@withLock
                            }
                            // Пустую сессию без рабочих подходов из шторки не удаляем молча.
                            if (active.workingSets.isEmpty()) return@withLock
                            val kept = app.container.repository.finishSession(
                                sessionId = active.session.id,
                                note = active.session.note,
                                feeling = active.session.feeling,
                            )
                            app.container.restTimer.skip()
                            app.container.workoutNotifier.hide()
                            if (kept && app.container.settings.current.healthAutoExport) {
                                try {
                                    app.container.health.exportIfGranted()
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("WorkoutNotifAction", "Failed to process workout notification action $action", failure)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        val actionMutex = Mutex()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val relevant = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_TIME_CHANGED ||
            action == Intent.ACTION_TIMEZONE_CHANGED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED ||
            (Build.VERSION.SDK_INT >= 31 && action == AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED)
        if (!relevant) return
        val app = context.applicationContext as GigaGymApp
        val pending = goAsync()
        app.container.scope.launch {
            try {
                app.container.reminders.reschedule()
                app.container.goalReminders.rescheduleAll()
                app.container.autoFinish.checkAndSync()
                // Восстанавливаем постоянное уведомление активной тренировки после перезагрузки.
                val active = app.container.repository.activeSessionOnce()
                if (active != null) {
                    val planned = active.sessionExercises.filterNot { it.isSkipped }.sumOf { it.plannedSets }
                    val done = active.workingSets.size
                    app.container.workoutNotifier.show(
                        title = active.session.title.ifBlank { "Тренировка" },
                        text = "Подходов: $done из $planned",
                        canRepeatLastSet = done > 0,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                Log.w("BootReceiver", "Failed to reschedule reminders", failure)
            } finally {
                pending.finish()
            }
        }
    }
}

private fun scheduleAlarmSafe(
    alarmManager: AlarmManager,
    type: Int,
    triggerAtMillis: Long,
    pendingIntent: PendingIntent,
    context: Context,
) {
    if (!ExactAlarms.isGranted(context)) {
        alarmManager.setAndAllowWhileIdle(type, triggerAtMillis, pendingIntent)
        return
    }
    try {
        alarmManager.setExactAndAllowWhileIdle(type, triggerAtMillis, pendingIntent)
    } catch (_: SecurityException) {
        alarmManager.setAndAllowWhileIdle(type, triggerAtMillis, pendingIntent)
    }
}

private fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
    context,
    0,
    Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP
    },
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)

private fun openWorkoutIntent(context: Context): PendingIntent = PendingIntent.getActivity(
    context,
    1,
    Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(MainActivity.EXTRA_OPEN_WORKOUT, true)
    },
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)

private fun openGoalIntent(context: Context, goalId: Long): PendingIntent = PendingIntent.getActivity(
    context,
    0,
    Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        data = GoalReminderSchedule.identityUri(goalId).toUri()
        putExtra(MainActivity.EXTRA_OPEN_GOAL_ID, goalId)
    },
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
)

private const val NOTIFICATION_TRAINING = 2001
private const val NOTIFICATION_REST = 2002
private const val NOTIFICATION_GOAL_REVIEW = 2100
