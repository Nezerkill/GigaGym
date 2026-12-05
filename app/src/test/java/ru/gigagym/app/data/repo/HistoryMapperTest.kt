package ru.gigagym.app.data.repo

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.domain.model.WorkSet

class HistoryMapperTest {

    @Test
    fun `timed exercise summary uses seconds instead of kilograms`() {
        val summary = HistoryMapper.summary(
            sets = listOf(
                WorkSet(weightKg = 0.0, reps = 0, durationSeconds = 30),
                WorkSet(weightKg = 0.0, reps = 0, durationSeconds = 45),
            ),
        )

        assertEquals("30, 45 с", summary)
    }

    @Test
    fun `summary never interprets reps as seconds outside mapping boundary`() {
        assertEquals(
            "30 повт.",
            HistoryMapper.summary(listOf(WorkSet(weightKg = 0.0, reps = 30, isTimed = true))),
        )
    }

    @Test
    fun `секунды и метры маппятся отдельно и форматируются с верной единицей`() {
        val session = session(
            set(id = 1, exerciseId = 20, weightKg = 18.0, reps = 0).copy(durationSeconds = 30),
            set(id = 2, exerciseId = 20, weightKg = 20.0, reps = 0).copy(distanceMeters = 20.0),
        )

        val mapped = HistoryMapper.toDomain(session, timedExerciseIds = setOf(20L)).sets

        assertEquals(30, mapped[0].durationSeconds)
        assertEquals(null, mapped[0].distanceMeters)
        assertEquals(null, mapped[1].durationSeconds)
        assertEquals(20.0, mapped[1].distanceMeters!!, 0.001)
        assertEquals("30 с", HistoryMapper.summary(mapped.take(1)))
        assertEquals("20 м", HistoryMapper.summary(mapped.drop(1)))
    }

    @Test
    fun `legacy timed set reps interpret as seconds only during mapping`() {
        val legacy = session(set(id = 1, exerciseId = 20, weightKg = 0.0, reps = 45))

        val mapped = HistoryMapper.toDomain(legacy, timedExerciseIds = setOf(20L)).sets.single()

        assertEquals(0, mapped.reps)
        assertEquals(45, mapped.durationSeconds)
    }

    @Test
    fun `history set formatter labels distance and time distinctly`() {
        assertEquals(
            "20 м",
            HistoryMapper.formatSet(HistoryMapper.toWorkSet(
                set(id = 1, exerciseId = 20, weightKg = 0.0, reps = 0).copy(distanceMeters = 20.0),
                timed = true,
            )),
        )
        assertEquals(
            "30 с",
            HistoryMapper.formatSet(HistoryMapper.toWorkSet(
                set(id = 2, exerciseId = 20, weightKg = 0.0, reps = 0).copy(durationSeconds = 30),
                timed = true,
            )),
        )
    }

    @Test
    fun `summary keeps mixed seconds and meters visible`() {
        val sets = listOf(
            WorkSet(20.0, 0, durationSeconds = 30),
            WorkSet(20.0, 0, distanceMeters = 25.0),
        )

        assertEquals("30 с, 25 м", HistoryMapper.summary(sets))
    }

    @Test
    fun `weighted exercise summary continues to show kilograms`() {
        val summary = HistoryMapper.summary(
            sets = listOf(WorkSet(weightKg = 50.0, reps = 8)),
        )

        assertEquals("50 кг × 8", summary)
    }

    @Test
    fun `timed sets do not add to session volume`() {
        val session = session(
            set(id = 1, exerciseId = 10, weightKg = 100.0, reps = 10),
            set(id = 2, exerciseId = 20, weightKg = 18.0, reps = 30),
            set(id = 3, exerciseId = 20, weightKg = 20.0, reps = 20),
        )

        val result = HistoryMapper.toDomain(session, timedExerciseIds = setOf(20L))

        assertEquals(listOf(false, true, true), result.sets.map { it.isTimed })
        assertEquals(1000.0, result.totalVolumeKg, 0.001)
    }

    @Test
    fun `timed exercise history has zero volume`() {
        val sessions = listOf(session(set(id = 1, exerciseId = 20, weightKg = 18.0, reps = 30)))
        val history = HistoryMapper.byExercise(sessions, timedExerciseIds = setOf(20L))

        assertEquals(0.0, history.getValue(20L).single().totalVolumeKg, 0.001)
    }

    private fun session(vararg sets: SetLogEntity) = SessionWithData(
        session = SessionEntity(id = 1, startedAt = 0, title = "Тренировка"),
        sessionExercises = emptyList(),
        sets = sets.toList(),
    )

    private fun set(id: Long, exerciseId: Long, weightKg: Double, reps: Int) = SetLogEntity(
        id = id,
        sessionId = 1,
        exerciseId = exerciseId,
        setNumber = id.toInt(),
        weightKg = weightKg,
        reps = reps,
        loggedAt = 0,
    )
}
