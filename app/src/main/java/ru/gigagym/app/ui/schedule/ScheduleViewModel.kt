package ru.gigagym.app.ui.schedule

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.TemplateExerciseEntity
import ru.gigagym.app.data.db.entity.TrainingProgramEntity
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity
import ru.gigagym.app.data.db.relation.TemplateWithExercises
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.domain.PlanExercise
import ru.gigagym.app.domain.PlanGenerator
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.domain.TrainingGoal
import java.time.LocalDate

/** Упражнение шаблона вместе с карточкой из базы: имя, единицы, признак времени. */
@Immutable
data class ScheduleItemUi(
    val item: TemplateExerciseEntity,
    val exercise: ExerciseEntity,
)

@Immutable
data class ScheduleUiState(
    val loading: Boolean = true,
    val programs: List<TrainingProgramEntity> = emptyList(),
    val activeProgram: TrainingProgramEntity? = null,
    val selectedDay: Int = LocalDate.now().dayOfWeek.value,
    /** Семь ячеек, индекс 0 — понедельник. null — на день нет тренировки. */
    val dayPlans: List<TemplateWithExercises?> = List(7) { null },
    /** Тренировки без дня: их можно привязать к выбранному дню. */
    val unassignedTemplates: List<TemplateWithExercises> = emptyList(),
    /** Только неархивные упражнения для выбора. */
    val exercises: List<ExerciseEntity> = emptyList(),
    val selectedTemplate: TemplateWithExercises? = null,
    /** Упражнения выбранного шаблона в порядке sortOrder. */
    val items: List<ScheduleItemUi> = emptyList(),
) {
    val hasAnyTemplate: Boolean
        get() = dayPlans.any { it != null } || unassignedTemplates.isNotEmpty()
    val dayName: String
        get() = Schedule.dayName(selectedDay)

    val dayAccusative: String
        get() = Schedule.dayAccusativeName(selectedDay)
}

class ScheduleViewModel(private val repository: GymRepository) : ViewModel() {

    private val selectedDay = MutableStateFlow(LocalDate.now().dayOfWeek.value)

