package ru.gigagym.app.domain.goals

import org.junit.Assert.assertEquals
import org.junit.Test

class GoalProgressCalculatorTest {
    private fun spec(
        condition: GoalCondition = GoalCondition.AT_LEAST,
        target: Double = 100.0,
        max: Double? = null,
        start: Int = 10,
        weight: Double? = null,
        quantity: Double? = null,
        sets: Int? = null,
    ) = GoalCriterionSpec(
        id = 1, type = if (weight != null) GoalCriterionType.EXERCISE else GoalCriterionType.BODY_WEIGHT,
        condition = condition, unit = GoalUnit.KG, targetValue = target, targetValueMax = max,
        targetWeightKg = weight, targetQuantity = quantity, targetSets = sets, startEpochDay = start,
    )

    private fun observation(day: Int, value: Double, weight: Double? = null, quantity: Double? = null, sets: Int? = null) =
        GoalObservation(day, value, weight, quantity, sets)

    @Test fun `at least grows and caps at one hundred`() {
        val result = GoalProgressCalculator.calculate(spec(), listOf(observation(11, 50.0), observation(12, 150.0)))
        assertEquals(100, result.percent)
        assertEquals(listOf(50, 100), result.points.map { it.percent })
    }

    @Test fun `at most scores reduction from latest baseline`() {
        val result = GoalProgressCalculator.calculate(
            spec(GoalCondition.AT_MOST, 60.0),
            listOf(observation(8, 100.0), observation(10, 80.0), observation(11, 70.0)),
        )
        assertEquals(50, result.percent)
        assertEquals(10, result.points.first().epochDay)
        assertEquals("80 кг", result.points.first().currentLabel)
        assertEquals("70 кг", result.currentLabel)
    }

    @Test fun `labels show user facing units for ordinary and compound quantities`() {
        val seconds = spec().copy(unit = GoalUnit.SECONDS)
        val secondsResult = GoalProgressCalculator.calculate(seconds, listOf(observation(11, 30.0)))
        assertEquals("30 сек.", secondsResult.currentLabel)
        assertEquals("100 сек.", secondsResult.targetLabel)

        val compound = spec(weight = 100.0, quantity = 5.0).copy(unit = GoalUnit.MINUTES_PER_KM)
        val paceResult = GoalProgressCalculator.calculate(
            compound, listOf(observation(11, 0.0, weight = 100.0, quantity = 5.0)),
        )
        assertEquals("100 кг · 5 мин./км", paceResult.currentLabel)
        assertEquals("100 кг · 5 мин./км", paceResult.targetLabel)
    }

    @Test fun `meter quantity label is distinct from seconds`() {
        val criterion = spec(weight = 10.0, quantity = 20.0).copy(unit = GoalUnit.METERS)
        val result = GoalProgressCalculator.calculate(
            criterion, listOf(observation(11, 0.0, weight = 10.0, quantity = 20.0)),
        )
        assertEquals("10 кг · 20 м", result.currentLabel)
        assertEquals("10 кг · 20 м", result.targetLabel)
    }

    @Test fun `all units have concise Russian labels`() {
        val expected = mapOf(
            GoalUnit.REPS to "повт.",
            GoalUnit.SECONDS to "сек.",
            GoalUnit.METERS to "м",
            GoalUnit.KG to "кг",
            GoalUnit.CM to "см",
            GoalUnit.KM to "км",
            GoalUnit.MINUTES to "мин.",
            GoalUnit.MINUTES_PER_KM to "мин./км",
            GoalUnit.COUNT to "раз",
        )
        expected.forEach { (unit, label) ->
            val criterion = spec().copy(unit = unit)
            val result = GoalProgressCalculator.calculate(criterion, listOf(observation(11, 5.0)))
            assertEquals(label, result.currentLabel.substringAfter(' '))
            assertEquals(label, result.targetLabel.substringAfter(' '))
        }
    }

