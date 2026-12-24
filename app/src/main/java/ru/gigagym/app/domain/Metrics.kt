package ru.gigagym.app.domain

import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.domain.model.SessionResult
import ru.gigagym.app.domain.model.WorkSet
import ru.gigagym.app.domain.model.isRepSet
import java.time.LocalDate

data class ExerciseRecord(
    val exerciseId: Long,
    val bestWeightKg: Double,
    val bestWeightReps: Int,
    val bestE1rmKg: Double,
    val bestReps: Int,
    val achievedOn: LocalDate?,
)

data class WeeklyVolume(
    val weekStart: LocalDate,
    val volumeKg: Double,
    val sessions: Int,
)

/** Недельный объём одной группы мышц. */
data class MuscleGroupVolume(
    val group: MuscleGroup,
    val volumeKg: Double,
    val sets: Int,
)

/** Зона отношения острой и хронической нагрузки (ACWR). */
enum class LoadZone(val label: String, val hint: String) {
    UNDERTRAINED("Недогруз", "Можно добавить объём"),
    OPTIMAL("Норма", "Нагрузка сбалансирована"),
    ELEVATED("Повышенная", "Следи за восстановлением"),
    HIGH("Высокий риск", "Объём вырос резко — снизь или отдохни"),
}

/**
 * Нагрузка по Foster: острая (7 дней) и хроническая (среднее за 28 дней)
 * нагрузка, их отношение ACWR, монотонность и напряжение.
 */
data class TrainingLoad(
    val acuteKg: Double,
    val chronicWeeklyKg: Double,
    val ratio: Double?,
    val monotony: Double?,
    val strainKg: Double?,
) {
    val zone: LoadZone?
        get() = ratio?.let {
            when {
                it < 0.8 -> LoadZone.UNDERTRAINED
                it <= 1.3 -> LoadZone.OPTIMAL
                it <= 1.5 -> LoadZone.ELEVATED
                else -> LoadZone.HIGH
            }
        }
}

object Metrics {

    /** Формула Эпли: расчётный максимум на один повтор. */
    fun epley1Rm(weightKg: Double, reps: Int): Double {
        if (reps <= 1) return weightKg
        return weightKg * (1.0 + reps / 30.0)
    }

    fun volumeKg(sets: List<WorkSet>): Double =
        sets.filter { !it.isWarmup && it.isRepSet() }.sumOf { it.weightKg * it.reps }

    fun sessionVolume(sets: List<WorkSet>): Double = volumeKg(sets)

    fun bestE1rm(sets: List<WorkSet>): Double? =
        sets.filter { !it.isWarmup && it.isRepSet() && it.reps > 0 }
            .maxOfOrNull { epley1Rm(it.weightKg, it.reps) }

    fun exerciseRecord(
        exerciseId: Long,
        history: List<SessionResult>,
        isTimed: Boolean = false,
    ): ExerciseRecord? {
        if (isTimed) return null
        val all = history.flatMap { session ->
            session.workingSets.filter { it.isRepSet() && it.reps > 0 }.map { it to session.date }
        }
        if (all.isEmpty()) return null
        val bestWeight = all.maxWithOrNull(
            compareBy<Pair<WorkSet, LocalDate>>({ it.first.weightKg }, { it.first.reps }),
        )!!
        val bestE1 = all.maxByOrNull { epley1Rm(it.first.weightKg, it.first.reps) }!!
        val bestReps = all.maxByOrNull { it.first.reps }!!
        return ExerciseRecord(
            exerciseId = exerciseId,
            bestWeightKg = bestWeight.first.weightKg,
            bestWeightReps = bestWeight.first.reps,
            bestE1rmKg = epley1Rm(bestE1.first.weightKg, bestE1.first.reps),
            bestReps = bestReps.first.reps,
            achievedOn = bestE1.second,
        )
    }

    fun weeklyVolume(sessions: List<SessionResult>, weeksBack: Int = 12, today: LocalDate): List<WeeklyVolume> {
        val currentWeek = Schedule.weekStart(today)
        val buckets = (weeksBack - 1 downTo 0).map { offset ->
            currentWeek.minusWeeks(offset.toLong())
        }
        val byWeek = sessions.groupBy { Schedule.weekStart(it.date) }
        return buckets.map { start ->
            val daySessions = byWeek[start].orEmpty()
            WeeklyVolume(
                weekStart = start,
                volumeKg = daySessions.sumOf { it.totalVolumeKg },
                sessions = daySessions.size,
            )
        }
    }

