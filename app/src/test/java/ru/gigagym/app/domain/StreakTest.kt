package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StreakTest {

    private val monday = LocalDate.of(2026, 11, 30)

    @Test
    fun `серия считается по неделям подряд`() {
        val dates = listOf(
            monday,
            monday.minusWeeks(1).plusDays(2),
            monday.minusWeeks(2).plusDays(4),
        )

        assertEquals(3, Streak.weeksWithTraining(dates, monday.plusDays(1)))
    }

    @Test
    fun `пустая текущая неделя не обнуляет серию`() {
        val dates = listOf(monday.minusWeeks(1), monday.minusWeeks(2))

        assertEquals(2, Streak.weeksWithTraining(dates, monday.plusDays(3)))
    }

    @Test
    fun `пропущенная неделя обрывает серию`() {
        val dates = listOf(monday.minusWeeks(3), monday.minusWeeks(1))

        assertEquals(1, Streak.weeksWithTraining(dates, monday.plusDays(1)))
    }

    @Test
    fun `без тренировок серия равна нулю`() {
        assertEquals(0, Streak.weeksWithTraining(emptyList(), monday))
    }
}
