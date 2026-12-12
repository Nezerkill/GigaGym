package ru.gigagym.app.data.backup

import android.util.Log
import androidx.room.withTransaction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.gigagym.app.data.db.AppDatabase
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import ru.gigagym.app.data.db.entity.CardioLogEntity
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.data.db.entity.GoalStatusHistoryEntity
import ru.gigagym.app.data.db.entity.GoalTestEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import ru.gigagym.app.data.db.entity.PainMarkEntity
import ru.gigagym.app.data.db.entity.SessionEntity
import ru.gigagym.app.data.db.entity.SessionExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.entity.TemplateExerciseEntity
import ru.gigagym.app.data.db.entity.WorkoutTemplateEntity
import ru.gigagym.app.data.media.PhotoStore
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.Progression
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.data.settings.SettingsState
import ru.gigagym.app.domain.PainTracking
import ru.gigagym.app.domain.goals.GoalAggregation
import ru.gigagym.app.domain.goals.GoalCondition
import ru.gigagym.app.domain.goals.GoalCriterionType
import ru.gigagym.app.domain.goals.GoalUnit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64

@Serializable
data class ExerciseDto(
    val id: Long,
    val name: String,
    val muscleGroup: String,
    val equipment: String,
    val weightStepKg: Double,
    val repMin: Int,
    val repMax: Int,
    val restSeconds: Int,
    val instructions: String = "",
    val machinePhotoPath: String? = null,
    val techniquePhotoPath: String? = null,
    /** Содержимое фото в base64: путь на другом устройстве недействителен. */
    val machinePhotoBase64: String? = null,
    val techniquePhotoBase64: String? = null,
    val isCustom: Boolean = false,
    val barWeightKg: Double? = null,
    val isTimed: Boolean = false,
    val isArchived: Boolean = false,
    val createdAt: Long = 0,
    val distanceCapable: Boolean = false,
    val progression: String = "DOUBLE",
)

@Serializable
data class TemplateDto(
    val id: Long,
    val name: String,
    val dayOfWeek: Int? = null,
    val sortOrder: Int = 0,
    val isArchived: Boolean = false,
)

@Serializable
data class TemplateItemDto(
    val id: Long,
    val templateId: Long,
    val exerciseId: Long,
    val sortOrder: Int,
    val sets: Int,
    val repMin: Int,
    val repMax: Int,
    val note: String = "",
    val supersetGroup: Int? = null,
    val restSeconds: Int? = null,
    val startWeightKg: Double? = null,
)

@Serializable
data class SessionDto(
    val id: Long,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val templateId: Long? = null,
    val title: String,
    val note: String = "",
    val dayOfWeek: Int? = null,
    val feeling: String = "",
)

@Serializable
data class SessionExerciseDto(
    val id: Long,
    val sessionId: Long,
    val exerciseId: Long,
    val sortOrder: Int,
    val plannedSets: Int,
    val repMin: Int,
    val repMax: Int,
    val note: String = "",
    val supersetGroup: Int? = null,
    val replacedFromExerciseId: Long? = null,
    val isSkipped: Boolean = false,
)

@Serializable
data class SetDto(
    val id: Long,
    val sessionId: Long,
    val exerciseId: Long,
    val setNumber: Int,
    val weightKg: Double,
    val reps: Int,
    val rir: String? = null,
    val isWarmup: Boolean = false,
    val isCompleted: Boolean = true,
    val loggedAt: Long,
    val sessionExerciseId: Long? = null,
    val note: String = "",
    val durationSeconds: Int? = null,
    val distanceMeters: Double? = null,
)

@Serializable
data class BodyWeightDto(val id: Long, val epochDay: Long, val kg: Double)

/** Виды кардио, которые понимает интерфейс и импорт. */
val CARDIO_TYPES = listOf("RUN", "WALK", "BIKE", "ROW", "OTHER")

