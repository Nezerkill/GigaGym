package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.domain.model.SessionResult
import ru.gigagym.app.domain.model.WorkSet
import java.time.LocalDate

class MetricsTest {

    private fun session(date: String, vararg sets: WorkSet) =
        SessionResult(sessionId = date.hashCode().toLong(), date = LocalDate.parse(date), sets = sets.toList())

    @Test
    fun `расчётный максимум по Эпли`() {
        assertEquals(100.0, Metrics.epley1Rm(100.0, 1), 0.001)
        assertEquals(116.67, Metrics.epley1Rm(100.0, 5), 0.01)
        assertEquals(133.33, Metrics.epley1Rm(100.0, 10), 0.01)
    }

    @Test
    fun `разминочные подходы не входят в объём`() {
        val sets = listOf(
            WorkSet(40.0, 10, null, isWarmup = true),
            WorkSet(100.0, 5, RirLevel.CLOSE),
            WorkSet(100.0, 5, RirLevel.CLOSE),
        )
        assertEquals(1000.0, Metrics.volumeKg(sets), 0.001)
    }

    @Test
    fun `нагрузка ACWR считает острое и хроническое окно`() {
        val today = LocalDate.parse("2026-12-07")
        // Четыре недели по одной тренировке 1000 кг: острая = 1000, хроническая = 1000.
        val sessions = (0..3).map {
            session(today.minusWeeks(it.toLong()).toString(), WorkSet(100.0, 10))
        }
        val load = Metrics.trainingLoad(sessions, today)!!

        assertEquals(1000.0, load.acuteKg, 0.001)
        assertEquals(1000.0, load.chronicWeeklyKg, 0.001)
        assertEquals(1.0, load.ratio!!, 0.001)
        assertEquals(LoadZone.OPTIMAL, load.zone)
    }

    @Test
    fun `резкий рост объёма попадает в зону риска`() {
        val today = LocalDate.parse("2026-12-07")
        val sessions = listOf(
            session(today.minusDays(21).toString(), WorkSet(100.0, 10)),
            session(today.minusDays(14).toString(), WorkSet(100.0, 10)),
            session(today.minusDays(7).toString(), WorkSet(100.0, 10)),
            session(today.toString(), WorkSet(300.0, 10)),
        )
        val load = Metrics.trainingLoad(sessions, today)!!

        assertTrue(load.ratio!! > 1.5)
        assertEquals(LoadZone.HIGH, load.zone)
    }

    @Test
    fun `без тренировок нагрузки нет`() {
        assertNull(Metrics.trainingLoad(emptyList(), LocalDate.parse("2026-12-07")))
    }

    @Test
    fun `две тренировки не дают зону риска`() {
        val today = LocalDate.parse("2026-12-07")
        val sessions = listOf(
            session(today.minusDays(1).toString(), WorkSet(100.0, 10)),
            session(today.toString(), WorkSet(100.0, 10)),
        )
        val load = Metrics.trainingLoad(sessions, today)!!

        assertNull(load.ratio)
        assertNull(load.zone)
        assertNull(load.monotony)
    }

    @Test
    fun `подходы на время не входят в тоннаж`() {
        val sets = listOf(
            WorkSet(100.0, 10, RirLevel.CLOSE),
            WorkSet(18.0, 30, RirLevel.WITH_RESERVE, isTimed = true),
            WorkSet(20.0, 20, RirLevel.WITH_RESERVE, isTimed = true),
        )
        val session = session("2025-12-02", *sets.toTypedArray())

        assertEquals(1000.0, Metrics.volumeKg(sets), 0.001)
        assertEquals(1000.0, session.totalVolumeKg, 0.001)
        val week = Metrics.weeklyVolume(listOf(session), weeksBack = 1, today = LocalDate.parse("2025-12-03")).last()
        assertEquals(1000.0, week.volumeKg, 0.001)
    }

    @Test
    fun `секунды и метры не считаются повторениями в объёме и E1RM`() {
        val sets = listOf(
            WorkSet(18.0, 0, RirLevel.WITH_RESERVE, durationSeconds = 30),
            WorkSet(20.0, 0, RirLevel.WITH_RESERVE, distanceMeters = 20.0),
            WorkSet(100.0, 5, RirLevel.CLOSE),
        )

        assertEquals(500.0, Metrics.volumeKg(sets), 0.001)
        assertEquals(116.67, Metrics.bestE1rm(sets)!!, 0.01)
    }

