package ru.gigagym.app.ui.progress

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
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.CardioLogEntity
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.repo.HistoryMapper
import ru.gigagym.app.domain.Metrics
import ru.gigagym.app.domain.WeeklyVolume
import java.time.LocalDate

/** Одна строка личного рекорда: упражнение и лучший результат за всё время. */
@Immutable
data class RecordUi(
    val exerciseId: Long,
    val name: String,
    val bestWeightKg: Double,
    val reps: Int,
    val e1rmKg: Double,
    val date: LocalDate?,
)

@Immutable
data class ProgressUiState(
    val loading: Boolean = true,
    val records: List<RecordUi> = emptyList(),
    val weeklyVolume: List<WeeklyVolume> = emptyList(),
    val streakWeeks: Int = 0,
    val currentWeightKg: Double? = null,
    val weightChange30d: Double? = null,
    /** Записи веса по возрастанию даты, как отдаёт Room. */
    val weights: List<BodyWeightEntity> = emptyList(),
    /** Записи кардио, свежие сверху. */
    val cardio: List<CardioLogEntity> = emptyList(),
    /** Замеры тела, свежие сверху; Room остаётся единственным источником данных. */
    val measurements: List<BodyMeasurementEntity> = emptyList(),
    val totalSessions: Int = 0,
    /** Суммарный тоннаж всех завершённых тренировок за всё время. */
    val totalVolumeKg: Double = 0.0,
)

class ProgressViewModel(
    private val repository: GymRepository,
) : ViewModel() {

    val state: StateFlow<ProgressUiState> = combine(
        repository.sessions,
        repository.exercises,
        repository.bodyWeights,
        repository.cardio,
        repository.measurements,
    ) { sessions, exercises, weights, cardio, measurements ->
        val today = LocalDate.now()
        val finished = sessions.filter { it.session.finishedAt != null }
        val timedExerciseIds = exercises.filter { it.isTimed }.map { it.id }.toSet()
        val results = finished.map { HistoryMapper.toDomain(it, timedExerciseIds) }
        val exerciseById = exercises.associateBy { it.id }

        val records = HistoryMapper.byExercise(finished, timedExerciseIds)
            .mapNotNull { (exerciseId, history) ->
                val exercise = exerciseById[exerciseId]
                val record = Metrics.exerciseRecord(exerciseId, history, exercise?.isTimed == true)
                    ?: return@mapNotNull null
                RecordUi(
                    exerciseId = exerciseId,
                    name = exercise?.name ?: "Упражнение",
                    bestWeightKg = record.bestWeightKg,
                    reps = record.bestWeightReps,
                    e1rmKg = record.bestE1rmKg,
                    date = record.achievedOn,
                )
            }
            .sortedByDescending { it.e1rmKg }

        val latestWeight = weights.lastOrNull()
        val cutoff = today.minusDays(30).toEpochDay()
        val baseline = weights.lastOrNull { it.epochDay <= cutoff } ?: weights.firstOrNull()
        val weightChange = if (latestWeight != null && baseline != null && baseline.id != latestWeight.id) {
            latestWeight.kg - baseline.kg
        } else {
            null
        }

        ProgressUiState(
            loading = false,
            records = records,
            weeklyVolume = Metrics.weeklyVolume(results, 12, today),
            streakWeeks = Metrics.trainingStreakWeeks(results, today),
            currentWeightKg = latestWeight?.kg,
            weightChange30d = weightChange,
            weights = weights,
            cardio = cardio,
            measurements = measurements,
            totalSessions = finished.size,
            totalVolumeKg = results.sumOf { it.totalVolumeKg },
        )
    }
        // Рекорды и недельный объём пересчитываются по всей истории: с главного
        // потока это заметный подлаг при каждом изменении данных.
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = ProgressUiState(),
        )

    /** Пишет вес на сегодня; повторная запись за день обновляет существующую. */
    fun addBodyWeight(kg: Double) {
        if (kg <= 0.0) return
        viewModelScope.launch {
            repository.upsertBodyWeight(LocalDate.now().toEpochDay(), kg)
        }
    }

    fun deleteBodyWeight(id: Long) {
        viewModelScope.launch { repository.deleteBodyWeight(id) }
    }

    fun saveBodyMeasurement(
        type: String,
        date: LocalDate,
        centimeters: Double,
        editing: BodyMeasurementEntity? = null,
    ) {
        if (type !in MEASUREMENT_TYPES || !centimeters.isFinite() || centimeters <= 0.0) return
        viewModelScope.launch {
            repository.saveBodyMeasurement(
                BodyMeasurementEntity(
                    epochDay = date.toEpochDay(),
                    type = type,
                    centimeters = centimeters,
                ),
                replacingId = editing?.id,
            )
        }
    }

    fun deleteBodyMeasurement(id: Long) {
        viewModelScope.launch { repository.deleteBodyMeasurement(id) }
    }

    fun addCardio(distanceKm: Double, durationSec: Int, pulse: Int?, note: String) {
        if (distanceKm <= 0.0 || durationSec <= 0) return
        viewModelScope.launch {
            repository.upsertCardio(
                CardioLogEntity(
                    epochDay = LocalDate.now().toEpochDay(),
                    distanceKm = distanceKm,
                    durationSec = durationSec,
                    avgPulse = pulse,
                    note = note.trim(),
                ),
            )
        }
    }

    fun deleteCardio(id: Long) {
        viewModelScope.launch { repository.deleteCardio(id) }
    }

    private companion object {
        val MEASUREMENT_TYPES = setOf("CHEST", "WAIST", "ARM")
    }
}
