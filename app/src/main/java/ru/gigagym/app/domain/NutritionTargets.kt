package ru.gigagym.app.domain

import ru.gigagym.app.data.db.entity.FoodProductEntity
import ru.gigagym.app.data.db.entity.NutritionEntryEntity
import kotlin.math.roundToInt

/** Режим расчёта дневной нормы КБЖУ. */
enum class NutritionGoalMode(val label: String) {
    CUT("Похудение"),
    MAINTAIN("Поддержание"),
    BULK("Набор массы"),
}

/** Дневные целевые значения КБЖУ. */
data class NutritionTargets(
    val kcal: Int,
    val proteinG: Int,
    val fatG: Int,
    val carbsG: Int,
)

/** Пересчитанные макросы для порции. */
data class ScaledMacros(
    val grams: Double,
    val kcal: Int,
    val proteinG: Double,
    val fatG: Double,
    val carbsG: Double,
)

/** Частое или недавнее блюдо для быстрого повторного добавления в 1 тап. */
data class RecentFoodItem(
    val name: String,
    val grams: Double,
    val kcal: Int,
    val proteinG: Double,
    val fatG: Double,
    val carbsG: Double,
    val count: Int,
)

/** Дневная сводка питания для графика в «Прогрессе». */
data class DailyNutritionSummary(
    val epochDay: Long,
    val kcal: Int,
    val proteinG: Double,
    val fatG: Double,
    val carbsG: Double,
)

object NutritionLogic {

    /**
     * Считает ориентир КБЖУ от массы тела для регулярно тренирующегося пользователя:
     * поддержка ≈ 32 ккал/кг, похудение −400 ккал, набор +300 ккал;
     * белок 1.8–2.0 г/кг, жиры 0.9 г/кг, остаток калорий — в углеводы.
     */
    fun calculateTargets(bodyWeightKg: Double, mode: NutritionGoalMode): NutritionTargets {
        val weight = bodyWeightKg.coerceIn(35.0, 200.0)
        val maintenance = (weight * 32.0).roundToInt()
        val kcal = when (mode) {
            NutritionGoalMode.CUT -> (maintenance - 400).coerceAtLeast(1200)
            NutritionGoalMode.MAINTAIN -> maintenance.coerceIn(1200, 6000)
            NutritionGoalMode.BULK -> (maintenance + 300).coerceAtMost(6000)
        }
        val proteinPerKg = if (mode == NutritionGoalMode.CUT) 2.0 else 1.8
        val proteinG = (weight * proteinPerKg).roundToInt().coerceIn(40, 350)
        val fatG = (weight * 0.9).roundToInt().coerceIn(40, 200)
        val remainingKcal = (kcal - proteinG * 4 - fatG * 9).coerceAtLeast(200)
        val carbsG = (remainingKcal / 4.0).roundToInt().coerceIn(50, 900)
        return NutritionTargets(
            kcal = kcal,
            proteinG = proteinG,
            fatG = fatG,
            carbsG = carbsG,
        )
    }

    /** Пропорционально пересчитывает КБЖУ записи при изменении граммовки. */
    fun scaleEntryForGrams(entry: NutritionEntryEntity, newGrams: Double): ScaledMacros? {
        if (!newGrams.isFinite() || newGrams <= 0.0) return null
        if (!entry.grams.isFinite() || entry.grams <= 0.0) return null
        val factor = newGrams / entry.grams
        return ScaledMacros(
            grams = round1(newGrams),
            kcal = (entry.kcal * factor).roundToInt().coerceIn(0, 20_000),
            proteinG = round1((entry.proteinG * factor).coerceIn(0.0, 2_000.0)),
            fatG = round1((entry.fatG * factor).coerceIn(0.0, 2_000.0)),
            carbsG = round1((entry.carbsG * factor).coerceIn(0.0, 2_000.0)),
        )
    }

    /** Пересчитывает КБЖУ продукта из значений на 100 г в заданную порцию. */
    fun scaleProductForGrams(product: FoodProductEntity, grams: Double): ScaledMacros {
        val safeGrams = if (grams.isFinite()) grams.coerceIn(1.0, 5_000.0) else 100.0
        val factor = safeGrams / 100.0
        return ScaledMacros(
            grams = round1(safeGrams),
            kcal = (product.kcalPer100g * factor).roundToInt().coerceIn(0, 20_000),
            proteinG = round1((product.proteinPer100g * factor).coerceIn(0.0, 2_000.0)),
            fatG = round1((product.fatPer100g * factor).coerceIn(0.0, 2_000.0)),
            carbsG = round1((product.carbsPer100g * factor).coerceIn(0.0, 2_000.0)),
        )
    }

    /**
     * Выбирает частые и недавние блюда из всей истории дневника питания:
     * группировка по нормализованному названию, приоритет — частота и свежесть.
     */
    fun extractRecentFoods(
        entries: List<NutritionEntryEntity>,
        limit: Int = 10,
    ): List<RecentFoodItem> {
        if (entries.isEmpty() || limit <= 0) return emptyList()
        return entries
            .filter { it.name.isNotBlank() }
            .groupBy { it.name.trim().lowercase() }
            .values
            .map { group ->
                val latest = group.maxWith(compareBy<NutritionEntryEntity> { it.epochDay }.thenBy { it.createdAt }.thenBy { it.id })
                RecentFoodItem(
                    name = latest.name.trim(),
                    grams = latest.grams,
                    kcal = latest.kcal,
                    proteinG = latest.proteinG,
                    fatG = latest.fatG,
                    carbsG = latest.carbsG,
                    count = group.size,
                )
            }
            .sortedWith(compareByDescending<RecentFoodItem> { it.count }.thenBy { it.name.lowercase() })
            .take(limit)
    }

    /** Суммирует питание по дням за последние [days] дней (только дни с записями, по возрастанию даты). */
    fun dailyHistory(
        entries: List<NutritionEntryEntity>,
        todayEpochDay: Long,
        days: Int = 30,
    ): List<DailyNutritionSummary> {
        val fromDay = todayEpochDay - (days - 1).coerceAtLeast(0)
        return entries
            .filter { it.epochDay in fromDay..todayEpochDay }
            .groupBy { it.epochDay }
            .entries
            .sortedBy { it.key }
            .map { (day, list) ->
                DailyNutritionSummary(
                    epochDay = day,
                    kcal = list.sumOf { it.kcal },
                    proteinG = round1(list.sumOf { it.proteinG }),
                    fatG = round1(list.sumOf { it.fatG }),
                    carbsG = round1(list.sumOf { it.carbsG }),
                )
            }
    }

    private fun round1(value: Double): Double = (value * 10.0).roundToInt() / 10.0
}
