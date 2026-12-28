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
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.repo.HistoryMapper
import ru.gigagym.app.domain.Metrics
import ru.gigagym.app.domain.format
import ru.gigagym.app.domain.model.WorkSet
import ru.gigagym.app.domain.model.isRepSet
import ru.gigagym.app.util.Dates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

@Immutable
data class ExercisePrDetail(
    val exerciseId: Long,
    val exerciseName: String,
    val bestSetLabel: String,
    val newE1rmKg: Double,
    val previousE1rmKg: Double,
    val deltaKg: Double,
)

@Immutable
data class SessionMuscleStat(
    val muscleGroup: MuscleGroup,
    val workingSets: Int,
    val sharePercent: Int,
)

@Immutable
data class ExerciseSummary(
    val exerciseId: Long,
    val name: String,
    val muscleGroup: MuscleGroup? = null,
    val summary: String,
    val bestSetLabel: String? = null,
    val bestE1rmKg: Double? = null,
    val volumeKg: Double,
    val previousVolumeKg: Double? = null,
    val sets: Int,
    val timed: Boolean = false,
    val record: Boolean,
    val prDetail: ExercisePrDetail? = null,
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
    val deltaWorkingSets: Int = 0,
    val deltaDurationMinutes: Int = 0,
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
    val prDetails: List<ExercisePrDetail> = emptyList(),
    val muscleBreakdown: List<SessionMuscleStat> = emptyList(),
    val muscleSets: Map<MuscleGroup, Int> = emptyMap(),
    val comparison: PreviousSessionComparison? = null,
) {
    val hasVolume: Boolean
        get() = volumeKg > 0.0
}

sealed interface SummaryLoadState {
    data object Loading : SummaryLoadState
    data object NotFound : SummaryLoadState
    data class Ready(val data: SummaryData) : SummaryLoadState
}

/** Группирует целую часть числа пробелами по 3 разряда (`1250` → `"1 250"`). */
private fun groupThousands(value: Long): String =
    value.toString().reversed().chunked(3).joinToString(" ").reversed()

/** Форматирует тоннаж тренировки с пробелами-разделителями или в тоннах от 10 000 кг. */
internal fun formatTonnageKg(volumeKg: Double): String {
    if (!volumeKg.isFinite() || volumeKg <= 0.0) return "0 кг"
    val rounded = volumeKg.roundToInt()
    if (rounded >= 10_000) {
        val tons = ((volumeKg / 100.0).roundToInt()) / 10.0
        return "${tons.format()} т"
    }
    return "${groupThousands(rounded.toLong())} кг"
}

/** Форматирует длительность тренировки, корректно показывая `< 1 мин` для коротких сессий. */
internal fun formatSummaryDuration(durationMinutes: Int): String =
    if (durationMinutes <= 0) "< 1 мин" else Dates.duration(durationMinutes)

/** Форматирует знаковую дельту веса в кг с разделителем тысяч и без `−0 кг`. */
internal fun formatSignedDeltaKg(deltaKg: Double): String {
    if (!deltaKg.isFinite() || abs(deltaKg) < 0.05) return "0 кг"
    val sign = if (deltaKg > 0.0) "+" else "−"
    val roundedTenths = (abs(deltaKg) * 10.0).roundToInt()
    val intPart = roundedTenths / 10
    val fracPart = roundedTenths % 10
    val formattedInt = if (intPart >= 1_000) groupThousands(intPart.toLong()) else intPart.toString()
    val formatted = if (fracPart == 0) formattedInt else "$formattedInt,$fracPart"
    return "$sign$formatted кг"
}

/** Форматирует процент дельты, опуская противоречивые `(+0%)` при ненулевой дельте. */
internal fun formatDeltaPercentPart(deltaPercent: Int?): String {
    if (deltaPercent == null || deltaPercent == 0) return ""
    val sign = if (deltaPercent > 0) "+" else "−"
    return " ($sign${abs(deltaPercent)}%)"
}

/**
 * Распределяет проценты методом наибольших остатков, чтобы сумма долей по группам мышц
 * всегда равнялась ровно 100%.
 */
