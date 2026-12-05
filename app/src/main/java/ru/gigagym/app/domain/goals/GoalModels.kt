package ru.gigagym.app.domain.goals

enum class GoalCriterionType { EXERCISE, EXERCISE_E1RM, BODY_WEIGHT, BODY_MEASUREMENT, CARDIO, MANUAL_TEST }
enum class GoalCondition { AT_LEAST, AT_MOST, RANGE }
enum class GoalUnit { REPS, SECONDS, METERS, KG, CM, KM, MINUTES, MINUTES_PER_KM, COUNT }
enum class GoalAggregation { AVERAGE, MINIMUM }

data class GoalCriterionSpec(
    val id: Long,
    val type: GoalCriterionType,
    val condition: GoalCondition,
    val unit: GoalUnit,
    val targetValue: Double,
    val targetValueMax: Double? = null,
    val targetWeightKg: Double? = null,
    val targetQuantity: Double? = null,
    val targetSets: Int? = null,
    val startEpochDay: Int,
)

data class GoalObservation(
    val epochDay: Int,
    val value: Double,
    val weightKg: Double? = null,
    val quantity: Double? = null,
    val sets: Int? = null,
)

data class GoalProgressPoint(val epochDay: Int, val currentLabel: String, val percent: Int)
data class CriterionProgress(
    val currentLabel: String,
    val targetLabel: String,
    val percent: Int,
    val points: List<GoalProgressPoint>,
)
