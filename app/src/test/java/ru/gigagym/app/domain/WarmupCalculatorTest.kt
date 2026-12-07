package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WarmupCalculatorTest {

    @Test
    fun `две разминочные ступени от рабочего веса`() {
        val sets = WarmupCalculator.sets(workingWeightKg = 100.0, stepKg = 2.5)

        assertEquals(2, sets.size)
        assertEquals(50.0, sets[0].weightKg, 0.001)
        assertEquals(10, sets[0].reps)
        assertEquals(75.0, sets[1].weightKg, 0.001)
        assertEquals(5, sets[1].reps)
    }

    @Test
    fun `вес округляется до шага`() {
        val sets = WarmupCalculator.sets(workingWeightKg = 27.5, stepKg = 1.25)

        assertTrue(sets[0].weightKg % 1.25 < 0.001)
        assertTrue(sets[1].weightKg % 1.25 < 0.001)
        assertTrue(sets[0].weightKg < sets[1].weightKg)
    }

    @Test
    fun `для упражнений на время повторы - секунды`() {
        val sets = WarmupCalculator.sets(workingWeightKg = 40.0, stepKg = 2.5, timed = true, repMax = 60)

        assertEquals(30, sets[0].reps)
        assertEquals(30, sets[1].reps)
    }

    @Test
    fun `без рабочего веса разминки нет`() {
        assertTrue(WarmupCalculator.sets(0.0, 2.5).isEmpty())
        assertTrue(WarmupCalculator.sets(-5.0, 2.5).isEmpty())
    }
}
