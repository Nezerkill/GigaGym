package ru.gigagym.app.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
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
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.data.settings.AppSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SessionLifecycleTest {
    private lateinit var db: AppDatabase
    private lateinit var repository: GymRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = GymRepository(db, AppSettings(context))
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedExercise(): Long = repository.upsertExercise(
        ExerciseEntity(
            name = "Жим лёжа",
            muscleGroup = MuscleGroup.CHEST,
            equipment = Equipment.BARBELL,
            weightStepKg = 1.25,
            repMin = 6,
            repMax = 10,
            restSeconds = 120,
            instructions = "",
        ),
    )

    @Test
    fun startSessionCopiesTemplatePlan() = runBlocking {
        val exerciseId = seedExercise()
        val templateId = repository.saveTemplate(WorkoutTemplateEntity(name = "День 1", dayOfWeek = 1))
        repository.addExerciseToTemplate(templateId, exerciseId, sets = 4, repMin = 6, repMax = 8)

        val sessionId = repository.startSession(templateId)

        val data = repository.sessionById(sessionId)!!
        assertNull(data.session.finishedAt)
        assertEquals("День 1", data.session.title)
        assertEquals(1, data.sessionExercises.size)
        assertEquals(exerciseId, data.sessionExercises.single().exerciseId)
        assertEquals(4, data.sessionExercises.single().plannedSets)
    }

    @Test
    fun finishingEmptySessionDiscardsIt() = runBlocking {
        val sessionId = repository.startSession(templateId = null)

        val kept = repository.finishSession(sessionId)

        assertFalse(kept)
        assertNull(repository.sessionById(sessionId))
        assertNull(repository.activeSessionOnce())
        assertTrue(repository.sessions.first().isEmpty())
    }

    @Test
    fun finishingWarmupOnlySessionDiscardsIt() = runBlocking {
        val exerciseId = seedExercise()
        val sessionId = repository.startSession(templateId = null)
        repository.addExerciseToSession(sessionId, exerciseId)
        val itemId = repository.sessionById(sessionId)!!.sessionExercises.single().id
        repository.logSet(sessionId, itemId, exerciseId, 1, 20.0, 10, null, isWarmup = true)

        assertFalse(repository.finishSession(sessionId))
        assertNull(repository.sessionById(sessionId))
    }

    @Test
    fun finishingSessionWithWorkingSetKeepsIt() = runBlocking {
        val exerciseId = seedExercise()
        val sessionId = repository.startSession(templateId = null)
        repository.addExerciseToSession(sessionId, exerciseId)
        val itemId = repository.sessionById(sessionId)!!.sessionExercises.single().id
        repository.logSet(sessionId, itemId, exerciseId, 1, 50.0, 8, null)

        val kept = repository.finishSession(sessionId)

        assertTrue(kept)
        assertNotNull(repository.sessionById(sessionId)!!.session.finishedAt)
        assertNull(repository.activeSessionOnce())
        assertEquals(1, repository.sessions.first().size)
    }

    @Test
    fun updatingAndRestoringSetKeepsData() = runBlocking {
        val exerciseId = seedExercise()
        val sessionId = repository.startSession(templateId = null)
        repository.addExerciseToSession(sessionId, exerciseId)
        val itemId = repository.sessionById(sessionId)!!.sessionExercises.single().id
        val setId = repository.logSet(sessionId, itemId, exerciseId, 1, 50.0, 8, null)

        repository.updateSet(setId, weightKg = 55.0, reps = 6, rir = RirLevel.CLOSE, note = "колено")
        val updated = repository.setById(setId)!!
        assertEquals(55.0, updated.weightKg, 0.0)
        assertEquals(6, updated.reps)
        assertEquals(RirLevel.CLOSE, updated.rir)
        assertEquals("колено", updated.note)

        repository.deleteSet(setId)
        assertNull(repository.setById(setId))

        val restoredId = repository.restoreSet(updated)
        val restored = repository.setById(restoredId)!!
        assertEquals(55.0, restored.weightKg, 0.0)
        assertEquals("колено", restored.note)
    }

    @Test
    fun nutritionEntriesAreStoredPerDay() = runBlocking {
        val id = repository.addNutritionEntry(
            NutritionEntryEntity(
                epochDay = 100,
                meal = "BREAKFAST",
                name = "Овсянка",
                grams = 250.0,
                kcal = 150,
                proteinG = 5.0,
                fatG = 3.0,
                carbsG = 25.0,
            ),
        )

        assertEquals(1, repository.nutritionEntriesOnce(100).size)
        assertEquals(0, repository.nutritionEntriesOnce(101).size)
        assertEquals("Овсянка", repository.nutritionEntriesOnce(100).single().name)

        repository.deleteNutritionEntry(id)
        assertTrue(repository.nutritionEntriesOnce(100).isEmpty())
    }

    @Test
    fun cancellingActiveSessionRemovesItWithExercises() = runBlocking {
        val exerciseId = seedExercise()
        val sessionId = repository.startSession(templateId = null)
        repository.addExerciseToSession(sessionId, exerciseId)

        repository.cancelSession(sessionId)

        assertNull(repository.sessionById(sessionId))
        assertNull(repository.activeSessionOnce())
    }
}
