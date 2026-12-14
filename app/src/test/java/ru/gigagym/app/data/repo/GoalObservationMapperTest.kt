package ru.gigagym.app.data.repo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import ru.gigagym.app.data.db.entity.CardioLogEntity
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import java.time.LocalDate
import java.time.ZoneId

class GoalObservationMapperTest {
    private val exercise = ExerciseEntity(
        id = 7,
        name = "Тест",
        muscleGroup = MuscleGroup.CHEST,
        equipment = Equipment.BARBELL,
        weightStepKg = 2.5,
        repMin = 1,
        repMax = 12,
        restSeconds = 60,
        instructions = "",
    )

    private fun criterion(type: String, metric: String, unit: String, exerciseId: Long? = null) =
        GoalCriterionEntity(
            id = 1,
            goalId = 1,
            type = type,
            exerciseId = exerciseId,
            metricKey = metric,
            condition = "AT_LEAST",
            unit = unit,
            targetValue = 10.0,
            targetQuantity = 5.0,
            targetWeightKg = 50.0,
            targetSets = 2,
        )

    private fun session(
        id: Long,
        day: Int,
        completed: Boolean = true,
        vararg sets: SetLogEntity,
    ) = SessionWithData(
        session = SessionEntity(
            id = id,
            startedAt = LocalDate.ofEpochDay(day.toLong()).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            finishedAt = if (completed) 1L else null,
            title = "Тренировка",
        ),
        sessionExercises = emptyList(),
        sets = sets.toList(),
    )

    private fun set(
        id: Long,
        sessionId: Long,
        reps: Int = 5,
        weight: Double = 50.0,
        warmup: Boolean = false,
        completed: Boolean = true,
        seconds: Int? = null,
        meters: Double? = null,
    ) = SetLogEntity(
        id = id,
        sessionId = sessionId,
        exerciseId = 7,
        setNumber = id.toInt(),
        weightKg = weight,
        reps = reps,
        durationSeconds = seconds,
        distanceMeters = meters,
        isWarmup = warmup,
        isCompleted = completed,
        loggedAt = id,
    )

    @Test
    fun `exercise observations group matching completed working sets by session and exact unit`() {
        val sessions = listOf(
            session(2, 20, sets = arrayOf(
                set(1, 2, reps = 8),
                set(2, 2, reps = 6),
                set(3, 2, reps = 99, warmup = true),
                set(4, 2, reps = 99, completed = false),
                set(5, 2, reps = 99).copy(exerciseId = 8),
            )),
            session(3, 21, sets = arrayOf(set(6, 3, reps = 4))),
            session(1, 10, false, set(6, 1)),
        )
        val reps = GoalObservationMapper.toObservations(
            criterion("EXERCISE", "REPS", "REPS", 7), 0, sessions, listOf(exercise),
        )
        assertEquals(2, reps.size)
        assertEquals(listOf(20, 21), reps.map { it.epochDay })
        assertEquals(6.0, reps.first().quantity!!, 0.0)
        assertEquals(2, reps.first().sets)
        assertEquals(50.0, reps.first().weightKg!!, 0.0)
        assertEquals(4.0, reps.last().quantity!!, 0.0)

        val seconds = GoalObservationMapper.toObservations(
            criterion("EXERCISE", "SECONDS", "SECONDS", 7),
            0,
            listOf(session(3, 21, sets = arrayOf(set(7, 3, reps = 30, seconds = 45)))),
            listOf(exercise),
        )
        assertEquals(0, seconds.size)
    }

    @Test
    fun `legacy timed rows use reps only for seconds and distance remains separate`() {
        val timed = exercise.copy(isTimed = true)
        val seconds = GoalObservationMapper.toObservations(
            criterion("EXERCISE", "SECONDS", "SECONDS", 7),
            0,
            listOf(session(1, 10, sets = arrayOf(set(1, 1, reps = 40)))),
            listOf(timed),
        )
        assertEquals(40.0, seconds.single().quantity!!, 0.0)
        val meters = GoalObservationMapper.toObservations(
            criterion("EXERCISE", "METERS", "METERS", 7),
            0,
            listOf(session(2, 11, sets = arrayOf(set(2, 2, reps = 40, meters = 125.0)))),
            listOf(timed.copy(distanceCapable = true)),
        )
        assertEquals(125.0, meters.single().quantity!!, 0.0)
        assertEquals(0, GoalObservationMapper.toObservations(
            criterion("EXERCISE", "SECONDS", "SECONDS", 7),
            0,
            listOf(session(2, 11, sets = arrayOf(set(3, 2, reps = 40, meters = 125.0)))),
            listOf(timed.copy(distanceCapable = true)),
        ).size)
    }

    @Test
    fun `e1rm includes rep boundaries and ignores warmups and invalid rep counts`() {
        val rows = listOf(1, 12, 13).mapIndexed { i, reps ->
            set(i.toLong() + 1, 1, reps = reps, weight = 60.0, warmup = i == 1)
        } + set(4, 1, reps = 12, weight = 80.0)
        val result = GoalObservationMapper.toObservations(
            criterion("EXERCISE_E1RM", "e1rm", "KG", 7),
            0,
            listOf(session(1, 12, sets = rows.toTypedArray())),
            listOf(exercise),
        )
        assertEquals(1, result.size)
        assertEquals(112.0, result.single().value, 0.0001)
    }

    @Test
    fun `e1rm shares the metrics formula so a single rep equals its weight`() {
        val result = GoalObservationMapper.toObservations(
            criterion("EXERCISE_E1RM", "e1rm", "KG", 7),
            0,
            listOf(session(1, 12, sets = arrayOf(set(1, 1, reps = 1, weight = 100.0)))),
            listOf(exercise),
        )
        assertEquals(100.0, result.single().value, 0.0)
    }

