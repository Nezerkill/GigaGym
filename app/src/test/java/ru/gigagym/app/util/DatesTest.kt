package ru.gigagym.app.util

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class DatesTest {

    @Test
    fun relativeDayUsesCorrectPlural() {
        val today = LocalDate.of(2026, 12, 7)
        assertEquals("через 3 дня", Dates.relativeDay(today.plusDays(3), today))
        assertEquals("через 5 дней", Dates.relativeDay(today.plusDays(5), today))
        assertEquals("3 дня назад", Dates.relativeDay(today.minusDays(3), today))
        assertEquals("5 дней назад", Dates.relativeDay(today.minusDays(5), today))
        assertEquals("вчера", Dates.relativeDay(today.minusDays(1), today))
        assertEquals("завтра", Dates.relativeDay(today.plusDays(1), today))
    }
}
