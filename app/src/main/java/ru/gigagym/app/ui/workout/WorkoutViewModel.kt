package ru.gigagym.app.ui.workout

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.db.relation.TemplateWithExercises
import ru.gigagym.app.data.health.HealthConnectExporter
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.data.reminder.RestTimer
import ru.gigagym.app.data.reminder.RestTimerState
import ru.gigagym.app.data.reminder.WorkoutStatusNotifier
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.repo.HistoryMapper
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.domain.Metrics
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.domain.PainMark
import ru.gigagym.app.domain.PainTracking
import ru.gigagym.app.domain.PainZone
import ru.gigagym.app.domain.WarmupCalculator
import ru.gigagym.app.domain.WeightSuggestion
import ru.gigagym.app.domain.WeightSuggestionEngine
import ru.gigagym.app.domain.model.ExercisePlan
import java.time.LocalDate

@Immutable
data class WorkSetUi(
    val id: Long,
    val weightKg: Double,
    val reps: Int,
    val rir: RirLevel?,
    val isWarmup: Boolean,
    val setNumber: Int,
    val durationSeconds: Int? = null,
    val distanceMeters: Double? = null,
    val note: String = "",
) {
    fun quantityLabel(): String = when {
        distanceMeters != null -> "${distanceMeters.toInt()} м"
        durationSeconds != null -> "$durationSeconds с"
        else -> "$reps повт."
    }

    companion object {
        fun fromEntity(set: SetLogEntity, timed: Boolean): WorkSetUi = WorkSetUi(
            id = set.id,
            weightKg = set.weightKg,
            reps = if (timed) 0 else set.reps,
            rir = set.rir,
            isWarmup = set.isWarmup,
            setNumber = set.setNumber,
            durationSeconds = if (timed && set.distanceMeters == null) {
                set.durationSeconds ?: set.reps
            } else {
                set.durationSeconds
            },
            distanceMeters = set.distanceMeters,
            note = set.note,
        )
    }
}

@Immutable
data class WorkoutItemUi(
    val sessionExerciseId: Long,
    val exercise: ExerciseEntity,
    val plannedSets: Int,
    val repMin: Int,
    val repMax: Int,
    val note: String,
    val sets: List<WorkSetUi>,
    val suggestion: WeightSuggestion,
    val lastSummary: String?,
    val restSeconds: Int,
    val replacedFromName: String?,
    val startWeightKg: Double?,
    val supersetGroup: Int? = null,
    val bestE1rmKg: Double? = null,
    val isSkipped: Boolean = false,
) {
    val workingSets: List<WorkSetUi> = sets.filter { !it.isWarmup }
    val isComplete: Boolean = !isSkipped && workingSets.size >= plannedSets
}

@Immutable
data class WorkoutUiState(
    val loading: Boolean = true,
    val sessionId: Long? = null,
    val title: String = "",
    val startedAt: Long = 0,
    val items: List<WorkoutItemUi> = emptyList(),
    val deloadActive: Boolean = false,
    val showGeneralWarmup: Boolean = false,
    val exerciseById: Map<Long, ExerciseEntity> = emptyMap(),
) {
    val hasSession: Boolean get() = sessionId != null
    val totalWorkingSets: Int get() = items.sumOf { it.workingSets.size }
    /** Есть ли что сохранить в историю: пустая тренировка репозиторием удаляется. */
    val hasWorkingSets: Boolean get() = totalWorkingSets > 0
    val plannedSets: Int get() = items.filterNot { it.isSkipped }.sumOf { it.plannedSets }
    val volumeKg: Double get() = items
        .filterNot { it.exercise.isTimed }
        .sumOf { item -> item.workingSets.filter { it.durationSeconds == null && it.distanceMeters == null }
            .sumOf { it.weightKg * it.reps } }
}

@Immutable
data class PainUiState(
    val today: Map<Long, Set<PainZone>> = emptyMap(),
    val warnings: Map<Long, PainZone> = emptyMap(),
)

sealed interface WorkoutEvent {
    data object RestFinished : WorkoutEvent
    data class Failed(val message: String) : WorkoutEvent
    data class SetDeleted(val set: SetLogEntity) : WorkoutEvent
    data class PersonalRecord(
        val exercise: String,
        val weightKg: Double,
        val reps: Int,
    ) : WorkoutEvent