    @Test fun `compound set labels use Russian abbreviation`() {
        val criterion = spec(weight = 10.0, quantity = 5.0, sets = 3).copy(unit = GoalUnit.REPS)
        val result = GoalProgressCalculator.calculate(
            criterion, listOf(observation(11, 0.0, weight = 10.0, quantity = 5.0, sets = 3)),
        )
        assertEquals("10 кг · 5 повт. · 3 подх.", result.currentLabel)
        assertEquals("10 кг · 5 повт. · 3 подх.", result.targetLabel)
    }

    @Test fun `range is complete inside and progresses from baseline deviation`() {
        val criterion = spec(GoalCondition.RANGE, target = 60.0, max = 80.0)
        val result = GoalProgressCalculator.calculate(criterion, listOf(observation(9, 100.0), observation(11, 90.0)))
        assertEquals(50, result.percent)
        assertEquals(100, GoalProgressCalculator.calculate(criterion, listOf(observation(11, 70.0))).percent)
    }

    @Test fun `empty observations yield zero`() {
        assertEquals(0, GoalProgressCalculator.calculate(spec(), emptyList()).percent)
    }

    @Test fun `missing and zero baselines do not divide by zero`() {
        val atMost = spec(GoalCondition.AT_MOST, target = 10.0)
        assertEquals(0, GoalProgressCalculator.calculate(atMost, listOf(observation(11, 20.0))).percent)
        assertEquals(100, GoalProgressCalculator.calculate(atMost, listOf(observation(9, 0.0), observation(11, 0.0))).percent)
        val range = spec(GoalCondition.RANGE, target = 10.0, max = 20.0)
        assertEquals(50, GoalProgressCalculator.calculate(range, listOf(observation(9, 0.0), observation(11, 5.0))).percent)
    }

    @Test fun `unsatisfied at most criterion without baseline stays at zero`() {
        val criterion = spec(GoalCondition.AT_MOST, target = 10.0)
        assertEquals(0, GoalProgressCalculator.calculate(criterion, listOf(observation(11, 20.0))).percent)
    }

    @Test fun `manual test current progress uses latest test rather than best historical test`() {
        val criterion = spec(target = 10.0).copy(type = GoalCriterionType.MANUAL_TEST)
        val result = GoalProgressCalculator.calculate(
            criterion,
            listOf(observation(11, 9.0), observation(12, 5.0)),
        )
        assertEquals(50, result.percent)
        assertEquals("5 кг", result.currentLabel)
    }

    @Test fun `compound exercise scores all components from the same observation`() {
        val criterion = spec(weight = 100.0, quantity = 10.0, sets = 4)
        val result = GoalProgressCalculator.calculate(
            criterion,
            listOf(observation(11, 0.0, weight = 100.0, quantity = 5.0, sets = 4),
                observation(12, 0.0, weight = 50.0, quantity = 10.0, sets = 4)),
        )
        assertEquals(50, result.percent)
        assertEquals(12, result.points.last().epochDay)
    }

    @Test fun `near target stays below one hundred until target is actually reached`() {
        val criterion = spec(target = 200.0)
        assertEquals(99, GoalProgressCalculator.calculate(criterion, listOf(observation(11, 199.0))).percent)
        assertEquals(100, GoalProgressCalculator.calculate(criterion, listOf(observation(11, 200.0))).percent)
    }

    @Test fun `decimal labels use the shared Russian comma format`() {
        val result = GoalProgressCalculator.calculate(spec(target = 20.0), listOf(observation(11, 12.5)))
        assertEquals("12,5 кг", result.currentLabel)
        assertEquals("20 кг", result.targetLabel)
    }

    @Test fun `aggregation supports average and minimum`() {
        assertEquals(60, GoalProgressCalculator.aggregate(listOf(40, 80), GoalAggregation.AVERAGE))
        assertEquals(40, GoalProgressCalculator.aggregate(listOf(40, 80), GoalAggregation.MINIMUM))
        assertEquals(99, GoalProgressCalculator.aggregate(listOf(99, 100), GoalAggregation.AVERAGE))
    }
}
