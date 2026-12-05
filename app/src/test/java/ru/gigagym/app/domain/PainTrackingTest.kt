package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PainTrackingTest {

    @Test
    fun `зона повторяется в двух последних датах`() {
        val marks = listOf(
            PainMark(7, 100, PainZone.KNEE),
            PainMark(7, 103, PainZone.KNEE),
        )

        assertEquals(PainZone.KNEE, PainTracking.warningZone(marks))
    }

    @Test
    fun `две метки в один день не дают предупреждения`() {
        val marks = listOf(
            PainMark(7, 103, PainZone.KNEE),
            PainMark(7, 103, PainZone.SHOULDER),
        )

        assertNull(PainTracking.warningZone(marks))
    }

    @Test
    fun `разные зоны в последних датах не дают предупреждения`() {
        val marks = listOf(
            PainMark(7, 100, PainZone.KNEE),
            PainMark(7, 103, PainZone.SHOULDER),
        )

        assertNull(PainTracking.warningZone(marks))
    }

    @Test
    fun `давняя метка не считается если между ней и последней есть другая дата`() {
        val marks = listOf(
            PainMark(7, 100, PainZone.KNEE),
            PainMark(7, 103, PainZone.SHOULDER),
            PainMark(7, 106, PainZone.KNEE),
        )

        assertNull(PainTracking.warningZone(marks))
    }
}
