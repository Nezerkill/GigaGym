package ru.gigagym.app.domain

import kotlin.math.abs

data class PlateLoad(
    val barKg: Double,
    val platesPerSide: List<Double>,
    val achievedKg: Double,
    val leftoverKg: Double,
) {
    val isEmpty: Boolean get() = platesPerSide.isEmpty()
    val exact: Boolean get() = leftoverKg < 0.01
}

/**
 * Калькулятор блинов: целевой вес → блины на сторону.
 * Вес грифа по умолчанию 20 кг, у фиксированной штанги можно задать 17,5 кг
 * в карточке упражнения.
 */
object PlateCalculator {

    val defaultPlates: List<Double> = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)

    fun calculate(
        targetKg: Double,
        barKg: Double = 20.0,
        available: List<Double> = defaultPlates,
        maxPairsPerPlate: Int = 10,
    ): PlateLoad {
        if (targetKg <= barKg) {
            return PlateLoad(
                barKg = barKg,
                platesPerSide = emptyList(),
                achievedKg = barKg,
                // Цель ниже грифа: честно показываем, что точный вес недостижим.
                leftoverKg = abs(targetKg - barKg),
            )
        }
        var remaining = (targetKg - barKg) / 2.0
        val plates = mutableListOf<Double>()
        for (plate in available.filter { it > 0.0 }.sortedDescending()) {
            var count = 0
            while (remaining >= plate - 0.001 && count < maxPairsPerPlate) {
                plates += plate
                remaining -= plate
                count++
            }
        }
        val achieved = barKg + plates.sum() * 2.0
        return PlateLoad(
            barKg = barKg,
            platesPerSide = plates,
            achievedKg = achieved,
            leftoverKg = abs(targetKg - achieved).let { if (it < 0.01) 0.0 else it },
        )
    }

    fun describe(load: PlateLoad): String = buildString {
        append("Гриф ${load.barKg.format()} кг")
        if (load.platesPerSide.isEmpty()) {
            append(", блины не нужны")
        } else {
            append(" + на сторону: ")
            append(load.platesPerSide.groupingBy { it }.eachCount().entries
                .sortedByDescending { it.key }
                .joinToString(", ") { (plate, count) -> "${plate.format()} кг × $count" })
        }
        if (!load.exact) {
            append(". Ближайший вес ${load.achievedKg.format()} кг")
        }
    }
}

data class DeloadPlan(
    val due: Boolean,
    val weeksSinceLast: Int,
    val factor: Double,
    val weeksBetween: Int,
)

/**
 * Разгрузочная неделя: раз в 6–8 недель веса 70–80 % и на один подход меньше.
 * Пользователь может отложить (snooze) или отключить в настройках.
 */
object Deload {

    const val DEFAULT_WEEKS_BETWEEN = 6
    const val DEFAULT_FACTOR = 0.75

    fun evaluate(
        programStart: java.time.LocalDate,
        lastDeload: java.time.LocalDate?,
        today: java.time.LocalDate,
        weeksBetween: Int = DEFAULT_WEEKS_BETWEEN,
        factor: Double = DEFAULT_FACTOR,
        enabled: Boolean = true,
    ): DeloadPlan {
        if (!enabled) return DeloadPlan(false, 0, factor, weeksBetween)
        val from = lastDeload ?: programStart
        val weeks = java.time.temporal.ChronoUnit.WEEKS.between(from, today).toInt().coerceAtLeast(0)
        return DeloadPlan(
            due = weeks >= weeksBetween,
            weeksSinceLast = weeks,
            factor = factor,
            weeksBetween = weeksBetween,
        )
    }

    fun reducedSets(sets: Int): Int = (sets - 1).coerceAtLeast(1)
}