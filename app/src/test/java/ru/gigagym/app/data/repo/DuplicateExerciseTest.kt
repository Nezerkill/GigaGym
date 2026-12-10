package ru.gigagym.app.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.TemplateExerciseEntity
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.settings.AppSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DuplicateExerciseTest {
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

    private suspend fun seedExercise(name: String): Long = repository.upsertExercise(
        ExerciseEntity(
            name = name,
            muscleGroup = MuscleGroup.CHEST,
            equipment = Equipment.BARBELL,
            weightStepKg = 2.5,
            repMin = 8,
            repMax = 12,
            restSeconds = 90,
            instructions = "",
        ),
    )

    @Test
    fun upsertExerciseUpdateReturnsExistingId() = runBlocking {
        val id = seedExercise("Жим")
        val returned = repository.upsertExercise(
            ExerciseEntity(
                id = id,
                name = "Жим лёжа",
                muscleGroup = MuscleGroup.CHEST,
                equipment = Equipment.BARBELL,
                weightStepKg = 2.5,
                repMin = 8,
                repMax = 12,
                restSeconds = 90,
                instructions = "",
            ),
        )

        assertEquals(id, returned)
        assertEquals("Жим лёжа", repository.exerciseById(id)!!.name)
    }

    @Test
    fun saveTemplateUpdateReturnsExistingId() = runBlocking {
        val id = repository.saveTemplate(WorkoutTemplateEntity(name = "День 1"))
        val returned = repository.saveTemplate(WorkoutTemplateEntity(id = id, name = "День 1 новая"))

        assertEquals(id, returned)
        assertEquals("День 1 новая", repository.templatesOnce().single { it.id == id }.name)
    }

    @Test
    fun replaceTemplateExerciseDoesNotCreateDuplicate() = runBlocking {
        val first = seedExercise("Жим")
        val second = seedExercise("Тяга")
        val templateId = repository.saveTemplate(WorkoutTemplateEntity(name = "День 1"))
        val firstItemId = repository.addExerciseToTemplate(templateId, first)
        repository.addExerciseToTemplate(templateId, second)

        repository.replaceTemplateExercise(firstItemId, second)

        val items = repository.template(templateId)!!.items
        assertEquals(1, items.count { it.exerciseId == first })
        assertEquals(1, items.count { it.exerciseId == second })
    }

    @Test
    fun addExerciseToSessionDoesNotDuplicate() = runBlocking {
        val exerciseId = seedExercise("Жим")
        val sessionId = repository.startSession(templateId = null)

        repository.addExerciseToSession(sessionId, exerciseId)
        repository.addExerciseToSession(sessionId, exerciseId)

        val items = repository.sessionById(sessionId)!!.sessionExercises
        assertEquals(1, items.count { it.exerciseId == exerciseId })
    }

    @Test
    fun startSessionDeduplicatesLegacyTemplateItems() = runBlocking {
        val exerciseId = seedExercise("Жим")
        val templateId = repository.saveTemplate(WorkoutTemplateEntity(name = "День 1", dayOfWeek = 1))
        // Старые данные могли содержать два элемента с одним упражнением.
        listOf(0, 1).forEach { order ->
            db.templateDao().upsertItem(
                TemplateExerciseEntity(
                    templateId = templateId,
                    exerciseId = exerciseId,
                    sortOrder = order,
                    sets = 3,
                    repMin = 8,
                    repMax = 12,
                ),
            )
        }

        val sessionId = repository.startSession(templateId)

        assertEquals(1, repository.sessionById(sessionId)!!.sessionExercises.size)
    }

    @Test
    fun replaceExerciseForTodayRejectsDuplicate() = runBlocking {
        val first = seedExercise("Жим")
        val second = seedExercise("Тяга")
        val third = seedExercise("Присед")
        val sessionId = repository.startSession(templateId = null)
        repository.addExerciseToSession(sessionId, first)
        repository.addExerciseToSession(sessionId, second)
        val firstItem = repository.sessionById(sessionId)!!.sessionExercises.first { it.exerciseId == first }

        assertFalse(repository.replaceExerciseForToday(firstItem.id, second))
        assertTrue(repository.replaceExerciseForToday(firstItem.id, third))
        assertEquals(
            third,
            repository.sessionById(sessionId)!!.sessionExercises.first { it.id == firstItem.id }.exerciseId,
        )
    }
}
