package ru.gigagym.app.ui.goals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.reminder.GoalReminderScheduler
import ru.gigagym.app.data.repo.GoalObservationMapper
import ru.gigagym.app.data.db.relation.GoalWithCriteria
import ru.gigagym.app.domain.goals.CriterionProgress
import ru.gigagym.app.domain.goals.GoalAggregation
import ru.gigagym.app.domain.goals.GoalCondition
import ru.gigagym.app.domain.goals.GoalCriterionSpec
import ru.gigagym.app.domain.goals.GoalCriterionType
import ru.gigagym.app.domain.goals.GoalProgressCalculator
import ru.gigagym.app.domain.goals.GoalUnit
import java.time.LocalDate

data class GoalListItemUi(
    val goal: GoalEntity,
    val percent: Int,
    val criteriaCount: Int,
    val completedCriteriaCount: Int = 0,
    val hasOnlyPreStartData: Boolean = false,
    val nearestDeadlineEpochDay: Long? = null,
)

data class GoalsUiState(
    val loading: Boolean = true,
    val showArchived: Boolean = false,
    val activeGoals: List<GoalListItemUi> = emptyList(),
    val archivedGoals: List<GoalListItemUi> = emptyList(),
)

data class GoalCriterionUi(
    val criterion: GoalCriterionEntity,
    val title: String,
    val metricSubtitle: String = "",
    val progress: CriterionProgress,
    val observations: List<ru.gigagym.app.domain.goals.GoalObservation>,
    val tests: List<GoalTestEntity>,
    val baselinePoint: ru.gigagym.app.domain.goals.GoalProgressPoint? = null,
)

data class GoalDetailUiState(
    val loading: Boolean = true,
    val missingGoal: Boolean = false,
    val goal: GoalEntity? = null,
    val progress: Int = 0,
    val completedCriteriaCount: Int = 0,
    val earliestPreStartEpochDay: Long? = null,
    val criteria: List<GoalCriterionUi> = emptyList(),
)

