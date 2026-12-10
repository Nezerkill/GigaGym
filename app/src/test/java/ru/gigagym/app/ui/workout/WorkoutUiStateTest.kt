package ru.gigagym.app.ui.workout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.domain.SuggestionKind
import ru.gigagym.app.domain.WeightSuggestion

class WorkoutUiStateTest {

    @Test
    fun `активная тренировка отображает legacy timed reps как секунды без изменения строки`() {
        val entity = SetLogEntity(
            id = 1,
            sessionId = 1,
            exerciseId = 9,
            setNumber = 1,
            weightKg = 0.0,
            reps = 45,
            loggedAt = 1000,
        )

        val ui = WorkSetUi.fromEntity(entity, timed = true)

        assertEquals(45, entity.reps)
        assertEquals(0, ui.reps)
        assertEquals(45, ui.durationSeconds)
        assertEquals("45 с", ui.quantityLabel())
    }

    private fun item(id: Long, planned: Int, skipped: Boolean) = WorkoutItemUi(
        sessionExerciseId = id,
        exercise = ExerciseEntity(
            id = id,
            name = "Упражнение $id",
            muscleGroup = MuscleGroup.CHEST,
            equipment = Equipment.BARBELL,
            weightStepKg = 2.5,
            repMin = 8,
            repMax = 12,
            restSeconds = 90,
            instructions = "",
        ),
        plannedSets = planned,
        repMin = 8,
        repMax = 12,
        note = "",
        sets = emptyList(),
        suggestion = WeightSuggestion(
            weightKg = null,
            kind = SuggestionKind.FIRST_TIME,
            reason = "",
            advice = "",
            targetReps = 8..12,
        ),
        lastSummary = null,
        restSeconds = 90,
        replacedFromName = null,
        startWeightKg = null,
        isSkipped = skipped,
    )

    @Test
    fun `пропущенное упражнение не входит в план подходов`() {
        val state = WorkoutUiState(
            items = listOf(
                item(1, planned = 3, skipped = false),
                item(2, planned = 4, skipped = true),
            ),
        )

        assertEquals(3, state.plannedSets)
    }

    @Test
    fun `пропущенное упражнение не считается завершённым`() {
        val skipped = item(1, planned = 0, skipped = true)
        val normal = item(2, planned = 0, skipped = false)

        assertEquals(false, skipped.isComplete)
        assertEquals(true, normal.isComplete)
    }

    @Test
    fun `пустая тренировка не считается завершаемой`() {
        val empty = WorkoutUiState(items = listOf(item(1, planned = 3, skipped = false)))
        assertFalse(empty.hasWorkingSets)

        val withSet = empty.copy(
            items = listOf(
                item(1, planned = 3, skipped = false).copy(
                    sets = listOf(
                        WorkSetUi(
                            id = 10,
                            weightKg = 40.0,
                            reps = 8,
                            rir = null,
                            isWarmup = false,
                            setNumber = 1,
                        ),
                    ),
                ),
            ),
        )
        assertTrue(withSet.hasWorkingSets)
    }

    @Test
    fun `вычитание отдыха не уходит ниже нуля`() {
        assertEquals(30, restAfterSubtract(60, 30))
        assertEquals(0, restAfterSubtract(30, 30))
        assertEquals(0, restAfterSubtract(10, 30))
    }
}
