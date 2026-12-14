package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity

class NutritionLogicTest {

    @Test
    fun `расчёт КБЖУ по весу различает похудение, поддержание и набор`() {
        val cut = NutritionLogic.calculateTargets(80.0, NutritionGoalMode.CUT)
        val maintain = NutritionLogic.calculateTargets(80.0, NutritionGoalMode.MAINTAIN)
        val bulk = NutritionLogic.calculateTargets(80.0, NutritionGoalMode.BULK)

        assertTrue(cut.kcal < maintain.kcal)
        assertTrue(maintain.kcal < bulk.kcal)
        assertTrue(cut.proteinG >= maintain.proteinG)
        assertTrue(cut.fatG >= 40)
        assertTrue(cut.carbsG >= 50)
    }

    @Test
    fun `пересчёт записи по граммам пропорционально масштабирует КБЖУ`() {
        val entry = NutritionEntryEntity(
            id = 1,
            epochDay = 20_000,
            meal = "LUNCH",
            name = "Куриная грудка",
            grams = 200.0,
            kcal = 330,
            proteinG = 62.0,
            fatG = 7.0,
            carbsG = 0.0,
        )
        val scaled = NutritionLogic.scaleEntryForGrams(entry, 100.0)
        assertNotNull(scaled)
        assertEquals(100.0, scaled!!.grams, 0.01)
        assertEquals(165, scaled.kcal)
        assertEquals(31.0, scaled.proteinG, 0.01)
        assertEquals(3.5, scaled.fatG, 0.01)
        assertNull(NutritionLogic.scaleEntryForGrams(entry, 0.0))
        assertNull(NutritionLogic.scaleEntryForGrams(entry.copy(grams = 0.0), 150.0))
    }

    @Test
    fun `масштабирование продукта по штрихкоду считает порцию от 100 г`() {
        val product = FoodProductEntity(
            barcode = "4607004891234",
            name = "Творог 5%",
            kcalPer100g = 121,
            proteinPer100g = 18.0,
            fatPer100g = 5.0,
            carbsPer100g = 3.0,
        )
        val scaled = NutritionLogic.scaleProductForGrams(product, 180.0)
        assertEquals(218, scaled.kcal)
        assertEquals(32.4, scaled.proteinG, 0.01)
        assertEquals(9.0, scaled.fatG, 0.01)
        assertEquals(5.4, scaled.carbsG, 0.01)
    }

    @Test
    fun `частые блюда группируются без учёта регистра и сортируются по частоте`() {
        val entries = listOf(
            NutritionEntryEntity(id = 1, epochDay = 100, name = "Овсянка", grams = 200.0, kcal = 180, proteinG = 6.0),
            NutritionEntryEntity(id = 2, epochDay = 101, name = "овсянка ", grams = 250.0, kcal = 225, proteinG = 7.5),
            NutritionEntryEntity(id = 3, epochDay = 102, name = "Банан", grams = 120.0, kcal = 105, proteinG = 1.3),
        )
        val recent = NutritionLogic.extractRecentFoods(entries, limit = 5)
        assertEquals(2, recent.size)
        assertEquals("овсянка", recent[0].name)
        assertEquals(2, recent[0].count)
        assertEquals(225, recent[0].kcal)
        assertEquals("Банан", recent[1].name)
    }

    @Test
    fun `история по дням агрегирует суммы в заданном окне`() {
        val entries = listOf(
            NutritionEntryEntity(id = 1, epochDay = 90, name = "Старое", kcal = 999, proteinG = 50.0),
            NutritionEntryEntity(id = 2, epochDay = 100, name = "Завтрак", kcal = 500, proteinG = 30.0),
            NutritionEntryEntity(id = 3, epochDay = 100, name = "Обед", kcal = 700, proteinG = 45.0),
            NutritionEntryEntity(id = 4, epochDay = 102, name = "Ужин", kcal = 600, proteinG = 40.0),
        )
        val history = NutritionLogic.dailyHistory(entries, todayEpochDay = 102, days = 7)
        assertEquals(2, history.size)
        assertEquals(100L, history[0].epochDay)
        assertEquals(1200, history[0].kcal)
        assertEquals(75.0, history[0].proteinG, 0.01)
        assertEquals(102L, history[1].epochDay)
        assertEquals(600, history[1].kcal)
    }
}
