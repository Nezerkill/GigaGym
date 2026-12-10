package ru.gigagym.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChartsTest {

    @Test
    fun `сводка берёт минимум максимум и последнее значение`() {
        val summary = chartSummary(listOf(70f, 60f, 82.5f, 80f))

        assertEquals(60f, summary?.min)
        assertEquals(82.5f, summary?.max)
        assertEquals(80f, summary?.last)
        assertEquals(4, summary?.count ?: -1)
    }

    @Test
    fun `сводка пустого ряда и ряда из NaN отсутствует`() {
        assertNull(chartSummary(emptyList()))
        assertNull(chartSummary(listOf(Float.NaN)))
    }

    @Test
    fun `описание содержит диапазон дат и ключевые значения`() {
        assertEquals(
            "График с 1 дек по 10 дек: точек 3, минимум 60, максимум 82,5, последнее 80",
            describeChart(
                points = listOf(60f, 82.5f, 80f),
                labels = listOf("1 дек", "5 дек", "10 дек"),
            ),
        )
    }

    @Test
    fun `описание без дат всё равно перечисляет значения`() {
        assertEquals(
            "График: точек 2, минимум 10, максимум 12, последнее 12",
            describeChart(listOf(10f, 12f)),
        )
    }

    @Test
    fun `подписи оси оставляют только края`() {
        assertEquals("1 дек" to "10 дек", edgeLabels(listOf("1 дек", "5 дек", "10 дек")))
        assertEquals("1 дек" to null, edgeLabels(listOf("1 дек")))
        assertEquals(null to null, edgeLabels(emptyList()))
    }
}
