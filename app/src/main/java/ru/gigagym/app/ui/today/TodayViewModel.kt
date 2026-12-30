package ru.gigagym.app.ui.today

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.db.relation.TemplateWithExercises
import ru.gigagym.app.data.reminder.RestAlertPreferences
import ru.gigagym.app.data.reminder.RestTimer
import ru.gigagym.app.data.reminder.WorkoutStatusNotifier
import ru.gigagym.app.data.health.HealthConnectExporter
import ru.gigagym.app.data.health.HealthSnapshot
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.repo.HistoryMapper
import ru.gigagym.app.data.repo.ProgramAddResult
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.data.settings.SettingsState
import ru.gigagym.app.domain.Deload
import ru.gigagym.app.domain.DeloadPlan
import ru.gigagym.app.domain.NearestWorkout
import ru.gigagym.app.domain.PlanDay
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.domain.WeightSuggestion
import ru.gigagym.app.domain.WeightSuggestionEngine
import ru.gigagym.app.domain.model.ExercisePlan
import java.time.LocalDate

/** Активная тренировка для баннера «Тренировка идёт». */
@Immutable
data class ActiveSessionUi(
    val id: Long,
    val title: String,
    val startedAt: Long,
)

/** Упражнение сегодняшнего плана: подсказка веса, прошлый результат и прогресс. */
@Immutable
data class TodayExerciseUi(
    /** id элемента шаблона: уникален даже при повторном упражнении. */
    val itemId: Long,
    val exercise: ExerciseEntity,
    val plannedSets: Int,
    val repMin: Int,
    val repMax: Int,
    val note: String,
    val doneSets: Int,
    val lastSummary: String?,
    val suggestion: WeightSuggestion?,
    val startWeightKg: Double?,
)

@Immutable
data class TodayUiState(
    val loading: Boolean = true,
    val date: LocalDate = LocalDate.now(),
    val plans: List<PlanDay> = emptyList(),
    val selectedDay: Int = LocalDate.now().dayOfWeek.value,
    val templateId: Long? = null,
    val templateName: String? = null,
    val exercises: List<TodayExerciseUi> = emptyList(),
    val nearest: NearestWorkout? = null,
    val active: ActiveSessionUi? = null,
    val deload: DeloadPlan? = null,
    val showDeloadBanner: Boolean = false,
    val isTrainingDay: Boolean = false,
    /** Неархивный каталог для карты мышц. */
    val catalog: List<ExerciseEntity> = emptyList(),
    /** Число рабочих подходов по группам мышц за последние 7 дней (тепловая карта). */
    val muscleSetsLast7Days: Map<MuscleGroup, Int> = emptyMap(),
) {
    val totalPlannedSets: Int get() = exercises.sumOf { it.plannedSets }
    val totalDoneSets: Int get() = exercises.sumOf { it.doneSets }
    val progressText: String get() = "$totalDoneSets/$totalPlannedSets"
}

/** Итог питания за сегодня для карточки на главном экране. */
@Immutable
data class NutritionToday(
    val kcal: Int = 0,
    val kcalTarget: Int = 2200,
    val proteinG: Double = 0.0,
    val proteinTarget: Int = 120,
)

/** Шаги за сегодня и прогресс к дневной цели из настроек. */
@Immutable
data class StepsToday(
    val steps: Int? = null,
    val target: Int = 10_000,
) {
    val progress: Float
        get() = if (steps == null || target <= 0) {
            0f
        } else {
            (steps.toFloat() / target).coerceIn(0f, 1f)
        }

    val percent: Int
        get() = if (steps == null || target <= 0) {
            0
        } else {
            kotlin.math.round((steps.toFloat() / target) * 100f).toInt().coerceAtLeast(0)
        }

    val reachedGoal: Boolean
        get() = steps != null && target > 0 && steps >= target
}

/** Вода за сегодня (опционально включается в настройках). */
@Immutable
data class WaterToday(
    val enabled: Boolean = false,
    val ml: Int = 0,
    val targetMl: Int = 2_500,
)

