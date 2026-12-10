package ru.gigagym.app.data.health

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

class HealthConnectDedupTest {

    private fun at(minute: Long): Instant = Instant.ofEpochSecond(minute * 60)

    private fun interval(startMinute: Long, endMinute: Long) =
        TimeInterval(at(startMinute), at(endMinute))

    @Test
    fun `перекрывающиеся записи телефона и часов считаются один раз`() {
        // Телефон: 00:00–07:00, часы: 00:30–07:30.
        val minutes = totalNonOverlappingMinutes(
            listOf(interval(0, 420), interval(30, 450)),
        )

        assertEquals(450, minutes)
    }

    @Test
    fun `вложенная запись не увеличивает итог`() {
        val minutes = totalNonOverlappingMinutes(
            listOf(interval(0, 480), interval(60, 300)),
        )

        assertEquals(480, minutes)
    }

    @Test
    fun `непересекающиеся отрезки суммируются`() {
        val minutes = totalNonOverlappingMinutes(
            listOf(interval(0, 60), interval(120, 180)),
        )

        assertEquals(120, minutes)
    }

    @Test
    fun `касающиеся отрезки сливаются без потери минуты`() {
        val minutes = totalNonOverlappingMinutes(
            listOf(interval(0, 60), interval(60, 120)),
        )

        assertEquals(120, minutes)
    }

    @Test
    fun `порядок записей не важен`() {
        val minutes = totalNonOverlappingMinutes(
            listOf(interval(300, 360), interval(0, 120), interval(60, 330)),
        )

        assertEquals(360, minutes)
    }

    @Test
    fun `пустые и вывернутые интервалы игнорируются`() {
        assertEquals(0, totalNonOverlappingMinutes(emptyList()))
        assertEquals(
            30,
            totalNonOverlappingMinutes(listOf(interval(10, 10), interval(20, 5), interval(0, 30))),
        )
    }
}
