package ru.gigagym.app.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.CardioLogEntity
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.reminder.GoalReminderSchedule
import ru.gigagym.app.data.reminder.GoalReminderScheduler
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.domain.goals.CriterionProgress
import ru.gigagym.app.domain.goals.GoalAggregation
import ru.gigagym.app.domain.goals.GoalCondition
import ru.gigagym.app.domain.goals.GoalCriterionSpec
import ru.gigagym.app.domain.goals.GoalCriterionType
import ru.gigagym.app.domain.goals.GoalProgressCalculator
import ru.gigagym.app.domain.goals.GoalUnit
import ru.gigagym.app.ui.goals.GoalDetailViewModel
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * End-to-end coverage over in-memory Room, the real repository, observation mapper
 * and progress calculator. It exercises the same source queries the production
 * combine uses instead of duplicating domain assertions from Task 7/9.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class GoalIntegrationTest {
    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: GymRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = GymRepository(db, AppSettings(context))
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun sourceWorkoutSetReactivatesExerciseGoalProgressThroughRepositoryFlow() = runBlocking {
        val startDay = 200L
        val exerciseId = repository.upsertExercise(
            exercise("Жим лёжа"),
        )
        val goalId = repository.saveGoalWithCriteria(
            GoalEntity(title = "Жим 60 кг на 8", description = "", startEpochDay = startDay),
            listOf(
                GoalCriterionEntity(
                    goalId = 0,
                    type = "EXERCISE",
                    exerciseId = exerciseId,
                    metricKey = "REPS",
                    condition = "AT_LEAST",
                    targetWeightKg = 60.0,
                    targetQuantity = 8.0,
                    targetSets = 2,
                    targetValue = 8.0,
                    unit = "REPS",
                ),
            ),
        )
        val exercises = listOf(repository.exerciseById(exerciseId)!!)
        val emissions = Channel<Int>(Channel.UNLIMITED)
        val collector = launch { exerciseProgressFlow(goalId, exercises).collect { emissions.send(it) } }
        try {
            assertEquals(0, awaitProgress(emissions, expected = 0))

            addFinishedSession(startDay + 1, exerciseId, 60.0 to 8, 60.0 to 8)

            assertEquals(100, awaitProgress(emissions, expected = 100))
            assertEquals(1, repository.sessions.first().count { it.session.finishedAt != null })
        } finally {
            collector.cancel()
        }
    }

    @Test
    fun achievingAllCriteriaArchivesOnceWithAchievementDateAndHistory() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        var observer: kotlinx.coroutines.Job? = null
        try {
            val today = LocalDate.now().toEpochDay()
            val goalId = repository.saveGoalWithCriteria(
                GoalEntity(title = "Десять подтягиваний", description = "", startEpochDay = today - 5),
                listOf(manualCriterion(target = 10.0)),
            )
            val criterionId = repository.goalWithCriteriaOnce(goalId)!!.criteria.single().id
            val viewModel = GoalDetailViewModel(repository, goalId, GoalReminderScheduler(context, repository))

            val loaded = CountDownLatch(1)
            val archived = CountDownLatch(1)
            observer = CoroutineScope(dispatcher).launch {
                viewModel.state.collect { state ->
                    if (!state.loading) loaded.countDown()
                    if (state.goal?.status == "ACHIEVED") archived.countDown()
                }
            }
            assertTrue("goal detail did not load", loaded.await(5, TimeUnit.SECONDS))

            repository.saveGoalTest(
                GoalTestEntity(criterionId = criterionId, epochDay = today, value = 10.0),
            )

            assertTrue("goal was not auto-archived", archived.await(5, TimeUnit.SECONDS))
            val goal = repository.goalWithCriteriaOnce(goalId)!!.goal
            assertEquals("ACHIEVED", goal.status)
            assertEquals(today, goal.achievedAtEpochDay)
            assertEquals(
                "an achieved goal must write exactly one history row",
                listOf("ACHIEVED"),
                repository.goalStatusHistory(goalId).map { it.status },
            )
        } finally {
            observer?.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun reactivationKeepsAchievementDateAndRestartsReminderBaseline() = runBlocking {
        val goalId = repository.saveGoal(GoalEntity(title = "Цель", description = "", startEpochDay = 100))
        val achievedDay = 150L

        assertTrue(repository.transitionGoalStatus(goalId, "ACHIEVED", achievedDay))
        val achieved = repository.goalWithCriteriaOnce(goalId)!!.goal
        assertEquals(achievedDay, achieved.achievedAtEpochDay)
        assertNull(nextReminder(achieved))

        val reactivationDay = 160L
        assertTrue(repository.transitionGoalStatus(goalId, "ACTIVE", reactivationDay))
        val reactivated = repository.goalWithCriteriaOnce(goalId)!!.goal

        assertEquals(achievedDay, reactivated.achievedAtEpochDay)
        assertEquals(reactivationDay, reactivated.lastReviewedEpochDay)
        assertEquals(reactivationDay + reactivated.reminderIntervalDays, nextReminder(reactivated))
        assertEquals(
            listOf("ACHIEVED", "ACTIVE"),
            repository.goalStatusHistory(goalId).map { it.status },
        )
    }

    @Test
    fun manualTestImmediatelyMovesProgressToLatestPostStartValue() = runBlocking {
        val startDay = 300L
        val goalId = repository.saveGoalWithCriteria(
            GoalEntity(title = "Тест", description = "", startEpochDay = startDay),
            listOf(manualCriterion(target = 10.0)),
        )
        val criterionId = repository.goalWithCriteriaOnce(goalId)!!.criteria.single().id

        repository.saveGoalTest(GoalTestEntity(criterionId = criterionId, epochDay = startDay + 1, value = 12.0))
        assertEquals(100, criterionProgress(goalId, criterionId).percent)

        repository.saveGoalTest(GoalTestEntity(criterionId = criterionId, epochDay = startDay + 2, value = 4.0))
        val latest = criterionProgress(goalId, criterionId)

        assertEquals("the latest test must win over the best result", 40, latest.percent)
        assertTrue("latest label should show 4, was ${latest.currentLabel}", latest.currentLabel.startsWith("4"))
    }

    @Test
    fun deferredAchievedAndDisabledGoalsHaveNoNextReminder() = runBlocking {
        val goalId = repository.saveGoal(GoalEntity(title = "Активная", description = "", startEpochDay = 10))
        val active = repository.goalWithCriteriaOnce(goalId)!!.goal
        assertNotNull(nextReminder(active))

        assertTrue(repository.transitionGoalStatus(goalId, "DEFERRED", 20))
        assertNull(nextReminder(repository.goalWithCriteriaOnce(goalId)!!.goal))

        assertTrue(repository.transitionGoalStatus(goalId, "ACTIVE", 21))
        assertTrue(repository.transitionGoalStatus(goalId, "ACHIEVED", 22))
        assertNull(nextReminder(repository.goalWithCriteriaOnce(goalId)!!.goal))

        val disabledId = repository.saveGoal(
            GoalEntity(title = "Без напоминаний", description = "", startEpochDay = 10, remindersEnabled = false),
        )
        assertNull(nextReminder(repository.goalWithCriteriaOnce(disabledId)!!.goal))
    }

    @Test
    fun bodyMeasurementAndCardioSourceChangesUpdateGoalProgress() = runBlocking {
        val startDay = 400L
        val measurementGoalId = repository.saveGoalWithCriteria(
            GoalEntity(title = "Талия", description = "", startEpochDay = startDay),
            listOf(
                GoalCriterionEntity(
                    goalId = 0,
                    type = "BODY_MEASUREMENT",
                    metricKey = "WAIST",
                    condition = "AT_MOST",
                    targetValue = 80.0,
                    unit = "CM",
                ),
            ),
        )
        val waistCriterionId = repository.goalWithCriteriaOnce(measurementGoalId)!!.criteria.single().id
        repository.upsertBodyMeasurement(BodyMeasurementEntity(epochDay = startDay - 10, type = "WAIST", centimeters = 90.0))
        repository.upsertBodyMeasurement(BodyMeasurementEntity(epochDay = startDay + 1, type = "WAIST", centimeters = 85.0))
        assertEquals(50, criterionProgress(measurementGoalId, waistCriterionId).percent)
        repository.upsertBodyMeasurement(BodyMeasurementEntity(epochDay = startDay + 2, type = "WAIST", centimeters = 78.0))
        assertEquals(100, criterionProgress(measurementGoalId, waistCriterionId).percent)

        val cardioGoalId = repository.saveGoalWithCriteria(
            GoalEntity(title = "Пять километров", description = "", startEpochDay = startDay),
            listOf(
                GoalCriterionEntity(
                    goalId = 0,
                    type = "CARDIO",
                    metricKey = "distance",
                    condition = "AT_LEAST",
                    targetValue = 5.0,
                    unit = "KM",
                ),
            ),
        )
        val cardioCriterionId = repository.goalWithCriteriaOnce(cardioGoalId)!!.criteria.single().id
        repository.upsertCardio(CardioLogEntity(epochDay = startDay - 3, distanceKm = 4.0, durationSec = 1200))
        repository.upsertCardio(CardioLogEntity(epochDay = startDay + 1, distanceKm = 2.5, durationSec = 900))
        assertEquals(50, criterionProgress(cardioGoalId, cardioCriterionId).percent)
        repository.upsertCardio(CardioLogEntity(epochDay = startDay + 2, distanceKm = 5.0, durationSec = 1800))
        assertEquals(100, criterionProgress(cardioGoalId, cardioCriterionId).percent)
    }

    private fun exercise(name: String) = ExerciseEntity(
        name = name,
        muscleGroup = MuscleGroup.CHEST,
        equipment = Equipment.BARBELL,
        weightStepKg = 2.5,
        repMin = 1,
        repMax = 12,
        restSeconds = 90,
        instructions = "",
    )

    private fun manualCriterion(target: Double) = GoalCriterionEntity(
        goalId = 0,
        type = "MANUAL_TEST",
        metricKey = "count",
        condition = "AT_LEAST",
        targetValue = target,
        unit = "COUNT",
    )

    private suspend fun addFinishedSession(day: Long, exerciseId: Long, vararg sets: Pair<Double, Int>): Long {
        val startedAt = LocalDate.ofEpochDay(day)
            .atTime(12, 0)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val sessionId = db.sessionDao().upsertSession(
            SessionEntity(startedAt = startedAt, title = "Тренировка"),
        )
        sets.forEachIndexed { index, (weight, reps) ->
            repository.logSet(
                sessionId = sessionId,
                sessionExerciseId = null,
                exerciseId = exerciseId,
                setNumber = index + 1,
                weightKg = weight,
                reps = reps,
                rir = null,
            )
        }
        repository.finishSession(sessionId)
        return sessionId
    }

    private fun exerciseProgressFlow(goalId: Long, exercises: List<ExerciseEntity>): Flow<Int> =
        combine(repository.goalsWithCriteria, repository.sessions) { goals, sessions ->
            val relation = goals.first { it.goal.id == goalId }
            val values = relation.criteria.map { criterion ->
                val observations = GoalObservationMapper.toObservations(
                    criterion = criterion,
                    startEpochDay = relation.goal.startEpochDay,
                    sessions = sessions,
                    exercises = exercises,
                )
                GoalProgressCalculator.calculate(criterion.toSpec(relation.goal.startEpochDay), observations).percent
            }
            GoalProgressCalculator.aggregate(
                values,
                runCatching { GoalAggregation.valueOf(relation.goal.progressAggregation) }
                    .getOrDefault(GoalAggregation.AVERAGE),
            )
        }

    private suspend fun criterionProgress(goalId: Long, criterionId: Long): CriterionProgress {
        val relation = requireNotNull(repository.goalWithCriteriaOnce(goalId)) { "goal $goalId is missing" }
        val criterion = relation.criteria.first { it.id == criterionId }
        val observations = GoalObservationMapper.toObservations(
            criterion = criterion,
            startEpochDay = relation.goal.startEpochDay,
            sessions = repository.sessions.first(),
            exercises = repository.exercisesOnce(),
            bodyWeights = repository.bodyWeights.first(),
            cardio = repository.cardio.first(),
            measurements = repository.measurements.first(),
            tests = repository.testsForCriterion(criterionId).first(),
        )
        return GoalProgressCalculator.calculate(criterion.toSpec(relation.goal.startEpochDay), observations)
    }

    private fun GoalCriterionEntity.toSpec(startEpochDay: Long): GoalCriterionSpec {
        val value = targetValue ?: targetQuantity ?: targetWeightKg
        requireNotNull(value) { "criterion $id has no target value" }
        return GoalCriterionSpec(
            id = id,
            type = GoalCriterionType.valueOf(type),
            condition = GoalCondition.valueOf(condition),
            unit = GoalUnit.valueOf(unit),
            targetValue = value,
            targetValueMax = targetRangeMax,
            targetWeightKg = targetWeightKg,
            targetQuantity = targetQuantity,
            targetSets = targetSets,
            startEpochDay = startEpochDay.toInt(),
        )
    }

    private fun nextReminder(goal: GoalEntity): Long? = GoalReminderSchedule.nextReminderEpochDay(
        enabled = goal.remindersEnabled,
        status = goal.status,
        startEpochDay = goal.startEpochDay,
        lastReviewedEpochDay = goal.lastReviewedEpochDay,
        intervalDays = goal.reminderIntervalDays,
    )

    private suspend fun awaitProgress(channel: ReceiveChannel<Int>, expected: Int): Int {
        repeat(20) {
            val value = withTimeout(5_000) { channel.receive() }
            if (value == expected) return value
        }
        error("goal progress never reached $expected")
    }
}
