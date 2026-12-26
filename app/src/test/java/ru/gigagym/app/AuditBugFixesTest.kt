package ru.gigagym.app

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import ru.gigagym.app.data.backup.BackupManager
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.media.PhotoStore
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.Progression
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.data.nutrition.BarcodeLookupResult
import ru.gigagym.app.data.nutrition.GeminiNutritionClient
import ru.gigagym.app.data.nutrition.NutritionAnalysis
import ru.gigagym.app.data.nutrition.OpenFoodFactsClient
import ru.gigagym.app.data.reminder.AutoFinishOutcome
import ru.gigagym.app.data.reminder.RestTimer
import ru.gigagym.app.data.reminder.RestTimerHost
import ru.gigagym.app.data.reminder.WorkoutAutoFinishManager
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.domain.Metrics
import ru.gigagym.app.domain.SuggestionKind
import ru.gigagym.app.domain.WeightSuggestionEngine
import ru.gigagym.app.domain.goals.GoalCondition
import ru.gigagym.app.domain.goals.GoalCriterionSpec
import ru.gigagym.app.domain.goals.GoalCriterionType
import ru.gigagym.app.domain.goals.GoalObservation
import ru.gigagym.app.domain.goals.GoalProgressCalculator
import ru.gigagym.app.domain.goals.GoalUnit
import ru.gigagym.app.domain.model.ExercisePlan
import ru.gigagym.app.domain.model.SessionResult
import ru.gigagym.app.domain.model.WorkSet
import java.time.LocalDate
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AuditBugFixesTest {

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

    private suspend fun seedExercise(
        name: String,
        archived: Boolean = false,
        repMin: Int = 8,
        repMax: Int = 12,
        isTimed: Boolean = false,
    ): Long = repository.upsertExercise(
        ExerciseEntity(
            name = name,
            muscleGroup = MuscleGroup.CHEST,
            equipment = Equipment.BARBELL,
            weightStepKg = 2.5,
            repMin = repMin,
            repMax = repMax,
            restSeconds = 90,
            instructions = "",
            isTimed = isTimed,
            isArchived = archived,
        ),
    )

    @Test
    fun `startSession with stale templateId succeeds with null templateId instead of FK crash`() = runBlocking {
        val id = repository.startSession(templateId = 999_999L)
        val created = repository.sessionById(id)
        assertNotNull(created)
        assertNull(created!!.session.templateId)
    }

    @Test
    fun `finishSession is idempotent and does not overwrite metadata of already finished session`() = runBlocking {
        val exId = seedExercise("Жим лёжа")
        val sid = repository.startSession(null)
        repository.addExerciseToSession(sid, exId)
        val seId = repository.sessionById(sid)!!.orderedExercises.single().id
        repository.logSet(sid, seId, exId, 1, 70.0, 8, RirLevel.CLOSE)

        val startedAt = repository.sessionById(sid)!!.session.startedAt
        val expectedFinish = startedAt + 60_000L
        assertTrue(repository.finishSession(sid, note = "Хорошая тренировка", feeling = "Бодро", finishedAt = expectedFinish))
        assertFalse(repository.finishSession(sid, note = "", feeling = "", finishedAt = startedAt + 1_000L))

        val saved = repository.sessionById(sid)!!.session
        assertEquals("Хорошая тренировка", saved.note)
        assertEquals("Бодро", saved.feeling)
        assertEquals(expectedFinish, saved.finishedAt)
    }

    @Test
    fun `logSet and restoreSet on deleted or finished session return 0 without FK crash`() = runBlocking {
        val exId = seedExercise("Присед")
        val sid = repository.startSession(null)
        repository.addExerciseToSession(sid, exId)
        val seId = repository.sessionById(sid)!!.orderedExercises.single().id
        repository.cancelSession(sid)

        assertEquals(0L, repository.logSet(sid, seId, exId, 1, 60.0, 10, null))
        assertEquals(
            0L,
            repository.restoreSet(
                SetLogEntity(
                    sessionId = sid,
                    sessionExerciseId = seId,
                    exerciseId = exId,
                    setNumber = 1,
                    weightKg = 60.0,
                    reps = 10,
                    loggedAt = 1_000L,
                ),
            ),
        )
    }

    @Test
    fun `deleteSet on last working set of finished session removes empty ghost session`() = runBlocking {
        val exId = seedExercise("Тяга")
        val sid = repository.startSession(null)
        repository.addExerciseToSession(sid, exId)
        val seId = repository.sessionById(sid)!!.orderedExercises.single().id
        val setId = repository.logSet(sid, seId, exId, 1, 80.0, 8, null)
        assertTrue(repository.finishSession(sid))

        repository.deleteSet(setId, deleteEmptyFinishedSession = true)
        assertNull(repository.sessionById(sid))
    }

    @Test
    fun `startSessionFromSession skips archived exercises and returns null if none active`() = runBlocking {
        val exId = seedExercise("Архивное")
        val sid = repository.startSession(null)
        repository.addExerciseToSession(sid, exId)
        val seId = repository.sessionById(sid)!!.orderedExercises.single().id
        repository.logSet(sid, seId, exId, 1, 40.0, 10, null)
        assertTrue(repository.finishSession(sid))

        repository.setExerciseArchived(exId, true)
        assertNull(repository.startSessionFromSession(sid))
    }

    @Test
    fun `autoFinish fromWorker does not cancel itself and still notifies`() = runBlocking {
        val exId = seedExercise("Жим")
        val sid = repository.startSession(null)
        repository.addExerciseToSession(sid, exId)
        val seId = repository.sessionById(sid)!!.orderedExercises.single().id
        repository.logSet(sid, seId, exId, 1, 60.0, 10, null)
        val lastLogged = repository.sessionById(sid)!!.sets.single().loggedAt

        var cancelCalled = false
        var notified = false
        val manager = WorkoutAutoFinishManager(
            context = context,
            repository = repository,
            settings = settings,
            clock = { lastLogged + 120 * 60_000L },
            scheduleWork = { delay -> if (delay == null) cancelCalled = true },
            notifyFinished = { _, _ -> notified = true },
        )

        val outcome = manager.checkAndSync(fromWorker = true)
        assertTrue(outcome is AutoFinishOutcome.Finished)
        assertFalse(cancelCalled)
        assertTrue(notified)
    }

    @Test
    fun `backup preserves 3600s timed exercises, full 43-char custom barcodes, and applies settings before onImported`() = runBlocking {
        seedExercise("Велосипед на улице", repMin = 900, repMax = 3600, isTimed = true)
        val customBarcode = "custom:${UUID.randomUUID()}"
        assertEquals(43, customBarcode.length)
        repository.saveFoodProduct(
            FoodProductEntity(
                barcode = customBarcode,
                name = "Домашний творог",
                kcalPer100g = 1800,
                proteinPer100g = 18.0,
                fatPer100g = 5.0,
                carbsPer100g = 3.0,
            ),
        )

        val order = mutableListOf<String>()
        val backup = BackupManager(
            db = db,
            photos = PhotoStore(context),
            onApplySettings = { order += "settings" },
            onImported = { order += "imported" },
        )
        val json = backup.exportJson(settings.current)
        val result = backup.importJson(json)
        assertTrue(result.success)
        assertEquals(listOf("settings", "imported"), order)

        val restoredExercise = repository.exercisesOnce().single { it.name == "Велосипед на улице" }
        assertEquals(900, restoredExercise.repMin)
        assertEquals(3600, restoredExercise.repMax)

        val restoredProduct = repository.foodProductByBarcode(customBarcode)
        assertNotNull(restoredProduct)
        assertEquals(1800, restoredProduct!!.kcalPer100g)
    }

    @Test
    fun `openFoodFacts parser does not crash on NaN nutrient values`() {
        val body = """
            {
              "status": 1,
              "product": {
                "product_name": "Test Bar",
                "nutriments": {
                  "energy-kcal_100g": "NaN",
                  "proteins_100g": "Infinity",
                  "fat_100g": "10.5",
                  "carbohydrates_100g": "20"
                }
              }
            }
        """.trimIndent()
        val parsed = OpenFoodFactsClient.parseProductJson("4601234567890", body)
        assertTrue(parsed is BarcodeLookupResult.Found)
        val found = (parsed as BarcodeLookupResult.Found).product
        assertEquals(0, found.kcalPer100g)
        assertEquals(0.0, found.proteinPer100g, 0.001)
        assertEquals(10.5, found.fatPer100g, 0.001)
    }

    @Test
    fun `restTimer cancels alarm on finalize and ignores stale alarm for active new timer`() {
        var nowMs = 1_000L
        var cancelledAlarms = 0
        val host = object : RestTimerHost {
            override fun scheduleAlarm(seconds: Int, exerciseName: String) = Unit
            override fun cancelAlarm() { cancelledAlarms++ }
            override fun showCountdown(remaining: Int, total: Int, exerciseName: String?) = Unit
            override fun hideCountdown() = Unit
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val timer = RestTimer(scope = scope, host = host, now = { nowMs })
            timer.start(60, "Жим")
            // Имитируем запоздалый аларм от прошлого подхода, когда новому осталось 55 с.
            nowMs = 6_000L
            assertFalse(timer.onAlarmFired())
            assertTrue(timer.state.value.isResting)

            // Завершение по refresh() должно отменить системный будильник.
            nowMs = 70_000L
            timer.refresh()
            assertFalse(timer.state.value.isResting)
            assertTrue(cancelledAlarms >= 1)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `planGenerator uses generated day count when trainingDays is empty`() {
        val catalog = listOf(
            ru.gigagym.app.domain.PlanExercise(
                name = "Отжимания",
                muscleGroup = MuscleGroup.CHEST,
                equipment = Equipment.BODYWEIGHT,
                repMin = 8,
                repMax = 12,
                isTimed = false,
            ),
        )
        val generated = ru.gigagym.app.domain.PlanGenerator.generate(
            trainingDays = emptyList(),
            available = setOf(Equipment.BODYWEIGHT),
            goal = ru.gigagym.app.domain.TrainingGoal.GENERAL,
            catalog = catalog,
        )
        assertTrue(generated.description.contains("${generated.days.size} дн."))
        assertFalse(generated.description.contains("0 дн."))
    }

    @Test
    fun `goalProgressCalculator uses latest value for AT_MOST and keeps second same-day observation`() {
        val spec = GoalCriterionSpec(
            id = 1,
            type = GoalCriterionType.BODY_WEIGHT,
            condition = GoalCondition.AT_MOST,
            unit = GoalUnit.KG,
            targetValue = 80.0,
            startEpochDay = 10,
        )
        val regressed = GoalProgressCalculator.calculate(
            spec,
            listOf(
                GoalObservation(10, 90.0),
                GoalObservation(12, 82.0), // было 80%
                GoalObservation(15, 88.0), // откат обратно к 88 кг -> 20%
            ),
        )
        assertEquals(20, regressed.percent)

        val sameDay = GoalProgressCalculator.calculate(
            spec,
            listOf(
                GoalObservation(10, 90.0),
                GoalObservation(10, 85.0),
            ),
        )
        assertEquals(50, sameDay.percent)
    }

    @Test
    fun `gemini parser skips thought part and metrics tie-breaks equal max weight by reps`() {
        val raw = """
            {
              "candidates": [{
                "content": {
                  "parts": [
                    { "thought": true, "text": "thinking..." },
                    { "text": "[{\"name\":\"Яблоко\",\"grams\":150,\"kcal\":78,\"protein\":0.4,\"fat\":0.3,\"carbs\":21}]" }
                  ]
                }
              }]
            }
        """.trimIndent()
        val analysis = GeminiNutritionClient().parse(raw)
        assertTrue(analysis is NutritionAnalysis.Success)
        assertEquals("Яблоко", (analysis as NutritionAnalysis.Success).items.single().name)

        val record = Metrics.exerciseRecord(
            exerciseId = 1,
            history = listOf(
                SessionResult(
                    sessionId = 1,
                    date = LocalDate.of(2026, 12, 1),
                    sets = listOf(
                        WorkSet(weightKg = 100.0, reps = 5, rir = null),
                        WorkSet(weightKg = 100.0, reps = 10, rir = null),
                    ),
                ),
            ),
        )
        assertEquals(10, record!!.bestWeightReps)
    }

    @Test
    fun `dismissed general warmup stays hidden across AppSettings reload and resets for next session`() {
        settings.markWarmupDone(42L)
        val reloaded = AppSettings(context)
        assertEquals(42L, reloaded.warmupDoneSessionId.value)

        reloaded.clearWarmupDone()
        assertEquals(0L, reloaded.warmupDoneSessionId.value)
    }

    @Test
    fun `widget palette uses contrasting light accent on dark background and dark accent on light`() {
        val darkPalette = ru.gigagym.app.ui.widget.resolveWidgetPalette(
            context = context,
            themeMode = ru.gigagym.app.data.model.ThemeMode.DARK,
            dynamicColor = false,
        )
        val lightPalette = ru.gigagym.app.ui.widget.resolveWidgetPalette(
            context = context,
            themeMode = ru.gigagym.app.data.model.ThemeMode.LIGHT,
            dynamicColor = false,
        )
        assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(darkPalette.accent, darkPalette.background) >= 7.0)
        assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(darkPalette.text, darkPalette.background) >= 10.0)
        assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(lightPalette.accent, lightPalette.background) >= 4.5)
        assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(lightPalette.text, lightPalette.background) >= 10.0)
    }

    @Test
    fun `per-exercise weight step updates independently and validates bounds`() = runBlocking {
        val firstId = repository.upsertExercise(
            ExerciseEntity(
                name = "Жим лёжа",
                muscleGroup = MuscleGroup.CHEST,
                equipment = Equipment.BARBELL,
                weightStepKg = 2.5,
                repMin = 6,
                repMax = 10,
                restSeconds = 120,
                instructions = "",
            ),
        )
        val secondId = repository.upsertExercise(
            ExerciseEntity(
                name = "Разведение гантелей",
                muscleGroup = MuscleGroup.CHEST,
                equipment = Equipment.DUMBBELL,
                weightStepKg = 2.0,
                repMin = 10,
                repMax = 15,
                restSeconds = 60,
                instructions = "",
            ),
        )

        repository.updateExerciseWeightStep(firstId, 5.0)
        assertEquals(5.0, repository.exerciseById(firstId)!!.weightStepKg, 0.0001)
        assertEquals(2.0, repository.exerciseById(secondId)!!.weightStepKg, 0.0001)

        repository.updateExerciseWeightStep(secondId, 0.1)
        assertEquals(0.25, repository.exerciseById(secondId)!!.weightStepKg, 0.0001)

        repository.updateExerciseWeightStep(secondId, 120.0)
        assertEquals(50.0, repository.exerciseById(secondId)!!.weightStepKg, 0.0001)

        repository.updateExerciseWeightStep(secondId, Double.NaN)
        assertEquals(50.0, repository.exerciseById(secondId)!!.weightStepKg, 0.0001)
    }
}
