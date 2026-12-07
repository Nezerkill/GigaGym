package ru.gigagym.app.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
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
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.settings.AppSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AddToProgramTest {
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
    fun createsTemplateForEmptyDayWithUniqueName() = runBlocking {
        val exerciseId = seedExercise()

        val result = repository.addExerciseToProgram(exerciseId, 3)

        assertNotNull(result)
        assertEquals(3, result!!.dayOfWeek)
        assertTrue(result.createdTemplate)
        assertFalse(result.alreadyPresent)
        assertEquals("Тренировка 1", result.templateName)

        val templates = repository.templates.first()
        assertEquals(1, templates.size)
        assertEquals(3, templates.single().template.dayOfWeek)
        assertEquals(1, templates.single().items.size)
        assertEquals(exerciseId, templates.single().items.single().exerciseId)
        assertEquals(6, templates.single().items.single().repMin)
        assertEquals(10, templates.single().items.single().repMax)
    }

    @Test
    fun reusesTemplateForDayAndDoesNotDuplicateExercise() = runBlocking {
        val exerciseId = seedExercise()
        val templateId = repository.saveTemplate(
            WorkoutTemplateEntity(name = "Ноги", dayOfWeek = 3),
        )

        val first = repository.addExerciseToProgram(exerciseId, 3)
        val second = repository.addExerciseToProgram(exerciseId, 3)

        assertEquals(templateId, first!!.templateId)
        assertFalse(first.createdTemplate)
        assertFalse(first.alreadyPresent)
        assertTrue(second!!.alreadyPresent)
        assertEquals(1, repository.template(templateId)!!.items.size)
    }

    @Test
    fun createsNextNumberedTemplateWhenNamesTaken() = runBlocking {
        val exerciseId = seedExercise()
        repository.saveTemplate(WorkoutTemplateEntity(name = "Тренировка 1", dayOfWeek = null))
        repository.saveTemplate(WorkoutTemplateEntity(name = "Тренировка 2", dayOfWeek = null))

        val result = repository.addExerciseToProgram(exerciseId, 5)

        assertEquals("Тренировка 3", result!!.templateName)
        assertEquals(5, result.dayOfWeek)
        assertTrue(result.createdTemplate)
        assertEquals(1, repository.templates.first().count { it.template.dayOfWeek == 5 })
    }

    @Test
    fun returnsNullForUnknownExercise() = runBlocking {
        assertNull(repository.addExerciseToProgram(999L, 1))
        assertTrue(repository.templates.first().isEmpty())
    }

    @Test
    fun clampsDayIntoWeekRange() = runBlocking {
        val exerciseId = seedExercise()

        val result = repository.addExerciseToProgram(exerciseId, 9)

        assertEquals(7, result!!.dayOfWeek)
        assertEquals(7, repository.templates.first().single().template.dayOfWeek)
    }

    @Test
    fun concurrentAddsShareTemplateAndDoNotDuplicateExercise() = runBlocking {
        val exerciseId = seedExercise()

        coroutineScope {
            (1..8).map {
                async(Dispatchers.Default) { repository.addExerciseToProgram(exerciseId, 4) }
            }.awaitAll()
        }

        val forDay = repository.templates.first().filter { it.template.dayOfWeek == 4 }
        assertEquals("one template per day", 1, forDay.size)
        assertEquals("one exercise row", 1, forDay.single().items.size)
    }
}
