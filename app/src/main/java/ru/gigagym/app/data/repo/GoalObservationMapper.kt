package ru.gigagym.app.data.repo

import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import ru.gigagym.app.data.db.entity.CardioLogEntity
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.domain.Metrics
import ru.gigagym.app.domain.goals.BodyMeasurementMapper
import ru.gigagym.app.domain.goals.GoalObservation
import java.time.Instant
import java.time.ZoneId

/**
 * Adapts the application's source records to one criterion's chronological series.
 * Keeping mapping here makes unit choice and session grouping independent from Compose.
 */
object GoalObservationMapper {
    fun toObservations(
        criterion: GoalCriterionEntity,
        @Suppress("UNUSED_PARAMETER") startEpochDay: Long,
        sessions: List<SessionWithData> = emptyList(),
        exercises: List<ExerciseEntity> = emptyList(),
        bodyWeights: List<BodyWeightEntity> = emptyList(),
        cardio: List<CardioLogEntity> = emptyList(),
        measurements: List<BodyMeasurementEntity> = emptyList(),
        tests: List<GoalTestEntity> = emptyList(),
    ): List<GoalObservation> {
        // Intentionally keep the pre-start rows: the calculator chooses the closest
        // baseline on or before the goal's start date.
        val observations = when (criterion.type) {
            "EXERCISE" -> exerciseObservations(criterion, sessions, exercises)
            "EXERCISE_E1RM" -> e1rmObservations(criterion, sessions, exercises)
            "BODY_WEIGHT" -> bodyWeights.map { GoalObservation(it.epochDay.toInt(), it.kg) }
            "BODY_MEASUREMENT" -> BodyMeasurementMapper.toObservations(measurements, criterion.metricKey)
            "CARDIO" -> cardio.mapNotNull { row ->
                val value = when (criterion.metricKey) {
                    "distance" -> when (criterion.unit) {
                        "KM" -> row.distanceKm.takeIf { it > 0.0 }
                        "METERS" -> (row.distanceKm * 1000.0).takeIf { it > 0.0 }
                        else -> null
                    }
                    "duration" -> when (criterion.unit) {
                        "MINUTES" -> (row.durationSec / 60.0).takeIf { it > 0 }
                        "SECONDS" -> row.durationSec.takeIf { it > 0 }?.toDouble()
                        else -> null
                    }
                    "pace" -> if (criterion.unit == "MINUTES_PER_KM" && row.distanceKm > 0.0 && row.durationSec > 0) {
                        row.durationSec / 60.0 / row.distanceKm
                    } else null
                    else -> null
                }
                value?.let { GoalObservation(row.epochDay.toInt(), it) }
            }
            "MANUAL_TEST" -> tests
                .filter { it.criterionId == criterion.id }
                .sortedWith(compareBy<GoalTestEntity> { it.epochDay }.thenBy { it.id })
                .map { GoalObservation(it.epochDay.toInt(), it.value) }
            else -> emptyList()
        }
        return observations.sortedBy { it.epochDay }
    }

    private fun exerciseObservations(
        criterion: GoalCriterionEntity,
        sessions: List<SessionWithData>,
        exercises: List<ExerciseEntity>,
    ): List<GoalObservation> {
        val exerciseId = criterion.exerciseId ?: return emptyList()
        val exercise = exercises.firstOrNull { it.id == exerciseId } ?: return emptyList()
        val expectedMode = when (criterion.metricKey) {
            "REPS" -> if (exercise.isTimed) return emptyList() else "REPS"
            "SECONDS" -> if (!exercise.isTimed) return emptyList() else "SECONDS"
            "METERS" -> if (!exercise.distanceCapable) return emptyList() else "METERS"
            else -> return emptyList()
        }
        return sessions.asSequence()
            .filter { it.session.finishedAt != null }
            .sortedBy { it.session.startedAt }
            .mapNotNull { session ->
                val rows = session.workingSets.filter { row ->
                    row.exerciseId == exerciseId && quantity(row, expectedMode) != null
                }
                if (rows.isEmpty()) return@mapNotNull null
                val atTarget = criterion.targetWeightKg?.let { target ->
                    rows.filter { it.weightKg >= target }
                } ?: rows
                val counted = if (atTarget.isNotEmpty()) {
                    atTarget
                } else {
                    val maxWeight = rows.maxOf { it.weightKg }
                    rows.filter { it.weightKg >= maxWeight - 0.001 }
                }
                val targetSets = criterion.targetSets?.takeIf { it > 0 }
                val selected = if (targetSets != null && counted.size > targetSets) {
                    counted.sortedByDescending { quantity(it, expectedMode) ?: 0.0 }.take(targetSets)
                } else {
                    counted
                }
                val date = Instant.ofEpochMilli(session.session.startedAt)
                    .atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay().toInt()
                val quantities = selected.mapNotNull { quantity(it, expectedMode) }
                val quantity = (if (targetSets != null) quantities.minOrNull() else quantities.maxOrNull())
                    ?: return@mapNotNull null
                GoalObservation(
                    epochDay = date,
                    value = quantity,
                    weightKg = selected.minOfOrNull { it.weightKg },
                    quantity = quantity,
                    sets = selected.size,
                )
            }
            .toList()
    }

    private fun e1rmObservations(
        criterion: GoalCriterionEntity,
        sessions: List<SessionWithData>,
        exercises: List<ExerciseEntity>,
    ): List<GoalObservation> {
        val exerciseId = criterion.exerciseId ?: return emptyList()
        val exercise = exercises.firstOrNull { it.id == exerciseId } ?: return emptyList()
        if (exercise.isTimed) return emptyList()
        return sessions.asSequence()
            .filter { it.session.finishedAt != null }
            .sortedBy { it.session.startedAt }
            .mapNotNull { session ->
                val best = session.workingSets.asSequence()
                    .filter { it.exerciseId == exerciseId && it.durationSeconds == null && it.distanceMeters == null }
                    .filter { it.reps in 1..12 }
                    .map { Metrics.epley1Rm(it.weightKg, it.reps) }
                    .maxOrNull() ?: return@mapNotNull null
                val date = Instant.ofEpochMilli(session.session.startedAt)
                    .atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay().toInt()
                GoalObservation(epochDay = date, value = best)
            }
            .toList()
    }

    private fun quantity(row: ru.gigagym.app.data.db.entity.SetLogEntity, mode: String): Double? =
        when (mode) {
            "REPS" -> if (row.durationSeconds == null && row.distanceMeters == null) row.reps.toDouble() else null
            "SECONDS" -> if (row.distanceMeters == null) (row.durationSeconds ?: row.reps).toDouble() else null
            "METERS" -> row.distanceMeters
            else -> null
        }
}