/** Приёмы пищи дневника питания. */
val NUTRITION_MEALS = setOf("BREAKFAST", "LUNCH", "DINNER", "SNACK")

@Serializable
data class NutritionDto(
    val id: Long,
    val epochDay: Long,
    val meal: String = "SNACK",
    val name: String,
    val grams: Double = 0.0,
    val kcal: Int = 0,
    val proteinG: Double = 0.0,
    val fatG: Double = 0.0,
    val carbsG: Double = 0.0,
    val createdAt: Long = 0,
)

@Serializable
data class CardioDto(
    val id: Long,
    val epochDay: Long,
    val distanceKm: Double,
    val durationSec: Int,
    val avgPulse: Int? = null,
    val note: String = "",
    val type: String = "RUN",
)

@Serializable
data class PainMarkDto(
    val id: Long,
    val exerciseId: Long,
    val epochDay: Long,
    val zone: String,
    val createdAt: Long = 0,
)

@Serializable
data class GoalDto(
    val id: Long,
    val title: String,
    val description: String = "",
    val startEpochDay: Long,
    val deadlineEpochDay: Long? = null,
    val status: String = "ACTIVE",
    val note: String = "",
    val progressAggregation: String = "AVERAGE",
    val achievedAtEpochDay: Long? = null,
    val remindersEnabled: Boolean = true,
    val reminderIntervalDays: Int = 14,
    val lastReviewedEpochDay: Long? = null,
)

@Serializable
data class GoalCriterionDto(
    val id: Long,
    val goalId: Long,
    val type: String,
    val exerciseId: Long? = null,
    val metricKey: String,
    val condition: String,
    val targetWeightKg: Double? = null,
    val targetQuantity: Double? = null,
    val targetSets: Int? = null,
    val targetValue: Double? = null,
    val targetRangeMax: Double? = null,
    val unit: String,
)

@Serializable
data class BodyMeasurementDto(
    val id: Long,
    val epochDay: Long,
    val type: String,
    val centimeters: Double,
)

@Serializable
data class GoalTestDto(
    val id: Long,
    val criterionId: Long,
    val epochDay: Long,
    val value: Double,
    val comment: String = "",
    val feeling: String = "",
    val pain: String = "",
)

@Serializable
data class GoalStatusHistoryDto(
    val id: Long,
    val goalId: Long,
    val status: String,
    val epochDay: Long,
)

@Serializable
data class BackupPayload(
    val app: String = "GigaGym",
    val schema: Int = BackupManager.SCHEMA_VERSION,
    val exportedAt: Long = 0,
    val exercises: List<ExerciseDto> = emptyList(),
    val templates: List<TemplateDto> = emptyList(),
    val templateItems: List<TemplateItemDto> = emptyList(),
    val sessions: List<SessionDto> = emptyList(),
    val sessionExercises: List<SessionExerciseDto> = emptyList(),
    val sets: List<SetDto> = emptyList(),
    val bodyWeights: List<BodyWeightDto> = emptyList(),
    val cardio: List<CardioDto> = emptyList(),
    val painMarks: List<PainMarkDto> = emptyList(),
    val goals: List<GoalDto> = emptyList(),
    val goalCriteria: List<GoalCriterionDto> = emptyList(),
    val bodyMeasurements: List<BodyMeasurementDto> = emptyList(),
    val goalTests: List<GoalTestDto> = emptyList(),
    val goalStatusHistory: List<GoalStatusHistoryDto> = emptyList(),
    /** Настройки пользователя; null в старых бэкапах — тогда ничего не применяется. */
    val settings: SettingsState? = null,
    /** Дневник питания; пусто в старых бэкапах. */
    val nutrition: List<NutritionDto> = emptyList(),
)

data class ImportResult(
    val success: Boolean,
    val exercises: Int = 0,
    val sessions: Int = 0,
    val sets: Int = 0,
    val goals: Int = 0,
    val measurements: Int = 0,
    /** Настройки из бэкапа: применяются вызывающим после успешного импорта. */
    val settings: SettingsState? = null,
    val error: String? = null,
)

