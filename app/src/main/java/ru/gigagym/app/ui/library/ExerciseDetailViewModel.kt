package ru.gigagym.app.ui.library

import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.media.PhotoStore
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.repo.HistoryMapper
import ru.gigagym.app.domain.ExerciseRecord
import ru.gigagym.app.domain.Metrics
import ru.gigagym.app.domain.PainMark
import ru.gigagym.app.domain.PainTracking
import ru.gigagym.app.domain.PainZone
import ru.gigagym.app.domain.model.SessionResult
import java.io.File

enum class PhotoTarget { MACHINE, TECHNIQUE }

@Immutable
data class ExerciseDetailUiState(
    val exercise: ExerciseEntity? = null,
    val history: List<SessionResult> = emptyList(),
    val record: ExerciseRecord? = null,
    val lastSummary: String? = null,
    val painMarks: List<PainMark> = emptyList(),
    val painWarning: PainZone? = null,
    val loading: Boolean = true,
)

class ExerciseDetailViewModel(
    private val repository: GymRepository,
    private val photos: PhotoStore,
    private val exerciseId: Long,
) : ViewModel() {

    val state: StateFlow<ExerciseDetailUiState> = combine(
        repository.observeExercise(exerciseId),
        repository.sessions,
        repository.observePainMarksFor(exerciseId),
    ) { exercise, sessions, painEntities ->
        val finished = sessions.filter { it.session.finishedAt != null }
        val timedIds = if (exercise?.isTimed == true) setOf(exerciseId) else emptySet()
        val relevant = HistoryMapper.byExercise(finished, timedIds)[exerciseId]
            .orEmpty()
            .sortedByDescending { it.date }
        val painMarks = painEntities.mapNotNull { entity ->
            PainTracking.parseZone(entity.zone)?.let { zone ->
                PainMark(entity.exerciseId, entity.epochDay, zone)
            }
        }.sortedByDescending { it.epochDay }
        ExerciseDetailUiState(
            exercise = exercise,
            history = relevant,
            record = Metrics.exerciseRecord(exerciseId, relevant, exercise?.isTimed == true),
            lastSummary = relevant.firstOrNull()
                ?.let { HistoryMapper.summary(it.sets) },
            painMarks = painMarks,
            painWarning = PainTracking.warningZone(painMarks),
            loading = false,
        )
    }
        // История упражнения разбирается по всем тренировкам: не на главном потоке.
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExerciseDetailUiState())

    fun save(exercise: ExerciseEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.upsertExercise(exercise)
            onDone()
        }
    }

    /** Меняет индивидуальный шаг веса для этого упражнения. */
    fun setWeightStep(stepKg: Double) {
        viewModelScope.launch {
            repository.updateExerciseWeightStep(exerciseId, stepKg)
        }
    }

    fun setPhoto(uri: Uri, target: PhotoTarget) {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { photos.saveFromUri(uri) } ?: return@launch
            applyPhoto(path, target)
        }
    }

    fun saveCapturedPhoto(file: File, target: PhotoTarget) {
        viewModelScope.launch {
            val path = withContext(Dispatchers.IO) { photos.saveFromFile(file) }
            if (path != null) applyPhoto(path, target)
            // Временный файл камеры удаляем и при неудачном сохранении.
            withContext(Dispatchers.IO) { file.delete() }
        }
    }

    fun clearPhoto(target: PhotoTarget) {
        viewModelScope.launch {
            val exercise = repository.exerciseById(exerciseId) ?: return@launch
            val old = when (target) {
                PhotoTarget.MACHINE -> exercise.machinePhotoPath
                PhotoTarget.TECHNIQUE -> exercise.techniquePhotoPath
            }
            val updated = when (target) {
                PhotoTarget.MACHINE -> exercise.copy(machinePhotoPath = null)
                PhotoTarget.TECHNIQUE -> exercise.copy(techniquePhotoPath = null)
            }
            repository.upsertExercise(updated)
            withContext(Dispatchers.IO) { photos.delete(old) }
        }
    }

    fun archive(onDone: () -> Unit) {
        viewModelScope.launch {
            repository.setExerciseArchived(exerciseId, true)
            onDone()
        }
    }

    private suspend fun applyPhoto(path: String, target: PhotoTarget) {
        val exercise = repository.exerciseById(exerciseId) ?: return
        val old = when (target) {
            PhotoTarget.MACHINE -> exercise.machinePhotoPath
            PhotoTarget.TECHNIQUE -> exercise.techniquePhotoPath
        }
        val updated = when (target) {
            PhotoTarget.MACHINE -> exercise.copy(machinePhotoPath = path)
            PhotoTarget.TECHNIQUE -> exercise.copy(techniquePhotoPath = path)
        }
        repository.upsertExercise(updated)
        withContext(Dispatchers.IO) { photos.delete(old) }
    }
}
