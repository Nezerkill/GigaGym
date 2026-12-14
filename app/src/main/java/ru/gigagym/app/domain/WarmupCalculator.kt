package ru.gigagym.app.domain

import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup

/**
 * Разминочная лестница перед рабочими подходами. Вес никогда не опускается
 * ниже грифа (для штанги сначала идёт пустой гриф), округляется до шага
 * упражнения и не повторяется.
 */
object WarmupCalculator {

    data class WarmupSet(val weightKg: Double, val reps: Int)

    /**
     * Разминка нужна тяжёлым базовым движениям, а не изоляции, прессу,
     * икрам и кардио. Правило простое: крупная группа + свободный вес или
     * тяжёлый тренажёр.
     */
    fun needsWarmup(
        equipment: Equipment,
        group: MuscleGroup,
        isTimed: Boolean,
    ): Boolean {
        if (isTimed) return false
        return when (equipment) {
            Equipment.BARBELL -> group in setOf(
                MuscleGroup.LEGS,
                MuscleGroup.BACK,
                MuscleGroup.CHEST,
                MuscleGroup.SHOULDERS,
            )
            Equipment.MACHINE -> group in setOf(
                MuscleGroup.LEGS,
                MuscleGroup.BACK,
                MuscleGroup.CHEST,
            )
            Equipment.DUMBBELL -> group in setOf(
                MuscleGroup.LEGS,
                MuscleGroup.CHEST,
                MuscleGroup.BACK,
            )
            Equipment.CABLE, Equipment.BODYWEIGHT, Equipment.OTHER -> false
        }
    }

    fun sets(
        workingWeightKg: Double,
        stepKg: Double,
        timed: Boolean = false,
        repMax: Int = 12,
        minWeightKg: Double = 0.0,
        includeBar: Boolean = false,
        /** Минимальный шаг, который набирается блинами: 2 × самый лёгкий блин. */
        loadStepKg: Double = 0.0,
    ): List<WarmupSet> {
        if (workingWeightKg <= 0.0) return emptyList()
        // Рабочий вес не выше грифа: разминаться нечем, это и есть пустой гриф.
        if (includeBar && minWeightKg > 0.0 && workingWeightKg <= minWeightKg) return emptyList()

        val repsLight = if (timed) (repMax / 2).coerceAtLeast(10) else 10
        val repsHeavy = if (timed) (repMax / 2).coerceAtLeast(5) else 5
        val light = snapToPlates(
            WeightSuggestionEngine.roundToStep(maxOf(workingWeightKg * 0.5, minWeightKg), stepKg),
            minWeightKg,
            loadStepKg,
        )
        val heavy = snapToPlates(
            WeightSuggestionEngine.roundToStep(maxOf(workingWeightKg * 0.75, minWeightKg), stepKg),
            minWeightKg,
            loadStepKg,
        )

        return buildList {
            if (includeBar && minWeightKg > 0.0) add(WarmupSet(minWeightKg, repsLight))
            add(WarmupSet(light, repsLight))
            add(WarmupSet(heavy, repsHeavy))
        }
            .filter { it.weightKg < workingWeightKg - 0.001 }
            .distinctBy { it.weightKg }
            .sortedBy { it.weightKg }
    }

    /** Приводит вес к тому, что реально набирается имеющимися блинами. */
    private fun snapToPlates(weightKg: Double, baseKg: Double, loadStepKg: Double): Double {
        if (loadStepKg <= 0.0) return weightKg
        val steps = Math.round((weightKg - baseKg) / loadStepKg)
        return (baseKg + steps * loadStepKg).coerceAtLeast(baseKg)
    }
}