    /** Завершение без рабочих подходов: тренировка ещё активна, решает пользователь. */
    data object EmptyWorkout : WorkoutEvent

    /** Тренировка без рабочих подходов уже удалена репозиторием. */
    data object WorkoutDiscarded : WorkoutEvent

    /** В суперсете осталось парное упражнение текущего раунда: переходим без отдыха. */
    data class SupersetNext(
        val sessionExerciseId: Long,
        val exerciseName: String,
    ) : WorkoutEvent
}

/**
 * Выбирает следующее парное упражнение того же суперсета, если в текущем раунде
 * оно ещё отстаёт по числу рабочих подходов и не дошло до своего плана.
 */
internal fun nextSupersetPartner(
    items: List<WorkoutItemUi>,
    justLogged: WorkoutItemUi,
): WorkoutItemUi? {
    val group = justLogged.supersetGroup ?: return null
    val groupItems = items.filter { !it.isSkipped && it.supersetGroup == group }
    if (groupItems.size < 2) return null
    val loggedCountAfter = justLogged.workingSets.size + 1
    val currentIndex = groupItems.indexOfFirst { it.sessionExerciseId == justLogged.sessionExerciseId }
        .coerceAtLeast(0)
    val ordered = groupItems.drop(currentIndex + 1) + groupItems.take(currentIndex)
    return ordered.firstOrNull { partner ->
        partner.workingSets.size < partner.plannedSets && partner.workingSets.size < loggedCountAfter
    }
}

/** Остаток отдыха после «−30 с»: не уходит ниже нуля. */
internal fun restAfterSubtract(remaining: Int, seconds: Int): Int =
    (remaining - seconds).coerceAtLeast(0)

private data class Core(
    val session: SessionWithData?,
    val exercises: List<ExerciseEntity>,
    val sessions: List<SessionWithData>,
    val templates: List<TemplateWithExercises>,
    val delta: Double?,
    val plateWeightsKg: Set<Double>,
    val warmupDoneSessionId: Long,
)

