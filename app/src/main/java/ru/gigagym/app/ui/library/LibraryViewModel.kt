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
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.GymRepository

@Immutable
data class LibraryUiState(
    val exercises: List<ExerciseEntity> = emptyList(),
    val query: String = "",
    val muscle: MuscleGroup? = null,
    val equipment: Equipment? = null,
    val loading: Boolean = true,
)

class LibraryViewModel(private val repository: GymRepository) : ViewModel() {

    private val query = MutableStateFlow("")
    private val muscle = MutableStateFlow<MuscleGroup?>(null)
    private val equipment = MutableStateFlow<Equipment?>(null)

    val state: StateFlow<LibraryUiState> = combine(
        repository.exercises,
        query,
        muscle,
        equipment,
    ) { list, q, m, e ->
        LibraryUiState(
            exercises = list.filter { exercise ->
                !exercise.isArchived &&
                    (m == null || exercise.muscleGroup == m) &&
                    (e == null || exercise.equipment == e) &&
                    (q.isBlank() || exercise.name.contains(q, ignoreCase = true))
            },
            query = q,
            muscle = m,
            equipment = e,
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
}