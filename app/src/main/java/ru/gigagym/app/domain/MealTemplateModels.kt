package ru.gigagym.app.domain

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

/** Один ингредиент внутри пользовательского блюда / рецепта. */
@Serializable
data class MealTemplateItem(
    val name: String,
    val grams: Double = 100.0,
    val kcal: Int = 0,
    val proteinG: Double = 0.0,
    val fatG: Double = 0.0,
    val carbsG: Double = 0.0,
) {
    fun scaled(multiplier: Double): MealTemplateItem {
        val m = if (multiplier.isFinite() && multiplier > 0.0) multiplier else 1.0
        return MealTemplateItem(
            name = name,
            grams = (grams * m).roundTo(1),
            kcal = (kcal * m).roundToInt().coerceAtLeast(0),
            proteinG = (proteinG * m).roundTo(1),
            fatG = (fatG * m).roundTo(1),
            carbsG = (carbsG * m).roundTo(1),
        )
    }
}

data class MealTemplateTotals(
    val totalGrams: Double,
    val totalKcal: Int,
    val totalProteinG: Double,
    val totalFatG: Double,
    val totalCarbsG: Double,
)

object MealTemplateCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val listSerializer = ListSerializer(MealTemplateItem.serializer())

    fun encode(items: List<MealTemplateItem>): String =
        json.encodeToString(listSerializer, items)

    fun decode(raw: String): List<MealTemplateItem> =
        runCatching { json.decodeFromString(listSerializer, raw) }.getOrDefault(emptyList())

    fun totals(items: List<MealTemplateItem>, multiplier: Double = 1.0): MealTemplateTotals {
        val m = if (multiplier.isFinite() && multiplier > 0.0) multiplier else 1.0
        return MealTemplateTotals(
            totalGrams = (items.sumOf { it.grams } * m).roundTo(1),
            totalKcal = (items.sumOf { it.kcal } * m).roundToInt().coerceAtLeast(0),
            totalProteinG = (items.sumOf { it.proteinG } * m).roundTo(1),
            totalFatG = (items.sumOf { it.fatG } * m).roundTo(1),
            totalCarbsG = (items.sumOf { it.carbsG } * m).roundTo(1),
        )
    }

    /** Авторасчёт дневной нормы воды по весу тела (35 мл/кг, шаг 50 мл). */
    fun recommendedWaterMl(bodyWeightKg: Double?): Int {
        if (bodyWeightKg == null || !bodyWeightKg.isFinite() || bodyWeightKg < 25.0) return 2_500
        val raw = bodyWeightKg * 35.0
        val rounded = (raw / 50.0).roundToInt() * 50
        return rounded.coerceIn(1_500, 5_000)
    }
}
