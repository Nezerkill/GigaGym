package ru.gigagym.app.data.reminder

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class WorkoutAutoFinishTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var settings: AppSettings
    private lateinit var repository: GymRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        settings = AppSettings(context)
        repository = GymRepository(db, settings)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedExercise(): Long = repository.upsertExercise(
        ExerciseEntity(
            name = "Приседания со штангой",
            muscleGroup = MuscleGroup.LEGS,
            equipment = Equipment.BARBELL,
            weightStepKg = 2.5,
            repMin = 6,
            repMax = 10,
            restSeconds = 120,
            instructions = "",
        ),
    )

    @Test
    fun policyComputesLastActivityAndRealisticFinishedAt() {
        val startedAt = 1_000_000L
        val set1 = startedAt + 10 * 60_000L
        val set2 = startedAt + 35 * 60_000L

        val lastActivity = WorkoutAutoFinishPolicy.lastActivityMillis(startedAt, listOf(set1, set2))
        assertEquals(set2, lastActivity)

        val notYet = set2 + 59 * 60_000L
        assertFalse(WorkoutAutoFinishPolicy.shouldAutoFinish(notYet, lastActivity, 60))
        assertEquals(60_000L, WorkoutAutoFinishPolicy.remainingDelayMillis(notYet, lastActivity, 60))

        val eightHoursLater = set2 + 8 * 60 * 60_000L
        assertTrue(WorkoutAutoFinishPolicy.shouldAutoFinish(eightHoursLater, lastActivity, 60))
        assertEquals(
            set2 + WorkoutAutoFinishPolicy.FINISH_GRACE_MILLIS,
            WorkoutAutoFinishPolicy.resolvedFinishedAtMillis(startedAt, lastActivity, eightHoursLater),
        )
    }

    @Test
    fun managerReschedulesWhenSessionIsStillFresh() = runBlocking {
        val exerciseId = seedExercise()
        val sessionId = repository.startSession(templateId = null)
        repository.addExerciseToSession(sessionId, exerciseId)
        val itemId = repository.sessionById(sessionId)!!.sessionExercises.single().id
        repository.logSet(sessionId, itemId, exerciseId, 1, 80.0, 8, null)

        val lastSetAt = repository.sessionById(sessionId)!!.sets.single().loggedAt
        var scheduledDelay: Long? = -1L
        val manager = WorkoutAutoFinishManager(
            context = context,
            repository = repository,
            settings = settings,
            clock = { lastSetAt + 20 * 60_000L },
            scheduleWork = { scheduledDelay = it },
            notifyFinished = { _, _ -> error("Should not notify before timeout") },
        )

        val outcome = manager.checkAndSync()

        assertTrue(outcome is AutoFinishOutcome.Rescheduled)
        assertEquals(40 * 60_000L, (outcome as AutoFinishOutcome.Rescheduled).delayMillis)
        assertEquals(40 * 60_000L, scheduledDelay)
        assertNotNull(repository.activeSessionOnce())
    }

    @Test
    fun managerFinishesStaleSessionWithRealisticTimestampAndNotifies() = runBlocking {
        val exerciseId = seedExercise()
        val sessionId = repository.startSession(templateId = null)
        repository.addExerciseToSession(sessionId, exerciseId)
        val itemId = repository.sessionById(sessionId)!!.sessionExercises.single().id
        repository.logSet(sessionId, itemId, exerciseId, 1, 80.0, 8, null)
        repository.logSet(sessionId, itemId, exerciseId, 2, 80.0, 8, null)

        val lastSetAt = repository.sessionById(sessionId)!!.sets.maxOf { it.loggedAt }
        val now = lastSetAt + 95 * 60_000L
        var scheduledDelay: Long? = 123L
        var notified: Pair<String, Int>? = null
        val manager = WorkoutAutoFinishManager(
            context = context,
            repository = repository,
            settings = settings,
            clock = { now },
            scheduleWork = { scheduledDelay = it },
            notifyFinished = { title, sets -> notified = title to sets },
        )

        val outcome = manager.checkAndSync()

        assertTrue(outcome is AutoFinishOutcome.Finished)
        val finished = outcome as AutoFinishOutcome.Finished
        assertEquals(sessionId, finished.sessionId)
        assertEquals(2, finished.workingSets)
        assertEquals(lastSetAt + WorkoutAutoFinishPolicy.FINISH_GRACE_MILLIS, finished.finishedAt)
        assertNull(scheduledDelay)
        assertEquals("Тренировка" to 2, notified)
        assertNull(repository.activeSessionOnce())
        val saved = repository.sessionById(sessionId)!!
        assertEquals(finished.finishedAt, saved.session.finishedAt)
    }

    @Test
    fun managerDiscardsEmptyForgottenSessionWithoutNotification() = runBlocking {
        val sessionId = repository.startSession(templateId = null)
        val startedAt = repository.sessionById(sessionId)!!.session.startedAt
        var notified = false
        var scheduledDelay: Long? = 123L
        val manager = WorkoutAutoFinishManager(
            context = context,
            repository = repository,
            settings = settings,
            clock = { startedAt + 65 * 60_000L },
            scheduleWork = { scheduledDelay = it },
            notifyFinished = { _, _ -> notified = true },
        )

        val outcome = manager.checkAndSync()

        assertTrue(outcome is AutoFinishOutcome.DiscardedEmpty)
        assertFalse(notified)
        assertNull(scheduledDelay)
        assertNull(repository.sessionById(sessionId))
        assertNull(repository.activeSessionOnce())
    }

    @Test
    fun managerDoesNothingAndCancelsWorkWhenDisabled() = runBlocking {
        settings.update { it.copy(autoFinishEnabled = false) }
        val sessionId = repository.startSession(templateId = null)
        val startedAt = repository.sessionById(sessionId)!!.session.startedAt
        var scheduledDelay: Long? = 999L
        val manager = WorkoutAutoFinishManager(
            context = context,
            repository = repository,
            settings = settings,
            clock = { startedAt + 10 * 60 * 60_000L },
            scheduleWork = { scheduledDelay = it },
            notifyFinished = { _, _ -> error("Should not notify when disabled") },
        )

        val outcome = manager.checkAndSync()

        assertEquals(AutoFinishOutcome.Disabled, outcome)
        assertNull(scheduledDelay)
        assertNotNull(repository.activeSessionOnce())
    }
}
