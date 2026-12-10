package ru.gigagym.app.ui.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import java.time.LocalDate

class WeightChangeSummaryTest {

    private val today = LocalDate.of(2026, 12, 10)

    private fun weight(id: Long, date: LocalDate, kg: Double) =
        BodyWeightEntity(id = id, epochDay = date.toEpochDay(), kg = kg)

    @Test
    fun `при истории старше 30 дней окно ровно 30 дней`() {
        val summary = weightChangeSummary(
            listOf(
                weight(1, today.minusDays(70), 80.0),
                weight(2, today.minusDays(20), 78.0),
                weight(3, today, 76.0),
            ),
            today,
        )

        assertEquals(-4.0, summary?.deltaKg ?: 0.0, 0.001)
        assertEquals(30, summary?.days ?: -1)
    }

    @Test
    fun `если все замеры моложе 30 дней окно фактическое`() {
        val summary = weightChangeSummary(
            listOf(
                weight(1, today.minusDays(12), 80.0),
                weight(2, today.minusDays(5), 79.0),
                weight(3, today, 77.0),
            ),
            today,
        )

        assertEquals(-3.0, summary?.deltaKg ?: 0.0, 0.001)
        assertEquals(12, summary?.days ?: -1)
    }

    @Test
    fun `один замер не даёт изменения`() {
        assertNull(weightChangeSummary(listOf(weight(1, today, 80.0)), today))
        assertNull(weightChangeSummary(emptyList(), today))
    }

    @Test
    fun `порядок записей не важен`() {
        val summary = weightChangeSummary(
            listOf(
                weight(2, today.minusDays(5), 79.0),
                weight(1, today.minusDays(12), 80.0),
                weight(3, today, 77.0),
            ),
            today,
        )

        assertEquals(12, summary?.days ?: -1)
    }

    @Test
    fun `подпись склоняет дни`() {
        assertEquals("за 1 день", weightChangeCaption(1))
        assertEquals("за 12 дней", weightChangeCaption(12))
        assertEquals("за 21 день", weightChangeCaption(21))
        assertEquals("за 30 дней", weightChangeCaption(30))
        assertNull(weightChangeCaption(null))
    }
}
