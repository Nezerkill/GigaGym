package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup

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

    @Test
    fun `для штанги разминка начинается с пустого грифа`() {
        val sets = WarmupCalculator.sets(
            workingWeightKg = 100.0,
            stepKg = 2.5,
            minWeightKg = 20.0,
            includeBar = true,
        )

        assertEquals(listOf(20.0, 50.0, 75.0), sets.map { it.weightKg })
    }

    @Test
    fun `вес не опускается ниже грифа и не повторяется`() {
        val sets = WarmupCalculator.sets(
            workingWeightKg = 25.0,
            stepKg = 2.5,
            minWeightKg = 20.0,
            includeBar = true,
        )

        assertEquals(listOf(20.0), sets.map { it.weightKg })
    }

    @Test
    fun `вес разминки набирается имеющимися блинами`() {
        val sets = WarmupCalculator.sets(
            workingWeightKg = 28.5,
            stepKg = 0.5,
            minWeightKg = 20.0,
            includeBar = true,
            loadStepKg = 2.5,
        )

        assertEquals(listOf(20.0, 22.5), sets.map { it.weightKg })
    }

    @Test
    fun `рабочий вес на пустом грифе не требует разминки`() {
        assertTrue(
            WarmupCalculator.sets(
                workingWeightKg = 20.0,
                stepKg = 2.5,
                minWeightKg = 20.0,
                includeBar = true,
            ).isEmpty(),
        )
    }

    @Test
    fun `разминка предлагается только тяжёлым базовым движениям`() {
        assertTrue(WarmupCalculator.needsWarmup(Equipment.BARBELL, MuscleGroup.LEGS, false))
        assertTrue(WarmupCalculator.needsWarmup(Equipment.MACHINE, MuscleGroup.CHEST, false))
        assertTrue(WarmupCalculator.needsWarmup(Equipment.DUMBBELL, MuscleGroup.BACK, false))
        assertTrue(!WarmupCalculator.needsWarmup(Equipment.BARBELL, MuscleGroup.ARMS, false))
        assertTrue(!WarmupCalculator.needsWarmup(Equipment.CABLE, MuscleGroup.CHEST, false))
        assertTrue(!WarmupCalculator.needsWarmup(Equipment.MACHINE, MuscleGroup.CALVES, false))
        assertTrue(!WarmupCalculator.needsWarmup(Equipment.BARBELL, MuscleGroup.LEGS, true))
    }

    @Test
    fun `разминочный подход никогда не равен рабочему весу`() {
        val sets = WarmupCalculator.sets(
            workingWeightKg = 30.0,
            stepKg = 2.5,
            minWeightKg = 20.0,
            includeBar = true,
            loadStepKg = 10.0,
        )

        assertTrue(sets.all { it.weightKg < 30.0 })
        assertEquals(listOf(20.0), sets.map { it.weightKg })
    }
}
