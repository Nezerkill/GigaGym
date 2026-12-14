package ru.gigagym.app.data.backup

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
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
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalStatusHistoryEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.media.PhotoStore
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.ThemeMode
import ru.gigagym.app.data.settings.SettingsState
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class BackupManagerImportTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var manager: BackupManager
    private var rescheduleCalls = 0

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        rescheduleCalls = 0
        manager = BackupManager(db, PhotoStore(context)) { rescheduleCalls++ }
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun importAndExportPreserveGoalGraphAndUnits() = runBlocking {
        val payload = BackupPayload(
            schema = BackupManager.SCHEMA_VERSION,
            exercises = listOf(exerciseDto()),
            sessions = listOf(SessionDto(id = 5, startedAt = 1_000, finishedAt = 2_000, title = "Тренировка")),
            sets = listOf(
                SetDto(
                    id = 6,
                    sessionId = 5,
                    exerciseId = 1,
                    setNumber = 1,
                    weightKg = 40.0,
                    reps = 0,
                    loggedAt = 1_000,
                    durationSeconds = 90,
                ),
            ),
            goals = listOf(goalDto()),
            goalCriteria = listOf(criterionDto()),
            bodyMeasurements = listOf(
                BodyMeasurementDto(id = 30, epochDay = 20_010, type = "WAIST", centimeters = 78.5),
            ),
            goalTests = listOf(
                GoalTestDto(
                    id = 40,
                    criterionId = 20,
                    epochDay = 20_020,
                    value = 80.0,
                    comment = "Легко",
                    feeling = "Хорошо",
                    pain = "Нет",
                ),
            ),
            goalStatusHistory = listOf(
                GoalStatusHistoryDto(id = 50, goalId = 10, status = "ACHIEVED", epochDay = 20_050),
            ),
        )

        val result = manager.importJson(encode(payload))

        assertTrue(result.success)
        assertEquals(1, result.goals)
        assertEquals(1, result.measurements)
        assertEquals(1, rescheduleCalls)
        assertEquals(1, result.exercises)
        assertEquals(1, result.sessions)
        assertEquals(1, result.sets)

        val goal = db.goalDao().goalsOnce().single()
        assertEquals(10L, goal.id)
        assertEquals("Пройти 100 км", goal.title)
        assertEquals("ACHIEVED", goal.status)
        assertEquals(20_050L, goal.achievedAtEpochDay)
        assertEquals(false, goal.remindersEnabled)
        assertEquals(21, goal.reminderIntervalDays)
        assertEquals(20_040L, goal.lastReviewedEpochDay)

        val criterion = db.goalDao().criteriaOnce().single()
        assertEquals(20L, criterion.id)
        assertEquals(10L, criterion.goalId)
        assertEquals("EXERCISE", criterion.type)
        assertEquals(1L, criterion.exerciseId)
        assertEquals(25.0, criterion.targetQuantity!!, 0.0)
        assertEquals(3, criterion.targetSets)

        val test = db.goalDao().testsOnce().single()
        assertEquals(40L, test.id)
        assertEquals(20L, test.criterionId)
        assertEquals("Хорошо", test.feeling)

        val history = db.goalDao().statusHistoryOnce().single()
        assertEquals(50L, history.id)
        assertEquals("ACHIEVED", history.status)

        val measurement = db.bodyMeasurementDao().allOnce().single()
        assertEquals(30L, measurement.id)
        assertEquals("WAIST", measurement.type)
        assertEquals(78.5, measurement.centimeters, 0.0)

        val set = db.sessionDao().allSetsOnce().single()
        assertEquals(90, set.durationSeconds)
        assertNull(set.distanceMeters)
        assertTrue(db.exerciseDao().allOnce().single().distanceCapable)

        val exported = manager.exportPayload()
        assertEquals(BackupManager.SCHEMA_VERSION, exported.schema)
        assertEquals(10L, exported.goals.single().id)
        assertEquals(20L, exported.goalCriteria.single().id)
        assertEquals(40L, exported.goalTests.single().id)
        assertEquals(50L, exported.goalStatusHistory.single().id)
        assertEquals(30L, exported.bodyMeasurements.single().id)
        assertEquals(90, exported.sets.single().durationSeconds)
        assertTrue(exported.exercises.single().distanceCapable)
    }

    @Test
    fun settingsSurviveExportAndImportAndLegacyBackupLeavesThemUnset() = runBlocking {
        val saved = SettingsState(
            themeMode = ThemeMode.DARK,
            vibrationEnabled = false,
            restNotificationEnabled = false,
            reminderHour = 7,
            reminderDays = setOf(1, 3),
            plateWeightsKg = setOf(20.0, 10.0),
        )
        db.exerciseDao().insertAll(listOf(oldExerciseEntity()))

        val exported = manager.exportPayload(saved)
        assertEquals(saved, exported.settings)

        val result = manager.importJson(encode(exported))

        assertTrue(result.success)
        assertEquals(saved, result.settings)

        val legacy = manager.importJson(
            encode(BackupPayload(schema = 5, exercises = listOf(exerciseDto()))),
        )

        assertTrue(legacy.success)
        assertNull(legacy.settings)
    }

    @Test
    fun importDropsMissingReferencesAndUnknownEnumValues() = runBlocking {
        val payload = BackupPayload(
            schema = 5,
            exercises = listOf(exerciseDto()),
            goals = listOf(
                goalDto(id = 10),
                goalDto(id = 11, status = "ARCHIVED"),
                goalDto(id = 12, aggregation = "MAXIMUM"),
            ),
            goalCriteria = listOf(
                criterionDto(id = 20, goalId = 10),
                criterionDto(id = 21, goalId = 10, type = "MYSTERY"),
                criterionDto(id = 22, goalId = 10, condition = "EQUAL"),
                criterionDto(id = 23, goalId = 10, unit = "POUNDS"),
                criterionDto(id = 24, goalId = 99),
                criterionDto(id = 25, goalId = 10, exerciseId = 999),
            ),
            goalTests = listOf(
                GoalTestDto(id = 30, criterionId = 20, epochDay = 20_020, value = 80.0),
                GoalTestDto(id = 31, criterionId = 999, epochDay = 20_020, value = 80.0),
            ),
            goalStatusHistory = listOf(
                GoalStatusHistoryDto(id = 40, goalId = 10, status = "ACHIEVED", epochDay = 20_050),
                GoalStatusHistoryDto(id = 41, goalId = 10, status = "BROKEN", epochDay = 20_051),
                GoalStatusHistoryDto(id = 42, goalId = 99, status = "ACTIVE", epochDay = 20_052),
            ),
            bodyMeasurements = listOf(
                BodyMeasurementDto(id = 50, epochDay = 100, type = "WAIST", centimeters = 80.0),
                BodyMeasurementDto(id = 51, epochDay = 100, type = "WAIST", centimeters = 78.5),
                BodyMeasurementDto(id = 52, epochDay = 101, type = "CHEST", centimeters = 100.0),
            ),
        )

        val result = manager.importJson(encode(payload))

        assertTrue(result.success)
        assertEquals(1, result.goals)
        assertEquals(2, result.measurements)
        assertEquals(listOf(10L), db.goalDao().goalsOnce().map { it.id })
        assertEquals(listOf(20L), db.goalDao().criteriaOnce().map { it.id })
        assertEquals(listOf(30L), db.goalDao().testsOnce().map { it.id })
        assertEquals(listOf(40L), db.goalDao().statusHistoryOnce().map { it.id })
        val measurements = db.bodyMeasurementDao().allOnce().associateBy { it.type }
        assertEquals(78.5, measurements.getValue("WAIST").centimeters, 0.0)
        assertEquals(51L, measurements.getValue("WAIST").id)
        assertEquals(100.0, measurements.getValue("CHEST").centimeters, 0.0)
        assertEquals(1, rescheduleCalls)
    }

    @Test
    fun importClearsOldGoalRowsAndMeasurementsBeforeInserting() = runBlocking {
        db.exerciseDao().insertAll(listOf(oldExerciseEntity()))
        db.goalDao().upsertGoal(GoalEntity(id = 90, title = "Старая", description = "", startEpochDay = 1))
        db.goalDao().upsertCriterion(
            GoalCriterionEntity(id = 91, goalId = 90, type = "MANUAL_TEST", metricKey = "count", condition = "AT_LEAST", unit = "COUNT"),
        )
        db.goalDao().upsertTest(GoalTestEntity(id = 92, criterionId = 91, epochDay = 2, value = 1.0))
        db.goalDao().insertStatusHistory(GoalStatusHistoryEntity(id = 93, goalId = 90, status = "ACTIVE", epochDay = 1))
        db.bodyMeasurementDao().upsert(BodyMeasurementEntity(id = 94, epochDay = 3, type = "ARM", centimeters = 35.0))

        val result = manager.importJson(
            encode(BackupPayload(schema = 5, exercises = listOf(exerciseDto()))),
        )

        assertTrue(result.success)
        assertTrue(db.goalDao().goalsOnce().isEmpty())
        assertTrue(db.goalDao().criteriaOnce().isEmpty())
        assertTrue(db.goalDao().testsOnce().isEmpty())
        assertTrue(db.goalDao().statusHistoryOnce().isEmpty())
        assertTrue(db.bodyMeasurementDao().allOnce().isEmpty())
        assertEquals(listOf(1L), db.exerciseDao().allOnce().map { it.id })
        assertEquals(1, rescheduleCalls)
    }

    @Test
    fun malformedAndNewerPayloadsDoNotTouchExistingData() = runBlocking {
        db.goalDao().upsertGoal(GoalEntity(id = 90, title = "Старая", description = "", startEpochDay = 1))

        val malformed = manager.importJson("не json")
        assertFalse(malformed.success)
        assertEquals(1, db.goalDao().goalsOnce().size)
        assertEquals(0, rescheduleCalls)

        val newer = manager.importJson(
            encode(BackupPayload(schema = BackupManager.SCHEMA_VERSION + 1, exercises = listOf(exerciseDto()))),
        )
        assertFalse(newer.success)
        assertEquals(listOf(90L), db.goalDao().goalsOnce().map { it.id })
        assertEquals(0, rescheduleCalls)
    }

    @Test
    fun legacySchemaFourImportUsesDefaultsAndStillReschedules() = runBlocking {
        val legacy = """
            {
              "app": "GigaGym",
              "schema": 4,
              "exercises": [
                {
                  "id": 1,
                  "name": "Присед",
                  "muscleGroup": "LEGS",
                  "equipment": "BARBELL",
                  "weightStepKg": 2.5,
                  "repMin": 5,
                  "repMax": 8,
                  "restSeconds": 180
                }
              ],
              "sessions": [
                {"id": 5, "startedAt": 1000, "finishedAt": 2000, "title": "Тренировка"}
              ],
              "sets": [
                {
                  "id": 6,
                  "sessionId": 5,
                  "exerciseId": 1,
                  "setNumber": 1,
                  "weightKg": 100.0,
                  "reps": 5,
                  "loggedAt": 1000
                }
              ]
            }
        """.trimIndent()

        val result = manager.importJson(legacy)

        assertTrue(result.success)
        assertEquals(0, result.goals)
        assertEquals(0, result.measurements)
        assertTrue(db.goalDao().goalsOnce().isEmpty())
        assertTrue(db.bodyMeasurementDao().allOnce().isEmpty())
        assertFalse(db.exerciseDao().allOnce().single().distanceCapable)
        val set = db.sessionDao().allSetsOnce().single()
        assertNull(set.durationSeconds)
        assertNull(set.distanceMeters)
        assertEquals(1, rescheduleCalls)
    }

    @Test
    fun importSucceedsWhenPostCommitReschedulingFails() = runBlocking {
        manager = BackupManager(db, PhotoStore(context)) { error("scheduler unavailable") }

        val result = manager.importJson(
            encode(
                BackupPayload(
                    schema = 5,
                    exercises = listOf(exerciseDto()),
                    goals = listOf(goalDto(id = 10, status = "ACTIVE")),
                ),
            ),
        )

        assertTrue(result.success)
        assertEquals(listOf(10L), db.goalDao().goalsOnce().map { it.id })
    }

    @Test
    fun importDropsPhotoPathsOutsideThePrivatePhotoDirectory() = runBlocking {
        val outside = File(context.filesDir, "secret.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val payload = BackupPayload(
            schema = 5,
            exercises = listOf(
                exerciseDto().copy(
                    machinePhotoPath = outside.absolutePath,
                    techniquePhotoPath = outside.absolutePath,
                ),
            ),
        )

        val result = manager.importJson(encode(payload))

        assertTrue(result.success)
        val exercise = db.exerciseDao().allOnce().single()
        assertNull(exercise.machinePhotoPath)
        assertNull(exercise.techniquePhotoPath)
        assertTrue(outside.exists())
    }

    @Test
    fun importKeepsPhotoPathsInsideThePrivatePhotoDirectory() = runBlocking {
        val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
        val inside = File(photosDir, "photo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val payload = BackupPayload(
            schema = 5,
            exercises = listOf(exerciseDto().copy(machinePhotoPath = inside.absolutePath)),
        )

        val result = manager.importJson(encode(payload))

        assertTrue(result.success)
        assertEquals(
            inside.canonicalPath,
            db.exerciseDao().allOnce().single().machinePhotoPath?.let { File(it).canonicalPath },
        )
    }

    @Test
    fun exportDoesNotReadFilesOutsideThePrivatePhotoDirectory() = runBlocking {
        val outside = File(context.filesDir, "secret.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        db.exerciseDao().insertAll(listOf(oldExerciseEntity().copy(machinePhotoPath = outside.absolutePath)))

        val exported = manager.exportPayload()

        assertNull(exported.exercises.single().machinePhotoBase64)
    }

    @Test
    fun roundTripsNutritionAndSanitizesOutOfRangeFieldsAndDuplicates() = runBlocking {
        val payload = BackupPayload(
            schema = BackupManager.SCHEMA_VERSION,
            exercises = listOf(
                exerciseDto(id = 1).copy(repMin = 999, repMax = 50),
                exerciseDto(id = 1).copy(name = "Дубликат ID"),
            ),
            bodyWeights = listOf(
                BodyWeightDto(id = 1, epochDay = 20_000, kg = 80.0),
                BodyWeightDto(id = 2, epochDay = 20_000, kg = 81.5),
            ),
            nutrition = listOf(
                NutritionDto(
                    id = 5,
                    epochDay = 20_000,
                    meal = "LUNCH",
                    name = "Курица с рисом",
                    grams = 320.0,
                    kcal = 480,
                    proteinG = 42.0,
                    fatG = 8.0,
                    carbsG = 55.0,
                    createdAt = 123L,
                ),
                NutritionDto(
                    id = 6,
                    epochDay = 20_000,
                    meal = "UNKNOWN_MEAL",
                    name = "Перекус",
                    grams = -10.0,
                    kcal = 99_999,
                    proteinG = -5.0,
                ),
            ),
        )

        val result = manager.importJson(encode(payload))

        assertTrue(result.success)
        assertEquals(1, db.exerciseDao().allOnce().size)
        assertEquals(600, db.exerciseDao().allOnce().single().repMin)
        assertEquals(600, db.exerciseDao().allOnce().single().repMax)
        assertEquals(1, db.metricsDao().weightsOnce().size)
        assertEquals(81.5, db.metricsDao().weightsOnce().single().kg, 0.001)
        val entries = db.nutritionDao().allOnce().sortedBy { it.id }
        assertEquals(2, entries.size)
        assertEquals("LUNCH", entries[0].meal)
        assertEquals(480, entries[0].kcal)
        assertEquals("SNACK", entries[1].meal)
        assertEquals(0.0, entries[1].grams, 0.001)
        assertEquals(20_000, entries[1].kcal)
        assertEquals(0.0, entries[1].proteinG, 0.001)

        val exported = manager.exportPayload()
        assertEquals(2, exported.nutrition.size)
    }

    @Test
    fun exportCsvSanitizesFormulasCarriageReturnsAndIncludesDistance() = runBlocking {
        db.exerciseDao().insertAll(listOf(oldExerciseEntity().copy(id = 1, name = "=SUM(A1)\r\nЖим")))
        val sessionId = db.sessionDao().upsertSession(
            ru.gigagym.app.data.db.entity.SessionEntity(
                id = 10,
                startedAt = 1_700_000_000_000L,
                finishedAt = 1_700_000_600_000L,
                title = "День 1",
            ),
        )
        db.sessionDao().upsertSet(
            ru.gigagym.app.data.db.entity.SetLogEntity(
                sessionId = sessionId,
                exerciseId = 1,
                setNumber = 1,
                weightKg = 24.0,
                reps = 0,
                durationSeconds = 30,
                distanceMeters = 40.5,
                note = "+формула",
                loggedAt = 1_700_000_100_000L,
            ),
        )

        val csv = manager.exportCsv()

        assertTrue(csv.contains("Секунды;Дистанция, м"))
        assertTrue(csv.contains("'=SUM(A1) Жим"))
        assertTrue(csv.contains(";30;40,5;"))
        assertTrue(csv.contains("'+формула"))
        assertTrue(!csv.contains('\r'))
    }

    private fun encode(payload: BackupPayload): String =
        json.encodeToString(BackupPayload.serializer(), payload)

    private fun exerciseDto(id: Long = 1, distanceCapable: Boolean = true) = ExerciseDto(
        id = id,
        name = "Фермерская переноска",
        muscleGroup = "CORE",
        equipment = "DUMBBELL",
        weightStepKg = 2.5,
        repMin = 1,
        repMax = 20,
        restSeconds = 120,
        distanceCapable = distanceCapable,
    )

    private fun goalDto(
        id: Long = 10,
        status: String = "ACHIEVED",
        aggregation: String = "MINIMUM",
    ) = GoalDto(
        id = id,
        title = "Пройти 100 км",
        description = "Подготовка",
        startEpochDay = 20_000,
        deadlineEpochDay = 20_100,
        status = status,
        note = "Готово",
        progressAggregation = aggregation,
        achievedAtEpochDay = 20_050,
        remindersEnabled = false,
        reminderIntervalDays = 21,
        lastReviewedEpochDay = 20_040,
    )

    private fun criterionDto(
        id: Long = 20,
        goalId: Long = 10,
        type: String = "EXERCISE",
        exerciseId: Long? = 1,
        condition: String = "AT_LEAST",
        unit: String = "METERS",
    ) = GoalCriterionDto(
        id = id,
        goalId = goalId,
        type = type,
        exerciseId = exerciseId,
        metricKey = "METERS",
        condition = condition,
        targetWeightKg = 40.0,
        targetQuantity = 25.0,
        targetSets = 3,
        targetValue = 25.0,
        targetRangeMax = null,
        unit = unit,
    )

    @Test
    fun schema8RoundTripPreservesProgramsFoodProductsProgressPhotosAndExtendedMeasurements() = runBlocking {
        val sampleImageBase64 = java.util.Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3, 4, 5))
        val payload = BackupPayload(
            schema = BackupManager.SCHEMA_VERSION,
            exercises = listOf(exerciseDto()),
            programs = listOf(
                TrainingProgramDto(id = 1, name = "Зал", isActive = false, createdAt = 10),
                TrainingProgramDto(id = 2, name = "Дом", isActive = true, createdAt = 20),
            ),
            templates = listOf(
                TemplateDto(id = 10, name = "День А", dayOfWeek = 1, sortOrder = 0, programId = 1),
                TemplateDto(id = 11, name = "Дом А", dayOfWeek = 2, sortOrder = 0, programId = 2),
            ),
            bodyMeasurements = listOf(
                BodyMeasurementDto(id = 1, epochDay = 20_100, type = "SHOULDERS", centimeters = 122.0),
                BodyMeasurementDto(id = 2, epochDay = 20_100, type = "THIGH", centimeters = 58.5),
            ),
            foodProducts = listOf(
                FoodProductDto(
                    id = 7,
                    barcode = "4607004891234",
                    name = "Творог",
                    brand = "Ферма",
                    kcalPer100g = 121,
                    proteinPer100g = 18.0,
                    fatPer100g = 5.0,
                    carbsPer100g = 3.0,
                    defaultGrams = 180.0,
                ),
            ),
            progressPhotos = listOf(
                ProgressPhotoDto(
                    id = 3,
                    epochDay = 20_100,
                    photoPath = "/ignored/other-device.jpg",
                    photoBase64 = sampleImageBase64,
                    pose = "SIDE",
                    note = "утро",
                    createdAt = 1234,
                ),
            ),
        )

        val imported = manager.importJson(encode(payload))
        assertTrue(imported.success)
        assertEquals(2, db.trainingProgramDao().allOnce().size)
        assertEquals(2L, db.trainingProgramDao().activeOnce()?.id)
        assertEquals(listOf("Дом А"), db.templateDao().templatesOnce().map { it.name })
        assertEquals(2, db.bodyMeasurementDao().allOnce().size)
        assertEquals("Творог", db.foodProductDao().byBarcode("4607004891234")?.name)
        val restoredPhoto = db.progressPhotoDao().allOnce().single()
        assertEquals("SIDE", restoredPhoto.pose)
        assertTrue(File(restoredPhoto.photoPath).isFile)

        val exported = manager.exportPayload()
        assertEquals(BackupManager.SCHEMA_VERSION, exported.schema)
        assertEquals(2, exported.programs.size)
        assertEquals(1, exported.foodProducts.size)
        assertEquals(sampleImageBase64, exported.progressPhotos.single().photoBase64)
    }

    private fun oldExerciseEntity() = ExerciseEntity(
        id = 99,
        name = "Старое упражнение",
        muscleGroup = MuscleGroup.CHEST,
        equipment = Equipment.BARBELL,
        weightStepKg = 2.5,
        repMin = 5,
        repMax = 8,
        restSeconds = 120,
        instructions = "",
    )
}
