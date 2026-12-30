package ru.gigagym.app.data.db.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import ru.gigagym.app.data.model.Progression
import androidx.room.Index
import androidx.room.PrimaryKey
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.model.RirLevel

@Entity(
    tableName = "exercises",
    indices = [Index(value = ["name"]), Index(value = ["muscleGroup"])],
)
data class ExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val muscleGroup: MuscleGroup,
    val equipment: Equipment,
    val weightStepKg: Double,
    val repMin: Int,
    val repMax: Int,
    val restSeconds: Int,
    val instructions: String,
    val machinePhotoPath: String? = null,
    val techniquePhotoPath: String? = null,
    val isCustom: Boolean = false,
    val barWeightKg: Double? = null,
    @ColumnInfo(defaultValue = "0") val isTimed: Boolean = false,
    @ColumnInfo(defaultValue = "0") val isArchived: Boolean = false,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val distanceCapable: Boolean = false,
    @ColumnInfo(defaultValue = "'DOUBLE'") val progression: Progression = Progression.DOUBLE,
)

@Entity(
    tableName = "workout_templates",
    indices = [Index("programId")],
)
data class WorkoutTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val dayOfWeek: Int? = null,
    val sortOrder: Int = 0,
    @ColumnInfo(defaultValue = "0") val isArchived: Boolean = false,
    @ColumnInfo(defaultValue = "1") val programId: Long = 1L,
)

/** Тренировочная программа (сплит), объединяющая набор шаблонов дней. */
@Entity(tableName = "training_programs")
data class TrainingProgramEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(defaultValue = "0") val isActive: Boolean = false,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
)

@Entity(
    tableName = "template_exercises",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutTemplateEntity::class,
            parentColumns = ["id"],
            childColumns = ["templateId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("templateId"), Index("exerciseId")],
)
data class TemplateExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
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

@Entity(
    tableName = "sessions",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutTemplateEntity::class,
            parentColumns = ["id"],
            childColumns = ["templateId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [Index("templateId"), Index("startedAt")],
)
data class SessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val finishedAt: Long? = null,
    val templateId: Long? = null,
    val title: String,
    val note: String = "",
    val dayOfWeek: Int? = null,
    @ColumnInfo(defaultValue = "''") val feeling: String = "",
)

/**
 * Снимок плана тренировки на момент старта: правки шаблона задним числом
 * не переписывают историю, а замена «только сегодня» живёт здесь.
 */
@Entity(
    tableName = "session_exercises",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionId"), Index("exerciseId")],
)
data class SessionExerciseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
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

@Entity(
    tableName = "set_logs",
    foreignKeys = [
        ForeignKey(
            entity = SessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("sessionId"), Index("exerciseId"), Index("loggedAt")],
)
data class SetLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val sessionId: Long,
    val exerciseId: Long,
    val setNumber: Int,
    val weightKg: Double,
    val reps: Int,
    val rir: RirLevel? = null,
    val isWarmup: Boolean = false,
    val isCompleted: Boolean = true,
    val loggedAt: Long,
    val sessionExerciseId: Long? = null,
    @ColumnInfo(defaultValue = "''") val note: String = "",
    val durationSeconds: Int? = null,
    val distanceMeters: Double? = null,
)

@Entity(tableName = "goals", indices = [Index("status"), Index("startEpochDay")])
data class GoalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String,
    val startEpochDay: Long,
    val deadlineEpochDay: Long? = null,
    val status: String = "ACTIVE",
    val note: String = "",
    val progressAggregation: String = "AVERAGE",
    val achievedAtEpochDay: Long? = null,
    @ColumnInfo(defaultValue = "1") val remindersEnabled: Boolean = true,
    @ColumnInfo(defaultValue = "14") val reminderIntervalDays: Int = 14,
    val lastReviewedEpochDay: Long? = null,
)

