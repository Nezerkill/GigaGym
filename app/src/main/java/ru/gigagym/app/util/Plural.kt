package ru.gigagym.app.util

import kotlin.math.abs

/**
 * Формы русского склонения существительного: для одного, нескольких (2–4)
 * и многих (0, 5+). Родительный падеж единственного числа используется после
 * чисел 11–14 и чисел на 5–9, 0.
 */
data class PluralForms(val one: String, val few: String, val many: String) {

    fun of(count: Int): String {
        val n = abs(count) % 100
        if (n in 11..14) return many
        return when (n % 10) {
            1 -> one
            2, 3, 4 -> few
            else -> many
        }
    }
}

/** «1 тренировка», «3 подхода», «5 упражнений». */
fun Int.plural(forms: PluralForms): String = "$this ${forms.of(this)}"

/** Общие наборы форм, чтобы не повторять строки по экранам. */
object Plurals {
    val sessions = PluralForms("тренировка", "тренировки", "тренировок")
    val sets = PluralForms("подход", "подхода", "подходов")
    val exercises = PluralForms("упражнение", "упражнения", "упражнений")
    val weeks = PluralForms("неделя", "недели", "недель")
    val days = PluralForms("день", "дня", "дней")
    val weightEntries = PluralForms("замер веса", "замера веса", "замеров веса")
    val records = PluralForms("рекорд", "рекорда", "рекордов")
}
