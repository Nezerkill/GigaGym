package ru.gigagym.app.domain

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
            session.workingSets.filter { it.isRepSet() }.map { it to session.date }
        }
        if (all.isEmpty()) return null
        val bestWeight = all.maxByOrNull { it.first.weightKg }!!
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
