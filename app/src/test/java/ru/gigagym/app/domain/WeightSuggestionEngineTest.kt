package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.model.Progression
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.domain.model.ExercisePlan
import ru.gigagym.app.domain.model.SessionResult
import ru.gigagym.app.domain.model.WorkSet
import java.time.LocalDate

class WeightSuggestionEngineTest {

    private val plan = ExercisePlan(
        exerciseId = 1,
        name = "Жим ногами",
        repMin = 8,
        repMax = 12,
        stepKg = 2.5,
        plannedSets = 3,
    )

    private fun session(
        id: Long,
        date: String,
        sets: List<WorkSet>,
    ) = SessionResult(id, LocalDate.parse(date), sets)

    private fun working(weight: Double, reps: Int, rir: RirLevel?) =
        WorkSet(weightKg = weight, reps = reps, rir = rir)

    @Test
    fun `без истории вес не предлагается`() {
        val result = WeightSuggestionEngine.suggest(plan, emptyList())
        assertEquals(SuggestionKind.FIRST_TIME, result.kind)
        assertNull(result.weightKg)
        assertTrue(result.advice.contains("8–12"))
    }

    @Test
    fun `верхняя граница и запас добавляют шаг`() {
        val history = listOf(
            session(
                1, "2025-12-01",
                listOf(
                    working(55.0, 12, RirLevel.WITH_RESERVE),
                    working(55.0, 12, RirLevel.WITH_RESERVE),
                    working(55.0, 12, RirLevel.CLOSE),
                ),
            ),
        )
        val result = WeightSuggestionEngine.suggest(plan, history)
        assertEquals(SuggestionKind.INCREASE, result.kind)
        assertEquals(57.5, result.weightKg!!, 0.001)
        assertTrue(result.reason.contains("55 кг"))
        assertTrue(result.reason.contains("12, 12, 12"))
        assertTrue(result.advice.contains("57,5"))
    }

    @Test
    fun `новый вес привязывается к имеющимся блинам`() {
        val history = listOf(
            session(
                1, "2025-12-01",
                listOf(
                    working(20.0, 12, RirLevel.WITH_RESERVE),
                    working(20.0, 12, RirLevel.WITH_RESERVE),
                    working(20.0, 12, RirLevel.WITH_RESERVE),
                ),
            ),
        )
        // Шаг упражнения 1,25 кг, но блины дают только шаг 2,5 кг от грифа 20 кг.
        val result = WeightSuggestionEngine.suggest(
            plan.copy(stepKg = 1.25),
            history,
            loadStepKg = 2.5,
            minWeightKg = 20.0,
        )

        assertEquals(SuggestionKind.INCREASE, result.kind)
        assertEquals(22.5, result.weightKg!!, 0.001)
        assertTrue(result.advice.contains("22,5"))
    }

    @Test
    fun `линейная прогрессия прибавляет шаг после выполненной тренировки`() {
        val history = listOf(
            session(
                1, "2025-12-01",
                listOf(
                    working(55.0, 8, RirLevel.CLOSE),
                    working(55.0, 8, RirLevel.CLOSE),
                    working(55.0, 8, RirLevel.CLOSE),
                ),
            ),
        )
        val result = WeightSuggestionEngine.suggest(
            plan.copy(progression = Progression.LINEAR),
            history,
        )
        assertEquals(SuggestionKind.INCREASE, result.kind)
        assertEquals(57.5, result.weightKg!!, 0.001)
    }

    @Test
    fun `фиксированная прогрессия не добавляет вес`() {
        val history = listOf(
            session(
                1, "2025-12-01",
                listOf(
                    working(55.0, 12, RirLevel.WITH_RESERVE),
                    working(55.0, 12, RirLevel.WITH_RESERVE),
                    working(55.0, 12, RirLevel.WITH_RESERVE),
                ),
            ),
        )
        val result = WeightSuggestionEngine.suggest(
            plan.copy(progression = Progression.FIXED),
            history,
        )
        assertEquals(SuggestionKind.HOLD, result.kind)
        assertEquals(55.0, result.weightKg!!, 0.001)
        assertTrue(result.advice.contains("фиксированный"))
    }

    @Test
    fun `двойная прогрессия не прибавляет вес без запаса на верхней границе`() {
        val history = listOf(
            session(
                1, "2025-12-01",
                listOf(
                    working(55.0, 8, RirLevel.CLOSE),
                    working(55.0, 8, RirLevel.CLOSE),
                    working(55.0, 8, RirLevel.CLOSE),
                ),
            ),
        )
        val result = WeightSuggestionEngine.suggest(plan, history)
        assertEquals(SuggestionKind.HOLD, result.kind)
    }

