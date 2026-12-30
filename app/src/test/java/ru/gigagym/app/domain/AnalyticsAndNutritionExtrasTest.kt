package ru.gigagym.app.domain

import android.content.Context
import android.graphics.Color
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
import org.robolectric.annotation.GraphicsMode
import ru.gigagym.app.data.backup.BackupManager
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.media.PhotoStore
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.ThemeMode
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.ui.progress.PeriodDigestShareRenderer
import ru.gigagym.app.ui.widget.StepsNutritionWidgetSnapshot
import ru.gigagym.app.ui.widget.buildNutritionSubtitle
import ru.gigagym.app.ui.widget.formatIntSpaced
import ru.gigagym.app.ui.widget.renderWidgetRingBitmap
import ru.gigagym.app.ui.widget.resolveWidgetPalette
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AnalyticsAndNutritionExtrasTest {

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

    // ------------------------------------------------------------ #9 Strength Standards

    @Test
    fun `strength standards calculates realistic DOTS Wilks and lift tiers`() {
        val dotsMale = StrengthStandards.dots(totalKg = 500.0, bodyWeightKg = 80.0, sex = LifterSex.MALE)
        val dotsFemale = StrengthStandards.dots(totalKg = 350.0, bodyWeightKg = 63.0, sex = LifterSex.FEMALE)
        val wilksMale = StrengthStandards.wilks(totalKg = 500.0, bodyWeightKg = 80.0, sex = LifterSex.MALE)

        assertTrue("DOTS 500@80M should be ~340..360, was $dotsMale", dotsMale in 330.0..365.0)
        assertTrue("DOTS 350@63F should be ~355..400, was $dotsFemale", dotsFemale in 350.0..410.0)
        assertTrue("Wilks 500@80M should be ~330..360, was $wilksMale", wilksMale in 325.0..365.0)

        val squat = exercise(1, "Приседания со штангой", MuscleGroup.LEGS, Equipment.BARBELL)
        val bench = exercise(2, "Жим штанги лёжа", MuscleGroup.CHEST, Equipment.BARBELL)
        val deadlift = exercise(3, "Становая тяга", MuscleGroup.BACK, Equipment.BARBELL)
        val ohp = exercise(4, "Армейский жим стоя", MuscleGroup.SHOULDERS, Equipment.BARBELL)
        val exMap = listOf(squat, bench, deadlift, ohp).associateBy { it.id }

        val today = LocalDate.of(2026, 5, 10)
        val session = sessionWithSets(
            id = 1,
            date = today,
            sets = listOf(
                completedSet(1, 1, 140.0, 5), // e1RM ≈ 163.3 kg -> >2.0x BW @ 80 kg (ADVANCED)
                completedSet(1, 2, 100.0, 5), // e1RM ≈ 116.7 kg -> ~1.46x BW (INTERMEDIATE)
                completedSet(1, 3, 180.0, 1), // e1RM = 180 kg -> 2.25x BW (ADVANCED)
                completedSet(1, 4, 60.0, 5),  // e1RM ≈ 70 kg -> 0.88x BW (INTERMEDIATE)
            ),
        )

        val summary = StrengthStandards.evaluate(
            sessions = listOf(session),
            exercisesById = exMap,
            bodyWeightKg = 80.0,
            sex = LifterSex.MALE,
        )
        assertNotNull(summary)
        summary!!
        assertEquals(4, summary.lifts.size)
        assertNotNull(summary.big3TotalKg)
        assertNotNull(summary.dots)
        assertNotNull(summary.wilks)
        assertEquals(StrengthTier.ADVANCED, summary.lifts.first { it.liftLabel == "Присед" }.tier)
        assertEquals(StrengthTier.INTERMEDIATE, summary.lifts.first { it.liftLabel == "Жим лёжа" }.tier)

        assertNull(
            StrengthStandards.evaluate(
                sessions = listOf(session),
                exercisesById = exMap,
                bodyWeightKg = null,
            ),
        )
    }

    // ------------------------------------------------------------ #10 Year Heatmap

    @Test
    fun `year heatmap builds 52 weeks filters by muscle and computes streak`() {
        val chest = exercise(1, "Жим штанги лёжа", MuscleGroup.CHEST, Equipment.BARBELL)
        val legs = exercise(2, "Приседания со штангой", MuscleGroup.LEGS, Equipment.BARBELL)
        val exMap = mapOf(chest.id to chest, legs.id to legs)
        val today = LocalDate.of(2026, 5, 10)

        val sessions = listOf(
            sessionWithSets(1, today.minusDays(2), listOf(completedSet(1, chest.id, 80.0, 8))),
            sessionWithSets(2, today.minusDays(1), listOf(completedSet(2, legs.id, 100.0, 5))),
            sessionWithSets(3, today, listOf(completedSet(3, chest.id, 85.0, 8), completedSet(3, chest.id, 85.0, 8))),
        )

        val all = YearActivityHeatmap.build(sessions, exMap, today, muscleFilter = null, weeksCount = 52)
        assertEquals(52, all.weeks.size)
        assertTrue(all.weeks.all { it.size == 7 })
        assertEquals(3, all.totalWorkouts)
        assertEquals(3, all.activeDays)
        assertEquals(3, all.longestStreakDays)

        val chestOnly = YearActivityHeatmap.build(sessions, exMap, today, muscleFilter = MuscleGroup.CHEST, weeksCount = 52)
        assertEquals(2, chestOnly.totalWorkouts)
        assertEquals(2, chestOnly.activeDays)
        assertEquals(1, chestOnly.longestStreakDays)
    }

    // ------------------------------------------------------------ #11 Muscle Balance

    @Test
    fun `muscle balance detects push heavy imbalance and balanced split`() {
        val bench = exercise(1, "Жим штанги лёжа", MuscleGroup.CHEST, Equipment.BARBELL)
        val row = exercise(2, "Тяга штанги в наклоне", MuscleGroup.BACK, Equipment.BARBELL)
        val squat = exercise(3, "Приседания со штангой", MuscleGroup.LEGS, Equipment.BARBELL)
        val rdl = exercise(4, "Румынская тяга", MuscleGroup.LEGS, Equipment.BARBELL)
        val exMap = listOf(bench, row, squat, rdl).associateBy { it.id }
        val today = LocalDate.of(2026, 5, 10)

        val pushHeavy = sessionWithSets(
            1,
            today,
            sets = List(10) { completedSet(1, bench.id, 80.0, 8) } +
                List(2) { completedSet(1, row.id, 70.0, 8) },
        )
        val reportImbalanced = MuscleBalanceAnalyzer.analyze(listOf(pushHeavy), exMap, today, windowDays = 28)
        val pullPushAxis = reportImbalanced.axes.first { it.title == "Тяга / Жим" }
        assertEquals(BalanceStatus.RIGHT_DOMINANT, pullPushAxis.status)

        val balanced = sessionWithSets(
            2,
            today,
            sets = List(8) { completedSet(2, bench.id, 80.0, 8) } +
                List(8) { completedSet(2, row.id, 70.0, 8) } +
                List(5) { completedSet(2, squat.id, 100.0, 6) } +
                List(5) { completedSet(2, rdl.id, 90.0, 8) },
        )
        val reportBalanced = MuscleBalanceAnalyzer.analyze(listOf(balanced), exMap, today, windowDays = 28)
        assertTrue(reportBalanced.axes.all { it.status == BalanceStatus.BALANCED })
    }

    // ------------------------------------------------------------ #12 Period Digest & PNG

    @Test
    fun `period digest computes deltas PRs nutrition and renders 1080x1350 PNG`() {
        val bench = exercise(1, "Жим штанги лёжа", MuscleGroup.CHEST, Equipment.BARBELL)
        val exMap = mapOf(bench.id to bench)
        val today = LocalDate.of(2026, 5, 10)

        val prevSession = sessionWithSets(1, today.minusDays(10), listOf(completedSet(1, bench.id, 80.0, 5)))
        val curSession1 = sessionWithSets(2, today.minusDays(2), listOf(completedSet(2, bench.id, 90.0, 5)))
        val curSession2 = sessionWithSets(3, today, listOf(completedSet(3, bench.id, 95.0, 5)))

        val nutrition = listOf(
            NutritionEntryEntity(
                epochDay = today.toEpochDay(),
                meal = "LUNCH",
                name = "Курица с рисом",
                grams = 300.0,
                kcal = 2200,
                proteinG = 150.0,
                fatG = 60.0,
                carbsG = 240.0,
                createdAt = 1L,
            ),
        )

        val digest = PeriodDigestCalculator.build(
            period = DigestPeriod.WEEK,
            today = today,
            sessions = listOf(prevSession, curSession1, curSession2),
            exercisesById = exMap,
            nutritionEntries = nutrition,
            todaySteps = 8_500,
            stepsTarget = 10_000,
        )
        assertEquals(2, digest.workouts)
        assertEquals(1, digest.workoutsDelta)
        assertEquals(1, digest.newRecords)
        assertEquals(2200, digest.avgKcal)
        assertEquals(150, digest.avgProteinG)
        assertEquals(8_500, digest.todaySteps)

        val darkBmp = PeriodDigestShareRenderer.render(digest, dark = true)
        assertEquals(1080, darkBmp.width)
        assertEquals(1350, darkBmp.height)
        assertTrue(hasNonUniformPixels(darkBmp))

        val lightBmp = PeriodDigestShareRenderer.render(digest, dark = false)
        assertEquals(1080, lightBmp.width)
        assertEquals(1350, lightBmp.height)
        assertTrue(hasNonUniformPixels(lightBmp))
    }

    // ------------------------------------------------------------ #15 Water & #16 Meal Templates + Backup

    @Test
    fun `water tracker is opt-in by default and persists water logs and meal templates across backup`() = runBlocking {
        // По умолчанию трекер воды выключен (опциональное включение в настройках)
        assertFalse(settings.current.waterTrackerEnabled)
        assertEquals(2_500, settings.current.waterTargetMl)
        assertEquals(2_800, MealTemplateCodec.recommendedWaterMl(80.0))

        settings.update { it.copy(waterTrackerEnabled = true, waterTargetMl = 2_800) }
        assertTrue(settings.current.waterTrackerEnabled)
        assertEquals(2_800, settings.current.waterTargetMl)

        val day = LocalDate.of(2026, 5, 10).toEpochDay()
        repository.addWaterMl(day, 250)
        repository.addWaterMl(day, 500)
        repository.addWaterMl(day, -250)
        assertEquals(500, repository.waterMlOnce(day))
        // Не уходит в минус
        repository.addWaterMl(day, -2000)
        assertEquals(0, repository.waterMlOnce(day))
        repository.addWaterMl(day, 750)
        assertEquals(750, repository.waterMlOnce(day))

        val items = listOf(
            MealTemplateItem("Овсянка", grams = 80.0, kcal = 280, proteinG = 10.0, fatG = 5.0, carbsG = 48.0),
            MealTemplateItem("Протеин", grams = 30.0, kcal = 120, proteinG = 24.0, fatG = 1.5, carbsG = 2.0),
        )
        val templateId = repository.saveMealTemplate(0L, "Белковый завтрак", items)
        assertTrue(templateId > 0L)

        val templates = repository.mealTemplates.first()
        assertEquals(1, templates.size)
        val logged = repository.logMealTemplate(templates.first(), day, multiplier = 1.5)
        assertEquals(1, logged)
        val entries = repository.nutritionEntriesOnce(day)
        assertEquals(1, entries.size)
        assertEquals(600, entries.first().kcal)
        assertEquals(51.0, entries.first().proteinG, 0.1)

        // Полный бэкап -> очистка -> импорт сохраняет воду, шаблоны и настройки
        repository.upsertExercise(exercise(0, "Жим штанги лёжа", MuscleGroup.CHEST, Equipment.BARBELL))
        val backup = BackupManager(db, PhotoStore(context))
        val json = backup.exportJson(settings.current)
        repository.resetAllData()
        assertEquals(0, repository.waterMlOnce(day))
        assertTrue(repository.mealTemplates.first().isEmpty())

        val result = backup.importJson(json)
        assertTrue("Import failed: ${result.error}", result.success)
        assertEquals(750, repository.waterMlOnce(day))
        assertEquals(1, repository.mealTemplates.first().size)
        assertEquals("Белковый завтрак", repository.mealTemplates.first().first().name)
        assertEquals(true, result.settings?.waterTrackerEnabled)
        assertEquals(2_800, result.settings?.waterTargetMl)
    }

    // ------------------------------------------------------------ #23 Steps & Nutrition Widget

    @Test
    fun `steps nutrition widget snapshot math subtitle and ring bitmap rendering`() {
        val snap = StepsNutritionWidgetSnapshot(
            steps = 7_500,
            stepsTarget = 10_000,
            kcal = 1_800,
            kcalTarget = 2_400,
            proteinG = 135,
            proteinTargetG = 160,
            waterEnabled = true,
            waterMl = 1_500,
            themeMode = ThemeMode.DARK,
            dynamicColor = false,
        )
        assertEquals(0.75f, snap.stepsFraction, 0.001f)
        assertEquals("75%", snap.stepsPercentText)
        assertEquals(0.75f, snap.kcalFraction, 0.001f)
        assertEquals("75%", snap.kcalPercentText)
        assertEquals("7 500", formatIntSpaced(7_500))
        val subtitle = buildNutritionSubtitle(snap)
        assertTrue("Expected protein & water in '$subtitle'", subtitle.contains("135/160") && subtitle.contains("1,5 л"))

        val palette = resolveWidgetPalette(context, ThemeMode.DARK, dynamicColor = false)
        val bmp = renderWidgetRingBitmap(
            fraction = snap.stepsFraction,
            centerLabel = snap.stepsPercentText,
            trackColor = palette.track,
            accentColor = palette.accent,
            textColor = palette.text,
            sizePx = 128,
        )
        assertEquals(128, bmp.width)
        assertEquals(128, bmp.height)
        assertTrue(hasNonUniformPixels(bmp))
    }

    // ------------------------------------------------------------ Helpers

    private fun exercise(id: Long, name: String, group: MuscleGroup, eq: Equipment) = ExerciseEntity(
        id = id,
        name = name,
        muscleGroup = group,
        equipment = eq,
        weightStepKg = 2.5,
        repMin = 5,
        repMax = 10,
        restSeconds = 120,
        instructions = "",
    )

    private fun sessionWithSets(id: Long, date: LocalDate, sets: List<SetLogEntity>): SessionWithData {
        val ms = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return SessionWithData(
            session = SessionEntity(id = id, startedAt = ms, finishedAt = ms + 3600_000L, title = "Тренировка $id"),
            sessionExercises = emptyList(),
            sets = sets,
        )
    }

    private fun completedSet(sessionId: Long, exerciseId: Long, weightKg: Double, reps: Int) = SetLogEntity(
        sessionId = sessionId,
        exerciseId = exerciseId,
        setNumber = 1,
        weightKg = weightKg,
        reps = reps,
        isWarmup = false,
        isCompleted = true,
        loggedAt = 1L,
    )

    private fun hasNonUniformPixels(bmp: android.graphics.Bitmap): Boolean {
        val first = bmp.getPixel(0, 0)
        val stepX = (bmp.width / 16).coerceAtLeast(1)
        val stepY = (bmp.height / 16).coerceAtLeast(1)
        for (y in 0 until bmp.height step stepY) {
            for (x in 0 until bmp.width step stepX) {
                val p = bmp.getPixel(x, y)
                if (p != first && Color.alpha(p) > 0) return true
            }
        }
        return false
    }
}
