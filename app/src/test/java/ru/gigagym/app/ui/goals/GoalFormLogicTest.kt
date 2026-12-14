package ru.gigagym.app.ui.goals

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.db.entity.GoalEntity

class GoalFormLogicTest {
    private fun criterion(
        type: String,
        metricKey: String,
        condition: String = "AT_LEAST",
        target: String = "10",
        max: String = "",
        exerciseId: Long? = null,
        weight: String = "",
        quantity: String = "",
        sets: String = "",
        unit: String = "COUNT",
    ) = GoalCriterionDraft(
        type = type,
        metricKey = metricKey,
        condition = condition,
        unit = unit,
        exerciseId = exerciseId,
        targetValue = target,
        targetValueMax = max,
        targetWeightKg = weight,
        targetQuantity = quantity,
        targetSets = sets,
    )

    private fun form(vararg criteria: GoalCriterionDraft) = GoalFormDraft(
        title = "Моя цель",
        description = "",
        startEpochDay = 100,
        deadlineEpochDay = null,
        note = "",
        aggregation = "AVERAGE",
        remindersEnabled = true,
        reminderIntervalDays = "14",
        criteria = criteria.toList(),
    )

    @Test
    fun rejectsBlankTitleAndEmptyCriteria() {
        assertEquals("Введите название цели.", GoalFormLogic.validate(form().copy(title = "  ")))
        assertEquals("Добавьте хотя бы один критерий.", GoalFormLogic.validate(form()))
    }

    @Test
    fun validatesDeadlineAndReminderInterval() {
        assertEquals(
            "Срок не может быть раньше даты начала.",
            GoalFormLogic.validate(form(criterion("MANUAL_TEST", "count")).copy(deadlineEpochDay = 99)),
        )
        assertEquals(
            "Интервал напоминаний должен быть больше нуля.",
            GoalFormLogic.validate(form(criterion("MANUAL_TEST", "count")).copy(reminderIntervalDays = "0")),
        )
        assertNull(
            GoalFormLogic.validate(
                form(criterion("MANUAL_TEST", "count")).copy(
                    remindersEnabled = false,
                    reminderIntervalDays = "",
                ),
            ),
        )
    }

    @Test
    fun validatesCriterionTypesTargetsAndExercises() {
        assertTrue(GoalFormLogic.validate(form(criterion("EXERCISE", "REPS", exerciseId = null, quantity = "10", weight = "20", sets = "3", unit = "REPS")))!!.contains("упражнение"))
        assertTrue(GoalFormLogic.validate(form(criterion("BODY_WEIGHT", "body_weight", target = "NaN", unit = "KG")))!!.contains("положительное"))
        assertTrue(GoalFormLogic.validate(form(criterion("CARDIO", "unknown", target = "5", unit = "KM")))!!.contains("показатель"))
        assertTrue(GoalFormLogic.validate(form(criterion("BODY_MEASUREMENT", "WAIST", condition = "RANGE", target = "80", max = "70", unit = "CM")))!!.contains("больше"))
        assertTrue(GoalFormLogic.validate(form(criterion("MANUAL_TEST", "count", target = "-1", unit = "COUNT")))!!.contains("положительное"))
    }

    @Test
    fun exerciseQuantityUnitMustMatchSelectedExerciseCapabilities() {
        val timedExercise = criterion("EXERCISE", "SECONDS", exerciseId = 7, quantity = "30", weight = "10", sets = "3", unit = "SECONDS")
            .copy(exerciseIsTimed = true)
        assertNull(GoalFormLogic.validate(form(timedExercise)))
        assertTrue(
            GoalFormLogic.validate(form(timedExercise.copy(metricKey = "METERS", unit = "METERS")))!!
                .contains("не поддерживает"),
        )
        val carry = timedExercise.copy(metricKey = "METERS", unit = "METERS", exerciseDistanceCapable = true)
        assertNull(GoalFormLogic.validate(form(carry)))
    }