internal fun apportionPercentages(counts: List<Int>): List<Int> {
    val total = counts.sum()
    if (counts.isEmpty() || total <= 0) return counts.map { 0 }
    val exact = counts.map { (it * 100.0) / total }
    val floors = exact.map { floor(it).toInt() }.toMutableList()
    var remainder = 100 - floors.sum()
    val order = exact.indices.sortedWith(
        compareByDescending<Int> { exact[it] - floors[it] }.thenBy { it },
    )
    for (idx in order) {
        if (remainder <= 0) break
        floors[idx] += 1
        remainder -= 1
    }
    return floors
}

/**
 * Готовит сводку завершённой тренировки с точечной выборкой прошлых подходов
 * (без загрузки всей истории сессий), разбивкой по мышцам, деталями рекордов
 * и сравнением с прошлой такой же тренировкой.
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
                .historicalWorkingSetsForExercises(
                    exerciseIds = exerciseIds,
                    excludeSessionId = sessionId,
                    beforeStartedAt = session.session.startedAt,
                )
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

            // Сохраняем реальный порядок выполнения из сессии; при дублях берём самый ранний sortOrder.
            val planOrderByExerciseId = linkedMapOf<Long, Int>()
            session.sessionExercises
                .sortedBy { it.sortOrder }
                .forEachIndexed { index, se ->
                    planOrderByExerciseId.putIfAbsent(se.exerciseId, index)
                }

            val rows = byExercise.map { (exerciseId, sets) ->
                val exercise = catalog[exerciseId]
                val timed = exercise?.isTimed == true
                val domainSets = sets.map { HistoryMapper.toWorkSet(it, timed) }
                val bestSet = pickBestSet(domainSets)
                val bestE1 = if (!timed) Metrics.bestE1rm(domainSets)?.takeIf { it > 0.0 } else null
                // Прошлые подходы без веса (0 кг) не являются силовым рекордом для весового e1RM.
                val historicalBestE1 = historicalSetsByExercise[exerciseId]
                    ?.let { prev -> Metrics.bestE1rm(prev.map { HistoryMapper.toWorkSet(it, timed) }) }
                    ?.takeIf { it > 0.0 }
                val vol = Metrics.volumeKg(domainSets)
                val isRecord = !timed && bestE1 != null &&
                    historicalBestE1 != null && bestE1 > historicalBestE1 + 0.001
                val prDetail = if (isRecord && bestSet != null) {
                    ExercisePrDetail(
                        exerciseId = exerciseId,
                        exerciseName = exercise?.name ?: "Удалённое упражнение",
                        bestSetLabel = HistoryMapper.formatSet(bestSet),
                        newE1rmKg = bestE1,
                        previousE1rmKg = historicalBestE1,
                        deltaKg = bestE1 - historicalBestE1,
                    )
                } else {
                    null
                }
                val firstLoggedAt = sets.minOfOrNull { it.loggedAt } ?: Long.MAX_VALUE
                Triple(
                    planOrderByExerciseId[exerciseId] ?: Int.MAX_VALUE,
                    firstLoggedAt,
                    ExerciseSummary(
                        exerciseId = exerciseId,
                        name = exercise?.name ?: "Удалённое упражнение",
                        muscleGroup = exercise?.muscleGroup,
                        summary = HistoryMapper.summary(domainSets),
                        bestSetLabel = bestSet?.let(HistoryMapper::formatSet),
                        bestE1rmKg = bestE1,
                        volumeKg = vol,
                        previousVolumeKg = previousVolumeByExercise[exerciseId]?.takeIf { !timed && it > 0.0 },
                        sets = sets.size,
                        timed = timed,
                        record = isRecord,
                        prDetail = prDetail,
                    ),
                )
            }.sortedWith(
                compareBy<Triple<Int, Long, ExerciseSummary>>({ it.first }, { it.second }, { it.third.name }),
            ).map { it.third }

            val totalVolumeKg = rows.sumOf { it.volumeKg }
            val durationMinutes = Metrics.sessionDurationMinutes(
                session.session.startedAt,
                session.session.finishedAt,
            )

            // Разбивка рабочих подходов по группам мышц с точной суммой долей = 100%.
            val muscleSets = mutableMapOf<MuscleGroup, Int>()
            rows.forEach { row ->
                val group = row.muscleGroup ?: return@forEach
                muscleSets[group] = (muscleSets[group] ?: 0) + row.sets
            }
            val sortedMuscles = muscleSets.entries
                .sortedWith(compareByDescending<Map.Entry<MuscleGroup, Int>> { it.value }.thenBy { it.key.ordinal })
            val shares = apportionPercentages(sortedMuscles.map { it.value })
            val muscleBreakdown = sortedMuscles.mapIndexed { idx, (group, count) ->
                SessionMuscleStat(
                    muscleGroup = group,
                    workingSets = count,
                    sharePercent = shares[idx],
                )
            }

            val comparison = previousSession?.let { prev ->
                val prevVolume = prev.workingSets
                    .groupBy { it.exerciseId }
                    .entries
                    .sumOf { (exId, sets) ->
                        val timed = catalog[exId]?.isTimed == true
                        Metrics.volumeKg(sets.map { HistoryMapper.toWorkSet(it, timed) })
                    }
                val prevWorkingSets = prev.workingSets.size
                val prevDuration = Metrics.sessionDurationMinutes(prev.session.startedAt, prev.session.finishedAt)
                val prevDate = Instant.ofEpochMilli(prev.session.startedAt)
                    .atZone(ZoneId.systemDefault())
                    .toLocalDate()
                if (prevVolume > 0.0 && totalVolumeKg > 0.0) {
                    val delta = totalVolumeKg - prevVolume
                    val pct = ((delta / prevVolume) * 100.0).roundToInt()
                    PreviousSessionComparison(
                        date = prevDate,
                        previousVolumeKg = prevVolume,
                        deltaVolumeKg = delta,
                        deltaPercent = pct,
                        deltaWorkingSets = working.size - prevWorkingSets,
                        deltaDurationMinutes = durationMinutes - prevDuration,
                    )
                } else if (prevWorkingSets > 0 && working.isNotEmpty()) {
                    PreviousSessionComparison(
                        date = prevDate,
                        previousVolumeKg = 0.0,
                        deltaVolumeKg = 0.0,
                        deltaPercent = null,
                        deltaWorkingSets = working.size - prevWorkingSets,
                        deltaDurationMinutes = durationMinutes - prevDuration,
                    )
                } else {
                    null
                }
            }

            val prDetails = rows.mapNotNull { it.prDetail }
            val performedIds = byExercise.keys
            val skipped = session.sessionExercises
                .filter { it.isSkipped && it.exerciseId !in performedIds }
                .sortedBy { it.sortOrder }
                .distinctBy { it.exerciseId }
                .map { it.id to (catalog[it.exerciseId]?.name ?: "Удалённое упражнение") }

            return SummaryLoadState.Ready(
                SummaryData(
                    session = session,
                    exercises = rows,
                    skipped = skipped,
                    durationMinutes = durationMinutes,
                    volumeKg = totalVolumeKg,
                    workingSets = working.size,
                    records = prDetails.size,
                    prDetails = prDetails,
                    muscleBreakdown = muscleBreakdown,
                    muscleSets = muscleSets,
                    comparison = comparison,
                ),
            )
        }

        private fun pickBestSet(sets: List<WorkSet>): WorkSet? {
            val working = sets.filter { !it.isWarmup }
            if (working.isEmpty()) return null
            val repSets = working.filter { it.isRepSet() && it.reps > 0 }
            if (repSets.isNotEmpty()) {
                val weighted = repSets.filter { it.weightKg > 0.0 }
                if (weighted.isNotEmpty()) {
                    return weighted.maxWithOrNull(
                        compareBy<WorkSet>({ Metrics.epley1Rm(it.weightKg, it.reps) }, { it.weightKg }, { it.reps }),
                    )
                }
                return repSets.maxByOrNull { it.reps }
            }
            val distanceSets = working.filter { it.distanceMeters != null }
            if (distanceSets.isNotEmpty()) {
                return distanceSets.maxWithOrNull(
                    compareBy<WorkSet>({ it.weightKg }, { it.distanceMeters ?: 0.0 }),
                )
            }
            return working.maxWithOrNull(
                compareBy<WorkSet>({ it.weightKg }, { it.durationSeconds ?: 0 }),
            )
        }
    }
}
