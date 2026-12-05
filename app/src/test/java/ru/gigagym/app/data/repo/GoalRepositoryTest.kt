package ru.gigagym.app.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalStatusHistoryEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.settings.AppSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GoalRepositoryTest {
    private lateinit var db: AppDatabase
    private lateinit var repository: GymRepository
    private var changeNotifications = 0

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        changeNotifications = 0
        repository = GymRepository(db, AppSettings(context)) { changeNotifications++ }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun goalCrudAndDeleteCascadePreserveHistoryUntilGoalDeletion() = runBlocking {
        val goalId = repository.saveGoal(GoalEntity(title = "Run 5 km", description = "", startEpochDay = 1))
        val criterionId = repository.saveGoalCriterion(
            GoalCriterionEntity(goalId = goalId, type = "MANUAL_TEST", metricKey = "distance", condition = "AT_LEAST", unit = "KM"),
        )
        repository.recordGoalStatus(GoalStatusHistoryEntity(goalId = goalId, status = "ACHIEVED", epochDay = 5))
        repository.recordGoalStatus(GoalStatusHistoryEntity(goalId = goalId, status = "ACHIEVED", epochDay = 5))
        repository.recordGoalStatus(GoalStatusHistoryEntity(goalId = goalId, status = "ACTIVE", epochDay = 6))
        val testId = repository.saveGoalTest(GoalTestEntity(criterionId = criterionId, epochDay = 7, value = 4.2))

        repository.saveGoal(GoalEntity(id = goalId, title = "Run 10 km", description = "Updated", startEpochDay = 1))
        assertEquals("Run 10 km", repository.goals.first().single().title)
        assertEquals(1, repository.goalWithCriteria(goalId).first()?.criteria?.size)
        assertEquals(testId, repository.testsForCriterion(criterionId).first().single().id)
        assertEquals(listOf("ACHIEVED", "ACHIEVED", "ACTIVE"), repository.goalStatusHistory(goalId).map { it.status })

        repository.deleteGoal(goalId)
        assertTrue(repository.goals.first().isEmpty())
        assertNull(repository.goalWithCriteria(goalId).first())
        assertTrue(repository.testsForCriterion(criterionId).first().isEmpty())
        assertTrue(repository.goalStatusHistory(goalId).isEmpty())
    }

    @Test
    fun measurementUpsertReplacesSameDayAndTypeOnly() = runBlocking {
        val waistId = repository.upsertBodyMeasurement(
            BodyMeasurementEntity(epochDay = 10, type = "WAIST", centimeters = 80.0),
        )
        repository.upsertBodyMeasurement(BodyMeasurementEntity(epochDay = 10, type = "WAIST", centimeters = 78.5))
        val chestId = repository.upsertBodyMeasurement(
            BodyMeasurementEntity(epochDay = 10, type = "CHEST", centimeters = 100.0),
        )
        assertEquals(waistId, repository.measurements.first().single { it.type == "WAIST" }.id)

        repository.upsertBodyMeasurement(
            BodyMeasurementEntity(id = chestId, epochDay = 11, type = "ARM", centimeters = 35.0),
        )

        val measurements = repository.measurements.first()
        assertEquals(3, measurements.size)
        assertEquals(78.5, measurements.single { it.type == "WAIST" }.centimeters, 0.0)
        assertEquals(10L, measurements.single { it.type == "CHEST" }.epochDay)
        assertEquals(100.0, measurements.single { it.type == "CHEST" }.centimeters, 0.0)
        assertTrue(measurements.single { it.type == "ARM" }.id != chestId)
    }

    @Test
    fun failedMeasurementReplacementKeepsOriginalAndDoesNotNotifySuccess() = runBlocking {
        val originalId = repository.upsertBodyMeasurement(
            BodyMeasurementEntity(epochDay = 10, type = "CHEST", centimeters = 100.0),
        )
        repository.saveBodyMeasurement(
            BodyMeasurementEntity(epochDay = 10, type = "CHEST", centimeters = 99.0),
            replacingId = originalId,
        )
        assertEquals(originalId, repository.measurements.first().single().id)
        val notificationsBeforeReplacement = changeNotifications
        db.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_arm_measurement_insert
            BEFORE INSERT ON body_measurements
            WHEN NEW.type = 'ARM'
            BEGIN
                SELECT RAISE(ABORT, 'forced measurement insert failure');
            END
            """.trimIndent(),
        )

        val result = runCatching {
            repository.saveBodyMeasurement(
                BodyMeasurementEntity(epochDay = 11, type = "ARM", centimeters = 35.0),
                replacingId = originalId,
            )
        }

        assertFalse("the replacement insert should fail", result.isSuccess)
        assertEquals(
            listOf(BodyMeasurementEntity(id = originalId, epochDay = 10, type = "CHEST", centimeters = 99.0)),
            repository.measurements.first(),
        )
        assertEquals(notificationsBeforeReplacement, changeNotifications)
    }

    @Test
    fun manualTestsAreReadAndFlowEmitsInsertedAndDeletedChanges() = runBlocking {
        val goalId = repository.saveGoal(GoalEntity(title = "Test", description = "", startEpochDay = 1))
        val criterionId = repository.saveGoalCriterion(
            GoalCriterionEntity(goalId = goalId, type = "MANUAL_TEST", metricKey = "count", condition = "AT_LEAST", unit = "COUNT"),
        )

        assertTrue(repository.testsForCriterion(criterionId).first().isEmpty())
        repository.saveGoalTest(GoalTestEntity(criterionId = criterionId, epochDay = 2, value = 3.0, comment = "Good"))
        val inserted = repository.testsForCriterion(criterionId).first { it.isNotEmpty() }.single()
        assertEquals("Good", inserted.comment)
        repository.deleteGoalTest(inserted.id)
        assertTrue(repository.testsForCriterion(criterionId).first { it.isEmpty() }.isEmpty())
    }

    @Test
    fun saveGoalWithCriteriaReplacesAtomicallyAndOnlyUpdatesOwnedCriterionIds() = runBlocking {
        val originalGoal = repository.saveGoalWithCriteria(
            GoalEntity(title = "Original", description = "", startEpochDay = 1),
            listOf(GoalCriterionEntity(goalId = 0, type = "MANUAL_TEST", metricKey = "count", condition = "AT_LEAST", targetValue = 4.0, unit = "COUNT")),
        )
        val original = repository.goalWithCriteria(originalGoal).first()!!
        val oldCriterionId = original.criteria.single().id

        val otherGoalId = repository.saveGoalWithCriteria(
            GoalEntity(title = "Other", description = "", startEpochDay = 1),
            listOf(GoalCriterionEntity(goalId = 0, type = "MANUAL_TEST", metricKey = "count", condition = "AT_LEAST", targetValue = 8.0, unit = "COUNT")),
        )
        val foreignCriterionId = repository.goalWithCriteria(otherGoalId).first()!!.criteria.single().id

        repository.saveGoalWithCriteria(
            original.goal.copy(title = "Updated"),
            listOf(
                original.criteria.single().copy(targetValue = 5.0),
                GoalCriterionEntity(goalId = 0, id = foreignCriterionId, type = "MANUAL_TEST", metricKey = "count", condition = "AT_LEAST", targetValue = 99.0, unit = "COUNT"),
            ),
        )

        val updated = repository.goalWithCriteria(originalGoal).first()!!
        val other = repository.goalWithCriteria(otherGoalId).first()!!
        assertEquals("Updated", updated.goal.title)
        assertEquals(2, updated.criteria.size)
        assertFalse(updated.criteria.any { it.id == foreignCriterionId })
        assertEquals(5.0, updated.criteria.single { it.id == oldCriterionId }.targetValue!!, 0.0)
        assertEquals(99.0, updated.criteria.single { it.id != oldCriterionId }.targetValue!!, 0.0)
        assertEquals(foreignCriterionId, other.criteria.single().id)
        assertEquals(8.0, other.criteria.single().targetValue!!, 0.0)
    }

    @Test
    fun failedGoalCriteriaReplacementRollsBackOldGoalAndCriteria() = runBlocking {
        val goalId = repository.saveGoalWithCriteria(
            GoalEntity(title = "Keep me", description = "", startEpochDay = 1),
            listOf(GoalCriterionEntity(goalId = 0, type = "MANUAL_TEST", metricKey = "count", condition = "AT_LEAST", targetValue = 3.0, unit = "COUNT")),
        )
        val before = repository.goalWithCriteria(goalId).first()!!
        db.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_goal_criterion_insert
            BEFORE INSERT ON goal_criteria
            WHEN NEW.targetValue = 99
            BEGIN
                SELECT RAISE(ABORT, 'forced goal criterion failure');
            END
            """.trimIndent(),
        )

        val result = runCatching {
            repository.saveGoalWithCriteria(
                before.goal.copy(title = "Must roll back"),
                listOf(GoalCriterionEntity(goalId = goalId, type = "MANUAL_TEST", metricKey = "count", condition = "AT_LEAST", targetValue = 99.0, unit = "COUNT")),
            )
        }

        assertFalse("the replacement insert should fail", result.isSuccess)
        assertEquals(before, repository.goalWithCriteria(goalId).first())
    }

    @Test
    fun goalStatusTransitionsRecordOnlyRealChangesAndKeepAchievementDates() = runBlocking {
        val goalId = repository.saveGoal(GoalEntity(title = "Cycle", description = "", startEpochDay = 1))
        assertTrue(repository.transitionGoalStatus(goalId, "ACHIEVED", 5))
        assertFalse(repository.transitionGoalStatus(goalId, "ACHIEVED", 6))
        assertTrue(repository.transitionGoalStatus(goalId, "ACTIVE", 7))
        assertTrue(repository.transitionGoalStatus(goalId, "DEFERRED", 8))
        assertTrue(repository.transitionGoalStatus(goalId, "ACTIVE", 9))
        assertEquals(5L, repository.goalWithCriteriaOnce(goalId)!!.goal.achievedAtEpochDay)
        assertEquals(
            listOf("ACHIEVED", "ACTIVE", "DEFERRED", "ACTIVE"),
            repository.goalStatusHistory(goalId).map { it.status },
        )
        assertEquals(listOf(5L, 7L, 8L, 9L), repository.goalStatusHistory(goalId).map { it.epochDay })
    }

    @Test
    fun reviewDateUpdateDoesNotOverwriteStatusAchievementOrHistory() = runBlocking {
        val goalId = repository.saveGoal(GoalEntity(title = "Reviewed", description = "", startEpochDay = 1))
        assertTrue(repository.transitionGoalStatus(goalId, "ACHIEVED", 5))

        assertEquals(1, db.goalDao().updateReviewDate(goalId, 9))
        var goal = repository.goalWithCriteriaOnce(goalId)!!.goal
        assertEquals("ACHIEVED", goal.status)
        assertEquals(5L, goal.achievedAtEpochDay)
        assertEquals(9L, goal.lastReviewedEpochDay)

        assertTrue(repository.markGoalReviewed(goalId, 10))
        goal = repository.goalWithCriteriaOnce(goalId)!!.goal
        assertEquals("ACHIEVED", goal.status)
        assertEquals(5L, goal.achievedAtEpochDay)
        assertEquals(10L, goal.lastReviewedEpochDay)
        assertEquals(listOf("ACHIEVED"), repository.goalStatusHistory(goalId).map { it.status })
    }

    @Test
    fun goalStatusAndHistoryRollBackTogetherWhenHistoryInsertFails() = runBlocking {
        val goalId = repository.saveGoal(GoalEntity(title = "Atomic", description = "", startEpochDay = 1))
        db.openHelper.writableDatabase.execSQL(
            """
            CREATE TRIGGER fail_goal_status_history
            BEFORE INSERT ON goal_status_history
            BEGIN
                SELECT RAISE(ABORT, 'forced goal history failure');
            END
            """.trimIndent(),
        )
        val result = runCatching { repository.transitionGoalStatus(goalId, "DEFERRED", 2) }
        assertFalse(result.isSuccess)
        assertEquals("ACTIVE", repository.goalWithCriteriaOnce(goalId)!!.goal.status)
        assertTrue(repository.goalStatusHistory(goalId).isEmpty())
    }
}