class WorkoutViewModel(
    private val repository: GymRepository,
    private val settings: AppSettings,
    private val restTimer: RestTimer,
    private val health: HealthConnectExporter,
    private val workoutNotifier: WorkoutStatusNotifier,
    /** Application-scope для экспорта после навигации; иначе разовый IO-scope. */
    private val appScope: CoroutineScope? = null,
) : ViewModel() {

    private val elapsed = MutableStateFlow(0L)
    private var tickJob: Job? = null
    private val logMutex = Mutex()
    private val finishMutex = Mutex()

    private val _events = MutableSharedFlow<WorkoutEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<WorkoutEvent> = _events.asSharedFlow()

    private val core = combine(
        repository.activeSession,
        repository.exercises,
        repository.sessions,
        repository.templates,
        combine(settings.state, settings.warmupDoneSessionId, ::Pair),
    ) { session, exercises, sessions, templates, (settingsState, warmupDoneId) ->
        val today = LocalDate.now()
        val deloadActive = settingsState.deloadWeekStartEpochDay == Schedule.weekStart(today).toEpochDay() &&
            settingsState.deloadEnabled
        Core(
            session = session,
            exercises = exercises,
            sessions = sessions,
            templates = templates,
            delta = if (deloadActive) 0.75 else null,
            plateWeightsKg = settingsState.plateWeightsKg,
            warmupDoneSessionId = warmupDoneId,
        )
    }

    /**
     * Тяжёлая часть состояния: разбор истории и подсказки веса по каждому
     * упражнению. Пересчитывается только при изменении данных, а не на каждом
     * тике таймера, иначе вся история разбиралась бы раз в секунду.
     */
    private val content: Flow<WorkoutUiState> = core
        .map { c -> build(c) }
        .flowOn(Dispatchers.Default)

    /**
     * Данные экрана без таймеров: хронометр и отдых вынесены в отдельные
     * StateFlow. Иначе тик раз в секунду пересобирал весь WorkoutScreen и
     * карточки упражнений — прокрутка тренировки заметно подёргивалась.
     */
    val state: StateFlow<WorkoutUiState> =
        content.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WorkoutUiState())

    val painState: StateFlow<PainUiState> = repository.painMarks
        .map { entities ->
            val marks = entities.mapNotNull { entity ->
                PainTracking.parseZone(entity.zone)?.let { zone ->
                    PainMark(entity.exerciseId, entity.epochDay, zone)
                }
            }
            val today = LocalDate.now().toEpochDay()
            PainUiState(
                today = marks.filter { it.epochDay == today }
                    .groupBy { it.exerciseId }
                    .mapValues { (_, values) -> values.map { it.zone }.toSet() },
                warnings = marks.groupBy { it.exerciseId }.mapNotNull { (exerciseId, exerciseMarks) ->
                    PainTracking.warningZone(exerciseMarks)?.let { exerciseId to it }
                }.toMap(),
            )
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PainUiState())

    /** Хронометр тренировки: читает только верхняя панель. */
    val elapsedSec: StateFlow<Long> = elapsed.asStateFlow()

    /** Таймер отдыха: читает только нижняя панель. */
    val rest: StateFlow<RestTimerState> = restTimer.state

    /** Вибрация конца отдыха уважает настройку из «Настроек». */
    val vibrationEnabled: Boolean get() = settings.current.vibrationEnabled

    init {
        viewModelScope.launch {
            restTimer.finished.collect { _events.tryEmit(WorkoutEvent.RestFinished) }
        }
        // Постоянное уведомление активной тренировки: слушаем лёгкий поток
        // активной сессии, чтобы не держать тяжёлый state вечно активным и не
        // гасить уведомление на начальном loading-состоянии.
        viewModelScope.launch {
            repository.activeSession.collect { session ->
                if (session != null) {
                    val planned = session.sessionExercises
                        .filterNot { it.isSkipped }
                        .sumOf { it.plannedSets }
                    val done = session.workingSets.size
                    workoutNotifier.show(
                        title = session.session.title.ifBlank { "Тренировка" },
                        text = "Подходов: $done из $planned",
                        canRepeatLastSet = done > 0,
                    )
                } else {
                    workoutNotifier.hide()
                }
            }
        }
        tickJob = viewModelScope.launch {
            while (true) {
                val startedAt = state.value.startedAt
                elapsed.value = if (startedAt > 0) {
                    ((System.currentTimeMillis() - startedAt) / 1000L).coerceAtLeast(0L)
                } else {
                    0L
                }
                delay(1_000)
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        tickJob?.cancel()
    }

    // ------------------------------------------------------------- действия

    fun logSet(
        item: WorkoutItemUi,
        weightKg: Double,
        reps: Int,
        rir: RirLevel?,
        isWarmup: Boolean = false,
        durationSeconds: Int? = null,
        distanceMeters: Double? = null,
    ) {
        val sessionId = state.value.sessionId ?: return
        viewModelScope.launch {
            if (!logMutex.tryLock()) return@launch
            try {
                val active = repository.activeSessionOnce() ?: return@launch
                if (active.session.id != sessionId) return@launch
                val existingForItem = active.sets.filter {
                    it.sessionExerciseId == item.sessionExerciseId && it.exerciseId == item.exercise.id
                }
                val number = if (isWarmup) {
                    (existingForItem.maxOfOrNull { it.setNumber } ?: 0) + 1
                } else {
                    (existingForItem.filterNot { it.isWarmup }.maxOfOrNull { it.setNumber } ?: 0) + 1
                }
                val loggedId = repository.logSet(
                    sessionId = sessionId,
                    sessionExerciseId = item.sessionExerciseId,
                    exerciseId = item.exercise.id,
                    setNumber = number,
                    weightKg = weightKg,
                    reps = reps,
                    rir = rir,
                    isWarmup = isWarmup,
                    durationSeconds = durationSeconds,
                    distanceMeters = distanceMeters,
                )
                if (loggedId <= 0L) return@launch

                // Считаем остаток по каждому упражнению отдельно: доп. подходы в одном
                // упражнении не должны отключать таймер отдыха и суперсет для остальных.
                val hasRemainingSets = state.value.items
                    .filterNot { it.isSkipped }
                    .any { entry ->
                        val after = entry.workingSets.size +
                            if (entry.sessionExerciseId == item.sessionExerciseId && !isWarmup) 1 else 0
                        after < entry.plannedSets
                    }
                if (!isWarmup && hasRemainingSets) {
                    val supersetNext = nextSupersetPartner(state.value.items, item)
                    if (supersetNext != null) {
                        _events.tryEmit(
                            WorkoutEvent.SupersetNext(
                                sessionExerciseId = supersetNext.sessionExerciseId,
                                exerciseName = supersetNext.exercise.name,
                            ),
                        )
                    } else {
                        restTimer.start(item.restSeconds, item.exercise.name)
                    }
                }
                // Живой рекорд: сравниваем оценку 1RM нового подхода с лучшим за всю историю
                // и уже записанными рабочими подходами этой тренировки.
                if (!isWarmup && reps > 0 && durationSeconds == null && distanceMeters == null) {
                    val newE1rm = Metrics.epley1Rm(weightKg, reps)
                    val sessionBest = item.workingSets
                        .filter { it.reps > 0 && it.durationSeconds == null && it.distanceMeters == null }
                        .maxOfOrNull { Metrics.epley1Rm(it.weightKg, it.reps) }
                    val best = listOfNotNull(item.bestE1rmKg, sessionBest).maxOrNull()
                    if (best != null && newE1rm > best + 0.05) {
                        _events.tryEmit(WorkoutEvent.PersonalRecord(item.exercise.name, weightKg, reps))
                    }
                }
            } finally {
                logMutex.unlock()
            }
        }
    }

    fun addWarmup(item: WorkoutItemUi, workingWeight: Double) {
        val sessionId = state.value.sessionId ?: return
        if (workingWeight <= 0) return
        if (!WarmupCalculator.needsWarmup(
                item.exercise.equipment,
                item.exercise.muscleGroup,
                item.exercise.isTimed,
            )
        ) {
            return
        }
        val barKg = if (item.exercise.equipment == Equipment.BARBELL) {
            item.exercise.barWeightKg ?: 20.0
        } else {
            0.0
        }
        val minPlate = settings.current.plateWeightsKg.minOrNull() ?: 0.0
        val warmups = WarmupCalculator.sets(
            workingWeightKg = workingWeight,
            stepKg = item.exercise.weightStepKg,
            timed = item.exercise.isTimed,
            repMax = item.repMax,
            minWeightKg = barKg,
            includeBar = barKg > 0.0,
            loadStepKg = if (barKg > 0.0) minPlate * 2 else 0.0,
        )
        if (warmups.isEmpty()) return
        viewModelScope.launch {
            val base = item.sets.size
            warmups.forEachIndexed { index, warmup ->
                repository.logSet(
                    sessionId,
                    item.sessionExerciseId,
                    item.exercise.id,
                    base + index + 1,
                    warmup.weightKg,
                    if (item.exercise.isTimed) 0 else warmup.reps,
                    null,
                    true,
                    durationSeconds = if (item.exercise.isTimed) warmup.reps else null,
                )
            }
        }
    }

    fun deleteSet(setId: Long) {
        viewModelScope.launch {
            val set = repository.setById(setId) ?: return@launch
            repository.deleteSet(setId)
            _events.tryEmit(WorkoutEvent.SetDeleted(set))
        }
    }

    fun restoreSet(set: SetLogEntity) {
        viewModelScope.launch { repository.restoreSet(set) }
    }

    fun setExerciseNote(item: WorkoutItemUi, note: String) {
        viewModelScope.launch { repository.updateSessionExerciseNote(item.sessionExerciseId, note) }
    }

    /** Меняет индивидуальный шаг веса для конкретного упражнения (сохраняется в БД). */
    fun setExerciseWeightStep(exerciseId: Long, stepKg: Double) {
        viewModelScope.launch { repository.updateExerciseWeightStep(exerciseId, stepKg) }
    }

    fun editSet(
        setId: Long,
        weightKg: Double,
        reps: Int,
        rir: RirLevel?,
        note: String,
        distanceMeters: Double? = null,
    ) {
        viewModelScope.launch {
            repository.updateSet(setId, weightKg, reps, rir, note, distanceMeters)
        }
    }

    fun skipRest() {
        restTimer.skip()
    }

    /** Таймер общей разминки перед тренировкой. */
    fun startWarmupTimer(seconds: Int = 300) {
        restTimer.start(seconds, "Общая разминка")
    }

    /** Помечает общую разминку выполненной для текущей тренировки (переживает перезаход). */
    fun dismissGeneralWarmup() {
        val sessionId = state.value.sessionId ?: return
        settings.markWarmupDone(sessionId)
    }

    fun addRest(seconds: Int) {
        restTimer.add(seconds)
    }

    /** «−30 с»: отдых не уходит в минус; если времени меньше, отдых завершается. */
    fun subtractRest(seconds: Int = 30) {
        val current = rest.value
        if (!current.isResting) return
        if (restAfterSubtract(current.remaining, seconds) == 0) {
            restTimer.skip()
        } else {
            restTimer.add(-seconds)
        }
    }

    fun replaceExercise(sessionExerciseId: Long, newExerciseId: Long, forever: Boolean = false) {
        viewModelScope.launch {
            val item = state.value.items.firstOrNull { it.sessionExerciseId == sessionExerciseId }
            if (item != null && item.sets.isNotEmpty()) {
                _events.tryEmit(WorkoutEvent.Failed("Сначала удали записанные подходы этого упражнения"))
                return@launch
            }
            val sessionId = state.value.sessionId
            if (!repository.replaceExerciseForToday(sessionExerciseId, newExerciseId)) {
                _events.tryEmit(WorkoutEvent.Failed("Это упражнение уже есть в тренировке"))
                return@launch
            }
            if (forever && sessionId != null && item != null) {
                val replaced = repository.replaceExerciseForever(sessionId, item.exercise.id, newExerciseId)
                if (!replaced) {
                    _events.tryEmit(WorkoutEvent.Failed("Упражнение заменено только на сегодня"))
                }
            }
        }
    }

    fun addExercise(exerciseId: Long) {
        val sessionId = state.value.sessionId ?: return
        viewModelScope.launch { repository.addExerciseToSession(sessionId, exerciseId) }
    }

    fun removeExercise(sessionExerciseId: Long) {
        viewModelScope.launch { repository.removeSessionExercise(sessionExerciseId) }
    }

    fun moveExercise(sessionExerciseId: Long, delta: Int) {
        viewModelScope.launch { repository.moveSessionExercise(sessionExerciseId, delta) }
    }

    /** Пропуск упражнения в текущей тренировке. Записанные подходы не трогаем. */
    fun setSkipped(item: WorkoutItemUi, skipped: Boolean) {
        if (skipped && item.sets.isNotEmpty()) {
            _events.tryEmit(WorkoutEvent.Failed("Сначала удали записанные подходы"))
            return
        }
        viewModelScope.launch { repository.setSessionExerciseSkipped(item.sessionExerciseId, skipped) }
    }

    fun togglePain(exerciseId: Long, zone: PainZone) {
        viewModelScope.launch {
            repository.togglePainMark(exerciseId, LocalDate.now().toEpochDay(), zone.name)
        }
    }

    fun finish(
        note: String,
        feeling: String,
        onFinished: (Long) -> Unit,
    ) {
        val sessionId = state.value.sessionId ?: return
        if (!state.value.hasWorkingSets) {
            // Не удаляем молча: экран объяснит и предложит выйти или продолжить.
            _events.tryEmit(WorkoutEvent.EmptyWorkout)
            return
        }
        viewModelScope.launch {
            if (!finishMutex.tryLock()) return@launch
            try {
                restTimer.skip()
                workoutNotifier.hide()
                if (repository.finishSession(sessionId, note, feeling)) {
                    if (settings.current.healthAutoExport) {
                        // Экран закроется сразу после onFinished: экспорт не должен
                        // отменяться вместе с viewModelScope.
                        (appScope ?: CoroutineScope(Dispatchers.IO)).launch {
                            runCatching { health.exportIfGranted() }
                        }
                    }
                    onFinished(sessionId)
                } else {
                    val alreadyFinished = repository.sessionById(sessionId)?.session?.finishedAt != null
                    if (alreadyFinished) {
                        onFinished(sessionId)
                    } else {
                        // Пустая тренировка удалена и не попала в историю: сообщим об этом.
                        _events.tryEmit(WorkoutEvent.WorkoutDiscarded)
                    }
                }
            } finally {
                finishMutex.unlock()
            }
        }
    }

    /** Отменяет тренировку целиком, удаляя записанные подходы. */
    fun cancel(onDone: () -> Unit) {
        val sessionId = state.value.sessionId ?: return
        viewModelScope.launch {
            restTimer.skip()
            workoutNotifier.hide()
            repository.cancelSession(sessionId)
            onDone()
        }
    }

    fun startSessionIfNeeded(templateId: Long?, onReady: () -> Unit) {
        viewModelScope.launch {
            if (repository.activeSessionOnce() == null) {
                repository.startSession(templateId, LocalDate.now())
            }
            onReady()
        }
    }

    // ------------------------------------------------------------- состояние

    private fun build(c: Core): WorkoutUiState {
        val session = c.session
        if (session == null) {
            return WorkoutUiState(loading = false)
        }
        val exerciseById = c.exercises.associateBy { it.id }
        // Данные программы: стартовый вес и отдых элемента шаблона важнее
        // значений упражнения по умолчанию.
        val templateItems = c.templates
            .firstOrNull { it.template.id == session.session.templateId }
            ?.sortedItems
            .orEmpty()
        val startWeights = templateItems.associate { it.exerciseId to it.startWeightKg }
        val templateRests = templateItems.mapNotNull { item ->
            item.restSeconds?.let { item.exerciseId to it }
        }.toMap()
        // «Прошлый раз» — только завершённые тренировки, без текущей сессии.
        val previousSessions = c.sessions.filter {
            it.session.id != session.session.id && it.session.finishedAt != null
        }
        val history = HistoryMapper.byExercise(
            previousSessions,
            c.exercises.filter { it.isTimed }.map { it.id }.toSet(),
        )
        val items = session.orderedExercises.mapNotNull { item ->
            val exercise = exerciseById[item.exerciseId] ?: return@mapNotNull null
            val plan = ExercisePlan(
                exerciseId = exercise.id,
                name = exercise.name,
                repMin = item.repMin,
                repMax = item.repMax,
                stepKg = exercise.weightStepKg,
                plannedSets = item.plannedSets,
                isTimed = exercise.isTimed,
                progression = exercise.progression,
            )
            // Подход принадлежит конкретному элементу тренировки. Старые записи
            // без sessionExerciseId относим по exerciseId.
            val sets = session.sets
                .filter {
                    it.isCompleted && (
                        it.sessionExerciseId == item.id ||
                            (it.sessionExerciseId == null && it.exerciseId == exercise.id)
                        )
                }
                .sortedWith(
                    compareByDescending<SetLogEntity> { it.isWarmup }
                        .thenBy { it.setNumber }
                        .thenBy { it.id },
                )
                .map {
                    WorkSetUi.fromEntity(it, timed = exercise.isTimed)
                }
            val historyForExercise = history[exercise.id].orEmpty()
            val minPlate = c.plateWeightsKg.minOrNull() ?: 0.0
            val barKg = if (exercise.equipment == Equipment.BARBELL) {
                exercise.barWeightKg ?: 20.0
            } else {
                0.0
            }
            WorkoutItemUi(
                sessionExerciseId = item.id,
                exercise = exercise,
                plannedSets = item.plannedSets,
                repMin = item.repMin,
                repMax = item.repMax,
                note = item.note,
                sets = sets,
                suggestion = WeightSuggestionEngine.suggest(
                    plan = plan,
                    history = historyForExercise,
                    deloadFactor = c.delta,
                    loadStepKg = if (barKg > 0.0) minPlate * 2 else 0.0,
                    minWeightKg = barKg,
                ),
                lastSummary = historyForExercise.firstOrNull()
                    ?.let { HistoryMapper.summary(it.sets) },
                restSeconds = templateRests[exercise.id] ?: exercise.restSeconds,
                replacedFromName = item.replacedFromExerciseId?.let { exerciseById[it]?.name },
                startWeightKg = startWeights[exercise.id],
                supersetGroup = item.supersetGroup,
                bestE1rmKg = Metrics.exerciseRecord(
                    exerciseId = exercise.id,
                    history = historyForExercise,
                    isTimed = exercise.isTimed,
                )?.bestE1rmKg,
                isSkipped = item.isSkipped,
            )
        }
        return WorkoutUiState(
            loading = false,
            sessionId = session.session.id,
            title = session.session.title,
            startedAt = session.session.startedAt,
            items = items,
            deloadActive = c.delta != null,
            showGeneralWarmup = session.workingSets.isEmpty() && c.warmupDoneSessionId != session.session.id,
            exerciseById = exerciseById,
        )
    }
}
