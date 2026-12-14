package ru.gigagym.app.domain.goals

import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.model.BodyMeasurementType

/** Converts one measurement type into its own chronological criterion series. */
object BodyMeasurementMapper {
    private val supportedTypes = BodyMeasurementType.codes

    fun toObservations(
        measurements: List<BodyMeasurementEntity>,
        type: String,
    ): List<GoalObservation> {
        if (type !in supportedTypes) return emptyList()
        return measurements.asSequence()
            .filter { it.type == type }
            .sortedBy { it.epochDay }
            .map { GoalObservation(epochDay = it.epochDay.toInt(), value = it.centimeters) }
            .toList()
    }
}
