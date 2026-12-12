package ru.gigagym.app.data.backup

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import ru.gigagym.app.data.model.ThemeMode
import ru.gigagym.app.data.settings.SettingsState

class BackupPayloadTest {

    private val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    @Test
    fun `фото и архивные шаблоны переживают JSON round-trip`() {
        val payload = BackupPayload(
            schema = 3,
            exercises = listOf(
                ExerciseDto(
                    id = 1,
                    name = "Своё упражнение",
                    muscleGroup = "CHEST",
                    equipment = "BARBELL",
                    weightStepKg = 1.25,
                    repMin = 5,
                    repMax = 8,
                    restSeconds = 150,
                    machinePhotoBase64 = "ZmFrZQ==",
                    techniquePhotoBase64 = "ZmFrZTI=",
                    isCustom = true,
                ),
            ),
            templates = listOf(TemplateDto(1, "Архив", null, 0, isArchived = true)),
        )

        val decoded = json.decodeFromString(BackupPayload.serializer(), json.encodeToString(BackupPayload.serializer(), payload))

        assertEquals(3, decoded.schema)
        assertEquals("ZmFrZQ==", decoded.exercises.single().machinePhotoBase64)
        assertEquals("ZmFrZTI=", decoded.exercises.single().techniquePhotoBase64)
        assertNotNull(decoded.templates.single().takeIf { it.isArchived })
    }

    @Test
    fun `отметки боли переживают JSON round-trip`() {
        val payload = BackupPayload(
            schema = 4,
            exercises = listOf(
                ExerciseDto(
                    id = 1,
                    name = "Присед",
                    muscleGroup = "LEGS",
                    equipment = "BARBELL",
                    weightStepKg = 2.5,
                    repMin = 5,
                    repMax = 8,
                    restSeconds = 180,
                ),
            ),
            painMarks = listOf(PainMarkDto(id = 7, exerciseId = 1, epochDay = 20321, zone = "KNEE", createdAt = 1_700_000_000_000)),
        )

        val decoded = json.decodeFromString(BackupPayload.serializer(), json.encodeToString(BackupPayload.serializer(), payload))

        assertEquals(4, decoded.schema)
        val mark = decoded.painMarks.single()
        assertEquals(7L, mark.id)
        assertEquals(1L, mark.exerciseId)
        assertEquals(20321L, mark.epochDay)
        assertEquals("KNEE", mark.zone)
        assertEquals(1_700_000_000_000L, mark.createdAt)
    }

    @Test
    fun `старый бэкап без отметок боли даёт пустой список`() {
        val legacyJson = """{"app":"GigaGym","schema":3}"""

        val decoded = json.decodeFromString(BackupPayload.serializer(), legacyJson)

        assertEquals(3, decoded.schema)
        assertEquals(emptyList<PainMarkDto>(), decoded.painMarks)
    }