    val state: StateFlow<ScheduleUiState> = combine(
        repository.programs,
        repository.templates,
        repository.exercises,
        selectedDay,
    ) { programs, templates, exercises, day ->
        val dayPlans = (1..7).map { d -> templates.firstOrNull { it.template.dayOfWeek == d } }
        val template = dayPlans[day - 1]
        val exerciseById = exercises.associateBy { it.id }
        ScheduleUiState(
            loading = false,
            programs = programs,
            activeProgram = programs.firstOrNull { it.isActive } ?: programs.firstOrNull(),
            selectedDay = day,
            dayPlans = dayPlans,
            unassignedTemplates = templates.filter { it.template.dayOfWeek == null },
            exercises = exercises.filter { !it.isArchived },
            selectedTemplate = template,
            items = template?.sortedItems.orEmpty().mapNotNull { item ->
                exerciseById[item.exerciseId]?.let { ScheduleItemUi(item, it) }
            },
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ScheduleUiState())

    fun switchProgram(programId: Long) {
        viewModelScope.launch { repository.switchProgram(programId) }
    }

    fun createProgram(name: String, copyCurrent: Boolean) {
        viewModelScope.launch {
            val sourceId = if (copyCurrent) state.value.activeProgram?.id else null
            repository.createProgram(name = name, switchTo = true, copyFromProgramId = sourceId)
        }
    }

    fun renameProgram(programId: Long, name: String) {
        viewModelScope.launch { repository.renameProgram(programId, name) }
    }

    fun deleteProgram(programId: Long) {
        viewModelScope.launch { repository.deleteProgram(programId) }
    }

    fun selectDay(day: Int) {
        selectedDay.value = day.coerceIn(1, 7)
    }

    /** Создаёт пустой шаблон на выбранный день. Один день — один шаблон. */
    fun createTemplate() {
        viewModelScope.launch {
            val day = selectedDay.value
            val existing = repository.templatesOnce()
            if (existing.any { it.dayOfWeek == day }) return@launch
            val usedNames = existing.mapTo(mutableSetOf()) { it.name }
            var number = existing.size + 1
            while ("Тренировка $number" in usedNames) number++
            repository.saveTemplate(
                WorkoutTemplateEntity(
                    name = "Тренировка $number",
                    dayOfWeek = day,
                    sortOrder = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                ),
            )
        }
    }

    fun renameTemplate(templateId: Long, name: String) {
        viewModelScope.launch {
            val trimmed = name.trim()
            if (trimmed.isEmpty()) return@launch
            val template = repository.templatesOnce().firstOrNull { it.id == templateId } ?: return@launch
            repository.saveTemplate(template.copy(name = trimmed))
        }
    }

    fun addExercise(templateId: Long, exerciseId: Long) {
        viewModelScope.launch {
            val exercise = repository.exerciseById(exerciseId) ?: return@launch
            repository.addExerciseToTemplate(
                templateId = templateId,
                exerciseId = exerciseId,
                sets = 3,
                repMin = exercise.repMin,
                repMax = exercise.repMax,
            )
        }
    }

    fun updateItem(
        item: TemplateExerciseEntity,
        sets: Int,
        repMin: Int,
        repMax: Int,
        restSeconds: Int? = item.restSeconds,
        note: String = item.note,
        startWeightKg: Double? = item.startWeightKg,
        weightStepKg: Double? = null,
    ) {
        viewModelScope.launch {
            val min = repMin.coerceAtLeast(1)
            val max = repMax.coerceAtLeast(min)
            repository.updateTemplateItem(
                item.copy(
                    sets = sets.coerceAtLeast(1),
                    repMin = min,
                    repMax = max,
                    restSeconds = restSeconds?.coerceAtLeast(0),
                    note = note.take(200),
                    startWeightKg = startWeightKg?.coerceAtLeast(0.0),
                ),
            )
            if (weightStepKg != null) {
                repository.updateExerciseWeightStep(item.exerciseId, weightStepKg)
            }
        }
    }

    /**
     * Объединяет упражнение с соседним в суперсет или разъединяет всю группу.
     * Группа — просто номер: упражнения с одинаковым номером идут подряд.
     */
    /**
     * Собирает программу под цель и оборудование и раскладывает её по дням,
     * на которых уже стоят шаблоны (иначе пн/ср/пт). Текущие шаблоны заменяются.
     */
    fun generateProgram(equipment: Set<Equipment>, goal: TrainingGoal) {
        viewModelScope.launch {
            val days = state.value.dayPlans.mapIndexedNotNull { index, plan ->
                if (plan != null) index + 1 else null
            }.ifEmpty { listOf(1, 3, 5) }
            val catalog = repository.exercisesOnce()
                .filter { !it.isArchived }
                .map {
                PlanExercise(
                    name = it.name,
                    muscleGroup = it.muscleGroup,
                    equipment = it.equipment,
                    isTimed = it.isTimed,
                    repMin = it.repMin,
                    repMax = it.repMax,
                )
            }
            repository.applyProgram(PlanGenerator.generate(days, equipment, goal, catalog), days)
        }
    }

    fun toggleSuperset(item: TemplateExerciseEntity) {
        viewModelScope.launch {
            val items = repository.template(item.templateId)?.sortedItems.orEmpty()
            val current = item.supersetGroup
            if (current != null) {
                items.filter { it.supersetGroup == current }
                    .forEach { repository.updateTemplateItem(it.copy(supersetGroup = null)) }
                return@launch
            }
            val index = items.indexOfFirst { it.id == item.id }
            if (index < 0) return@launch
            val neighbor = items.getOrNull(index + 1) ?: items.getOrNull(index - 1) ?: return@launch
            val group = neighbor.supersetGroup
                ?: ((items.mapNotNull { it.supersetGroup }.maxOrNull() ?: 0) + 1)
            repository.updateTemplateItem(item.copy(supersetGroup = group))
            repository.updateTemplateItem(neighbor.copy(supersetGroup = group))
        }
    }

    fun replaceExercise(itemId: Long, exerciseId: Long, note: String) {
        viewModelScope.launch {
            repository.replaceTemplateExercise(itemId, exerciseId, note)
        }
    }

    fun removeItem(itemId: Long) {
        viewModelScope.launch {
            repository.removeTemplateItem(itemId)
        }
    }

    /** [fromIndex] и [toIndex] — позиции в отсортированном списке текущего шаблона. */
    fun moveItem(templateId: Long, fromIndex: Int, toIndex: Int) {
        viewModelScope.launch {
            repository.moveTemplateItem(templateId, fromIndex, toIndex)
        }
    }

    fun detachFromDay(templateId: Long) {
        viewModelScope.launch {
            repository.setTemplateDay(templateId, null)
        }
    }

    /** Переносит шаблон на [day], освобождая прежний шаблон этого дня. */
    fun moveToDay(templateId: Long, day: Int) {
        viewModelScope.launch {
            val target = day.coerceIn(1, 7)
            repository.templatesOnce()
                .firstOrNull { it.id != templateId && it.dayOfWeek == target }
                ?.let { repository.setTemplateDay(it.id, null) }
            repository.setTemplateDay(templateId, target)
            selectedDay.value = target
        }
    }

    fun attachToSelectedDay(templateId: Long) {
        moveToDay(templateId, selectedDay.value)
    }

    fun deleteTemplate(templateId: Long) {
        viewModelScope.launch {
            repository.deleteTemplate(templateId)
        }
    }
}
