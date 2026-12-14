package ru.gigagym.app.ui.goals

import ru.gigagym.app.data.db.entity.GoalCriterionEntity
import ru.gigagym.app.data.db.entity.GoalEntity
import java.util.Locale

data class GoalCriterionDraft(
    val id: Long = 0,
    val type: String = "MANUAL_TEST",
    val metricKey: String = "count",
    val condition: String = "AT_LEAST",
    val unit: String = "COUNT",
    val exerciseId: Long? = null,
    val exerciseIsTimed: Boolean = false,
    val exerciseDistanceCapable: Boolean = false,
    val targetValue: String = "",
    val targetValueMax: String = "",
    val targetWeightKg: String = "",
    val targetQuantity: String = "",
    val targetSets: String = "",
)

data class GoalFormDraft(
    val id: Long = 0,
    val title: String = "",
    val description: String = "",
    val startEpochDay: Long = java.time.LocalDate.now().toEpochDay(),
    val startDateText: String = java.time.LocalDate.now().toString(),
    val deadlineEpochDay: Long? = null,
    val deadlineDateText: String = "",
    val note: String = "",
    val aggregation: String = "AVERAGE",
    val remindersEnabled: Boolean = true,
    val reminderIntervalDays: String = "14",
    val criteria: List<GoalCriterionDraft> = emptyList(),
)

object GoalFormLogic {
    private val unitsByMetric = mapOf(
        "REPS" to setOf("REPS"),
        "SECONDS" to setOf("SECONDS"),
        "METERS" to setOf("METERS"),
        "e1rm" to setOf("KG"),
        "body_weight" to setOf("KG"),
        "SHOULDERS" to setOf("CM"),
        "CHEST" to setOf("CM"),
        "WAIST" to setOf("CM"),
        "HIPS" to setOf("CM"),
        "ARM" to setOf("CM"),
        "THIGH" to setOf("CM"),
        "CALF" to setOf("CM"),
        "distance" to setOf("KM", "METERS"),
        "duration" to setOf("MINUTES", "SECONDS"),
        "pace" to setOf("MINUTES_PER_KM"),
        "count" to setOf("COUNT"),
        "value" to setOf("KG", "CM", "COUNT", "KM", "METERS", "MINUTES", "SECONDS", "MINUTES_PER_KM"),
    )

    fun validate(form: GoalFormDraft): String? {
        if (form.title.isBlank()) return "Введите название цели."
        if (form.criteria.isEmpty()) return "Добавьте хотя бы один критерий."
        if (runCatching { java.time.LocalDate.parse(form.startDateText) }.isFailure) {
            return "Введите дату начала в формате ГГГГ-ММ-ДД."
        }
        if (form.deadlineDateText.isNotBlank() && runCatching { java.time.LocalDate.parse(form.deadlineDateText) }.isFailure) {
            return "Введите срок в формате ГГГГ-ММ-ДД или оставьте поле пустым."
        }
        if (form.deadlineEpochDay != null && form.deadlineEpochDay < form.startEpochDay) {
            return "Срок не может быть раньше даты начала."
        }
        if (form.aggregation !in setOf("AVERAGE", "MINIMUM")) return "Выберите способ расчёта прогресса."
        if (form.remindersEnabled && form.reminderIntervalDays.toIntOrNull()?.let { it > 0 } != true) {
            return "Интервал напоминаний должен быть больше нуля."
        }
        form.criteria.forEachIndexed { index, criterion ->
            val error = validateCriterion(criterion)
            if (error != null) return "Критерий ${index + 1}: $error"
        }
        return null
    }