class GoalsViewModel(
    private val repository: GymRepository,
    private val goalReminders: GoalReminderScheduler,
) : ViewModel() {
    private val archived = MutableStateFlow(false)
    private val goalItems = combine(
        repository.goalsWithCriteria,
        repository.sessions,
        repository.exercises,
        repository.bodyWeights,
        repository.cardio,
        repository.measurements,
        repository.goalTests,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val goals = values[0] as List<GoalWithCriteria>
        @Suppress("UNCHECKED_CAST")
        val sessions = values[1] as List<ru.gigagym.app.data.db.relation.SessionWithData>
        @Suppress("UNCHECKED_CAST")
        val exercises = values[2] as List<ExerciseEntity>
        @Suppress("UNCHECKED_CAST")
        val bodyWeights = values[3] as List<ru.gigagym.app.data.db.entity.BodyWeightEntity>
        @Suppress("UNCHECKED_CAST")
        val cardio = values[4] as List<ru.gigagym.app.data.db.entity.CardioLogEntity>
        @Suppress("UNCHECKED_CAST")
        val measurements = values[5] as List<ru.gigagym.app.data.db.entity.BodyMeasurementEntity>
        @Suppress("UNCHECKED_CAST")
        val tests = values[6] as List<GoalTestEntity>
        val today = LocalDate.now().toEpochDay()
        goals.map { relation ->
            val criterionResults = relation.criteria.mapNotNull { criterion ->
                val spec = criterion.toProgressSpec(relation.goal.startEpochDay.toInt()) ?: return@mapNotNull null
                val observations = GoalObservationMapper.toObservations(
                    criterion = criterion,
                    startEpochDay = relation.goal.startEpochDay,
                    sessions = sessions,
                    exercises = exercises,
                    bodyWeights = bodyWeights,
                    cardio = cardio,
                    measurements = measurements,
                    tests = tests.filter { it.criterionId == criterion.id },
                )
                val progress = GoalProgressCalculator.calculate(spec, observations)
                val preStartOnly = progress.currentLabel == "—" &&
                    progress.points.any { it.epochDay < relation.goal.startEpochDay }
                progress.percent to preStartOnly
            }
            val criterionProgress = criterionResults.map { it.first }
            val percent = GoalProgressCalculator.aggregate(
                criterionProgress,
                runCatching { GoalAggregation.valueOf(relation.goal.progressAggregation) }
                    .getOrDefault(GoalAggregation.AVERAGE),
            )
            if (
                relation.goal.status == "ACTIVE" &&
                relation.goal.achievedAtEpochDay == null &&
                relation.criteria.isNotEmpty() &&
                criterionProgress.size == relation.criteria.size && criterionProgress.all { it == 100 }
            ) {
                viewModelScope.launch {
                    if (repository.transitionGoalStatus(relation.goal.id, "ACHIEVED", LocalDate.now().toEpochDay())) {
                        goalReminders.cancel(relation.goal.id)
                    }
                }
            }
            GoalListItemUi(
                goal = relation.goal,
                percent = percent,
                criteriaCount = relation.criteria.size,
                completedCriteriaCount = criterionProgress.count { it == 100 },
                hasOnlyPreStartData = percent == 0 && criterionResults.any { it.second },
                nearestDeadlineEpochDay = GoalFormLogic.nearestDeadline(listOf(relation.goal), today),
            )
        }
    }.flowOn(Dispatchers.Default)
    val state: StateFlow<GoalsUiState> = combine(goalItems, archived) { items, showArchived ->
        val today = LocalDate.now().toEpochDay()
        GoalsUiState(
            loading = false,
            showArchived = showArchived,
            activeGoals = GoalFormLogic.sortActive(items.map { it.goal }, today).mapNotNull { goal ->
                items.firstOrNull { it.goal.id == goal.id }
            },
            archivedGoals = GoalFormLogic.sortArchived(items.map { it.goal }).mapNotNull { goal ->
                items.firstOrNull { it.goal.id == goal.id }
            },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalsUiState())

    fun showArchived(value: Boolean) {
        archived.value = value
    }

    fun deleteGoal(id: Long) {
        viewModelScope.launch {
            repository.deleteGoal(id)
            goalReminders.cancel(id)
        }
    }
}

class GoalDetailViewModel(
    private val repository: GymRepository,
    private val goalId: Long,
    private val goalReminders: GoalReminderScheduler,
) : ViewModel() {
    init {
        viewModelScope.launch {
            if (repository.markGoalReviewed(goalId, LocalDate.now().toEpochDay())) {
                repository.goalWithCriteriaOnce(goalId)?.goal?.let(goalReminders::schedule)
            }
        }
    }

    val state: StateFlow<GoalDetailUiState> = combine(
        repository.goalWithCriteria(goalId),
        repository.sessions,
        repository.exercises,
        repository.bodyWeights,
        repository.cardio,
        repository.measurements,
        repository.goalTests,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val relation = values[0] as GoalWithCriteria?
        @Suppress("UNCHECKED_CAST")
        val sessions = values[1] as List<ru.gigagym.app.data.db.relation.SessionWithData>
        @Suppress("UNCHECKED_CAST")
        val exercises = values[2] as List<ExerciseEntity>
        @Suppress("UNCHECKED_CAST")
        val bodyWeights = values[3] as List<ru.gigagym.app.data.db.entity.BodyWeightEntity>
        @Suppress("UNCHECKED_CAST")
        val cardio = values[4] as List<ru.gigagym.app.data.db.entity.CardioLogEntity>
        @Suppress("UNCHECKED_CAST")
        val measurements = values[5] as List<ru.gigagym.app.data.db.entity.BodyMeasurementEntity>
        @Suppress("UNCHECKED_CAST")
        val tests = values[6] as List<GoalTestEntity>
        relation?.let { value ->
            val criteria = value.criteria.mapNotNull { criterion ->
                val spec = criterion.toProgressSpec(value.goal.startEpochDay.toInt()) ?: return@mapNotNull null
                val observations = GoalObservationMapper.toObservations(
                    criterion,
                    value.goal.startEpochDay,
                    sessions,
                    exercises,
                    bodyWeights,
                    cardio,
                    measurements,
                    tests.filter { it.criterionId == criterion.id },
                )
                val criterionTests = tests.filter { it.criterionId == criterion.id }.sortedWith(
                    compareBy<GoalTestEntity> { it.epochDay }.thenBy { it.id },
                )
                val progress = GoalProgressCalculator.calculate(spec, observations)
                val baselinePoint = if (progress.currentLabel == "—") {
                    progress.points.firstOrNull { it.epochDay < value.goal.startEpochDay }
                } else {
                    null
                }
                val (name, subtitle) = criterionTitleParts(criterion, exercises)
                GoalCriterionUi(
                    criterion = criterion,
                    title = name,
                    metricSubtitle = subtitle,
                    progress = progress,
                    observations = observations,
                    tests = criterionTests,
                    baselinePoint = baselinePoint,
                )
            }
            val goalProgress = GoalProgressCalculator.aggregate(
                criteria.map { it.progress.percent },
                runCatching { GoalAggregation.valueOf(value.goal.progressAggregation) }
                    .getOrDefault(GoalAggregation.AVERAGE),
            )
            if (
                value.goal.status == "ACTIVE" &&
                value.goal.achievedAtEpochDay == null &&
                criteria.isNotEmpty() &&
                criteria.size == value.criteria.size && criteria.all { it.progress.percent == 100 }
            ) {
                viewModelScope.launch {
                    if (repository.transitionGoalStatus(value.goal.id, "ACHIEVED", LocalDate.now().toEpochDay())) {
                        goalReminders.cancel(value.goal.id)
                    }
                }
            }
            val earliestPreStart = criteria.mapNotNull { it.baselinePoint?.epochDay?.toLong() }.minOrNull()
            GoalDetailUiState(
                loading = false,
                goal = value.goal,
                progress = goalProgress,
                completedCriteriaCount = criteria.count { it.progress.percent == 100 },
                earliestPreStartEpochDay = earliestPreStart,
                criteria = criteria,
            )
        } ?: GoalDetailUiState(loading = false, missingGoal = true)
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GoalDetailUiState())

    fun recordTest(
        criterionId: Long,
        epochDay: Long,
        value: Double,
        comment: String,
        feeling: String,
        pain: String,
    ) {
        viewModelScope.launch {
            repository.saveGoalTest(
                GoalTestEntity(
                    criterionId = criterionId,
                    epochDay = epochDay,
                    value = value,
                    comment = comment,
                    feeling = feeling,
                    pain = pain,
                ),
            )
        }
    }

    fun defer() {
        viewModelScope.launch {
            repository.transitionGoalStatus(goalId, "DEFERRED", LocalDate.now().toEpochDay())
            goalReminders.cancel(goalId)
        }
    }

    fun resume() {
        viewModelScope.launch {
            repository.transitionGoalStatus(goalId, "ACTIVE", LocalDate.now().toEpochDay())
            repository.goalWithCriteriaOnce(goalId)?.goal?.let(goalReminders::schedule)
        }
    }

    fun includePreStartHistory() {
        val targetStart = state.value.earliestPreStartEpochDay ?: return
        viewModelScope.launch {
            val current = repository.goalWithCriteriaOnce(goalId)?.goal ?: return@launch
            if (targetStart >= current.startEpochDay) return@launch
            val updated = current.copy(startEpochDay = targetStart)
            repository.saveGoal(updated)
            goalReminders.schedule(updated)
        }
    }

    fun delete(onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            repository.deleteGoal(goalId)
            goalReminders.cancel(goalId)
            onDeleted()
        }
    }
}

