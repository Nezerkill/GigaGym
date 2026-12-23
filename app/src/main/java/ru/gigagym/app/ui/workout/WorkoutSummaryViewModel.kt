package ru.gigagym.app.ui.workout

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.repo.HistoryMapper
import ru.gigagym.app.domain.Metrics
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt

@Immutable
data class ExerciseSummary(
    val exerciseId: Long,
    val name: String,
    val summary: String,
    val volumeKg: Double,
    val previousVolumeKg: Double? = null,
    val sets: Int,
    val record: Boolean,
) {
    val volumeDeltaKg: Double?
        get() = previousVolumeKg?.let { volumeKg - it }
}

@Immutable
data class PreviousSessionComparison(
    val date: LocalDate,
    val previousVolumeKg: Double,
    val deltaVolumeKg: Double,
    val deltaPercent: Int?,
)

@Immutable
data class SummaryData(
    val session: SessionWithData,
    val exercises: List<ExerciseSummary>,
    val skipped: List<Pair<Long, String>>,
    val durationMinutes: Int,
    val volumeKg: Double,
    val workingSets: Int,
    val records: Int,
    val comparison: PreviousSessionComparison? = null,
)

sealed interface SummaryLoadState {
    data object Loading : SummaryLoadState
    data object NotFound : SummaryLoadState
    data class Ready(val data: SummaryData) : SummaryLoadState
}

/**
 * Готовит сводку завершённой тренировки с точечной выборкой прошлых подходов
 * (без загрузки всей истории сессий) и сравнением объёма с прошлой такой же тренировкой.
 */
class WorkoutSummaryViewModel(
    private val repository: GymRepository,
    private val sessionId: Long,
) : ViewModel() {

    private val _state = MutableStateFlow<SummaryLoadState>(SummaryLoadState.Loading)
    val state: StateFlow<SummaryLoadState> = _state.asStateFlow()

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.Default) {
                buildSummary(repository, sessionId)
            }
        }
    }

    companion object {
        internal suspend fun buildSummary(
            repository: GymRepository,
            sessionId: Long,
        ): SummaryLoadState {
            val session = repository.sessionById(sessionId) ?: return SummaryLoadState.NotFound
            val catalog = repository.exercisesOnce().associateBy { it.id }

            val working = session.workingSets
            val byExercise = working.groupBy { it.exerciseId }
            val exerciseIds = byExercise.keys.toList()

            val historicalSetsByExercise = repository
                .historicalWorkingSetsForExercises(exerciseIds, excludeSessionId = sessionId)
                .groupBy { it.exerciseId }

            val previousSession = repository.previousSimilarSession(session.session)
            val previousVolumeByExercise = previousSession
                ?.workingSets
                ?.groupBy { it.exerciseId }
                ?.mapValues { (exId, sets) ->
                    val timed = catalog[exId]?.isTimed == true
                    Metrics.volumeKg(sets.map { HistoryMapper.toWorkSet(it, timed) })
                }
                .orEmpty()

            val rows = byExercise.map { (exerciseId, sets) ->
                val exercise = catalog[exerciseId]
                val timed = exercise?.isTimed == true
                val domainSets = sets.map { HistoryMapper.toWorkSet(it, timed) }
                val bestE1 = Metrics.bestE1rm(domainSets) ?: 0.0
                val historicalBestE1 = historicalSetsByExercise[exerciseId]
                    ?.let { prev -> Metrics.bestE1rm(prev.map { HistoryMapper.toWorkSet(it, timed) }) }
                val vol = Metrics.volumeKg(domainSets)
                ExerciseSummary(
                    exerciseId = exerciseId,
                    name = exercise?.name ?: "Удалённое упражнение",
                    summary = HistoryMapper.summary(domainSets),
                    volumeKg = vol,
                    previousVolumeKg = previousVolumeByExercise[exerciseId]?.takeIf { !timed && it > 0.0 },
                    sets = sets.size,
                    record = !timed && bestE1 > 0.0 &&
                        (historicalBestE1 == null || bestE1 > historicalBestE1 + 0.001),
                )
            }.sortedBy { it.name }

            val totalVolumeKg = rows.sumOf { it.volumeKg }
            val comparison = previousSession?.let { prev ->
                val prevVolume = prev.workingSets
                    .groupBy { it.exerciseId }
                    .entries
                    .sumOf { (exId, sets) ->
                        val timed = catalog[exId]?.isTimed == true
                        Metrics.volumeKg(sets.map { HistoryMapper.toWorkSet(it, timed) })
                    }
                if (prevVolume > 0.0 && totalVolumeKg > 0.0) {
                    val delta = totalVolumeKg - prevVolume
                    val pct = ((delta / prevVolume) * 100.0).roundToInt()
                    val prevDate = Instant.ofEpochMilli(prev.session.startedAt)
                        .atZone(ZoneId.systemDefault())
                        .toLocalDate()
                    PreviousSessionComparison(
                        date = prevDate,
                        previousVolumeKg = prevVolume,
                        deltaVolumeKg = delta,
                        deltaPercent = pct,
                    )
                } else {
                    null
                }
            }

            return SummaryLoadState.Ready(
                SummaryData(
                    session = session,
                    exercises = rows,
                    skipped = session.sessionExercises
                        .filter { it.isSkipped }
                        .map { it.id to (catalog[it.exerciseId]?.name ?: "Удалённое упражнение") },
                    durationMinutes = Metrics.sessionDurationMinutes(
                        session.session.startedAt,
                        session.session.finishedAt,
                    ),
                    volumeKg = totalVolumeKg,
                    workingSets = working.size,
                    records = rows.count { it.record },
                    comparison = comparison,
                ),
            )
        }
    }
}
