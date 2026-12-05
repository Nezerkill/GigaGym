package ru.gigagym.app.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** Тренировка, привязанная к дню недели (1 = понедельник … 7 = воскресенье). */
data class PlanDay(
    val templateId: Long,
    val name: String,
    val dayOfWeek: Int?,
)

data class NearestWorkout(
    val templateId: Long,
    val name: String,
    val date: LocalDate,
    val daysAhead: Int,
)

object Schedule {

    val dayNames = listOf(
        "понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье",
    )
    val dayShort = listOf("Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс")

    /** Винительный падеж: «на среду», «на пятницу». */
    val dayAccusative = listOf(
        "понедельник", "вторник", "среду", "четверг", "пятницу", "субботу", "воскресенье",
    )

    fun isoDay(date: LocalDate): Int = date.dayOfWeek.value

    fun dayName(iso: Int): String = dayNames[(iso - 1).coerceIn(0, 6)]

    fun dayShortName(iso: Int): String = dayShort[(iso - 1).coerceIn(0, 6)]

    fun dayAccusativeName(iso: Int): String = dayAccusative[(iso - 1).coerceIn(0, 6)]

    fun todayWorkout(templates: List<PlanDay>, date: LocalDate): PlanDay? {
        val iso = isoDay(date)
        return templates.firstOrNull { it.dayOfWeek == iso }
    }

    /**
     * Ближайшая тренировка, начиная с [from] включительно. Дни не жёсткие:
     * пропущенная тренировка не ломает расписание, поэтому ищем в пределах недели.
     * Возвращает null, если в шаблоне вообще нет привязанных дней.
     */
    fun nearestWorkout(templates: List<PlanDay>, from: LocalDate): NearestWorkout? {
        val scheduled = templates.filter { it.dayOfWeek != null }
        if (scheduled.isEmpty()) return null
        for (offset in 0..7) {
            val date = from.plusDays(offset.toLong())
            val iso = isoDay(date)
            val match = scheduled.firstOrNull { it.dayOfWeek == iso } ?: continue
            return NearestWorkout(match.templateId, match.name, date, offset)
        }
        return null
    }

    fun upcoming(templates: List<PlanDay>, from: LocalDate, days: Int = 14): List<NearestWorkout> {
        val scheduled = templates.filter { it.dayOfWeek != null }
        if (scheduled.isEmpty()) return emptyList()
        val result = mutableListOf<NearestWorkout>()
        for (offset in 0 until days) {
            val date = from.plusDays(offset.toLong())
            val iso = isoDay(date)
            scheduled.firstOrNull { it.dayOfWeek == iso }?.let {
                result += NearestWorkout(it.templateId, it.name, date, offset)
            }
        }
        return result
    }

    fun weekStart(date: LocalDate): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    fun isoWeekKey(date: LocalDate): String {
        val week = date.get(java.time.temporal.WeekFields.ISO.weekOfWeekBasedYear())
        val year = date.get(java.time.temporal.WeekFields.ISO.weekBasedYear())
        return "%d-W%02d".format(year, week)
    }

    fun weekIndex(date: LocalDate): Long {
        val monday = weekStart(date)
        return Math.floorDiv(monday.toEpochDay(), 7L)
    }

    /** Тренировочные дни недели, отсортированные по календарю. */
    fun trainingDays(templates: List<PlanDay>): List<Int> =
        templates.mapNotNull { it.dayOfWeek }.distinct().sorted()
}