    private fun validateCriterion(criterion: GoalCriterionDraft): String? {
        if (criterion.type !in setOf("EXERCISE", "EXERCISE_E1RM", "BODY_WEIGHT", "BODY_MEASUREMENT", "CARDIO", "MANUAL_TEST")) {
            return "выберите тип критерия."
        }
        if (criterion.condition !in setOf("AT_LEAST", "AT_MOST", "RANGE")) return "выберите условие."
        if (criterion.metricKey !in unitsByMetric || criterion.unit !in unitsByMetric[criterion.metricKey].orEmpty()) {
            return "выберите допустимый показатель и единицу измерения."
        }
        if (criterion.type in setOf("EXERCISE", "EXERCISE_E1RM") && (criterion.exerciseId ?: 0L) <= 0L) {
            return "выберите упражнение."
        }
        if (criterion.type == "EXERCISE") {
            if (criterion.condition != "AT_LEAST" || criterion.metricKey !in setOf("REPS", "SECONDS", "METERS")) {
                return "для составного критерия выберите количество и условие «не меньше»."
            }
            val compatibleMetric = when (criterion.metricKey) {
                "REPS" -> !criterion.exerciseIsTimed && !criterion.exerciseDistanceCapable
                "SECONDS" -> criterion.exerciseIsTimed || criterion.exerciseDistanceCapable
                "METERS" -> criterion.exerciseDistanceCapable
                else -> false
            }
            if (!compatibleMetric) return "выбранное упражнение не поддерживает эту единицу количества."
            if (positive(criterion.targetWeightKg) == null ||
                positive(criterion.targetQuantity) == null ||
                positiveInt(criterion.targetSets) == null
            ) return "укажите положительные целевые вес, количество и число подходов."
            return null
        }
        val allowed = when (criterion.type) {
            "EXERCISE_E1RM" -> criterion.metricKey == "e1rm" && criterion.unit == "KG"
            "BODY_WEIGHT" -> criterion.metricKey == "body_weight" && criterion.unit == "KG"
            "BODY_MEASUREMENT" -> criterion.metricKey in ru.gigagym.app.data.model.BodyMeasurementType.codes && criterion.unit == "CM"
            "CARDIO" -> criterion.metricKey in setOf("distance", "duration", "pace")
            "MANUAL_TEST" -> criterion.metricKey in setOf("count", "value")
            else -> false
        }
        if (!allowed) return "показатель не соответствует типу критерия."
        if (positive(criterion.targetValue) == null) return "укажите положительное конечное значение."
        if (criterion.condition == "RANGE") {
            val max = positive(criterion.targetValueMax)
                ?: return "укажите положительную верхнюю границу диапазона."
            val min = positive(criterion.targetValue)!!
            if (max <= min) return "верхняя граница должна быть больше нижней."
        } else if (criterion.targetValueMax.isNotBlank()) {
            return "удалите верхнюю границу: она нужна только для диапазона."
        }
        return null
    }

    fun toEntity(draft: GoalCriterionDraft, goalId: Long): GoalCriterionEntity =
        GoalCriterionEntity(
            id = draft.id,
            goalId = goalId,
            type = draft.type,
            exerciseId = draft.exerciseId,
            metricKey = draft.metricKey,
            condition = draft.condition,
            targetWeightKg = parseDecimal(draft.targetWeightKg),
            targetQuantity = parseDecimal(draft.targetQuantity),
            targetSets = draft.targetSets.takeIf { it.isNotBlank() }?.toIntOrNull(),
            targetValue = parseDecimal(draft.targetValue),
            targetRangeMax = parseDecimal(draft.targetValueMax),
            unit = draft.unit,
        )

    fun toEntity(form: GoalFormDraft, previous: GoalEntity? = null): GoalEntity =
        GoalEntity(
            id = form.id,
            title = form.title.trim(),
            description = form.description.trim(),
            startEpochDay = form.startEpochDay,
            deadlineEpochDay = form.deadlineEpochDay,
            status = previous?.status ?: "ACTIVE",
            note = form.note.trim(),
            progressAggregation = form.aggregation,
            achievedAtEpochDay = previous?.achievedAtEpochDay,
            remindersEnabled = form.remindersEnabled,
            reminderIntervalDays = form.reminderIntervalDays.toIntOrNull() ?: 14,
            lastReviewedEpochDay = previous?.lastReviewedEpochDay,
        )

    fun sortActive(goals: List<GoalEntity>, todayEpochDay: Long): List<GoalEntity> =
        goals.filter { it.status == "ACTIVE" }.sortedWith(
            compareBy<GoalEntity> { nearestDeadline(listOf(it), todayEpochDay) ?: Long.MAX_VALUE }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )

    fun sortArchived(goals: List<GoalEntity>): List<GoalEntity> =
        goals.filter { it.status == "ACHIEVED" || it.status == "DEFERRED" }
            .sortedWith(compareByDescending<GoalEntity> { it.achievedAtEpochDay ?: Long.MIN_VALUE }.thenBy { it.title.lowercase(Locale.ROOT) })

    fun nearestDeadline(goals: List<GoalEntity>, todayEpochDay: Long): Long? =
        goals.asSequence()
            .filter { it.status == "ACTIVE" }
            .mapNotNull { it.deadlineEpochDay }
            .filter { it >= todayEpochDay }
            .minOrNull()

    private fun positive(text: String): Double? =
        parseDecimal(text)?.takeIf { it > 0.0 }

    private fun positiveInt(text: String): Int? = text.toIntOrNull()?.takeIf { it > 0 }

    private fun parseDecimal(text: String): Double? =
        text.takeIf { it.isNotBlank() }
            ?.replace(',', '.')
            ?.toDoubleOrNull()
            ?.takeIf(Double::isFinite)
}
