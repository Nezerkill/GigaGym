package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlateCalculatorTest {

    @Test
    fun `100 кг на грифе 20 кг это по 25 и 15`() {
        val load = PlateCalculator.calculate(100.0, barKg = 20.0)
        assertEquals(listOf(25.0, 15.0), load.platesPerSide)
        assertEquals(100.0, load.achievedKg, 0.001)
        assertTrue(load.exact)
    }

    @Test
    fun `вес меньше грифа не требует блинов`() {
        val load = PlateCalculator.calculate(15.0, barKg = 20.0)
        assertTrue(load.isEmpty)
        assertEquals(20.0, load.achievedKg, 0.001)
        assertFalse(load.exact)
        assertEquals(5.0, load.leftoverKg, 0.001)
    }

    @Test
    fun `дробные веса собираются из 1,25`() {
        val load = PlateCalculator.calculate(102.5, barKg = 20.0)
        assertEquals(listOf(25.0, 15.0, 1.25), load.platesPerSide)
        assertTrue(load.exact)
    }

    @Test
    fun `фиксированная штанга 17,5 кг`() {
        val load = PlateCalculator.calculate(17.5, barKg = 17.5)
        assertTrue(load.isEmpty)
        assertEquals(17.5, load.achievedKg, 0.001)
    }

    @Test
    fun `недостижимый вес показывает остаток`() {
        val load = PlateCalculator.calculate(21.0, barKg = 20.0)
        assertTrue(load.isEmpty)
        assertFalse(load.exact)
        assertEquals(1.0, load.leftoverKg, 0.001)
    }

    @Test
    fun `описание перечисляет блины на сторону`() {
        val text = PlateCalculator.describe(PlateCalculator.calculate(100.0, 20.0))
        assertTrue(text.contains("Гриф 20 кг"))
        assertTrue(text.contains("25 кг × 1"))
        assertTrue(text.contains("15 кг × 1"))
    }
}