/**
 * Полный бэкап в JSON и выгрузка истории подходов в CSV.
 * Импорт заменяет всё содержимое базы и сохраняет идентификаторы,
 * поэтому связи сессий, подходов и упражнений не рвутся.
 * Фото встраиваются в JSON как base64, чтобы бэкап пережил перенос
 * на другое устройство.
 */
class BackupManager(
    private val db: AppDatabase,
    private val photos: PhotoStore,
    /** Called after a successful import commits, outside the database transaction. */
    private val onImported: suspend () -> Unit = {},
) {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    suspend fun exportPayload(settings: SettingsState? = null): BackupPayload = db.withTransaction {
        val exercises = db.exerciseDao().allOnce()
        val templates = db.templateDao().allTemplatesOnce()
        val items = templates.flatMap { db.templateDao().items(it.id) }
        val sessions = db.sessionDao().allOnce()
        val sessionExercises = sessions.flatMap { session ->
            db.sessionDao().withData(session.id)?.sessionExercises.orEmpty()
        }
        val sets = db.sessionDao().allSetsOnce()
        val goals = db.goalDao().goalsOnce()
        val criteria = db.goalDao().criteriaOnce()
        val goalTests = db.goalDao().testsOnce()
        val statusHistory = db.goalDao().statusHistoryOnce()
        val bodyMeasurements = db.bodyMeasurementDao().allOnce()
        BackupPayload(
            exportedAt = System.currentTimeMillis(),
            exercises = exercises.map {
                ExerciseDto(
                    id = it.id,
                    name = it.name,
                    muscleGroup = it.muscleGroup.name,
                    equipment = it.equipment.name,
                    weightStepKg = it.weightStepKg,
                    repMin = it.repMin,
                    repMax = it.repMax,
                    restSeconds = it.restSeconds,
                    instructions = it.instructions,
                    machinePhotoPath = it.machinePhotoPath,
                    techniquePhotoPath = it.techniquePhotoPath,
                    machinePhotoBase64 = encodePhoto(it.machinePhotoPath),
                    techniquePhotoBase64 = encodePhoto(it.techniquePhotoPath),
                    isCustom = it.isCustom,
                    barWeightKg = it.barWeightKg,
                    isTimed = it.isTimed,
                    isArchived = it.isArchived,
                    createdAt = it.createdAt,
                    distanceCapable = it.distanceCapable,
                    progression = it.progression.name,
                )
            },
            templates = templates.map {
                TemplateDto(it.id, it.name, it.dayOfWeek, it.sortOrder, it.isArchived)
            },
            templateItems = items.map {
                TemplateItemDto(
                    id = it.id,
                    templateId = it.templateId,
                    exerciseId = it.exerciseId,
                    sortOrder = it.sortOrder,
                    sets = it.sets,
                    repMin = it.repMin,
                    repMax = it.repMax,
                    note = it.note,
                    supersetGroup = it.supersetGroup,
                    restSeconds = it.restSeconds,
                    startWeightKg = it.startWeightKg,
                )
            },
            sessions = sessions.map {
                SessionDto(it.id, it.startedAt, it.finishedAt, it.templateId, it.title, it.note, it.dayOfWeek, it.feeling)
            },
            sessionExercises = sessionExercises.map {
                SessionExerciseDto(
                    id = it.id,
                    sessionId = it.sessionId,
                    exerciseId = it.exerciseId,
                    sortOrder = it.sortOrder,
                    plannedSets = it.plannedSets,
                    repMin = it.repMin,
                    repMax = it.repMax,
                    note = it.note,
                    supersetGroup = it.supersetGroup,
                    replacedFromExerciseId = it.replacedFromExerciseId,
                    isSkipped = it.isSkipped,
                )
            },
            sets = sets.map {
                SetDto(
                    id = it.id,
                    sessionId = it.sessionId,
                    exerciseId = it.exerciseId,
                    setNumber = it.setNumber,
                    weightKg = it.weightKg,
                    reps = it.reps,
                    rir = it.rir?.name,
                    isWarmup = it.isWarmup,
                    isCompleted = it.isCompleted,
                    loggedAt = it.loggedAt,
                    sessionExerciseId = it.sessionExerciseId,
                    note = it.note,
                    durationSeconds = it.durationSeconds,
                    distanceMeters = it.distanceMeters,
                )
            },
            bodyWeights = db.metricsDao().weightsOnce().map {
                BodyWeightDto(it.id, it.epochDay, it.kg)
            },
            nutrition = db.nutritionDao().allOnce().map {
                NutritionDto(
                    id = it.id,
                    epochDay = it.epochDay,
                    meal = it.meal,
                    name = it.name,
                    grams = it.grams,
                    kcal = it.kcal,
                    proteinG = it.proteinG,
                    fatG = it.fatG,
                    carbsG = it.carbsG,
                    createdAt = it.createdAt,
                )
            },
            cardio = db.metricsDao().cardioOnce().map {
                CardioDto(it.id, it.epochDay, it.distanceKm, it.durationSec, it.avgPulse, it.note, it.type)
            },
            painMarks = db.exerciseDao().painMarksOnce().map {
                PainMarkDto(it.id, it.exerciseId, it.epochDay, it.zone, it.createdAt)
            },
            goals = goals.map {
                GoalDto(
                    id = it.id,
                    title = it.title,
                    description = it.description,
                    startEpochDay = it.startEpochDay,
                    deadlineEpochDay = it.deadlineEpochDay,
                    status = it.status,
                    note = it.note,
                    progressAggregation = it.progressAggregation,
                    achievedAtEpochDay = it.achievedAtEpochDay,
                    remindersEnabled = it.remindersEnabled,
                    reminderIntervalDays = it.reminderIntervalDays,
                    lastReviewedEpochDay = it.lastReviewedEpochDay,
                )
            },
            goalCriteria = criteria.map {
                GoalCriterionDto(
                    id = it.id,
                    goalId = it.goalId,
                    type = it.type,
                    exerciseId = it.exerciseId,
                    metricKey = it.metricKey,
                    condition = it.condition,
                    targetWeightKg = it.targetWeightKg,
                    targetQuantity = it.targetQuantity,
                    targetSets = it.targetSets,
                    targetValue = it.targetValue,
                    targetRangeMax = it.targetRangeMax,
                    unit = it.unit,
                )
            },
            bodyMeasurements = bodyMeasurements.map {
                BodyMeasurementDto(it.id, it.epochDay, it.type, it.centimeters)
            },
            goalTests = goalTests.map {
                GoalTestDto(it.id, it.criterionId, it.epochDay, it.value, it.comment, it.feeling, it.pain)
            },
            goalStatusHistory = statusHistory.map {
                GoalStatusHistoryDto(it.id, it.goalId, it.status, it.epochDay)
            },
            settings = settings,
        )
    }

    suspend fun exportJson(settings: SettingsState? = null): String = withContext(Dispatchers.IO) {
        json.encodeToString(BackupPayload.serializer(), exportPayload(settings))
    }

    suspend fun importJson(text: String): ImportResult =
        withContext(Dispatchers.IO) { importJsonOnIo(text) }

    private suspend fun importJsonOnIo(text: String): ImportResult {
        val payload = runCatching {
            json.decodeFromString(BackupPayload.serializer(), text)
        }.getOrElse { return ImportResult(false, error = "Файл не похож на бэкап GigaGym: ${it.message}") }

        if (payload.schema > SCHEMA_VERSION) {
            return ImportResult(
                false,
                error = "Бэкап сделан более новой версией приложения (схема ${payload.schema})",
            )
        }
        if (payload.exercises.isEmpty()) {
            return ImportResult(false, error = "В файле нет упражнений — импорт отменён, данные не изменены")
        }

        val exerciseIds = payload.exercises.map { it.id }.toSet()
        val templateIds = payload.templates.map { it.id }.toSet()
        val sessionIds = payload.sessions.map { it.id }.toSet()

        val exercises = payload.exercises.map { dto ->
            ExerciseEntity(
                id = dto.id,
                name = dto.name.take(120),
                muscleGroup = runCatching { MuscleGroup.valueOf(dto.muscleGroup) }.getOrDefault(MuscleGroup.CORE),
                equipment = runCatching { Equipment.valueOf(dto.equipment) }.getOrDefault(Equipment.OTHER),
                weightStepKg = dto.weightStepKg.coerceIn(0.25, 50.0),
                repMin = dto.repMin.coerceIn(1, 600),
                repMax = dto.repMax.coerceIn(dto.repMin.coerceAtLeast(1), 600),
                restSeconds = dto.restSeconds.coerceIn(10, 900),
                instructions = dto.instructions,
                machinePhotoPath = dto.machinePhotoBase64?.let(::restorePhoto)
                    ?: photos.file(dto.machinePhotoPath)?.absolutePath,
                techniquePhotoPath = dto.techniquePhotoBase64?.let(::restorePhoto)
                    ?: photos.file(dto.techniquePhotoPath)?.absolutePath,
                isCustom = dto.isCustom,
                barWeightKg = dto.barWeightKg,
                isTimed = dto.isTimed,
                isArchived = dto.isArchived,
                createdAt = dto.createdAt,
                distanceCapable = dto.distanceCapable,
                progression = runCatching { Progression.valueOf(dto.progression) }
                    .getOrDefault(Progression.DOUBLE),
            )
        }
        val templates = payload.templates.map {
            WorkoutTemplateEntity(it.id, it.name.take(120), it.dayOfWeek?.takeIf { d -> d in 1..7 }, it.sortOrder, it.isArchived)
        }
        val items = payload.templateItems.filter { it.templateId in templateIds && it.exerciseId in exerciseIds }.map {
            TemplateExerciseEntity(
                id = it.id,
                templateId = it.templateId,
                exerciseId = it.exerciseId,
                sortOrder = it.sortOrder,
                sets = it.sets.coerceIn(1, 20),
                repMin = it.repMin.coerceIn(1, 600),
                repMax = it.repMax.coerceIn(it.repMin.coerceAtLeast(1), 600),
                note = it.note,
                supersetGroup = it.supersetGroup,
                restSeconds = it.restSeconds,
                startWeightKg = it.startWeightKg,
            )
        }
        val sessions = payload.sessions.map {
            SessionEntity(
                id = it.id,
                startedAt = it.startedAt,
                finishedAt = it.finishedAt,
                templateId = it.templateId?.takeIf { t -> t in templateIds },
                title = it.title.take(120),
                note = it.note,
                dayOfWeek = it.dayOfWeek?.takeIf { d -> d in 1..7 },
                feeling = it.feeling,
            )
        }
        val sessionExercises = payload.sessionExercises
            .filter { it.sessionId in sessionIds && it.exerciseId in exerciseIds }
            .map {
                SessionExerciseEntity(
                    id = it.id,
                    sessionId = it.sessionId,
                    exerciseId = it.exerciseId,
                    sortOrder = it.sortOrder,
                    plannedSets = it.plannedSets.coerceIn(1, 20),
                    repMin = it.repMin.coerceIn(1, 600),
                    repMax = it.repMax.coerceIn(1, 600),
                    note = it.note,
                    supersetGroup = it.supersetGroup,
                    replacedFromExerciseId = it.replacedFromExerciseId,
                    isSkipped = it.isSkipped,
                )
            }
        val sessionExerciseIds = sessionExercises.map { it.id }.toSet()
        val sets = payload.sets
            .filter { it.sessionId in sessionIds && it.exerciseId in exerciseIds }
            .map {
                SetLogEntity(
                    id = it.id,
                    sessionId = it.sessionId,
                    exerciseId = it.exerciseId,
                    setNumber = it.setNumber.coerceIn(0, 999),
                    weightKg = it.weightKg.coerceIn(0.0, 2000.0),
                    reps = it.reps.coerceIn(0, 3600),
                    rir = it.rir?.let { name -> RirLevel.entries.firstOrNull { r -> r.name == name } },
                    isWarmup = it.isWarmup,
                    isCompleted = it.isCompleted,
                    loggedAt = it.loggedAt,
                    sessionExerciseId = it.sessionExerciseId?.takeIf { id -> id in sessionExerciseIds },
                    note = it.note,
                    durationSeconds = it.durationSeconds?.coerceIn(0, 86_400),
                    distanceMeters = it.distanceMeters?.takeIf { value -> value.isFinite() }?.coerceIn(0.0, 100_000.0),
                )
            }
        val weights = payload.bodyWeights.map { BodyWeightEntity(it.id, it.epochDay, it.kg.coerceIn(20.0, 400.0)) }
        val cardio = payload.cardio.map {
            CardioLogEntity(
                id = it.id,
                epochDay = it.epochDay,
                distanceKm = it.distanceKm.coerceIn(0.0, 1000.0),
                durationSec = it.durationSec.coerceIn(0, 86400),
                avgPulse = it.avgPulse,
                note = it.note,
                type = it.type.takeIf { type -> type in CARDIO_TYPES } ?: "RUN",
            )
        }
        val painMarks = payload.painMarks
            .filter { it.exerciseId in exerciseIds && PainTracking.parseZone(it.zone) != null }
            .map {
                PainMarkEntity(
                    id = it.id,
                    exerciseId = it.exerciseId,
                    epochDay = it.epochDay,
                    zone = it.zone,
                    createdAt = it.createdAt,
                )
            }
        val goals = payload.goals.mapNotNull { dto ->
            if (dto.status !in GOAL_STATUSES) return@mapNotNull null
            if (GoalAggregation.entries.none { it.name == dto.progressAggregation }) return@mapNotNull null
            GoalEntity(
                id = dto.id,
                title = dto.title.take(200),
                description = dto.description.take(2_000),
                startEpochDay = dto.startEpochDay,
                deadlineEpochDay = dto.deadlineEpochDay,
                status = dto.status,
                note = dto.note.take(2_000),
                progressAggregation = dto.progressAggregation,
                achievedAtEpochDay = dto.achievedAtEpochDay,
                remindersEnabled = dto.remindersEnabled,
                reminderIntervalDays = dto.reminderIntervalDays.coerceIn(1, 3_650),
                lastReviewedEpochDay = dto.lastReviewedEpochDay,
            )
        }
        val goalIds = goals.mapTo(mutableSetOf()) { it.id }
        val criteria = payload.goalCriteria.mapNotNull { dto ->
            if (dto.goalId !in goalIds) return@mapNotNull null
            if (GoalCriterionType.entries.none { it.name == dto.type }) return@mapNotNull null
            if (GoalCondition.entries.none { it.name == dto.condition }) return@mapNotNull null
            if (GoalUnit.entries.none { it.name == dto.unit }) return@mapNotNull null
            if (dto.exerciseId != null && dto.exerciseId !in exerciseIds) return@mapNotNull null
            GoalCriterionEntity(
                id = dto.id,
                goalId = dto.goalId,
                type = dto.type,
                exerciseId = dto.exerciseId,
                metricKey = dto.metricKey.take(80),
                condition = dto.condition,
                targetWeightKg = dto.targetWeightKg.finiteIn(0.0, 2_000.0),
                targetQuantity = dto.targetQuantity.finiteIn(0.0, 100_000.0),
                targetSets = dto.targetSets?.coerceIn(0, 1_000),
                targetValue = dto.targetValue.finiteIn(-1_000_000.0, 1_000_000.0),
                targetRangeMax = dto.targetRangeMax.finiteIn(-1_000_000.0, 1_000_000.0),
                unit = dto.unit,
            )
        }
        val criterionIds = criteria.mapTo(mutableSetOf()) { it.id }
        val goalTests = payload.goalTests
            .filter { it.criterionId in criterionIds }
            .map {
                GoalTestEntity(
                    id = it.id,
                    criterionId = it.criterionId,
                    epochDay = it.epochDay,
                    value = it.value.takeIf { value -> value.isFinite() } ?: 0.0,
                    comment = it.comment,
                    feeling = it.feeling,
                    pain = it.pain,
                )
            }
        val statusHistory = payload.goalStatusHistory
            .filter { it.goalId in goalIds && it.status in GOAL_STATUSES }
            .map {
                GoalStatusHistoryEntity(
                    id = it.id,
                    goalId = it.goalId,
                    status = it.status,
                    epochDay = it.epochDay,
                )
            }
        val measurements = LinkedHashMap<Pair<Long, String>, BodyMeasurementEntity>()
        payload.bodyMeasurements.forEach { dto ->
            if (dto.type !in MEASUREMENT_TYPES) return@forEach
            val centimeters = dto.centimeters.takeIf { value -> value.isFinite() }?.coerceIn(0.0, 500.0)
                ?: return@forEach
            measurements[dto.epochDay to dto.type] = BodyMeasurementEntity(
                id = dto.id,
                epochDay = dto.epochDay,
                type = dto.type,
                centimeters = centimeters,
            )
        }
        val bodyMeasurements = measurements.values.toList()
        val nutrition = payload.nutrition.map {
            NutritionEntryEntity(
                id = it.id,
                epochDay = it.epochDay,
                meal = it.meal.takeIf { meal -> meal in NUTRITION_MEALS } ?: "SNACK",
                name = it.name.take(120),
                grams = it.grams.coerceIn(0.0, 10_000.0),
                kcal = it.kcal.coerceIn(0, 20_000),
                proteinG = it.proteinG.coerceIn(0.0, 2_000.0),
                fatG = it.fatG.coerceIn(0.0, 2_000.0),
                carbsG = it.carbsG.coerceIn(0.0, 2_000.0),
                createdAt = it.createdAt,
            )
        }

        db.withTransaction {
            db.goalDao().clearTests()
            db.goalDao().clearStatusHistory()
            db.goalDao().clearCriteria()
            db.goalDao().clearGoals()
            db.bodyMeasurementDao().clear()
            db.sessionDao().clearSets()
            db.sessionDao().clearSessionExercises()
            db.sessionDao().clearSessions()
            db.templateDao().clearItems()
            db.templateDao().clearTemplates()
            db.exerciseDao().clearPainMarks()
            db.exerciseDao().clear()
            db.metricsDao().clearWeights()
            db.metricsDao().clearCardio()
            db.nutritionDao().clear()

            db.exerciseDao().insertAll(exercises)
            templates.forEach { db.templateDao().upsertTemplate(it) }
            items.forEach { db.templateDao().upsertItem(it) }
            sessions.forEach { db.sessionDao().upsertSession(it) }
            sessionExercises.forEach { db.sessionDao().upsertSessionExercise(it) }
            sets.forEach { db.sessionDao().upsertSet(it) }
            weights.forEach { db.metricsDao().upsertWeight(it) }
            cardio.forEach { db.metricsDao().upsertCardio(it) }
            painMarks.forEach { db.exerciseDao().upsertPainMark(it) }
            bodyMeasurements.forEach { db.bodyMeasurementDao().upsert(it) }
            goals.forEach { db.goalDao().upsertGoal(it) }
            criteria.forEach { db.goalDao().upsertCriterion(it) }
            goalTests.forEach { db.goalDao().upsertTest(it) }
            statusHistory.forEach { db.goalDao().insertStatusHistory(it) }
            nutrition.forEach { db.nutritionDao().upsert(it) }
        }

        // The data is already committed; a rescheduling failure must not be
        // reported as a failed import. The next boot reschedules reminders.
        runCatching { onImported() }
            .onFailure { Log.w("BackupManager", "Post-import rescheduling failed", it) }

        return ImportResult(
            success = true,
            exercises = exercises.size,
            sessions = sessions.size,
            sets = sets.size,
            goals = goals.size,
            measurements = bodyMeasurements.size,
            settings = payload.settings,
        )
    }

    suspend fun exportCsv(): String = withContext(Dispatchers.IO) {
        val exercises = db.exerciseDao().allOnce().associateBy { it.id }
        val sessions = db.sessionDao().allOnce().associateBy { it.id }
        val sets = db.sessionDao().allSetsOnce().sortedBy { it.loggedAt }
        val date = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        val sb = StringBuilder()
        sb.append('\uFEFF')
        sb.append("Дата;Тренировка;Упражнение;Подход;Вес, кг;Повторы;Запас;Разминка;Заметка\n")
        sets.forEach { set ->
            val session = sessions[set.sessionId]
            val exercise = exercises[set.exerciseId]
            val day = session?.let {
                Instant.ofEpochMilli(it.startedAt).atZone(ZoneId.systemDefault()).toLocalDate()
            }
            sb.append(day?.format(date) ?: "")
            sb.append(';').append(csv(session?.title ?: ""))
            sb.append(';').append(csv(exercise?.name ?: "Удалённое упражнение"))
            sb.append(';').append(set.setNumber)
            sb.append(';').append(set.weightKg.toString().replace('.', ','))
            sb.append(';').append(set.reps)
            sb.append(';').append(set.rir?.label ?: "")
            sb.append(';').append(if (set.isWarmup) "да" else "нет")
            sb.append(';').append(csv(set.note))
            sb.append('\n')
        }
        sb.toString()
    }

    private fun csv(value: String): String {
        val clean = value.replace('\n', ' ').replace(';', ',')
        return clean
    }

    private fun Double?.finiteIn(min: Double, max: Double): Double? =
        this?.takeIf { it.isFinite() }?.coerceIn(min, max)

    private fun encodePhoto(path: String?): String? = photos.file(path)
        ?.takeIf { it.length() in 1..MAX_PHOTO_BYTES }
        ?.let { file -> runCatching { Base64.getEncoder().encodeToString(file.readBytes()) }.getOrNull() }

    private fun restorePhoto(value: String): String? = runCatching {
        val bytes = Base64.getDecoder().decode(value)
        if (bytes.isEmpty() || bytes.size > MAX_PHOTO_BYTES) null else photos.saveBytes(bytes)
    }.getOrNull()

    /** Удаляет сохранённые фото: после полного сброса база на них не ссылается. */
    fun clearSavedPhotos() = photos.clearAll()

    fun defaultFileName(prefix: String, date: LocalDate = LocalDate.now()): String =
        "gigagym-$prefix-${date.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))}"

    companion object {
        /**
         * 5 — цели, критерии, замеры, ручные тесты, история статусов, секунды и метры.
         * 6 — необязательный блок настроек пользователя.
         */
        const val SCHEMA_VERSION = 7
        private val GOAL_STATUSES = setOf("ACTIVE", "ACHIEVED", "DEFERRED")
        private val MEASUREMENT_TYPES = setOf("CHEST", "WAIST", "ARM")
        private const val MAX_PHOTO_BYTES = 8L * 1024 * 1024
    }
}