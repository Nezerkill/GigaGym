package ru.gigagym.app.domain

/**
 * Разминочная лестница перед рабочими подходами: половина и три четверти
 * рабочего веса с большим числом повторов. Округляется до шага упражнения,
 * поэтому вес собирается из реальных блинов.
 */
object WarmupCalculator {

    data class WarmupSet(val weightKg: Double, val reps: Int)

    fun sets(
        workingWeightKg: Double,
        stepKg: Double,
        timed: Boolean = false,
        repMax: Int = 12,
    ): List<WarmupSet> {
        if (workingWeightKg <= 0.0) return emptyList()
        val light = WeightSuggestionEngine.roundToStep(workingWeightKg * 0.5, stepKg)
        val heavy = WeightSuggestionEngine.roundToStep(workingWeightKg * 0.75, stepKg)
        val repsLight = if (timed) (repMax / 2).coerceAtLeast(10) else 10
        val repsHeavy = if (timed) (repMax / 2).coerceAtLeast(5) else 5
        return listOf(
            WarmupSet(light, repsLight),
            WarmupSet(heavy, repsHeavy),
        )
    }
}