    @Test
    fun `причина перечисляет повторы всех подходов на рабочем весе`() {
        val history = listOf(
            session(
                1, "2025-12-01",
                listOf(
                    working(55.0, 8, RirLevel.FAILURE),
                    working(55.0, 6, RirLevel.FAILURE),
                    working(55.0, 5, RirLevel.FAILURE),
                ),
            ),
        )
        val result = WeightSuggestionEngine.suggest(plan, history)
        assertTrue(result.reason.contains("8, 6, 5"))
        assertTrue(result.reason.contains("до отказа"))
    }

    @Test
    fun `все подходы впритык оставляют тот же вес`() {
        val history = listOf(
            session(
                1, "2025-12-01",
                listOf(
                    working(55.0, 12, RirLevel.CLOSE),
                    working(55.0, 11, RirLevel.CLOSE),
                    working(55.0, 10, RirLevel.FAILURE),
                ),
            ),
        )
        val result = WeightSuggestionEngine.suggest(plan, history)
        assertEquals(SuggestionKind.HOLD, result.kind)
        assertEquals(55.0, result.weightKg!!, 0.001)
    }

    @Test
    fun `два провала нижней границы снижают вес на шаг`() {
        val history = listOf(
            session(2, "2025-12-01", listOf(working(55.0, 6, RirLevel.FAILURE), working(55.0, 5, RirLevel.FAILURE))),
            session(1, "2025-11-28", listOf(working(55.0, 7, RirLevel.FAILURE), working(55.0, 6, RirLevel.FAILURE))),
        )
        val result = WeightSuggestionEngine.suggest(plan, history)
        assertEquals(SuggestionKind.DECREASE, result.kind)
        assertEquals(52.5, result.weightKg!!, 0.001)
        assertTrue(result.reason.contains("Два раза подряд"))
    }

    @Test
    fun `один провал не снижает вес`() {
        val history = listOf(
            session(2, "2025-12-01", listOf(working(55.0, 7, RirLevel.FAILURE), working(55.0, 9, RirLevel.CLOSE))),
            session(1, "2025-11-28", listOf(working(55.0, 12, RirLevel.CLOSE), working(55.0, 12, RirLevel.CLOSE))),
        )
        val result = WeightSuggestionEngine.suggest(plan, history)
        assertEquals(SuggestionKind.HOLD, result.kind)
        assertEquals(55.0, result.weightKg!!, 0.001)
    }

    @Test
    fun `разминочные подходы не влияют на подсказку`() {
        val history = listOf(
            session(
                1, "2025-12-01",
                listOf(
                    WorkSet(20.0, 15, null, isWarmup = true, setNumber = 1),
                    working(55.0, 12, RirLevel.WITH_RESERVE),
                    working(55.0, 12, RirLevel.WITH_RESERVE),
                ),
            ),
        )
        val result = WeightSuggestionEngine.suggest(plan, history)
        assertEquals(57.5, result.weightKg!!, 0.001)
        assertEquals(2, result.lastSets)
    }

    @Test
    fun `история сортируется по дате, а не по порядку в списке`() {
        val history = listOf(
            session(1, "2025-11-20", listOf(working(50.0, 12, RirLevel.WITH_RESERVE))),
            session(2, "2025-12-01", listOf(working(55.0, 12, RirLevel.WITH_RESERVE))),
        )
        val result = WeightSuggestionEngine.suggest(plan, history)
        assertEquals(57.5, result.weightKg!!, 0.001)
        assertEquals(LocalDate.parse("2025-12-01"), result.lastSessionDate)
    }

    @Test
    fun `разгрузка даёт вес 75 процентов и отдельную подсказку`() {
        val history = listOf(
            session(1, "2025-12-01", listOf(working(55.0, 12, RirLevel.WITH_RESERVE))),
        )
        val result = WeightSuggestionEngine.suggest(plan, history, deloadFactor = 0.75)
        assertEquals(42.5, result.weightKg!!, 0.001)
        assertTrue(result.advice.contains("Разгрузочная"))
    }

