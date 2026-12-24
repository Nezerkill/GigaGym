package ru.gigagym.app.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.GigaGymApp
import ru.gigagym.app.MainActivity
import ru.gigagym.app.R
import ru.gigagym.app.domain.Deload
import ru.gigagym.app.domain.PlanDay
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.domain.Streak
import ru.gigagym.app.util.Dates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private data class UpcomingUi(val whenText: String, val name: String)

private data class WidgetSnapshot(
    val title: String,
    val status: String,
    val progressText: String,
    val done: Int,
    val planned: Int,
    val streakWeeks: Int,
    val active: Boolean,
    val upcoming: List<UpcomingUi>,
    val button: WidgetButton? = null,
    val buttonTemplateId: Long? = null,
)

/** Кнопка быстрого старта в виджете. */
internal enum class WidgetButton(val label: String) {
    START("Начать тренировку"),
    RESUME("Продолжить"),
}

/**
 * Состояние кнопки: «Продолжить» при активной тренировке, «Начать» — когда
 * есть план на сегодня и ничего не идёт и ещё не тренировались сегодня
 * (вторую сессию за день не предлагаем), иначе кнопка скрыта.
 */
internal fun widgetButton(
    active: Boolean,
    finishedToday: Boolean,
    todayTemplateId: Long?,
): WidgetButton? = when {
    active -> WidgetButton.RESUME
    !finishedToday && todayTemplateId != null -> WidgetButton.START
    else -> null
}

/**
 * Домашний виджет «Сегодня»: ближайшая тренировка, прогресс и серия недель.
 * На большом размере добавляются ближайшие тренировки. Тап открывает приложение.
 */
class GigaGymWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pending = goAsync()
        refreshAsync(context.applicationContext, appWidgetIds) { pending.finish() }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val pending = goAsync()
        refreshAsync(context.applicationContext, intArrayOf(appWidgetId)) { pending.finish() }
    }

    companion object {

        /** Обновляет все экземпляры виджета. Вызывается после изменений данных. */
        fun requestUpdate(context: Context) {
            val appContext = context.applicationContext
            // Серия записей (подход за подходом) не должна пересобирать виджет
            // на каждую: снимок читает БД целиком, поэтому схлопываем пачку.
            synchronized(updateLock) {
                pendingUpdate?.cancel()
                pendingUpdate = updateScope.launch {
                    delay(WIDGET_UPDATE_DEBOUNCE_MS)
                    val manager = AppWidgetManager.getInstance(appContext)
                    val ids = manager.getAppWidgetIds(
                        ComponentName(appContext, GigaGymWidgetProvider::class.java),
                    )
                    if (ids.isEmpty()) return@launch
                    val snapshot = runCatching { loadSnapshot(appContext) }.getOrNull() ?: return@launch
                    withContext(Dispatchers.Main) {
                        ids.forEach { id -> updateOne(appContext, manager, id, snapshot) }
                    }
                }
            }
        }

        private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val updateLock = Any()
        private var pendingUpdate: Job? = null
        private const val WIDGET_UPDATE_DEBOUNCE_MS = 400L

        private fun refreshAsync(
            context: Context,
            ids: IntArray,
            onDone: () -> Unit = {},
        ) {
            if (ids.isEmpty()) {
                onDone()
                return
            }
            updateScope.launch {
                try {
                    val snapshot = runCatching { loadSnapshot(context) }.getOrNull() ?: return@launch
                    val manager = AppWidgetManager.getInstance(context)
                    withContext(Dispatchers.Main) {
                        ids.forEach { id -> updateOne(context, manager, id, snapshot) }
                    }
                } finally {
                    onDone()
                }
            }
        }

        private suspend fun loadSnapshot(context: Context): WidgetSnapshot {
            val app = context.applicationContext as GigaGymApp
            val repository = app.container.repository
            val today = LocalDate.now()
            val zone = ZoneId.systemDefault()
            val templates = repository.templatesWithExercisesOnce()

            // Вся история со всеми подходами здесь не нужна: активная тренировка,
            // сегодняшняя и только даты завершённых — под них отдельные выборки.
            val active = repository.activeSessionOnce()
            val todaySession = repository.sessionBetween(
                today.atStartOfDay(zone).toInstant().toEpochMilli(),
                today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
            )

            val plans = templates.map {
                PlanDay(it.template.id, it.template.name, it.template.dayOfWeek)
            }
            val todayTemplate = templates.firstOrNull {
                it.template.dayOfWeek == today.dayOfWeek.value
            }

            val settingsState = app.container.settings.current
            val deloadActive = settingsState.deloadEnabled &&
                settingsState.deloadWeekStartEpochDay == Schedule.weekStart(today).toEpochDay()
            val source = active ?: todaySession
            val planned = source?.sessionExercises
                ?.filterNot { it.isSkipped }
                ?.sumOf { it.plannedSets }
                ?: todayTemplate?.items?.sumOf {
                    if (deloadActive) Deload.reducedSets(it.sets) else it.sets
                }
                ?: 0
            val done = source?.workingSets?.size ?: 0

            val finishedDates = repository.finishedSessionStartTimes().map { sessionDate(it) }
            val streak = Streak.weeksWithTraining(finishedDates, today)
            val nearest = Schedule.nearestWorkout(plans, today)

            val title = when {
                active != null -> active.session.title
                todayTemplate != null -> todayTemplate.template.name
                nearest != null -> nearest.name
                else -> "Сегодня отдых"
            }
            val status = when {
                active != null -> "Тренировка идёт"
                todaySession?.session?.finishedAt != null -> "Сегодня готово"
                todayTemplate != null -> "План на сегодня"
                nearest != null -> "Ближайшая — ${Dates.relativeDay(nearest.date, today)}"
                else -> "Расписание пустое"
            }
            val progressText = if (planned > 0) {
                "$done / $planned подходов"
            } else {
                "Нет запланированных подходов"
            }
            val upcoming = Schedule.upcoming(plans, today, 14)
                .filter { source == null || it.date != today }
                .take(3)
                .map {
                    UpcomingUi(
                        whenText = when (it.daysAhead) {
                            0 -> "Сегодня"
                            1 -> "Завтра"
                            2 -> "Послезавтра"
                            else -> "${Schedule.dayShortName(it.date.dayOfWeek.value)}, ${Dates.short(it.date)}"
                        },
                        name = it.name,
                    )
                }

            return WidgetSnapshot(
                title = title,
                status = status,
                progressText = progressText,
                done = done,
                planned = planned,
                streakWeeks = streak,
                active = active != null,
                upcoming = upcoming,
                button = widgetButton(
                    active = active != null,
                    finishedToday = todaySession?.session?.finishedAt != null,
                    todayTemplateId = todayTemplate?.template?.id,
                ),
                buttonTemplateId = todayTemplate?.template?.id,
            )
        }

        private fun updateOne(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            snapshot: WidgetSnapshot,
        ) {
            val options = manager.getAppWidgetOptions(widgetId)
            val minHeight = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
            val minWidth = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
            val expanded = minHeight >= 150 || minWidth >= 250

            val views = RemoteViews(
                context.packageName,
                if (expanded) R.layout.widget_today_large else R.layout.widget_today,
            )
            views.setTextViewText(R.id.widget_status, snapshot.status)
            views.setTextViewText(R.id.widget_title, snapshot.title)
            views.setTextViewText(R.id.widget_progress, snapshot.progressText)
            views.setProgressBar(
                R.id.widget_bar,
                snapshot.planned.coerceAtLeast(1),
                snapshot.done.coerceAtMost(snapshot.planned.coerceAtLeast(1)),
                false,
            )
            views.setTextViewText(
                R.id.widget_streak,
                if (snapshot.streakWeeks > 0) {
                    "Серия: ${snapshot.streakWeeks} нед. подряд"
                } else {
                    "Серия начнётся с первой тренировки"
                },
            )
            if (expanded) {
                val rows = intArrayOf(
                    R.id.widget_upcoming_1,
                    R.id.widget_upcoming_2,
                    R.id.widget_upcoming_3,
                )
                rows.forEachIndexed { index, id ->
                    val item = snapshot.upcoming.getOrNull(index)
                    if (item == null) {
                        views.setViewVisibility(id, android.view.View.GONE)
                    } else {
                        views.setViewVisibility(id, android.view.View.VISIBLE)
                        views.setTextViewText(id, "${item.whenText} · ${item.name}")
                    }
                }
            }
            // Серия с прогрессом — акцентным цветом, иначе приглушённым.
            views.setTextColor(
                R.id.widget_streak,
                ContextCompat.getColor(
                    context,
                    if (snapshot.streakWeeks > 0) R.color.widget_accent else R.color.widget_muted,
                ),
            )
            val button = snapshot.button
            if (button == null) {
                views.setViewVisibility(R.id.widget_button, android.view.View.GONE)
            } else {
                views.setViewVisibility(R.id.widget_button, android.view.View.VISIBLE)
                views.setTextViewText(R.id.widget_button, button.label)
                // «Продолжить» не зависит от шаблона: открываем активную тренировку,
                // даже если шаблона на сегодня нет.
                views.setOnClickPendingIntent(
                    R.id.widget_button,
                    if (button == WidgetButton.RESUME) {
                        openApp(context, true)
                    } else {
                        startTemplate(context, snapshot.buttonTemplateId)
                    },
                )
            }
            views.setOnClickPendingIntent(R.id.widget_root, openApp(context, snapshot.active))
            manager.updateAppWidget(widgetId, views)
        }

        /** Кнопка «Начать»: стартует тренировку с сегодняшним шаблоном. */
        private fun startTemplate(context: Context, templateId: Long?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_START_TEMPLATE_ID, templateId ?: -1L)
                putExtra(MainActivity.EXTRA_WIDGET_TOKEN, MainActivity.widgetToken(context))
            }
            return PendingIntent.getActivity(
                context,
                2,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun openApp(context: Context, openWorkout: Boolean): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_OPEN_WORKOUT, openWorkout)
            }
            return PendingIntent.getActivity(
                context,
                if (openWorkout) 1 else 0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun sessionDate(startedAt: Long): LocalDate =
            Instant.ofEpochMilli(startedAt).atZone(ZoneId.systemDefault()).toLocalDate()
    }
}

/** Единая точка обновления виджета для остального приложения. */
object WidgetUpdater {
    fun request(context: Context) = GigaGymWidgetProvider.requestUpdate(context)
}
