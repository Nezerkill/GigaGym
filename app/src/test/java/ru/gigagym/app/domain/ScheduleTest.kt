package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class ScheduleTest {

    private val program = listOf(
        PlanDay(1, "Ноги + жимы", 2),
        PlanDay(2, "Тяги + переноски", 4),
        PlanDay(3, "Всё тело, легче", 6),
    )

    @Test
    fun `в тренировочный день находится своя тренировка`() {
        // 2 декабря 2025 — вторник
        val tuesday = LocalDate.parse("2025-12-02")
        assertEquals(2, Schedule.isoDay(tuesday))
        assertEquals("Ноги + жимы", Schedule.todayWorkout(program, tuesday)?.name)
    }

    @Test
    fun `в день отдыха тренировка не находится`() {
        val monday = LocalDate.parse("2025-12-01")
        assertNull(Schedule.todayWorkout(program, monday))
    }

    @Test
    fun `в воскресенье ближайшая тренировка во вторник следующей недели`() {
        val sunday = LocalDate.parse("2025-12-07")
        val nearest = Schedule.nearestWorkout(program, sunday)!!
        assertEquals("Ноги + жимы", nearest.name)
        assertEquals(LocalDate.parse("2025-12-09"), nearest.date)
        assertEquals(2, nearest.daysAhead)
    }

    @Test
    fun `в субботу тренировка сегодня и это ноль дней`() {
        val saturday = LocalDate.parse("2025-12-06")
        val nearest = Schedule.nearestWorkout(program, saturday)!!
        assertEquals("Всё тело, легче", nearest.name)
        assertEquals(0, nearest.daysAhead)
    }

    @Test
    fun `в понедельник ближайшая тренировка завтра`() {
        val monday = LocalDate.parse("2025-12-01")
        val nearest = Schedule.nearestWorkout(program, monday)!!
        assertEquals(LocalDate.parse("2025-12-02"), nearest.date)
        assertEquals(1, nearest.daysAhead)
    }

    @Test
    fun `смена недели не ломает поиск`() {
        // 2025-12-28 — воскресенье, 2025-12-29 — понедельник, 2025-12-30 — вторник.
        val sunday = LocalDate.parse("2025-12-28")
        assertEquals(LocalDate.parse("2025-12-30"), Schedule.nearestWorkout(program, sunday)!!.date)
        assertEquals(LocalDate.parse("2025-12-22"), Schedule.weekStart(sunday))
        assertEquals(LocalDate.parse("2025-12-29"), Schedule.weekStart(LocalDate.parse("2025-12-30")))
    }

    @Test
    fun `без привязанных дней ближайшей тренировки нет`() {
        val unscheduled = listOf(PlanDay(1, "Черновик", null))
        assertNull(Schedule.nearestWorkout(unscheduled, LocalDate.parse("2025-12-02")))
        assertNull(Schedule.todayWorkout(unscheduled, LocalDate.parse("2025-12-02")))
    }

    @Test
    fun `список ближайших тренировок идёт по календарю`() {
        val upcoming = Schedule.upcoming(program, LocalDate.parse("2025-12-01"), days = 8)
        assertEquals(listOf("Ноги + жимы", "Тяги + переноски", "Всё тело, легче"), upcoming.map { it.name })
        assertEquals(listOf(2, 4, 6), upcoming.map { it.dayOfWeekOrZero() })
    }

    private fun NearestWorkout.dayOfWeekOrZero(): Int = date.dayOfWeek.value

    @Test
    fun `номер недели переживает переход через год`() {
        assertEquals("2026-W01", Schedule.isoWeekKey(LocalDate.parse("2025-12-29")))
        assertEquals("2025-W52", Schedule.isoWeekKey(LocalDate.parse("2025-12-28")))
        assertEquals("2026-W01", Schedule.isoWeekKey(LocalDate.parse("2026-01-04")))
    }

    @Test
    fun `тренировочные дни собираются без повторов`() {
        assertEquals(listOf(2, 4, 6), Schedule.trainingDays(program))
    }
}