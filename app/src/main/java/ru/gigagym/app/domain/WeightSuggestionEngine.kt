package ru.gigagym.app.domain

import ru.gigagym.app.data.model.Progression
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.domain.model.ExercisePlan
import ru.gigagym.app.domain.model.SessionResult
import ru.gigagym.app.domain.model.WorkSet
import ru.gigagym.app.domain.model.isRepSet
import java.time.LocalDate

enum class SuggestionKind {
    /** Истории нет: поле пустое, пользователь вводит сам. */
    FIRST_TIME,
    /** Все подходы по верхней границе, был запас: прибавляем шаг. */
    INCREASE,
    /** Всё в диапазоне, но тяжело: тот же вес, добираем повторы. */
    HOLD,
    /** Два провала нижней границы подряд: снижаем на шаг. */
    DECREASE,
}

/**
 * Подсказка веса по двойной прогрессии.
 *
 * Правила из ТЗ (раздел 7):
 * 1. все рабочие подходы по верхней границе повторов и хотя бы один-два с запасом → +шаг;
 * 2. все подходы в диапазоне, но «впритык»/«до отказа» → тот же вес, добить повторы;
 * 3. нижняя граница не выполнена в двух сессиях подряд → −шаг.
 */
data class WeightSuggestion(
    val weightKg: Double?,
    val kind: SuggestionKind,
    /** Почему такой вес — одной фразой. */
    val reason: String,
    /** Что делать сегодня. */
    val advice: String,
    val targetReps: IntRange,
    val lastWeightKg: Double? = null,
    val lastSets: Int = 0,
    val lastReps: Int? = null,
    val lastSessionDate: LocalDate? = null,
)

object WeightSuggestionEngine {