    @Test
    fun `схема 6 сохраняет цели замеры тесты историю и единицы подходов`() {
        val payload = BackupPayload(
            schema = BackupManager.SCHEMA_VERSION,
            exercises = listOf(
                ExerciseDto(
                    id = 1,
                    name = "Фермерская переноска",
                    muscleGroup = "CORE",
                    equipment = "DUMBBELL",
                    weightStepKg = 2.5,
                    repMin = 1,
                    repMax = 20,
                    restSeconds = 120,
                    distanceCapable = true,
                ),
            ),
            sets = listOf(
                SetDto(
                    id = 2,
                    sessionId = 3,
                    exerciseId = 1,
                    setNumber = 1,
                    weightKg = 40.0,
                    reps = 0,
                    loggedAt = 1_700_000_000_000,
                    durationSeconds = 90,
                ),
                SetDto(
                    id = 4,
                    sessionId = 3,
                    exerciseId = 1,
                    setNumber = 2,
                    weightKg = 40.0,
                    reps = 0,
                    loggedAt = 1_700_000_100_000,
                    distanceMeters = 25.5,
                ),
            ),
            goals = listOf(
                GoalDto(
                    id = 10,
                    title = "Пройти 100 км",
                    description = "Подготовка",
                    startEpochDay = 20_000,
                    deadlineEpochDay = 20_100,
                    status = "ACHIEVED",
                    note = "Готово",
                    progressAggregation = "MINIMUM",
                    achievedAtEpochDay = 20_050,
                    remindersEnabled = false,
                    reminderIntervalDays = 21,
                    lastReviewedEpochDay = 20_040,
                ),
            ),
            goalCriteria = listOf(
                GoalCriterionDto(
                    id = 20,
                    goalId = 10,
                    type = "EXERCISE",
                    exerciseId = 1,
                    metricKey = "METERS",
                    condition = "AT_LEAST",
                    targetWeightKg = 40.0,
                    targetQuantity = 25.0,
                    targetSets = 3,
                    targetValue = 25.0,
                    targetRangeMax = null,
                    unit = "METERS",
                ),
            ),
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

        val decoded = json.decodeFromString(
            BackupPayload.serializer(),
            json.encodeToString(BackupPayload.serializer(), payload),
        )

        assertEquals(BackupManager.SCHEMA_VERSION, decoded.schema)
        assertEquals(true, decoded.exercises.single().distanceCapable)
        assertEquals(90, decoded.sets[0].durationSeconds)
        assertEquals(25.5, decoded.sets[1].distanceMeters!!, 0.0)
        assertEquals(10L, decoded.goals.single().id)
        assertEquals("ACHIEVED", decoded.goals.single().status)
        assertEquals(20_050L, decoded.goals.single().achievedAtEpochDay)
        assertEquals(false, decoded.goals.single().remindersEnabled)
        assertEquals(21, decoded.goals.single().reminderIntervalDays)
        assertEquals(20_040L, decoded.goals.single().lastReviewedEpochDay)
        assertEquals("EXERCISE", decoded.goalCriteria.single().type)
        assertEquals(25.0, decoded.goalCriteria.single().targetQuantity!!, 0.0)
        assertEquals(3, decoded.goalCriteria.single().targetSets)
        assertEquals(78.5, decoded.bodyMeasurements.single().centimeters, 0.0)
        assertEquals("Хорошо", decoded.goalTests.single().feeling)
        assertEquals("Нет", decoded.goalTests.single().pain)
        assertEquals("ACHIEVED", decoded.goalStatusHistory.single().status)
    }

    @Test
    fun `старый бэкап схемы 4 без полей целей декодируется с defaults`() {
        val legacyJson = """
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
              "sets": [
                {
                  "id": 2,
                  "sessionId": 3,
                  "exerciseId": 1,
                  "setNumber": 1,
                  "weightKg": 100.0,
                  "reps": 5,
                  "loggedAt": 1700000000000
                }
              ]
            }
        """.trimIndent()

        val decoded = json.decodeFromString(BackupPayload.serializer(), legacyJson)

        assertEquals(4, decoded.schema)
        assertEquals(false, decoded.exercises.single().distanceCapable)
        assertEquals(null, decoded.sets.single().durationSeconds)
        assertEquals(null, decoded.sets.single().distanceMeters)
        assertEquals(emptyList<GoalDto>(), decoded.goals)
        assertEquals(emptyList<GoalCriterionDto>(), decoded.goalCriteria)
        assertEquals(emptyList<BodyMeasurementDto>(), decoded.bodyMeasurements)
        assertEquals(emptyList<GoalTestDto>(), decoded.goalTests)
        assertEquals(emptyList<GoalStatusHistoryDto>(), decoded.goalStatusHistory)
        assertNull(decoded.settings)
    }

    @Test
    fun `настройки сохраняются в JSON и старые бэкапы дают null`() {
        val settings = SettingsState(
            themeMode = ThemeMode.LIGHT,
            onboardingDone = true,
            vibrationEnabled = false,
            restNotificationEnabled = false,
            reminderDays = setOf(1, 5),
        )
        val payload = BackupPayload(
            schema = BackupManager.SCHEMA_VERSION,
            exercises = emptyList(),
            settings = settings,
        )

        val decoded = json.decodeFromString(
            BackupPayload.serializer(),
            json.encodeToString(BackupPayload.serializer(), payload),
        )

        assertEquals(settings, decoded.settings)

        val legacy = json.decodeFromString(
            BackupPayload.serializer(),
            """{"app":"GigaGym","schema":5,"exercises":[]}""",
        )

        assertNull(legacy.settings)
    }
}
