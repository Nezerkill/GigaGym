package ru.gigagym.app.domain.goals

import ru.gigagym.app.domain.format

object GoalProgressCalculator {
    fun calculate(spec: GoalCriterionSpec, observations: List<GoalObservation>): CriterionProgress {
        val beforeStart = observations.filter { it.epochDay < spec.startEpochDay }
        val onStart = observations.filter { it.epochDay == spec.startEpochDay }
        val baseline = onStart.firstOrNull() ?: beforeStart.maxByOrNull { it.epochDay }
        val extraOnStart = if (onStart.size > 1) onStart.drop(1) else emptyList()
        val afterStart = extraOnStart + observations.filter { it.epochDay > spec.startEpochDay }.sortedBy { it.epochDay }
        val compound = spec.type == GoalCriterionType.EXERCISE &&
            (spec.targetWeightKg != null || spec.targetQuantity != null || spec.targetSets != null)
        fun score(observation: GoalObservation): Int {
            if (compound) {
                val ratios = listOfNotNull(
                    spec.targetWeightKg?.let { ratio(observation.weightKg, it) },
                    spec.targetQuantity?.let { ratio(observation.quantity, it) },
                    spec.targetSets?.let { ratio(observation.sets?.toDouble(), it.toDouble()) },
                )
                return percent(ratios.minOrNull() ?: 0.0)
            }
            val value = observation.value
            return when (spec.condition) {
                GoalCondition.AT_LEAST -> percent(if (spec.targetValue <= 0) if (value >= spec.targetValue) 1.0 else 0.0 else value / spec.targetValue)
                GoalCondition.AT_MOST -> {
                    if (value <= spec.targetValue) 100 else {
                        val start = baseline?.value ?: return 0
                        if (start <= spec.targetValue) 0
                        else if (start == 0.0) 0 else percent((start - value) / (start - spec.targetValue))
                    }
                }
                GoalCondition.RANGE -> {
                    val max = spec.targetValueMax ?: spec.targetValue
                    if (value in spec.targetValue..max) 100 else {
                        val start = baseline?.value ?: return 0
                        val startDistance = distance(start, spec.targetValue, max)
                        if (startDistance == 0.0) 0 else {
                            val currentDistance = distance(value, spec.targetValue, max)
                            percent(1.0 - currentDistance / startDistance)
                        }
                    }
                }
            }
        }
        val points = (listOfNotNull(baseline) + afterStart)
            .map { GoalProgressPoint(it.epochDay, label(it, spec, compound), score(it)) }
        val best = when {
            spec.type == GoalCriterionType.MANUAL_TEST -> afterStart.lastOrNull()
            !compound && (spec.condition == GoalCondition.AT_MOST || spec.condition == GoalCondition.RANGE) -> afterStart.lastOrNull()
            else -> afterStart.maxByOrNull { score(it) }
        }
        val sameDayStartCandidate = baseline?.takeIf {
            afterStart.isEmpty() && it.epochDay == spec.startEpochDay &&
                (compound || spec.condition == GoalCondition.AT_LEAST)
        }
        val effectiveBest = best ?: sameDayStartCandidate
        val percent = effectiveBest?.let(::score) ?: 0
        val baselineSatisfied = baseline?.let(::score) == 100
        val completedWithoutPostStart = baselineSatisfied && afterStart.isEmpty()
        val current = effectiveBest ?: if (completedWithoutPostStart) baseline else null
        val targetLabel = if (compound) listOfNotNull(
            spec.targetWeightKg?.let { "${it.format()} кг" },
            spec.targetQuantity?.let { "${it.format()} ${spec.unit.displayName}" },
            spec.targetSets?.let { "$it подх." },
        ).joinToString(" · ") else if (spec.condition == GoalCondition.RANGE)
            "${spec.targetValue.format()}–${(spec.targetValueMax ?: spec.targetValue).format()} ${spec.unit.displayName}"
        else "${spec.targetValue.format()} ${spec.unit.displayName}"
        return CriterionProgress(current?.let { label(it, spec, compound) } ?: "—", targetLabel,
            if (completedWithoutPostStart) 100 else percent, points)
    }

    fun aggregate(values: List<Int>, aggregation: GoalAggregation): Int {
        if (values.isEmpty()) return 0
        return when (aggregation) {
            // Тоже floor: среднее из 99 и 100 не должно показывать 100 %.
            GoalAggregation.AVERAGE -> values.average().toInt()
            GoalAggregation.MINIMUM -> values.minOrNull()!!
        }.coerceIn(0, 100)
    }

    private fun ratio(value: Double?, target: Double): Double =
        if (value == null || target <= 0.0) 0.0 else value / target

    // Цель считается достигнутой только при фактическом выполнении: округление
    // вверх превращало 99,5 % в 100 % и архивировало ещё недостигнутую цель.
    private fun percent(value: Double): Int =
        (value.coerceIn(0.0, 1.0) * 100.0 + EPSILON).toInt().coerceIn(0, 100)

    private fun distance(value: Double, min: Double, max: Double): Double =
        when { value < min -> min - value; value > max -> value - max; else -> 0.0 }

    private fun label(observation: GoalObservation, spec: GoalCriterionSpec, compound: Boolean): String =
        if (compound) listOfNotNull(
            observation.weightKg?.let { "${it.format()} кг" },
            observation.quantity?.let { "${it.format()} ${spec.unit.displayName}" },
            observation.sets?.let { "$it подх." },
        ).joinToString(" · ") else "${observation.value.format()} ${spec.unit.displayName}"

    /** Гасит погрешность double, чтобы ровно выполненная цель не осталась на 99 %. */
    private const val EPSILON = 1e-6

    private val GoalUnit.displayName: String
        get() = when (this) {
            GoalUnit.REPS -> "повт."
            GoalUnit.SECONDS -> "сек."
            GoalUnit.METERS -> "м"
            GoalUnit.KG -> "кг"
            GoalUnit.CM -> "см"
            GoalUnit.KM -> "км"
            GoalUnit.MINUTES -> "мин."
            GoalUnit.MINUTES_PER_KM -> "мин./км"
            GoalUnit.COUNT -> "раз"
        }
}
