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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity
import ru.gigagym.app.data.settings.AppSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ProgramsAndWorkoutOrderTest {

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

    @Test
    fun `переключение и копирование программ изолирует шаблоны и не даёт удалить последнюю`() = runBlocking {
        repository.ensureCatalogSeeded()
        val firstProgramId = repository.activeProgramId()
        repository.saveTemplate(WorkoutTemplateEntity(name = "Зал А", dayOfWeek = 1, sortOrder = 0))
        assertEquals(listOf("Зал А"), repository.templatesOnce().map { it.name })

        // Последнюю программу удалить нельзя.
        assertFalse(repository.deleteProgram(firstProgramId))

        // Создаём вторую пустую программу и переключаемся на неё.
        val homeProgramId = repository.createProgram(name = "Дом", switchTo = true, copyFromProgramId = null)
        assertTrue(repository.templatesOnce().isEmpty())
        repository.saveTemplate(WorkoutTemplateEntity(name = "Гантели", dayOfWeek = 2, sortOrder = 0))
        assertEquals(listOf("Гантели"), repository.templatesOnce().map { it.name })

        // Переключаемся обратно на первую — её шаблоны сохранились.
        assertTrue(repository.switchProgram(firstProgramId))
        assertEquals(listOf("Зал А"), repository.templatesOnce().map { it.name })

        // Копируем первую программу в третью.
        val copyId = repository.createProgram(name = "Копия", switchTo = true, copyFromProgramId = firstProgramId)
        assertEquals(listOf("Зал А"), repository.templatesOnce().map { it.name })

        assertTrue(repository.deleteProgram(copyId))
        assertTrue(repository.deleteProgram(homeProgramId))
        assertEquals(1, repository.programs.first().size)
    }

    @Test
    fun `перестановка упражнений в активной тренировке меняет sortOrder`() = runBlocking {
        repository.ensureCatalogSeeded()
        val exercises = repository.exercisesOnce().take(3)
        val sessionId = repository.startSession(templateId = null)
        exercises.forEach { repository.addExerciseToSession(sessionId, it.id) }

        val before = repository.sessionById(sessionId)!!.sessionExercises.sortedBy { it.sortOrder }
        assertEquals(exercises.map { it.id }, before.map { it.exerciseId })

        assertTrue(repository.moveSessionExercise(before[2].id, -1))
        val after = repository.sessionById(sessionId)!!.sessionExercises.sortedBy { it.sortOrder }
        assertEquals(listOf(exercises[0].id, exercises[2].id, exercises[1].id), after.map { it.exerciseId })
        assertFalse(repository.moveSessionExercise(after[0].id, -1))
    }

    @Test
    fun `копирование дня питания, кэш штрихкодов и фото прогресса работают через репозиторий`() = runBlocking {
        repository.addNutritionEntry(
            NutritionEntryEntity(epochDay = 20_000, meal = "BREAKFAST", name = "Яйца", grams = 150.0, kcal = 220, proteinG = 19.0),
        )
        val copied = repository.copyNutritionDay(fromEpochDay = 20_000, toEpochDay = 20_001)
        assertEquals(1, copied)
        assertEquals(1, repository.nutritionEntriesOnce(20_001).size)

        repository.saveFoodProduct(
            FoodProductEntity(
                barcode = "4607004891234",
                name = "Кефир",
                kcalPer100g = 50,
                proteinPer100g = 3.0,
                fatPer100g = 2.5,
                carbsPer100g = 4.0,
            ),
        )
        val cached = repository.foodProductByBarcode("4607004891234")
        assertNotNull(cached)
        assertEquals("Кефир", cached!!.name)

        val photoId = repository.addProgressPhoto(20_001, "/tmp/front.jpg", "FRONT", "утро")
        assertEquals(1, repository.progressPhotos.first().size)
        val removed = repository.deleteProgressPhoto(photoId)
        assertNotNull(removed)
        assertTrue(repository.progressPhotos.first().isEmpty())
    }
}
