package ru.gigagym.app.domain.goals

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity

class BodyMeasurementMapperTest {
    @Test
    fun `maps selected measurement type in chronological order with centimeters`() {
        val measurements = listOf(
            BodyMeasurementEntity(epochDay = 12, type = "CHEST", centimeters = 101.5),
            BodyMeasurementEntity(epochDay = 10, type = "CHEST", centimeters = 100.0),
            BodyMeasurementEntity(epochDay = 11, type = "CHEST", centimeters = 100.5),
        )

        val result = BodyMeasurementMapper.toObservations(measurements, "CHEST")

        assertEquals(listOf(10, 11, 12), result.map { it.epochDay })
        assertEquals(listOf(100.0, 100.5, 101.5), result.map { it.value })
        assertEquals("100 см", GoalProgressCalculator.calculate(
            GoalCriterionSpec(
                id = 1, type = GoalCriterionType.BODY_MEASUREMENT,
                condition = GoalCondition.AT_LEAST, unit = GoalUnit.CM,
                targetValue = 110.0, startEpochDay = 9,
            ),
            result,
        ).points.first().currentLabel)
    }

    @Test
    fun `does not mix chest waist and arm observations`() {
        val measurements = listOf(
            BodyMeasurementEntity(epochDay = 10, type = "CHEST", centimeters = 100.0),
            BodyMeasurementEntity(epochDay = 11, type = "WAIST", centimeters = 80.0),
            BodyMeasurementEntity(epochDay = 12, type = "ARM", centimeters = 35.0),
        )

        assertEquals(
            listOf(GoalObservation(epochDay = 11, value = 80.0)),
            BodyMeasurementMapper.toObservations(measurements, "WAIST"),
        )
    }
}
