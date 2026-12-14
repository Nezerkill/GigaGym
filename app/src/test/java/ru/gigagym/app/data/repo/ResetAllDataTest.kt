package ru.gigagym.app.data.repo

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.seed.ExerciseSeed
import ru.gigagym.app.data.settings.AppSettings

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ResetAllDataTest {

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
    fun `сброс оставляет каталог и программу, но очищает дневник`() = runBlocking {
        repository.ensureCatalogSeeded()
        val customId = repository.upsertExercise(
            ExerciseEntity(
                name = "Моё упражнение",
                muscleGroup = MuscleGroup.CHEST,
                equipment = Equipment.BARBELL,
                weightStepKg = 1.25,
                repMin = 6,
                repMax = 10,
                restSeconds = 120,
                instructions = "",
                isCustom = true,
            ),
        )
        val templateId = repository.saveTemplate(
            WorkoutTemplateEntity(name = "Мой день", dayOfWeek = 3),
        )
        repository.addExerciseToTemplate(templateId, customId)
        val sessionId = repository.startSession(templateId)
        val itemId = repository.sessionById(sessionId)!!.sessionExercises.single().id
        repository.logSet(sessionId, itemId, customId, 1, 50.0, 8, null)

        repository.upsertBodyWeight(epochDay = 20_000, kg = 80.0)
        repository.upsertCardio(
            CardioLogEntity(epochDay = 20_000, distanceKm = 5.0, durationSec = 1_800),
        )
        repository.upsertBodyMeasurement(
            BodyMeasurementEntity(epochDay = 20_000, type = "WAIST", centimeters = 80.0),
        )
        repository.saveGoal(GoalEntity(title = "Цель", description = "", startEpochDay = 20_000))
        repository.togglePainMark(customId, 20_000, "KNEE")
        repository.addNutritionEntry(
            NutritionEntryEntity(
                epochDay = 20_000,
                meal = "LUNCH",
                name = "Гречка",
                grams = 200.0,
                kcal = 220,
                proteinG = 8.0,
                fatG = 2.0,
                carbsG = 42.0,
            ),
        )

        val result = repository.resetAllData()

        // Каталог восстановлен из встроенного сида, своих упражнений нет.
        assertEquals(ExerciseSeed.all.size, result.exercises)
        assertEquals(3, result.templates)
        assertEquals(ExerciseSeed.all.size, repository.exercisesOnce().size)
        assertTrue(repository.exercisesOnce().none { it.isCustom })

        // Программа пересобрана на прежний день недели и ссылается на живые упражнения.
        val templates = repository.templatesWithExercisesOnce()
        assertEquals(3, templates.size)
        assertEquals(listOf(3), templates.mapNotNull { it.template.dayOfWeek })
        val exerciseIds = repository.exercisesOnce().map { it.id }.toSet()
        assertTrue(templates.flatMap { it.items }.all { it.exerciseId in exerciseIds })

        // Дневник, метрики и цели пусты.
        assertTrue(repository.sessionsWithDataOnce().isEmpty())
        assertTrue(db.sessionDao().allSetsOnce().isEmpty())
        assertTrue(db.metricsDao().weightsOnce().isEmpty())
        assertTrue(db.metricsDao().cardioOnce().isEmpty())
        assertTrue(db.bodyMeasurementDao().allOnce().isEmpty())
        assertTrue(db.goalDao().goalsOnce().isEmpty())
        assertTrue(db.exerciseDao().painMarksOnce().isEmpty())
        assertTrue(db.nutritionDao().allOnce().isEmpty())

        // Повторный сид не дублирует каталог, и с новым шаблоном можно начать тренировку.
        assertEquals(0, repository.ensureCatalogSeeded())
        val newSession = repository.startSession(templates.first().template.id)
        assertNotNull(repository.sessionById(newSession))
    }
}