@Entity(
    tableName = "goal_criteria",
    foreignKeys = [
        ForeignKey(
            entity = GoalEntity::class,
            parentColumns = ["id"],
            childColumns = ["goalId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("goalId"), Index("exerciseId"), Index("type")],
)
data class GoalCriterionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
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

@Entity(
    tableName = "body_measurements",
    indices = [Index(value = ["epochDay", "type"], unique = true)],
)
data class BodyMeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val type: String,
    val centimeters: Double,
)

@Entity(
    tableName = "goal_tests",
    foreignKeys = [
        ForeignKey(
            entity = GoalCriterionEntity::class,
            parentColumns = ["id"],
            childColumns = ["criterionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("criterionId"), Index("epochDay")],
)
data class GoalTestEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val criterionId: Long,
    val epochDay: Long,
    val value: Double,
    val comment: String = "",
    val feeling: String = "",
    val pain: String = "",
)

@Entity(
    tableName = "goal_status_history",
    foreignKeys = [
        ForeignKey(
            entity = GoalEntity::class,
            parentColumns = ["id"],
            childColumns = ["goalId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("goalId"), Index(value = ["goalId", "status", "epochDay"])],
)
data class GoalStatusHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val goalId: Long,
    val status: String,
    val epochDay: Long,
)

/** Отметка боли по упражнению на конкретный день. */
@Entity(
    tableName = "pain_marks",
    foreignKeys = [
        ForeignKey(
            entity = ExerciseEntity::class,
            parentColumns = ["id"],
            childColumns = ["exerciseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index("exerciseId"),
        Index(value = ["exerciseId", "epochDay", "zone"], unique = true),
    ],
)
data class PainMarkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val exerciseId: Long,
    val epochDay: Long,
    val zone: String,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
)

@Entity(tableName = "body_weights", indices = [Index(value = ["epochDay"], unique = true)])
data class BodyWeightEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val kg: Double,
)

@Entity(tableName = "cardio_logs", indices = [Index("epochDay")])
data class CardioLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val distanceKm: Double,
    val durationSec: Int,
    val avgPulse: Int? = null,
    val note: String = "",
    /** Вид кардио: RUN, WALK, BIKE, ROW, OTHER. */
    @ColumnInfo(defaultValue = "'RUN'") val type: String = "RUN",
)

/** Съеденное за день: макросы уже посчитаны для введённой порции. */
@Entity(tableName = "nutrition_entries", indices = [Index("epochDay")])
data class NutritionEntryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    /** Приём пищи: BREAKFAST, LUNCH, DINNER, SNACK. */
    @ColumnInfo(defaultValue = "'SNACK'") val meal: String = "SNACK",
    val name: String,
    val grams: Double = 0.0,
    val kcal: Int,
    val proteinG: Double = 0.0,
    val fatG: Double = 0.0,
    val carbsG: Double = 0.0,
    val createdAt: Long = 0,
)

/** Локальный кэш продуктов по штрихкоду (Open Food Facts / ручной ввод). */
@Entity(
    tableName = "food_products",
    indices = [Index(value = ["barcode"], unique = true)],
)
data class FoodProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val barcode: String,
    val name: String,
    @ColumnInfo(defaultValue = "''") val brand: String = "",
    val kcalPer100g: Int,
    val proteinPer100g: Double,
    val fatPer100g: Double,
    val carbsPer100g: Double,
    @ColumnInfo(defaultValue = "100.0") val defaultGrams: Double = 100.0,
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = 0,
)

/** Фото прогресса тела: сам файл лежит в PhotoStore, здесь метаданные и путь. */
@Entity(
    tableName = "progress_photos",
    indices = [Index("epochDay")],
)
data class ProgressPhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val photoPath: String,
    /** Ракурс: FRONT, SIDE, BACK. */
    @ColumnInfo(defaultValue = "'FRONT'") val pose: String = "FRONT",
    @ColumnInfo(defaultValue = "''") val note: String = "",
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
)

/** Запись выпитой воды за день (мл). */
@Entity(
    tableName = "water_logs",
    indices = [Index("epochDay")],
)
data class WaterLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val epochDay: Long,
    val ml: Int,
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
)

/** Шаблон блюда/приёма пищи из нескольких ингредиентов (JSON-список). */
@Entity(tableName = "meal_templates")
data class MealTemplateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(defaultValue = "'[]'") val itemsJson: String = "[]",
    @ColumnInfo(defaultValue = "0") val createdAt: Long = 0,
)