data class GoalEditorUiState(
    val loading: Boolean = true,
    val saving: Boolean = false,
    val missingGoal: Boolean = false,
    val missingGoalMessage: String? = null,
    val draft: GoalFormDraft = GoalFormDraft(),
    val exercises: List<ExerciseEntity> = emptyList(),
    val validationError: String? = null,
    val saveError: String? = null,
    val saved: Boolean = false,
)

class GoalEditorViewModel(
    private val repository: GymRepository,
    private val goalId: Long,
    private val goalReminders: GoalReminderScheduler? = null,
) : ViewModel() {
    private val _state = MutableStateFlow(GoalEditorUiState())
    val state: StateFlow<GoalEditorUiState> = _state.asStateFlow()
    private var originalGoal: GoalEntity? = null
    private var initialDraftLoaded = false

    init {
        viewModelScope.launch {
            val relation = if (goalId > 0L) repository.goalWithCriteriaOnce(goalId) else null
            if (goalId > 0L && relation == null) {
                val message = "Цель не найдена. Вернитесь к списку целей и выберите существующую цель."
                _state.value = _state.value.copy(
                    loading = false,
                    missingGoal = true,
                    missingGoalMessage = message,
                    saveError = message,
                )
                return@launch
            }
            originalGoal = relation?.goal
            repository.exercises.collect { exercises ->
                val initialDraft = if (initialDraftLoaded) _state.value.draft else relation?.let { value ->
                    GoalFormDraft(
                        id = value.goal.id,
                        title = value.goal.title,
                        description = value.goal.description,
                        startEpochDay = value.goal.startEpochDay,
                        startDateText = LocalDate.ofEpochDay(value.goal.startEpochDay).toString(),
                        deadlineEpochDay = value.goal.deadlineEpochDay,
                        deadlineDateText = value.goal.deadlineEpochDay?.let(LocalDate::ofEpochDay)?.toString().orEmpty(),
                        note = value.goal.note,
                        aggregation = value.goal.progressAggregation,
                        remindersEnabled = value.goal.remindersEnabled,
                        reminderIntervalDays = value.goal.reminderIntervalDays.toString(),
                        criteria = value.criteria.map { it.toDraft(exercises.firstOrNull { exercise -> exercise.id == it.exerciseId }) },
                    )
                } ?: _state.value.draft
                initialDraftLoaded = true
                _state.value = _state.value.copy(loading = false, exercises = exercises, draft = initialDraft)
            }
        }
    }

    fun updateDraft(transform: (GoalFormDraft) -> GoalFormDraft) {
        _state.value = _state.value.copy(
            draft = transform(_state.value.draft),
            validationError = null,
            saveError = null,
        )
    }

    fun addCriterion() {
        updateDraft { it.copy(criteria = it.criteria + GoalCriterionDraft()) }
    }

    fun updateCriterion(index: Int, transform: (GoalCriterionDraft) -> GoalCriterionDraft) {
        updateDraft { draft ->
            draft.copy(criteria = draft.criteria.mapIndexed { i, item -> if (i == index) transform(item) else item })
        }
    }

    fun removeCriterion(index: Int) {
        updateDraft { draft -> draft.copy(criteria = draft.criteria.filterIndexed { i, _ -> i != index }) }
    }

    fun save() {
        if (_state.value.saving) return
        if (_state.value.missingGoal || (goalId > 0L && originalGoal == null)) {
            val message = "Цель не найдена. Вернитесь к списку целей и выберите существующую цель."
            _state.value = _state.value.copy(
                loading = false,
                saving = false,
                missingGoal = true,
                missingGoalMessage = message,
                saveError = message,
            )
            return
        }
        val draft = _state.value.draft.copy(
            startEpochDay = runCatching { LocalDate.parse(_state.value.draft.startDateText).toEpochDay() }
                .getOrDefault(_state.value.draft.startEpochDay),
            deadlineEpochDay = _state.value.draft.deadlineDateText.takeIf { it.isNotBlank() }
                ?.let { runCatching { LocalDate.parse(it).toEpochDay() }.getOrNull() },
        )
        _state.value = _state.value.copy(draft = draft)
        val error = GoalFormLogic.validate(draft)
        if (error != null) {
            _state.value = _state.value.copy(validationError = error)
            return
        }
        viewModelScope.launch {
            _state.value = _state.value.copy(saving = true, validationError = null, saveError = null)
            runCatching {
                val goal = GoalFormLogic.toEntity(draft, originalGoal)
                val criteria = draft.criteria.map { GoalFormLogic.toEntity(it, goal.id) }
                val savedId = repository.saveGoalWithCriteria(goal, criteria)
                repository.goalWithCriteriaOnce(savedId)?.goal?.let { goalReminders?.schedule(it) }
            }.onSuccess {
                _state.value = _state.value.copy(saving = false, saved = true)
            }.onFailure {
                _state.value = _state.value.copy(saving = false, saveError = "Не удалось сохранить цель. Проверьте данные и попробуйте ещё раз.")
            }
        }
    }
}