    @Test
    fun `метровые подходы не создают рекорды повторов или E1RM`() {
        val history = listOf(
            session("2025-12-02", WorkSet(20.0, 0, distanceMeters = 30.0)),
        )

        assertNull(Metrics.exerciseRecord(7, history))
        assertNull(Metrics.bestE1rm(history.single().sets))
    }

    @Test
    fun `рекорд упражнения берёт лучший вес и лучший расчётный максимум`() {
        val history = listOf(
            session("2025-11-25", WorkSet(100.0, 5, RirLevel.CLOSE)),
            session("2025-12-02", WorkSet(105.0, 3, RirLevel.FAILURE)),
        )
        val record = Metrics.exerciseRecord(7, history)!!
        assertEquals(105.0, record.bestWeightKg, 0.001)
        // 100×5 даёт расчётный максимум выше, чем 105×3, — рекорд по Эпли остаётся за первым днём.
        assertEquals(116.67, record.bestE1rmKg, 0.01)
        assertEquals(LocalDate.parse("2025-11-25"), record.achievedOn)
    }

    @Test
    fun `история без подходов не даёт рекорда`() {
        assertNull(Metrics.exerciseRecord(7, emptyList()))
    }

    @Test
    fun `рекорд упражнения игнорирует подходы без повторов`() {
        val history = listOf(
            session(
                "2025-12-02",
                WorkSet(100.0, 0, RirLevel.WITH_RESERVE),
                WorkSet(50.0, 5, RirLevel.CLOSE),
            ),
        )

        val record = Metrics.exerciseRecord(7, history)!!

        assertEquals(50.0, record.bestWeightKg, 0.001)
        assertEquals(5, record.bestReps)
    }

    @Test
    fun `упражнение на время не создаёт рекорд в килограммах`() {
        val history = listOf(session("2025-12-02", WorkSet(0.0, 60, RirLevel.WITH_RESERVE)))

        assertNull(Metrics.exerciseRecord(7, history, isTimed = true))
    }

    @Test
    fun `серия недель считается включая текущую`() {
        val sessions = listOf(
            session("2025-12-02", WorkSet(50.0, 10, RirLevel.CLOSE)),
            session("2025-11-25", WorkSet(50.0, 10, RirLevel.CLOSE)),
            session("2025-11-18", WorkSet(50.0, 10, RirLevel.CLOSE)),
        )
        assertEquals(3, Metrics.trainingStreakWeeks(sessions, LocalDate.parse("2025-12-03")))
    }

    @Test
    fun `пропущенная неделя прерывает серию`() {
        val sessions = listOf(
            session("2025-12-02", WorkSet(50.0, 10, RirLevel.CLOSE)),
            session("2025-11-18", WorkSet(50.0, 10, RirLevel.CLOSE)),
        )
        assertEquals(1, Metrics.trainingStreakWeeks(sessions, LocalDate.parse("2025-12-03")))
    }

    @Test
    fun `недельный объём раскладывается по неделям`() {
        val sessions = listOf(
            session("2025-12-02", WorkSet(100.0, 5, RirLevel.CLOSE)),
            session("2025-12-04", WorkSet(100.0, 5, RirLevel.CLOSE)),
        )
        val weeks = Metrics.weeklyVolume(sessions, weeksBack = 4, today = LocalDate.parse("2025-12-06"))
        val current = weeks.last()
        assertEquals(1000.0, current.volumeKg, 0.001)
        assertEquals(2, current.sessions)
        assertTrue(weeks.size == 4)
    }

    @Test
    fun `темп считается из дистанции и времени`() {
        val pace = Metrics.paceMinPerKm(5.0, 1500)!!
        assertEquals(5.0, pace, 0.001)
        assertNull(Metrics.paceMinPerKm(0.0, 1500))
    }

    @Test
    fun `длительность тренировки в минутах`() {
        val start = 1_000_000L
        val finish = start + 62 * 60_000L
        assertEquals(62, Metrics.sessionDurationMinutes(start, finish))
        assertEquals(0, Metrics.sessionDurationMinutes(start, null))
    }
}
