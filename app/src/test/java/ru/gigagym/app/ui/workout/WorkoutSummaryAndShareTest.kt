package ru.gigagym.app.ui.workout

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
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
import org.robolectric.annotation.GraphicsMode
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SessionExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WorkoutSummaryAndShareTest {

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
    fun buildSummaryPreservesWorkoutOrderComputesPrDetailsAndMuscleBreakdown() = runBlocking {
        val benchId = repository.upsertExercise(
            exercise("Жим штанги лёжа", MuscleGroup.CHEST, Equipment.BARBELL),
        )
        val ohpId = repository.upsertExercise(
            exercise("Жим гантелей сидя", MuscleGroup.SHOULDERS, Equipment.DUMBBELL),
        )
        val tricepId = repository.upsertExercise(
            exercise("Разгибание на трицепс на блоке", MuscleGroup.ARMS, Equipment.CABLE),
        )
        val skippedId = repository.upsertExercise(
            exercise("Сведения в бабочке", MuscleGroup.CHEST, Equipment.MACHINE),
        )

        // Прошлая тренировка (для сравнения объёма и базы PR).
        val prevDay = LocalDate.of(2026, 12, 20)
        val prevStart = prevDay.atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val prevSessionId = db.sessionDao().upsertSession(
            SessionEntity(
                startedAt = prevStart,
                finishedAt = prevStart + 50 * 60_000L,
                title = "Грудь и плечи",
            ),
        )
        logWorkingSets(prevSessionId, benchId, prevStart, listOf(80.0 to 6, 80.0 to 6, 80.0 to 6))
        logWorkingSets(prevSessionId, ohpId, prevStart + 60_000L, listOf(22.0 to 8, 22.0 to 8))

        // Текущая тренировка: сначала плечи (sortOrder 0), потом грудь (1), потом руки (2), пропуск (3).
        val today = LocalDate.of(2026, 12, 28)
        val todayStart = today.atTime(19, 15).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val currentSessionId = db.sessionDao().upsertSession(
            SessionEntity(
                startedAt = todayStart,
                finishedAt = todayStart + 58 * 60_000L,
                title = "Грудь и плечи",
                note = "Отличный темп, жим пошёл легко",
            ),
        )
        listOf(
            SessionExerciseEntity(sessionId = currentSessionId, exerciseId = ohpId, sortOrder = 0, plannedSets = 3, repMin = 6, repMax = 10),
            SessionExerciseEntity(sessionId = currentSessionId, exerciseId = benchId, sortOrder = 1, plannedSets = 4, repMin = 6, repMax = 10),
            SessionExerciseEntity(sessionId = currentSessionId, exerciseId = tricepId, sortOrder = 2, plannedSets = 3, repMin = 10, repMax = 15),
            SessionExerciseEntity(sessionId = currentSessionId, exerciseId = skippedId, sortOrder = 3, plannedSets = 3, repMin = 10, repMax = 15, isSkipped = true),
        ).forEach { db.sessionDao().upsertSessionExercise(it) }
        logWorkingSets(currentSessionId, ohpId, todayStart + 10_000L, listOf(24.0 to 8, 24.0 to 8, 24.0 to 8))
        logWorkingSets(currentSessionId, benchId, todayStart + 60_000L, listOf(85.0 to 6, 85.0 to 6, 85.0 to 6, 80.0 to 8))
        logWorkingSets(currentSessionId, tricepId, todayStart + 120_000L, listOf(30.0 to 12, 30.0 to 12, 30.0 to 12))

        // Более поздняя тренировка (не должна «затирать» рекорды текущей при просмотре из Истории).
        val futureStart = today.plusDays(4).atTime(19, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val futureSessionId = db.sessionDao().upsertSession(
            SessionEntity(
                startedAt = futureStart,
                finishedAt = futureStart + 55 * 60_000L,
                title = "Грудь и плечи",
            ),
        )
        logWorkingSets(futureSessionId, benchId, futureStart + 10_000L, listOf(100.0 to 6))

        val loaded = WorkoutSummaryViewModel.buildSummary(repository, currentSessionId)
        assertTrue(loaded is SummaryLoadState.Ready)
        val data = (loaded as SummaryLoadState.Ready).data

        // Порядок упражнений соответствует плану тренировки, а не алфавиту!
        assertEquals(listOf(ohpId, benchId, tricepId), data.exercises.map { it.exerciseId })
        assertEquals(1, data.skipped.size)
        assertEquals("Сведения в бабочке", data.skipped.single().second)

        // Оба упражнения с историей (жим лёжа и жим гантелей) побили прошлый e1RM.
        assertEquals(2, data.records)
        assertEquals(2, data.prDetails.size)
        val benchPr = data.prDetails.first { it.exerciseId == benchId }
        assertEquals("85 кг × 6", benchPr.bestSetLabel)
        assertTrue(benchPr.deltaKg > 5.0)

        // Мышечная разбивка: Грудь 4 подх., Плечи 3 подх., Руки 3 подх.
        assertEquals(mapOf(MuscleGroup.CHEST to 4, MuscleGroup.SHOULDERS to 3, MuscleGroup.ARMS to 3), data.muscleSets)
        assertEquals(MuscleGroup.CHEST, data.muscleBreakdown.first().muscleGroup)
        assertEquals(40, data.muscleBreakdown.first().sharePercent)

        // Сравнение с прошлой тренировкой.
        assertNotNull(data.comparison)
        assertTrue(data.comparison!!.deltaVolumeKg > 0.0)
        assertEquals(5, data.comparison!!.deltaWorkingSets)
        assertEquals(8, data.comparison!!.deltaDurationMinutes)
    }

    @Test
    fun timedAndBodyweightOnlySessionHasZeroVolumeAndValidSummary() = runBlocking {
        val plankId = repository.upsertExercise(
            exercise("Планка на локтях", MuscleGroup.CORE, Equipment.BODYWEIGHT, isTimed = true),
        )
        val pullupId = repository.upsertExercise(
            exercise("Подтягивания широким хватом", MuscleGroup.BACK, Equipment.BODYWEIGHT),
        )
        val start = LocalDate.of(2026, 12, 28).atTime(10, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val sessionId = db.sessionDao().upsertSession(
            SessionEntity(startedAt = start, finishedAt = start + 35 * 60_000L, title = "Турник и кор"),
        )
        db.sessionDao().upsertSet(
            SetLogEntity(
                sessionId = sessionId,
                exerciseId = plankId,
                setNumber = 1,
                weightKg = 0.0,
                reps = 0,
                durationSeconds = 75,
                isCompleted = true,
                loggedAt = start + 1000,
            ),
        )
        db.sessionDao().upsertSet(
            SetLogEntity(
                sessionId = sessionId,
                exerciseId = pullupId,
                setNumber = 1,
                weightKg = 0.0,
                reps = 12,
                isCompleted = true,
                loggedAt = start + 2000,
            ),
        )

        val state = WorkoutSummaryViewModel.buildSummary(repository, sessionId)
        assertTrue(state is SummaryLoadState.Ready)
        val data = (state as SummaryLoadState.Ready).data
        assertFalse(data.hasVolume)
        assertEquals(0.0, data.volumeKg, 0.0)
        assertEquals(2, data.workingSets)
        assertNull(data.exercises.first { it.exerciseId == plankId }.bestE1rmKg)
        assertEquals("75 с", data.exercises.first { it.exerciseId == plankId }.bestSetLabel)
        assertEquals("12 повт.", data.exercises.first { it.exerciseId == pullupId }.bestSetLabel)
    }

    @Test
    fun tonnageFormattingAndHeatTiersCoverEdgeCases() {
        assertEquals("0 кг", formatTonnageKg(0.0))
        assertEquals("840 кг", formatTonnageKg(840.0))
        assertEquals("6 480 кг", formatTonnageKg(6480.0))
        assertEquals("10 т", formatTonnageKg(9999.6))
        assertEquals("12,4 т", formatTonnageKg(12_420.0))

        assertEquals("< 1 мин", formatSummaryDuration(0))
        assertEquals("45 мин", formatSummaryDuration(45))

        assertEquals("0 кг", formatSignedDeltaKg(-0.001))
        assertEquals("+1 250,5 кг", formatSignedDeltaKg(1250.5))
        assertEquals("−1 400 кг", formatSignedDeltaKg(-1400.0000001))
        assertEquals("", formatDeltaPercentPart(0))
        assertEquals(" (−12%)", formatDeltaPercentPart(-12))

        assertEquals(listOf(34, 33, 33), apportionPercentages(listOf(1, 1, 1)))
        assertEquals(100, apportionPercentages(listOf(7, 6, 3, 2)).sum())
        assertEquals("1 группа", formatMuscleGroupCount(1))
        assertEquals("2 группы", formatMuscleGroupCount(2))
        assertEquals("5 групп", formatMuscleGroupCount(5))

        assertEquals(0, sessionHeatTier(0, 6))
        assertEquals(1, sessionHeatTier(1, 8))
        assertEquals(2, sessionHeatTier(4, 8))
        assertEquals(3, sessionHeatTier(8, 8))
        assertEquals(2, sessionHeatTier(2, 2))
    }

    @Test
    fun bodyweightHistoryToWeightedSetDoesNotFireFalsePrAndUnrelatedGenericSessionsSkipComparison() = runBlocking {
        val pullupId = repository.upsertExercise(
            exercise("Подтягивания", MuscleGroup.BACK, Equipment.BODYWEIGHT),
        )
        val squatId = repository.upsertExercise(
            exercise("Приседания со штангой", MuscleGroup.LEGS, Equipment.BARBELL),
        )
        val day1 = LocalDate.of(2026, 12, 18).atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val s1 = db.sessionDao().upsertSession(
            SessionEntity(startedAt = day1, finishedAt = day1 + 30 * 60_000L, title = "Турник"),
        )
        logWorkingSets(s1, pullupId, day1 + 1000, listOf(0.0 to 10, 0.0 to 10))

        // Прошлая свободная «Тренировка» на ноги — не пересекается с подтягиваниями.
        val dayLegs = LocalDate.of(2026, 12, 22).atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val sLegs = db.sessionDao().upsertSession(
            SessionEntity(startedAt = dayLegs, finishedAt = dayLegs + 40 * 60_000L, title = "Тренировка"),
        )
        logWorkingSets(sLegs, squatId, dayLegs + 1000, listOf(100.0 to 5, 100.0 to 5))

        val day2 = LocalDate.of(2026, 12, 25).atTime(18, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val s2 = db.sessionDao().upsertSession(
            SessionEntity(startedAt = day2, finishedAt = day2 + 35 * 60_000L, title = "Тренировка"),
        )
        logWorkingSets(s2, pullupId, day2 + 1000, listOf(10.0 to 8))

        val loaded = WorkoutSummaryViewModel.buildSummary(repository, s2)
        assertTrue(loaded is SummaryLoadState.Ready)
        val data = (loaded as SummaryLoadState.Ready).data
        assertEquals("0 kg bodyweight history must not trigger a bogus weighted PR", 0, data.records)
        assertTrue(data.prDetails.isEmpty())
        assertNull("Unrelated free workouts named 'Тренировка' must not compare volume", data.comparison)
    }

    @Test
    fun androidAnatomyParserRetainsEverySingleSvgPathWithoutDrops() {
        val expectedFront = ru.gigagym.app.ui.today.MuscleBodyPaths.front.sumOf { it.paths.size }
        val expectedBack = ru.gigagym.app.ui.today.MuscleBodyPaths.back.sumOf { it.paths.size }
        assertEquals(expectedFront, sharedFrontBodyParts.sumOf { it.androidPaths.size })
        assertEquals(expectedBack, sharedBackBodyParts.sumOf { it.androidPaths.size })
        assertTrue(expectedFront > 20)
        assertTrue(expectedBack > 20)
    }

    @Test
    fun shareCardRendererProducesExactDimensionsTransparencyAndValidPngCache() {
        val rich = sampleRichSummary()
        val dumpDir = System.getenv("GIGAGYM_DUMP_SHARE_CARDS")?.takeIf { it.isNotBlank() }?.let { File(it).apply { mkdirs() } }

        val scenarios = listOf(
            "01_post_dark_rich" to (rich to ShareCardOptions(ShareCardFormat.POST_4_5, ShareCardTheme.DARK)),
            "02_post_light_rich" to (rich to ShareCardOptions(ShareCardFormat.POST_4_5, ShareCardTheme.LIGHT)),
            "03_post_transparent_rich" to (rich to ShareCardOptions(ShareCardFormat.POST_4_5, ShareCardTheme.TRANSPARENT)),
            "04_story_dark_rich" to (rich to ShareCardOptions(ShareCardFormat.STORY_9_16, ShareCardTheme.DARK)),
            "05_story_transparent_rich" to (rich to ShareCardOptions(ShareCardFormat.STORY_9_16, ShareCardTheme.TRANSPARENT)),
            "06_post_dark_long_names_overflow" to (sampleLongOverflowSummary() to ShareCardOptions(ShareCardFormat.POST_4_5, ShareCardTheme.DARK)),
            "07_post_light_bodyweight_no_pr" to (sampleBodyweightSummary() to ShareCardOptions(ShareCardFormat.POST_4_5, ShareCardTheme.LIGHT)),
            "08_post_dark_muscle_only" to (
                rich to ShareCardOptions(
                    format = ShareCardFormat.POST_4_5,
                    theme = ShareCardTheme.DARK,
                    showMuscleMap = true,
                    showExercises = false,
                    showRecords = false,
                )
            ),
            "09_post_dark_negative_delta_deload" to (
                rich.copy(
                    session = rich.session.copy(session = rich.session.session.copy(title = "Разгрузка · Техника")),
                    records = 0,
                    prDetails = emptyList(),
                    exercises = rich.exercises.take(2).map { it.copy(record = false, prDetail = null) },
                    volumeKg = 4200.0,
                    workingSets = 10,
                    comparison = PreviousSessionComparison(
                        date = LocalDate.of(2026, 12, 21),
                        previousVolumeKg = 5600.0,
                        deltaVolumeKg = -1400.0,
                        deltaPercent = -25,
                        deltaWorkingSets = -4,
                        deltaDurationMinutes = -12,
                    ),
                ) to ShareCardOptions(ShareCardFormat.POST_4_5, ShareCardTheme.DARK)
            ),
            "10_post_dark_minimal_all_toggles_off" to (
                rich to ShareCardOptions(
                    format = ShareCardFormat.POST_4_5,
                    theme = ShareCardTheme.DARK,
                    showMuscleMap = false,
                    showExercises = false,
                    showRecords = false,
                    showComparison = false,
                )
            ),
        )

        scenarios.forEach { (name, pair) ->
            val (data, opts) = pair
            val bmp = WorkoutShareCardRenderer.render(data, opts, scale = 1f)
            assertEquals(opts.format.widthPx, bmp.width)
            assertEquals(opts.format.heightPx, bmp.height)

            // Проверяем прозрачный угол у стикера и непрозрачный фон у тёмной/светлой темы.
            val cornerAlpha = Color.alpha(bmp.getPixel(4, 4))
            if (opts.theme == ShareCardTheme.TRANSPARENT) {
                assertEquals("Sticker corner must be transparent for $name", 0, cornerAlpha)
            } else {
                assertEquals("Opaque card corner must have alpha 255 for $name", 255, cornerAlpha)
            }

            if (dumpDir != null) {
                val outFile = File(dumpDir, "$name.png")
                FileOutputStream(outFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            bmp.recycle()
        }

        // Проверяем запись и ротацию кэша в WorkoutShareExporter.
        val sampleBmp = WorkoutShareCardRenderer.render(rich, ShareCardOptions(), scale = 0.5f)
        repeat(8) { idx ->
            val file = WorkoutShareExporter.writeSharePng(context, sampleBmp, sessionId = 99L, suffix = "t$idx")
            assertTrue(file.exists() && file.length() > 1_000L)
            Thread.sleep(2)
        }
        sampleBmp.recycle()
        val cachedFiles = File(context.cacheDir, "shares").listFiles().orEmpty()
        assertTrue("Expected cache pruning <= 6 files, got ${cachedFiles.size}", cachedFiles.size <= 6)

        val shareText = WorkoutShareExporter.buildShareText(rich)
        assertTrue(shareText.contains("GigaGym"))
        assertTrue(shareText.contains("Рекорды (2):"))

        // Проверяем подготовку Intent с ClipData и флагами выдачи прав для API 26-36.
        val intentBmp = WorkoutShareCardRenderer.render(rich, ShareCardOptions(), scale = 0.5f)
        val chooser = WorkoutShareExporter.prepareShareImageIntent(context, intentBmp, rich, ShareCardOptions())
        intentBmp.recycle()
        assertNotNull("Chooser ClipData must be set for API 26-28 FileProvider grants", chooser.clipData)
        assertTrue(chooser.flags and android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertTrue(chooser.flags and android.content.Intent.FLAG_ACTIVITY_NEW_TASK != 0)
    }

    private suspend fun logWorkingSets(
        sessionId: Long,
        exerciseId: Long,
        baseLoggedAt: Long,
        sets: List<Pair<Double, Int>>,
    ) {
        sets.forEachIndexed { idx, (weight, reps) ->
            db.sessionDao().upsertSet(
                SetLogEntity(
                    sessionId = sessionId,
                    exerciseId = exerciseId,
                    setNumber = idx + 1,
                    weightKg = weight,
                    reps = reps,
                    isWarmup = false,
                    isCompleted = true,
                    loggedAt = baseLoggedAt + idx * 1_000L,
                ),
            )
        }
    }

    private fun exercise(
        name: String,
        group: MuscleGroup,
        equipment: Equipment,
        isTimed: Boolean = false,
    ) = ExerciseEntity(
        name = name,
        muscleGroup = group,
        equipment = equipment,
        weightStepKg = 2.5,
        repMin = 6,
        repMax = 12,
        restSeconds = 90,
        instructions = "",
        isTimed = isTimed,
    )

    private fun sampleRichSummary(): SummaryData {
        val startedAt = LocalDate.of(2026, 12, 28)
            .atTime(19, 15)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        val pr1 = ExercisePrDetail(1L, "Жим штанги лёжа", "90 кг × 6", 108.0, 102.0, 6.0)
        val pr2 = ExercisePrDetail(2L, "Жим гантелей на наклонной", "32 кг × 8", 40.5, 38.0, 2.5)
        val exercises = listOf(
            ExerciseSummary(1L, "Жим штанги лёжа", MuscleGroup.CHEST, "90 кг × 6, 6, 6", "90 кг × 6", 108.0, 2160.0, 1920.0, 4, false, true, pr1),
            ExerciseSummary(2L, "Жим гантелей на наклонной", MuscleGroup.CHEST, "32 кг × 8, 8, 8", "32 кг × 8", 40.5, 768.0, 704.0, 3, false, true, pr2),
            ExerciseSummary(3L, "Армейский жим стоя", MuscleGroup.SHOULDERS, "55 кг × 6, 6, 6", "55 кг × 6", 66.0, 990.0, 930.0, 3, false, false, null),
            ExerciseSummary(4L, "Разгибание на трицепс с канатом", MuscleGroup.ARMS, "35 кг × 12, 12, 12", "35 кг × 12", 49.0, 1260.0, 1200.0, 3, false, false, null),
            ExerciseSummary(5L, "Махи гантелями в стороны", MuscleGroup.SHOULDERS, "14 кг × 15, 15, 14", "14 кг × 15", 21.0, 616.0, null, 3, false, false, null),
            ExerciseSummary(6L, "Скручивания на блоке (молитва)", MuscleGroup.CORE, "45 кг × 15, 15", "45 кг × 15", 67.5, 1350.0, null, 2, false, false, null),
        )
        return SummaryData(
            session = SessionWithData(
                session = SessionEntity(
                    id = 42L,
                    startedAt = startedAt,
                    finishedAt = startedAt + 64 * 60_000L,
                    title = "Верх тела · Жим и плечи",
                ),
                sessionExercises = emptyList(),
                sets = emptyList(),
            ),
            exercises = exercises,
            skipped = emptyList(),
            durationMinutes = 64,
            volumeKg = 7144.0,
            workingSets = 18,
            records = 2,
            prDetails = listOf(pr1, pr2),
            muscleBreakdown = listOf(
                SessionMuscleStat(MuscleGroup.CHEST, 7, 39),
                SessionMuscleStat(MuscleGroup.SHOULDERS, 6, 33),
                SessionMuscleStat(MuscleGroup.ARMS, 3, 17),
                SessionMuscleStat(MuscleGroup.CORE, 2, 11),
            ),
            muscleSets = mapOf(
                MuscleGroup.CHEST to 7,
                MuscleGroup.SHOULDERS to 6,
                MuscleGroup.ARMS to 3,
                MuscleGroup.CORE to 2,
            ),
            comparison = PreviousSessionComparison(
                date = LocalDate.of(2026, 12, 21),
                previousVolumeKg = 6610.0,
                deltaVolumeKg = 534.0,
                deltaPercent = 8,
                deltaWorkingSets = 2,
                deltaDurationMinutes = -4,
            ),
        )
    }

    private fun sampleLongOverflowSummary(): SummaryData {
        val base = sampleRichSummary()
        val extra = (7L..12L).map { idx ->
            ExerciseSummary(
                exerciseId = idx,
                name = "Болгарские выпады с гантелями в руках на высокой опоре #$idx",
                muscleGroup = if (idx % 2L == 0L) MuscleGroup.LEGS else MuscleGroup.BACK,
                summary = "24 кг × 10, 10, 10",
                bestSetLabel = "24 кг × 10",
                bestE1rmKg = 32.0,
                volumeKg = 720.0,
                sets = 3,
                record = idx == 7L,
                prDetail = if (idx == 7L) {
                    ExercisePrDetail(idx, "Болгарские выпады с гантелями в руках на высокой опоре", "24 кг × 10", 32.0, 29.5, 2.5)
                } else null,
            )
        }
        val all = base.exercises + extra
        return base.copy(
            session = base.session.copy(
                session = base.session.session.copy(
                    title = "Очень длинное название силовой фулл-боди тренировки на выносливость и силу",
                ),
            ),
            exercises = all,
            volumeKg = 14_820.0,
            workingSets = 36,
            records = 3,
            prDetails = base.prDetails + extra.mapNotNull { it.prDetail },
            muscleBreakdown = listOf(
                SessionMuscleStat(MuscleGroup.LEGS, 9, 25),
                SessionMuscleStat(MuscleGroup.BACK, 9, 25),
                SessionMuscleStat(MuscleGroup.CHEST, 7, 19),
                SessionMuscleStat(MuscleGroup.SHOULDERS, 6, 17),
                SessionMuscleStat(MuscleGroup.ARMS, 3, 8),
                SessionMuscleStat(MuscleGroup.CORE, 2, 6),
            ),
            muscleSets = mapOf(
                MuscleGroup.LEGS to 9,
                MuscleGroup.BACK to 9,
                MuscleGroup.CHEST to 7,
                MuscleGroup.SHOULDERS to 6,
                MuscleGroup.ARMS to 3,
                MuscleGroup.CORE to 2,
            ),
        )
    }

    private fun sampleBodyweightSummary(): SummaryData {
        val startedAt = LocalDate.of(2026, 12, 28)
            .atTime(8, 30)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        return SummaryData(
            session = SessionWithData(
                session = SessionEntity(
                    id = 43L,
                    startedAt = startedAt,
                    finishedAt = startedAt + 34 * 60_000L,
                    title = "Утренняя база · Турник и брусья",
                ),
                sessionExercises = emptyList(),
                sets = emptyList(),
            ),
            exercises = listOf(
                ExerciseSummary(1L, "Подтягивания широким хватом", MuscleGroup.BACK, "12, 11, 10, 9 повт.", "12 повт.", null, 0.0, null, 4, false, false, null),
                ExerciseSummary(2L, "Отжимания на брусьях", MuscleGroup.CHEST, "15, 14, 12 повт.", "15 повт.", null, 0.0, null, 3, false, false, null),
                ExerciseSummary(3L, "Планка на локтях", MuscleGroup.CORE, "90, 75, 60 с", "90 с", null, 0.0, null, 3, true, false, null),
            ),
            skipped = emptyList(),
            durationMinutes = 34,
            volumeKg = 0.0,
            workingSets = 10,
            records = 0,
            prDetails = emptyList(),
            muscleBreakdown = listOf(
                SessionMuscleStat(MuscleGroup.BACK, 4, 40),
                SessionMuscleStat(MuscleGroup.CHEST, 3, 30),
                SessionMuscleStat(MuscleGroup.CORE, 3, 30),
            ),
            muscleSets = mapOf(
                MuscleGroup.BACK to 4,
                MuscleGroup.CHEST to 3,
                MuscleGroup.CORE to 3,
            ),
            comparison = PreviousSessionComparison(
                date = LocalDate.of(2026, 12, 24),
                previousVolumeKg = 0.0,
                deltaVolumeKg = 0.0,
                deltaPercent = null,
                deltaWorkingSets = 2,
                deltaDurationMinutes = 3,
            ),
        )
    }
}