    @Test
    fun `e1rm ignores legacy timed exercise rows without explicit duration`() {
        val result = GoalObservationMapper.toObservations(
            criterion("EXERCISE_E1RM", "e1rm", "KG", 7),
            0,
            listOf(session(1, 12, sets = arrayOf(set(1, 1, reps = 12, weight = 100.0)))),
            exercises = listOf(exercise.copy(isTimed = true)),
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `metric sources are isolated chronological and cardio pace is minutes per km`() {
        val weight = GoalObservationMapper.toObservations(
            criterion("BODY_WEIGHT", "body_weight", "KG"),
            0,
            bodyWeights = listOf(BodyWeightEntity(epochDay = 8, kg = 80.0), BodyWeightEntity(epochDay = 2, kg = 82.0)),
        )
        assertEquals(listOf(2, 8), weight.map { it.epochDay })
        val measurement = GoalObservationMapper.toObservations(
            criterion("BODY_MEASUREMENT", "WAIST", "CM"),
            0,
            measurements = listOf(
                BodyMeasurementEntity(epochDay = 2, type = "CHEST", centimeters = 100.0),
                BodyMeasurementEntity(epochDay = 3, type = "WAIST", centimeters = 80.0),
            ),
        )
        assertEquals(listOf(80.0), measurement.map { it.value })
        val pace = GoalObservationMapper.toObservations(
            criterion("CARDIO", "pace", "MINUTES_PER_KM"),
            0,
            cardio = listOf(
                CardioLogEntity(epochDay = 2, distanceKm = 5.0, durationSec = 1500),
                CardioLogEntity(epochDay = 3, distanceKm = 0.0, durationSec = 1500),
            ),
        )
        assertEquals(listOf(5.0), pace.map { it.value })
        assertTrue(pace.single().epochDay == 2)

        val distance = GoalObservationMapper.toObservations(
            criterion("CARDIO", "distance", "METERS"),
            0,
            cardio = listOf(CardioLogEntity(epochDay = 4, distanceKm = 2.5, durationSec = 100)),
        )
        assertEquals(2500.0, distance.single().value, 0.0)
        val distanceKm = GoalObservationMapper.toObservations(
            criterion("CARDIO", "distance", "KM"),
            0,
            cardio = listOf(CardioLogEntity(epochDay = 4, distanceKm = 2.5, durationSec = 100)),
        )
        assertEquals(2.5, distanceKm.single().value, 0.0)
        val duration = GoalObservationMapper.toObservations(
            criterion("CARDIO", "duration", "SECONDS"),
            0,
            cardio = listOf(CardioLogEntity(epochDay = 5, distanceKm = 2.0, durationSec = 600)),
        )
        assertEquals(600.0, duration.single().value, 0.0)
        val durationMinutes = GoalObservationMapper.toObservations(
            criterion("CARDIO", "duration", "MINUTES"),
            0,
            cardio = listOf(CardioLogEntity(epochDay = 5, distanceKm = 2.0, durationSec = 600)),
        )
        assertEquals(10.0, durationMinutes.single().value, 0.0)
        assertTrue(
            GoalObservationMapper.toObservations(
                criterion("CARDIO", "distance", "SECONDS"),
                0,
                cardio = listOf(CardioLogEntity(epochDay = 5, distanceKm = 2.0, durationSec = 600)),
            ).isEmpty(),
        )
        assertTrue(
            GoalObservationMapper.toObservations(
                criterion("CARDIO", "pace", "KM"),
                0,
                cardio = listOf(CardioLogEntity(epochDay = 5, distanceKm = 2.0, durationSec = 600)),
            ).isEmpty(),
        )
    }

    @Test
    fun `manual test series is chronological for history`() {
        val result = GoalObservationMapper.toObservations(
            criterion("MANUAL_TEST", "count", "COUNT"),
            0,
            tests = listOf(
                GoalTestEntity(criterionId = 1, epochDay = 9, value = 4.0),
                GoalTestEntity(criterionId = 1, epochDay = 3, value = 2.0),
            ),
        )
        assertEquals(listOf(3, 9), result.map { it.epochDay })
    }

    @Test
    fun `exercise observations use best targetSets sets and reflect sub-target weight progress`() {
        val target = criterion("EXERCISE", "REPS", "REPS", 7).copy(
            targetWeightKg = 80.0,
            targetQuantity = 10.0,
            targetSets = 3,
        )
        val extraFatiguedSet = session(
            1, 20,
            sets = arrayOf(
                set(1, 1, reps = 10, weight = 80.0),
                set(2, 1, reps = 10, weight = 80.0),
                set(3, 1, reps = 10, weight = 80.0),
                set(4, 1, reps = 6, weight = 80.0),
            ),
        )
        val lighterWeight = session(
            2, 21,
            sets = arrayOf(
                set(5, 2, reps = 10, weight = 75.0),
                set(6, 2, reps = 10, weight = 75.0),
                set(7, 2, reps = 10, weight = 75.0),
            ),
        )

        val observations = GoalObservationMapper.toObservations(
            target,
            0,
            listOf(extraFatiguedSet, lighterWeight),
            listOf(exercise),
        )

        assertEquals(2, observations.size)
        assertEquals(10.0, observations[0].quantity!!, 0.001)
        assertEquals(3, observations[0].sets)
        assertEquals(75.0, observations[1].weightKg!!, 0.001)
        assertEquals(10.0, observations[1].quantity!!, 0.001)
    }
}
