package ru.gigagym.app.ui.library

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
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.seed.ExerciseAliases
import ru.gigagym.app.domain.BodyweightSupport

@Immutable
data class LibraryUiState(
    val exercises: List<ExerciseEntity> = emptyList(),
    val query: String = "",
    val muscle: MuscleGroup? = null,
    val equipment: Equipment? = null,
    /** Показаны скрытые (архивные) упражнения вместо обычной базы. */
    val showArchived: Boolean = false,
    /** Сколько упражнений скрыто всего — для подписи фильтра. */
    val hiddenCount: Int = 0,
    val loading: Boolean = true,
)

/**
 * Фильтр базы упражнений. Скрытые показываются отдельным режимом: обычный
 * список и выбор упражнений их не видят, а в «Скрытых» их можно вернуть.
 */
internal fun filterExercises(
    exercises: List<ExerciseEntity>,
    query: String,
    muscle: MuscleGroup?,
    equipment: Equipment?,
    showArchived: Boolean,
): List<ExerciseEntity> = exercises.filter { exercise ->
    exercise.isArchived == showArchived &&
        (muscle == null || exercise.muscleGroup == muscle) &&
        (
            equipment == null ||
                exercise.equipment == equipment ||
                (equipment == Equipment.BODYWEIGHT && BodyweightSupport.isSupported(exercise))
            ) &&
        ExerciseAliases.matches(exercise.name, query)
}

class LibraryViewModel(private val repository: GymRepository) : ViewModel() {

    private val query = MutableStateFlow("")
    private val muscle = MutableStateFlow<MuscleGroup?>(null)
    private val equipment = MutableStateFlow<Equipment?>(null)
    private val showArchived = MutableStateFlow(false)

    val state: StateFlow<LibraryUiState> = combine(
        repository.exercises,
        query,
        muscle,
        equipment,
        showArchived,
    ) { list, q, m, e, archived ->
        LibraryUiState(
            exercises = filterExercises(list, q, m, e, archived),
            query = q,
            muscle = m,
            equipment = e,
            showArchived = archived,
            hiddenCount = list.count { it.isArchived },
            loading = false,
        )
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    fun setQuery(value: String) {
        query.value = value
    }

    fun toggleMuscle(group: MuscleGroup) {
        muscle.value = if (muscle.value == group) null else group
    }

    fun toggleEquipment(value: Equipment) {
        equipment.value = if (equipment.value == value) null else value
    }

    fun toggleArchived() {
        showArchived.value = !showArchived.value
    }

    /** Вернуть скрытое упражнение в базу и в выбор упражнений. */
    fun restore(exerciseId: Long) {
        viewModelScope.launch { repository.setExerciseArchived(exerciseId, false) }
    }
}