    fun suggest(
        plan: ExercisePlan,
        history: List<SessionResult>,
        deloadFactor: Double? = null,
        /** Шаг, который реально набирается блинами; 0 — не ограничивать. */
        loadStepKg: Double = 0.0,
        /** Минимальный вес: пустой гриф для штанги. */
        minWeightKg: Double = 0.0,
    ): WeightSuggestion {
        fun setsFor(session: SessionResult): List<WorkSet> = session.workingSets.filter {
            if (plan.isTimed) it.durationSeconds != null else it.isRepSet()
        }
        val ordered = history.filter { setsFor(it).isNotEmpty() }.sortedByDescending { it.date }
        val last = ordered.firstOrNull()

        if (last == null) {
            return WeightSuggestion(
                weightKg = null,
                kind = SuggestionKind.FIRST_TIME,
                reason = "Здесь ещё не было подходов.",
                advice = if (plan.isTimed) {
                    "Выбери вес так, чтобы продержаться ${plan.repMin}–${plan.repMax} с."
                } else {
                    "Подбери вес, с которым сделаешь ${plan.repMin}–${plan.repMax} повторов."
                },
                targetReps = plan.repMin..plan.repMax,
            )
        }

        val lastSets = setsFor(last)
        val lastWeight = lastSets.maxOf { it.weightKg }
        val isBodyweightLast = !plan.isTimed && lastWeight <= 0.001
        val topWeightSets = lastSets.filter { it.weightKg >= lastWeight - 0.001 }
        val allAtTop = topWeightSets.isNotEmpty() &&
            topWeightSets.all { quantity(it, plan.isTimed) >= plan.repMax }
        val anyReserve = topWeightSets.any { it.rir == RirLevel.WITH_RESERVE }

        val thisFail = missedLowerBound(lastSets, plan.repMin, plan.isTimed)
        val previous = ordered.getOrNull(1)
        val previousFail = previous != null &&
            missedLowerBound(setsFor(previous), plan.repMin, plan.isTimed)

        val lastLine = when {
            plan.isTimed ->
                "В прошлый раз продержался ${lastSets.maxOf { it.durationSeconds!! }} с${rirSuffix(topWeightSets)}."
            isBodyweightLast ->
                "В прошлый раз со своим весом, " +
                    topWeightSets.sortedBy { it.setNumber }.joinToString(", ") { quantity(it, false).toString() } +
                    rirSuffix(topWeightSets) + "."
            else ->
                "В прошлый раз ${lastWeight.format()} кг, " +
                    topWeightSets.sortedBy { it.setNumber }.joinToString(", ") { quantity(it, plan.isTimed).toString() } +
                    rirSuffix(topWeightSets) + "."
        }

        // Новый вес должен собираться из имеющихся блинов, а не быть
        // произвольным шагом упражнения (например, 21,5 кг при наборе 20/2,5).
        fun loadable(weightKg: Double): Double {
            val clamped = weightKg.coerceAtLeast(minWeightKg)
            if (loadStepKg <= 0.0) return clamped
            val steps = Math.round((clamped - minWeightKg) / loadStepKg)
            return (minWeightKg + steps * loadStepKg).coerceAtLeast(minWeightKg)
        }

        // Прибавка должна реально набираться блинами: округление не может
        // вернуть тот же вес, поэтому гарантируем минимум один шаг нагрузки.
        val increasedWeight = run {
            var candidate = loadable(lastWeight + plan.stepKg)
            if (loadStepKg > 0.0) {
                while (candidate < lastWeight + loadStepKg - 0.001) {
                    candidate = loadable(candidate + loadStepKg)
                }
            }
            candidate
        }

        val decreasedWeight = if (isBodyweightLast) {
            0.0
        } else {
            var candidate = loadable(lastWeight - plan.stepKg)
            if (loadStepKg > 0.0 && lastWeight > minWeightKg + 0.001) {
                while (candidate > lastWeight - loadStepKg + 0.001 && candidate > minWeightKg + 0.001) {
                    candidate = loadable(candidate - loadStepKg)
                }
            }
            candidate
        }

        val effectiveWeight = deloadFactor?.let {
            if (isBodyweightLast) 0.0 else loadable(roundToStep(lastWeight * it, plan.stepKg))
        }

        // Линейная схема прибавляет шаг после выполненной тренировки, фиксированная
        // не прибавляет никогда; двойная остаётся по умолчанию.
        val linearReady = plan.progression == Progression.LINEAR &&
            !thisFail && lastSets.size >= plan.plannedSets
        val canIncrease = plan.progression != Progression.FIXED &&
            ((allAtTop && anyReserve) || linearReady)

        return when {
            effectiveWeight != null -> WeightSuggestion(
                weightKg = effectiveWeight,
                kind = SuggestionKind.HOLD,
                reason = lastLine,
                advice = when {
                    plan.isTimed -> "Разгрузочная неделя: на один подход меньше."
                    isBodyweightLast -> "Разгрузочная неделя: со своим весом и на один подход меньше."
                    else -> "Разгрузочная неделя: ${effectiveWeight.format()} кг и на один подход меньше."
                },
                targetReps = plan.repMin..plan.repMax,
                lastWeightKg = lastWeight,
                lastSets = topWeightSets.size,
                lastReps = topWeightSets.minOf { quantity(it, plan.isTimed) },
                lastSessionDate = last.date,
            )

            thisFail && previousFail -> WeightSuggestion(
                weightKg = if (plan.isTimed) lastWeight else decreasedWeight,
                kind = SuggestionKind.DECREASE,
                reason = when {
                    plan.isTimed -> "Два раза подряд не вышло продержаться ${plan.repMin} с."
                    isBodyweightLast -> "Два раза подряд не вышло ${plan.repMin} повторов со своим весом."
                    else -> "Два раза подряд не вышло ${plan.repMin} повторов с ${lastWeight.format()} кг."
                },
                advice = when {
                    plan.isTimed -> "Сократи время до ${plan.repMin} с и вернись в диапазон ${plan.repMin}–${plan.repMax} с."
                    isBodyweightLast -> "Облегчи вариант или снизь темп, чтобы вернуться в диапазон ${plan.repMin}–${plan.repMax}."
                    else -> "Снизь до ${decreasedWeight.format()} кг и вернись в диапазон ${plan.repMin}–${plan.repMax}."
                },
                targetReps = plan.repMin..plan.repMax,
                lastWeightKg = lastWeight,
                lastSets = topWeightSets.size,
                lastReps = topWeightSets.minOf { quantity(it, plan.isTimed) },
                lastSessionDate = last.date,
            )

            canIncrease -> WeightSuggestion(
                weightKg = if (plan.isTimed) lastWeight else increasedWeight,
                kind = SuggestionKind.INCREASE,
                reason = lastLine,
                advice = when {
                    plan.isTimed -> "Сегодня попробуй продержаться ${plan.repMax + 5} с."
                    isBodyweightLast -> "Сегодня попробуй добавить ${increasedWeight.format()} кг или сделать больше повторов со своим весом."
                    else -> "Сегодня попробуй ${increasedWeight.format()} кг."
                },
                targetReps = plan.repMin..plan.repMax,
                lastWeightKg = lastWeight,
                lastSets = topWeightSets.size,
                lastReps = topWeightSets.minOf { quantity(it, plan.isTimed) },
                lastSessionDate = last.date,
            )

            else -> WeightSuggestion(
                weightKg = lastWeight,
                kind = SuggestionKind.HOLD,
                reason = lastLine,
                advice = when {
                    plan.progression == Progression.FIXED -> if (plan.isTimed) {
                        "Вес фиксированный: увеличь его сам, когда время станет лёгким."
                    } else {
                        "Вес фиксированный: увеличь его сам, когда ${plan.repMax} повторов станут лёгкими."
                    }
                    plan.isTimed -> if (allAtTop) {
                        "Верхняя граница времени уже взята: добавь секунды или вес."
                    } else {
                        "Попробуй продержаться до ${plan.repMax} с."
                    }
                    isBodyweightLast && allAtTop ->
                        "Оставь свой вес: ${plan.repMax} повторов уже взяты, но без запаса. " +
                            "Сделай чище или добавь вес вручную."
                    isBodyweightLast ->
                        "Продолжай со своим весом и добери до ${plan.repMax} повторов."
                    allAtTop -> "Оставь ${lastWeight.format()} кг: ${plan.repMax} повторов уже взяты, " +
                        "но без запаса. Сделай чище или добавь вес вручную."
                    else -> "Оставь ${lastWeight.format()} кг и добери до ${plan.repMax} повторов."
                },
                targetReps = plan.repMin..plan.repMax,
                lastWeightKg = lastWeight,
                lastSets = topWeightSets.size,
                lastReps = topWeightSets.minOf { quantity(it, plan.isTimed) },
                lastSessionDate = last.date,
            )
        }
    }

