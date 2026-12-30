package ru.gigagym.app.domain

import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.HistoryMapper
import java.time.LocalDate
import kotlin.math.roundToInt

enum class DigestPeriod(val label: String, val days: Int) {
    WEEK("Неделя", 7),
    MONTH("Месяц", 30),
}

data class PeriodDigest(
    val period: DigestPeriod,
    val startDate: LocalDate,
    val endDate: LocalDate,
    val workouts: Int,
    val workoutsDelta: Int,
    val workingSets: Int,
    val setsDelta: Int,
    val volumeKg: Double,
    val volumeDeltaPct: Int?,
    val newRecords: Int,
    val avgKcal: Int?,
    val avgProteinG: Int?,
    val nutritionDays: Int,
    val topMuscles: List<Pair<MuscleGroup, Int>>,
    val todaySteps: Int? = null,
    val stepsTarget: Int = 10_000,
)

/**
 * Сводный отчёт за неделю (7 дней) или месяц (30 дней) со сравнением
 * с предыдущим аналогичным окном.
 */
object PeriodDigestCalculator {

    fun build(
        period: DigestPeriod,
        today: LocalDate,
        sessions: List<SessionWithData>,
        exercisesById: Map<Long, ExerciseEntity>,
        nutritionEntries: List<NutritionEntryEntity>,
        todaySteps: Int? = null,
        stepsTarget: Int = 10_000,
    ): PeriodDigest {
        val currentStart = today.minusDays((period.days - 1).toLong())
        val prevEnd = currentStart.minusDays(1)
        val prevStart = prevEnd.minusDays((period.days - 1).toLong())

        val finished = sessions.filter { it.session.finishedAt != null }
        val currentSessions = finished.filter {
            val d = HistoryMapper.sessionDate(it)
            !d.isBefore(currentStart) && !d.isAfter(today)
        }
        val prevSessions = finished.filter {
            val d = HistoryMapper.sessionDate(it)
            !d.isBefore(prevStart) && !d.isAfter(prevEnd)
        }
        val priorSessions = finished.filter { HistoryMapper.sessionDate(it).isBefore(currentStart) }

        fun sessionSets(list: List<SessionWithData>) =
            list.flatMap { s -> s.sets.filter { it.isCompleted && !it.isWarmup } }

        val curSets = sessionSets(currentSessions)
        val prevSets = sessionSets(prevSessions)

        fun volume(sets: List<ru.gigagym.app.data.db.entity.SetLogEntity>): Double =
            sets.sumOf { set ->
                if (set.reps > 0 && set.durationSeconds == null && set.distanceMeters == null) {
                    set.weightKg * set.reps
                } else {
                    0.0
                }
            }

        val curVol = volume(curSets)
        val prevVol = volume(prevSets)
        val volumeDeltaPct = if (prevVol > 1.0) {
            (((curVol - prevVol) / prevVol) * 100.0).roundToInt()
        } else {
            null
        }

        // Новые рекорды e1RM в текущем периоде относительно всех сессий ДО периода
        val priorBest = mutableMapOf<Long, Double>()
        priorSessions.forEach { swd ->
            swd.sets.forEach { set ->
                if (!set.isCompleted || set.isWarmup || set.weightKg <= 0.0 || set.reps <= 0) return@forEach
                if (set.durationSeconds != null || set.distanceMeters != null) return@forEach
                val e1rm = Metrics.epley1Rm(set.weightKg, set.reps)
                if (e1rm > (priorBest[set.exerciseId] ?: 0.0)) priorBest[set.exerciseId] = e1rm
            }
        }
        val curBest = mutableMapOf<Long, Double>()
        curSets.forEach { set ->
            if (set.weightKg <= 0.0 || set.reps <= 0) return@forEach
            if (set.durationSeconds != null || set.distanceMeters != null) return@forEach
            val e1rm = Metrics.epley1Rm(set.weightKg, set.reps)
            if (e1rm > (curBest[set.exerciseId] ?: 0.0)) curBest[set.exerciseId] = e1rm
        }
        val newRecords = curBest.count { (exId, best) ->
            val prev = priorBest[exId]
            prev != null && best > prev + 0.05
        }

        val topMuscles = curSets
            .mapNotNull { exercisesById[it.exerciseId]?.muscleGroup }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(3)
            .map { it.key to it.value }

        val curStartDay = currentStart.toEpochDay()
        val curEndDay = today.toEpochDay()
        val nutritionByDay = nutritionEntries
            .filter { it.epochDay in curStartDay..curEndDay }
            .groupBy { it.epochDay }
            .filterValues { list -> list.sumOf { it.kcal } > 0 }
        val avgKcal = if (nutritionByDay.isNotEmpty()) {
            nutritionByDay.values.map { day -> day.sumOf { it.kcal } }.average().roundToInt()
        } else {
            null
        }
        val avgProtein = if (nutritionByDay.isNotEmpty()) {
            nutritionByDay.values.map { day -> day.sumOf { it.proteinG } }.average().roundToInt()
        } else {
            null
        }

        return PeriodDigest(
            period = period,
            startDate = currentStart,
            endDate = today,
            workouts = currentSessions.size,
            workoutsDelta = currentSessions.size - prevSessions.size,
            workingSets = curSets.size,
            setsDelta = curSets.size - prevSets.size,
            volumeKg = curVol,
            volumeDeltaPct = volumeDeltaPct,
            newRecords = newRecords,
            avgKcal = avgKcal,
            avgProteinG = avgProtein,
            nutritionDays = nutritionByDay.size,
            topMuscles = topMuscles,
            todaySteps = todaySteps,
            stepsTarget = stepsTarget,
        )
    }
}