    @Test
    fun `упражнения на время считают секунды`() {
        val timedPlan = ExercisePlan(
            exerciseId = 2,
            name = "Планка",
            repMin = 45,
            repMax = 60,
            stepKg = 2.5,
            isTimed = true,
        )
        val history = listOf(
            session(
                1,
                "2025-12-01",
                listOf(
                    WorkSet(0.0, 0, RirLevel.WITH_RESERVE, durationSeconds = 60),
                    WorkSet(0.0, 0, RirLevel.WITH_RESERVE, durationSeconds = 60),
                ),
            ),
        )
        val result = WeightSuggestionEngine.suggest(timedPlan, history)
        assertTrue(result.reason.contains("60 с"))
        assertTrue("Подсказка на время не должна содержать вес", !result.reason.contains("кг"))
        assertEquals(0.0, result.weightKg!!, 0.001)
        assertTrue("При верхней границе нужно увеличить время", result.advice.contains("65 с"))
    }

    @Test
    fun `два провала на упражнении на время предлагают сократить секунды а не килограммы`() {
        val timedPlan = ExercisePlan(
            exerciseId = 2,
            name = "Планка",
            repMin = 45,
            repMax = 60,
            stepKg = 2.5,
            isTimed = true,
        )
        val history = listOf(
            session(2, "2025-12-02", listOf(WorkSet(0.0, 0, RirLevel.FAILURE, durationSeconds = 30))),
            session(1, "2025-12-01", listOf(WorkSet(0.0, 0, RirLevel.FAILURE, durationSeconds = 35))),
        )

        val result = WeightSuggestionEngine.suggest(timedPlan, history)

        assertEquals(SuggestionKind.DECREASE, result.kind)
        assertEquals(0.0, result.weightKg!!, 0.001)
        assertTrue(result.reason.contains("45 с"))
        assertTrue(result.advice.contains("45 с"))
        assertTrue(!result.advice.contains("кг"))
    }

    @Test
    fun `meter history is not used as seconds progression`() {
        val timedPlan = ExercisePlan(
            exerciseId = 2,
            name = "Прогулка фермера",
            repMin = 30,
            repMax = 40,
            stepKg = 2.5,
            isTimed = true,
        )
        val history = listOf(
            session(2, "2025-12-02", listOf(WorkSet(20.0, 0, distanceMeters = 80.0))),
            session(1, "2025-12-01", listOf(WorkSet(20.0, 0, durationSeconds = 35))),
        )

        val result = WeightSuggestionEngine.suggest(timedPlan, history)

        assertEquals(35, result.lastReps)
        assertEquals(20.0, result.weightKg!!, 0.001)
        assertTrue(result.reason.contains("35 с"))
        assertTrue(!result.reason.contains("80"))
    }

    @Test
    fun `прибавка веса не схлопывается в тот же вес после округления блинами`() {
        val history = listOf(
            session(
                1, "2025-12-01",
                listOf(
                    working(20.0, 12, RirLevel.WITH_RESERVE),
                    working(20.0, 12, RirLevel.WITH_RESERVE),
                ),
            ),
        )
        // Шаг упражнения 0,5 кг округлил бы 20,5 обратно к 20 кг.
        val result = WeightSuggestionEngine.suggest(
            plan.copy(stepKg = 0.5),
            history,
            loadStepKg = 2.5,
            minWeightKg = 20.0,
        )

        assertEquals(SuggestionKind.INCREASE, result.kind)
        assertEquals(22.5, result.weightKg!!, 0.001)
        assertTrue(result.advice.contains("22,5"))
    }

    @Test
    fun `верхняя граница без запаса не советует добирать уже взятые повторы`() {
        val history = listOf(
            session(1, "2025-12-01", listOf(working(55.0, 12, RirLevel.CLOSE))),
        )

        val result = WeightSuggestionEngine.suggest(plan, history)

        assertEquals(SuggestionKind.HOLD, result.kind)
        assertTrue(!result.advice.contains("добери"))
    }

    @Test
    fun `округление до шага не уводит вес в минус`() {
        assertEquals(0.0, WeightSuggestionEngine.roundToStep(0.5, 2.5), 0.001)
        assertEquals(52.5, WeightSuggestionEngine.roundToStep(52.6, 2.5), 0.001)
    }

    @Test
    fun `снижение веса гарантирует минимум один шаг блинов`() {
        val history = listOf(
            session(2, "2025-12-01", listOf(working(60.0, 5, RirLevel.FAILURE))),
            session(1, "2025-11-28", listOf(working(60.0, 6, RirLevel.FAILURE))),
        )

        val result = WeightSuggestionEngine.suggest(
            plan.copy(stepKg = 1.0),
            history,
            loadStepKg = 5.0,
            minWeightKg = 20.0,
        )

        assertEquals(SuggestionKind.DECREASE, result.kind)
        assertEquals(55.0, result.weightKg!!, 0.001)
    }
}
