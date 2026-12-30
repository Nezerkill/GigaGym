package ru.gigagym.app.domain

import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.HistoryMapper
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

data class HeatmapDayCell(
    val date: LocalDate,
    val sessionCount: Int,
    val workingSets: Int,
    val volumeKg: Double,
    /** Уровень интенсивности 0..4 для раскраски клетки (0 — отдыха). */
    val level: Int,
    val sessionTitles: List<String>,
)

data class YearHeatmapData(
    /** Колонки недель (по 7 дней Пн..Вс), последняя колонка содержит [today]. */
    val weeks: List<List<HeatmapDayCell>>,
    val activeDays: Int,
    val totalWorkouts: Int,
    val totalSets: Int,
    val totalVolumeKg: Double,
    val longestStreakDays: Int,
)

/**
 * Годовая тепловая карта тренировок (52 недели, как GitHub Contributions)
 * с опциональным фильтром по группе мышц.
 */
object YearActivityHeatmap {

    fun build(
        sessions: List<SessionWithData>,
        exercisesById: Map<Long, ExerciseEntity>,
        today: LocalDate,
        muscleFilter: MuscleGroup? = null,
        weeksCount: Int = 52,
    ): YearHeatmapData {
        val currentWeekMonday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val startDate = currentWeekMonday.minusWeeks((weeksCount - 1).toLong())
        val endDate = currentWeekMonday.plusDays(6)

        data class DayAccum(
            var sessions: Int = 0,
            var sets: Int = 0,
            var volume: Double = 0.0,
            val titles: MutableList<String> = mutableListOf(),
        )

        val byDay = mutableMapOf<LocalDate, DayAccum>()
        sessions.filter { it.session.finishedAt != null }.forEach { swd ->
            val date = HistoryMapper.sessionDate(swd)
            if (date.isBefore(startDate) || date.isAfter(today)) return@forEach

            val matchingSets = swd.sets.filter { set ->
                if (!set.isCompleted || set.isWarmup) return@filter false
                if (muscleFilter == null) true
                else exercisesById[set.exerciseId]?.muscleGroup == muscleFilter
            }
            if (matchingSets.isEmpty()) return@forEach

            val acc = byDay.getOrPut(date) { DayAccum() }
            acc.sessions += 1
            acc.sets += matchingSets.size
            acc.volume += matchingSets.sumOf { set ->
                if (set.reps > 0 && set.durationSeconds == null && set.distanceMeters == null) {
                    set.weightKg * set.reps
                } else {
                    0.0
                }
            }
            val title = swd.session.title.ifBlank { "Тренировка" }
            if (title !in acc.titles) acc.titles += title
        }

        val maxSets = byDay.values.maxOfOrNull { it.sets } ?: 0
        fun levelFor(sets: Int): Int = when {
            sets <= 0 -> 0
            maxSets <= 4 -> 4
            sets >= maxSets * 0.75 -> 4
            sets >= maxSets * 0.50 -> 3
            sets >= maxSets * 0.25 -> 2
            else -> 1
        }

        val weeks = mutableListOf<List<HeatmapDayCell>>()
        var cursor = startDate
        while (!cursor.isAfter(endDate)) {
            val week = (0..6).map { offset ->
                val d = cursor.plusDays(offset.toLong())
                val acc = if (d.isAfter(today)) null else byDay[d]
                HeatmapDayCell(
                    date = d,
                    sessionCount = acc?.sessions ?: 0,
                    workingSets = acc?.sets ?: 0,
                    volumeKg = acc?.volume ?: 0.0,
                    level = levelFor(acc?.sets ?: 0),
                    sessionTitles = acc?.titles.orEmpty(),
                )
            }
            weeks += week
            cursor = cursor.plusWeeks(1)
        }

        // Лучшая серия недель подряд с тренировками (или активных дней подряд — берём дни в окне)
        var longestStreak = 0
        var currentStreak = 0
        var d = startDate
        while (!d.isAfter(today)) {
            if (byDay.containsKey(d)) {
                currentStreak++
                if (currentStreak > longestStreak) longestStreak = currentStreak
            } else {
                currentStreak = 0
            }
            d = d.plusDays(1)
        }

        return YearHeatmapData(
            weeks = weeks,
            activeDays = byDay.size,
            totalWorkouts = byDay.values.sumOf { it.sessions },
            totalSets = byDay.values.sumOf { it.sets },
            totalVolumeKg = byDay.values.sumOf { it.volume },
            longestStreakDays = longestStreak,
        )
    }
}