class TodayViewModel(
    private val repository: GymRepository,
    private val settings: AppSettings,
    private val health: HealthConnectExporter,
    /** Нужны, чтобы завершение тренировки с этого экрана гасило отдых и уведомление. */
    private val restTimer: RestTimer? = null,
    private val workoutNotifier: WorkoutStatusNotifier? = null,
    private val appScope: CoroutineScope? = null,
) : ViewModel() {

    private val selectedDay = MutableStateFlow<Int>(LocalDate.now().dayOfWeek.value)
    private val today = MutableStateFlow(LocalDate.now())

    private val _healthSnapshot = MutableStateFlow<HealthSnapshot?>(null)

    /** Шаги за сегодня и дневная цель для плашки на главном экране. */
    val stepsToday: StateFlow<StepsToday> = combine(
        _healthSnapshot,
        settings.state.map { it.dailyStepsTarget },
    ) { snapshot, target ->
        StepsToday(
            steps = snapshot?.steps,
            target = target,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        StepsToday(target = settings.current.dailyStepsTarget),
    )

    /** Однократное сообщение об импортированном весе; гасится после показа. */
    private val _weightNotice = MutableStateFlow<Double?>(null)
    val weightNotice: StateFlow<Double?> = _weightNotice.asStateFlow()

    /** Настройки сигналов отдыха для экрана «Сегодня». */
    val restAlerts: StateFlow<RestAlertPreferences> = settings.state
        .map { RestAlertPreferences(it.vibrationEnabled, it.restNotificationEnabled) }
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            RestAlertPreferences(
                vibrationEnabled = settings.current.vibrationEnabled,
                notificationEnabled = settings.current.restNotificationEnabled,
            ),
        )

    /** Окончание отдыха: нужен экрану для сигнала, если уведомление не покажется. */
    private val emptyRestFinished = MutableSharedFlow<Unit>()
    val restFinished: SharedFlow<Unit> = restTimer?.finished ?: emptyRestFinished

    /** Прогресс питания за сегодня для карточки на главном. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val nutritionToday: StateFlow<NutritionToday> = combine(
        today.flatMapLatest { date -> repository.nutritionEntries(date.toEpochDay()) },
        settings.state,
    ) { entries, settingsState ->
        NutritionToday(
            kcal = entries.sumOf { it.kcal },
            kcalTarget = settingsState.nutritionKcalTarget,
            proteinG = entries.sumOf { it.proteinG },
            proteinTarget = settingsState.nutritionProteinTarget,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        NutritionToday(
            kcalTarget = settings.current.nutritionKcalTarget,
            proteinTarget = settings.current.nutritionProteinTarget,
        ),
    )

    /** Прогресс по воде за сегодня (показывается только при включённой настройке). */
    @OptIn(ExperimentalCoroutinesApi::class)
    val waterToday: StateFlow<WaterToday> = combine(
        today.flatMapLatest { date -> repository.waterLogs(date.toEpochDay()) },
        settings.state,
    ) { logs, settingsState ->
        WaterToday(
            enabled = settingsState.waterTrackerEnabled,
            ml = logs.sumOf { it.ml }.coerceAtLeast(0),
            targetMl = settingsState.waterTargetMl,
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        WaterToday(
            enabled = settings.current.waterTrackerEnabled,
            targetMl = settings.current.waterTargetMl,
        ),
    )

    fun addWater(deltaMl: Int) {
        val day = today.value.toEpochDay()
        viewModelScope.launch { repository.addWaterMl(day, deltaMl) }
    }

    init {
        refreshHealth()
    }

    /**
     * Шаги за сегодня и свежий вес из Health Connect, если разрешения выданы.
     * Свежий вес попутно записывается в дневник; сообщение показывается только
     * при реальном изменении, чтобы автозапуск не спамил.
     */
    fun refreshHealth() {
        viewModelScope.launch(Dispatchers.IO) {
            val granted = runCatching { health.grantedReadPermissions() }.getOrDefault(emptySet())
            if (granted.isEmpty()) {
                _healthSnapshot.value = null
                return@launch
            }
            runCatching { health.importLatestWeightIfChanged() }.getOrNull()
                ?.let { _weightNotice.value = it }
            _healthSnapshot.value = runCatching { health.snapshot() }.getOrNull()
        }
    }

    /** Пользователь увидел сообщение о весе. */
    fun consumeWeightNotice() {
        _weightNotice.value = null
    }

    /** Снимок базовых списков: чтобы не смешивать их в одном combine. */
    private data class Base(
        val templates: List<TemplateWithExercises>,
        val exercises: List<ExerciseEntity>,
        val sessions: List<SessionWithData>,
    )

    /**
     * Экран пересобирает подсказки веса по всей истории тренировок, поэтому
     * расчёт уведён с главного потока: иначе каждый записанный подход
     * пересчитывал историю прямо во время кадра.
     */
    val state: StateFlow<TodayUiState> = combine(
        combine(
            repository.templates,
            repository.exercises,
            repository.sessions,
        ) { templates, exercises, sessions -> Base(templates, exercises, sessions) },
        repository.activeSession,
        settings.state,
        selectedDay,
        today,
    ) { base, active, settingsState, day, now ->
        build(base, active, settingsState, day, now)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            TodayUiState(),
        )

    fun selectDay(day: Int) {
        selectedDay.value = day.coerceIn(1, 7)
    }

    fun refreshDate() {
        val now = LocalDate.now()
        if (now == today.value) return
        today.value = now
        selectedDay.value = now.dayOfWeek.value
    }

    /** Добавляет упражнение из карты мышц в тренировку выбранного дня. */
    fun addExerciseToProgram(
        exerciseId: Long,
        dayOfWeek: Int,
        onDone: (ProgramAddResult) -> Unit,
    ) {
        viewModelScope.launch {
            repository.addExerciseToProgram(exerciseId, dayOfWeek)?.let(onDone)
        }
    }

    fun startWorkout(templateId: Long?, onReady: (Long) -> Unit) {
        viewModelScope.launch {
            val active = repository.activeSessionOnce()
            val id = active?.session?.id ?: repository.startSession(templateId, LocalDate.now())
            onReady(id)
        }
    }

    /** Завершает активную тренировку; null в колбэке — пустая тренировка удалена. */
    fun finishActive(note: String, feeling: String, onDone: (Long?) -> Unit) {
        viewModelScope.launch {
            val id = repository.activeSessionOnce()?.session?.id ?: return@launch
            // Завершение с «Сегодня» должно вести себя так же, как с экрана тренировки:
            // отдых останавливается, ongoing-уведомление скрывается.
            restTimer?.skip()
            workoutNotifier?.hide()
            val kept = repository.finishSession(id, note, feeling)
            if (kept && settings.current.healthAutoExport) {
                (appScope ?: viewModelScope).launch(Dispatchers.IO) {
                    runCatching { health.exportIfGranted() }
                }
            }
            onDone(if (kept) id else null)
        }
    }

    fun acceptDeload() {
        val now = LocalDate.now()
        settings.update {
            it.copy(
                lastDeloadEpochDay = now.toEpochDay(),
                deloadWeekStartEpochDay = Schedule.weekStart(now).toEpochDay(),
                deloadSnoozeUntilEpochDay = 0L,
            )
        }
    }

    fun snoozeDeload() {
        settings.update {
            it.copy(deloadSnoozeUntilEpochDay = LocalDate.now().plusWeeks(1).toEpochDay())
        }
    }

    fun disableDeload() {
        settings.update { it.copy(deloadEnabled = false, deloadWeekStartEpochDay = 0L) }
    }

    private fun build(
        base: Base,
        active: SessionWithData?,
        settingsState: SettingsState,
        day: Int,
        now: LocalDate,
    ): TodayUiState {
        val history = HistoryMapper.byExercise(
            base.sessions.filter { it.session.finishedAt != null },
            base.exercises.filter { it.isTimed }.map { it.id }.toSet(),
        )
        val plans = base.templates.map {
            PlanDay(it.template.id, it.template.name, it.template.dayOfWeek)
        }
        val template = base.templates.firstOrNull { it.template.dayOfWeek == day }
        val exerciseById = base.exercises.associateBy { it.id }

        val activeSession = active
            ?.takeIf { it.session.finishedAt == null }
            ?.let { ActiveSessionUi(it.session.id, it.session.title, it.session.startedAt) }

        val deload = Deload.evaluate(
            programStart = settingsState.programStart,
            lastDeload = settingsState.lastDeloadEpochDay
                .takeIf { it > 0 }
                ?.let { LocalDate.ofEpochDay(it) },
            today = now,
            weeksBetween = settingsState.deloadWeeks,
            factor = 0.75,
            enabled = settingsState.deloadEnabled,
        )
        val snoozed = settingsState.deloadSnoozeUntilEpochDay >= now.toEpochDay()
        val deloadActiveThisWeek = settingsState.deloadEnabled &&
            settingsState.deloadWeekStartEpochDay == Schedule.weekStart(now).toEpochDay()
        val factor = if (deloadActiveThisWeek) deload.factor else null
        val activeForTemplate = active?.takeIf { it.session.templateId == template?.template?.id }

        val exercises = template?.sortedItems.orEmpty().mapNotNull { item ->
            val exercise = exerciseById[item.exerciseId] ?: return@mapNotNull null
            val historyForExercise = history[exercise.id].orEmpty()
            val plannedSets = if (factor != null) Deload.reducedSets(item.sets) else item.sets
            TodayExerciseUi(
                itemId = item.id,
                exercise = exercise,
                plannedSets = plannedSets,
                repMin = item.repMin,
                repMax = item.repMax,
                note = item.note,
                doneSets = activeForTemplate?.sets?.count {
                    it.exerciseId == exercise.id && it.isCompleted && !it.isWarmup
                } ?: 0,
                lastSummary = historyForExercise.firstOrNull()
                    ?.let { HistoryMapper.summary(it.sets) },
                suggestion = WeightSuggestionEngine.suggest(
                    plan = ExercisePlan(
                        exerciseId = exercise.id,
                        name = exercise.name,
                        repMin = item.repMin,
                        repMax = item.repMax,
                        stepKg = exercise.weightStepKg,
                        plannedSets = plannedSets,
                        isTimed = exercise.isTimed,
                        progression = exercise.progression,
                    ),
                    history = historyForExercise,
                    deloadFactor = factor,
                    loadStepKg = if (exercise.equipment == Equipment.BARBELL) {
                        (settingsState.plateWeightsKg.minOrNull() ?: 0.0) * 2
                    } else {
                        0.0
                    },
                    minWeightKg = if (exercise.equipment == Equipment.BARBELL) {
                        exercise.barWeightKg ?: 20.0
                    } else {
                        0.0
                    },
                ),
                startWeightKg = item.startWeightKg,
            )
        }

        val cutoffDate = now.minusDays(6)
        val muscleSets7d = mutableMapOf<MuscleGroup, Int>()
        history.forEach { (exerciseId, sessions) ->
            val group = exerciseById[exerciseId]?.muscleGroup ?: return@forEach
            val sets = sessions
                .filter { !it.date.isBefore(cutoffDate) && !it.date.isAfter(now) }
                .sumOf { session -> session.sets.count { !it.isWarmup } }
            if (sets > 0) {
                muscleSets7d[group] = (muscleSets7d[group] ?: 0) + sets
            }
        }

        return TodayUiState(
            loading = false,
            date = now,
            plans = plans,
            selectedDay = day,
            templateId = template?.template?.id,
            templateName = template?.template?.name,
            exercises = exercises,
            nearest = Schedule.nearestWorkout(plans, now),
            active = activeSession,
            deload = deload,
            showDeloadBanner = deload.due && !snoozed && !deloadActiveThisWeek,
            isTrainingDay = template != null,
            catalog = base.exercises.filter { !it.isArchived }.sortedBy { it.name },
            muscleSetsLast7Days = muscleSets7d,
        )
    }
}