private fun GoalCriterionEntity.toDraft(exercise: ExerciseEntity?) = GoalCriterionDraft(
    id = id,
    type = type,
    metricKey = metricKey,
    condition = condition,
    unit = unit,
    exerciseId = exerciseId,
    exerciseIsTimed = exercise?.isTimed == true,
    exerciseDistanceCapable = exercise?.distanceCapable == true,
    targetValue = targetValue?.toEditorNumber().orEmpty(),
    targetValueMax = targetRangeMax?.toEditorNumber().orEmpty(),
    targetWeightKg = targetWeightKg?.toEditorNumber().orEmpty(),
    targetQuantity = targetQuantity?.toEditorNumber().orEmpty(),
    targetSets = targetSets?.toString().orEmpty(),
)

private fun criterionTitleParts(criterion: GoalCriterionEntity, exercises: List<ExerciseEntity>): Pair<String, String> =
    when (criterion.type) {
        "EXERCISE" -> {
            val name = exercises.firstOrNull { it.id == criterion.exerciseId }?.name ?: "Упражнение"
            val metric = when (criterion.metricKey) {
                "REPS" -> "Повторы"
                "SECONDS" -> "Время"
                "METERS" -> "Расстояние"
                else -> "Результат"
            }
            name to metric
        }
        "EXERCISE_E1RM" -> {
            val name = exercises.firstOrNull { it.id == criterion.exerciseId }?.name ?: "Упражнение"
            name to "Расчётный максимум (E1RM)"
        }
        "BODY_WEIGHT" -> "Вес тела" to "Вес"
        "BODY_MEASUREMENT" -> ru.gigagym.app.data.model.BodyMeasurementType.labelOf(criterion.metricKey) to "Обхват тела"
        "CARDIO" -> when (criterion.metricKey) {
            "distance" -> "Кардио" to "Дистанция"
            "duration" -> "Кардио" to "Длительность"
            else -> "Кардио" to "Темп"
        }
        "MANUAL_TEST" -> "Ручной тест" to "Замер вручную"
        else -> "Критерий" to ""
    }

private fun Double.toEditorNumber(): String =
    if (this % 1.0 == 0.0) toLong().toString() else toString()

private fun GoalCriterionEntity.toProgressSpec(startEpochDay: Int): GoalCriterionSpec? {
    val criterionType = runCatching { GoalCriterionType.valueOf(type) }.getOrNull() ?: return null
    val criterionCondition = runCatching { GoalCondition.valueOf(condition) }.getOrNull() ?: return null
    val criterionUnit = runCatching { GoalUnit.valueOf(unit) }.getOrNull() ?: return null
    val value = targetValue ?: targetQuantity ?: targetWeightKg ?: return null
    return GoalCriterionSpec(
        id = id,
        type = criterionType,
        condition = criterionCondition,
        unit = criterionUnit,
        targetValue = value,
        targetValueMax = targetRangeMax,
        targetWeightKg = targetWeightKg,
        targetQuantity = targetQuantity,
        targetSets = targetSets,
        startEpochDay = startEpochDay,
    )
}