    @Test
    fun mapsEveryCriterionTypeToEntityKeysAndUnits() {
        val drafts = listOf(
            criterion("EXERCISE", "REPS", exerciseId = 7, weight = "50", quantity = "8", sets = "3", unit = "REPS"),
            criterion("EXERCISE_E1RM", "e1rm", target = "90", exerciseId = 7, unit = "KG"),
            criterion("BODY_WEIGHT", "body_weight", target = "75", unit = "KG"),
            criterion("BODY_MEASUREMENT", "CHEST", target = "100", unit = "CM"),
            criterion("CARDIO", "distance", target = "5", unit = "KM"),
            criterion("MANUAL_TEST", "count", target = "20", unit = "COUNT"),
        )
        drafts.forEach { assertNull(GoalFormLogic.validate(form(it))) }
        val mapped = drafts.map { GoalFormLogic.toEntity(it, goalId = 11) }
        assertEquals(listOf("EXERCISE", "EXERCISE_E1RM", "BODY_WEIGHT", "BODY_MEASUREMENT", "CARDIO", "MANUAL_TEST"), mapped.map { it.type })
        assertEquals(listOf("REPS", "KG", "KG", "CM", "KM", "COUNT"), mapped.map { it.unit })
        assertEquals(listOf("REPS", "e1rm", "body_weight", "CHEST", "distance", "count"), mapped.map { it.metricKey })
    }

    @Test
    fun numericE1rmCriterionSupportsRangeConditions() {
        val e1rmRange = criterion(
            "EXERCISE_E1RM",
            "e1rm",
            condition = "RANGE",
            target = "90",
            max = "100",
            exerciseId = 7,
            unit = "KG",
        )
        assertNull(GoalFormLogic.validate(form(e1rmRange)))
    }

    @Test
    fun decimalCommaValuesConvertToPersistedNumbers() {
        val draft = criterion(
            "EXERCISE",
            "REPS",
            exerciseId = 7,
            weight = "12,5",
            quantity = "8,5",
            sets = "3",
            unit = "REPS",
        )
        assertNull(GoalFormLogic.validate(form(draft)))

        val entity = GoalFormLogic.toEntity(draft, goalId = 3)

        assertEquals(12.5, entity.targetWeightKg!!, 0.0)
        assertEquals(8.5, entity.targetQuantity!!, 0.0)

        val range = criterion(
            "MANUAL_TEST",
            "value",
            condition = "RANGE",
            target = "2,5",
            max = "4,75",
            unit = "COUNT",
        )
        val rangeEntity = GoalFormLogic.toEntity(range, goalId = 3)
        assertEquals(2.5, rangeEntity.targetValue!!, 0.0)
        assertEquals(4.75, rangeEntity.targetRangeMax!!, 0.0)
    }

    @Test
    fun activeGoalsSortByNearestFutureDeadlineThenTitleAndNoDeadlineLast() {
        val goals = listOf(
            GoalEntity(id = 1, title = "Без срока", description = "", startEpochDay = 1),
            GoalEntity(id = 2, title = "Позже", description = "", startEpochDay = 1, deadlineEpochDay = 130),
            GoalEntity(id = 3, title = "Скоро Б", description = "", startEpochDay = 1, deadlineEpochDay = 110),
            GoalEntity(id = 4, title = "Скоро А", description = "", startEpochDay = 1, deadlineEpochDay = 110),
            GoalEntity(id = 5, title = "Просрочена", description = "", startEpochDay = 1, deadlineEpochDay = 90),
        )
        assertEquals(listOf(4L, 3L, 2L, 1L, 5L), GoalFormLogic.sortActive(goals, todayEpochDay = 100).map { it.id })
        assertEquals(listOf(1L, 2L, 5L, 4L, 3L), GoalFormLogic.sortActive(goals, todayEpochDay = 200).map { it.id })
    }

    @Test
    fun archivedGoalsSortByAchievementDateDescendingThenTitle() {
        val goals = listOf(
            GoalEntity(id = 1, title = "Б", description = "", startEpochDay = 1, status = "ACHIEVED", achievedAtEpochDay = 9),
            GoalEntity(id = 2, title = "А", description = "", startEpochDay = 1, status = "DEFERRED", achievedAtEpochDay = 9),
            GoalEntity(id = 3, title = "Старая", description = "", startEpochDay = 1, status = "ACHIEVED", achievedAtEpochDay = 4),
        )
        assertEquals(listOf(2L, 1L, 3L), GoalFormLogic.sortArchived(goals).map { it.id })
    }

    @Test
    fun nearestDeadlineIgnoresExpiredAndArchivedGoals() {
        val goals = listOf(
            GoalEntity(id = 1, title = "expired", description = "", startEpochDay = 1, deadlineEpochDay = 99),
            GoalEntity(id = 2, title = "future", description = "", startEpochDay = 1, deadlineEpochDay = 103),
            GoalEntity(id = 3, title = "archived", description = "", startEpochDay = 1, status = "DEFERRED", deadlineEpochDay = 101),
        )
        assertEquals(103L, GoalFormLogic.nearestDeadline(goals, 100))
        assertFalse(GoalFormLogic.sortActive(goals, 100).any { it.status == "DEFERRED" })
    }
}