    /**
     * Нагрузка за последние 28 дней: ACWR = объём за 7 дней / средний недельный
     * объём за 28 дней. Монотонность — среднее дневное деление на разброс,
     * напряжение — недельный объём, умноженный на монотонность.
     */
    fun trainingLoad(sessions: List<SessionResult>, today: LocalDate): TrainingLoad? {
        if (sessions.isEmpty()) return null
        val start = today.minusDays(27)
        val inWindow = sessions.filter { !it.date.isBefore(start) && !it.date.isAfter(today) }
        val daily = DoubleArray(28)
        inWindow.forEach { session ->
            val index = java.time.temporal.ChronoUnit.DAYS.between(start, session.date).toInt()
            daily[index] += session.totalVolumeKg
        }
        val acute = daily.takeLast(7).sum()
        val chronicWeekly = daily.sum() / 4.0

        // ACWR осмыслен только на накопленной истории: при двух тренировках
        // «хроническая» нагрузка почти нулевая и отношение взлетает до абсурда.
        val spanDays = inWindow.minOfOrNull { it.date }
            ?.let { java.time.temporal.ChronoUnit.DAYS.between(it, today) } ?: 0
        val enoughHistory = spanDays >= MIN_LOAD_SPAN_DAYS && inWindow.size >= MIN_LOAD_SESSIONS
        val ratio = if (enoughHistory && chronicWeekly > 0.0) acute / chronicWeekly else null

        // Монотонность тоже требует нескольких тренировочных дней в неделе.
        val trainingDaysLastWeek = daily.takeLast(7).count { it > 0.0 }
        val week = daily.takeLast(7)
        val mean = week.average()
        val deviation = kotlin.math.sqrt(week.map { (it - mean) * (it - mean) }.average())
        val monotony = if (trainingDaysLastWeek >= MIN_WEEK_DAYS && deviation > 0.0) mean / deviation else null

        return TrainingLoad(
            acuteKg = acute,
            chronicWeeklyKg = chronicWeekly,
            ratio = ratio,
            monotony = monotony,
            strainKg = monotony?.let { acute * it },
        )
    }

    /** Минимум истории для ACWR: три недели охвата и хотя бы четыре тренировки. */
    private const val MIN_LOAD_SPAN_DAYS = 21L
    private const val MIN_LOAD_SESSIONS = 4

    /** Монотонность считается, только если в неделе было 3+ тренировочных дня. */
    private const val MIN_WEEK_DAYS = 3

    /**
     * Объём текущей недели (пн–вс) по группам мышц. [groupOf] сопоставляет
     * упражнение группе; неизвестные упражнения пропускаются.
     */
    fun weeklyVolumeByMuscleGroup(
        history: Map<Long, List<SessionResult>>,
        groupOf: (Long) -> MuscleGroup?,
        today: LocalDate,
    ): List<MuscleGroupVolume> {
        val weekStart = Schedule.weekStart(today)
        val volume = mutableMapOf<MuscleGroup, Double>()
        val sets = mutableMapOf<MuscleGroup, Int>()
        history.forEach { (exerciseId, sessions) ->
            val group = groupOf(exerciseId) ?: return@forEach
            val weekEnd = weekStart.plusDays(6)
            sessions.filter { !it.date.isBefore(weekStart) && !it.date.isAfter(weekEnd) }.forEach { session ->
                session.workingSets.filter { it.isRepSet() }.forEach { set ->
                    volume[group] = (volume[group] ?: 0.0) + set.weightKg * set.reps
                    sets[group] = (sets[group] ?: 0) + 1
                }
            }
        }
        return volume.map { (group, kg) -> MuscleGroupVolume(group, kg, sets[group] ?: 0) }
            .sortedByDescending { it.volumeKg }
    }

    /** Сколько недель подряд есть хотя бы одна тренировка, считая текущую (или прошлую). */
    fun trainingStreakWeeks(sessions: List<SessionResult>, today: LocalDate): Int {
        if (sessions.isEmpty()) return 0
        val weeks = sessions.map { Schedule.weekStart(it.date) }.toSet()
        var cursor = Schedule.weekStart(today)
        if (cursor !in weeks) cursor = cursor.minusWeeks(1)
        var streak = 0
        while (cursor in weeks) {
            streak++
            cursor = cursor.minusWeeks(1)
        }
        return streak
    }

    fun sessionDurationMinutes(startedAt: Long, finishedAt: Long?): Int {
        if (finishedAt == null) return 0
        return ((finishedAt - startedAt) / 60_000L).toInt().coerceAtLeast(0)
    }

    fun paceMinPerKm(distanceKm: Double, durationSec: Int): Double? {
        if (distanceKm <= 0.0 || durationSec <= 0) return null
        return durationSec / 60.0 / distanceKm
    }
}