    private fun missedLowerBound(sets: List<WorkSet>, repMin: Int, timed: Boolean): Boolean =
        sets.isNotEmpty() && sets.any { quantity(it, timed) < repMin }

    private fun quantity(set: WorkSet, timed: Boolean): Int =
        if (timed) set.durationSeconds ?: 0 else set.reps

    private fun rirSuffix(sets: List<WorkSet>): String = when {
        sets.isEmpty() -> ""
        sets.all { it.rir == RirLevel.WITH_RESERVE } -> " с запасом"
        sets.all { it.rir == RirLevel.CLOSE } -> " впритык"
        sets.all { it.rir == RirLevel.FAILURE } -> " до отказа"
        sets.any { it.rir == RirLevel.FAILURE } -> " с подходом до отказа"
        sets.any { it.rir == RirLevel.CLOSE } -> " впритык в части подходов"
        sets.any { it.rir == RirLevel.WITH_RESERVE } -> " с запасом в части подходов"
        else -> ""
    }

    fun roundToStep(weightKg: Double, stepKg: Double): Double {
        if (stepKg <= 0.0) return weightKg
        val steps = Math.round(weightKg / stepKg).toInt()
        return (steps * stepKg).roundTo(3)
    }
}

fun Double.format(): String {
    val rounded = kotlin.math.round(this * 100.0) / 100.0
    return if (rounded % 1.0 == 0.0) rounded.toInt().toString()
    else rounded.toString().replace('.', ',')
}

fun Double.roundTo(decimals: Int): Double {
    var factor = 1.0
    repeat(decimals) { factor *= 10.0 }
    return kotlin.math.round(this * factor) / factor
}
