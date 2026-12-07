package ru.gigagym.app.util

import org.junit.Assert.assertEquals
import org.junit.Test

class PluralTest {

    private fun forms() = PluralForms("день", "дня", "дней")

    @Test
    fun picksRussianFormForCommonCounts() {
        val cases = mapOf(
            0 to "дней",
            1 to "день",
            2 to "дня",
            3 to "дня",
            4 to "дня",
            5 to "дней",
            10 to "дней",
            11 to "дней",
            12 to "дней",
            13 to "дней",
            14 to "дней",
            15 to "дней",
            20 to "дней",
            21 to "день",
            22 to "дня",
            24 to "дня",
            25 to "дней",
            101 to "день",
            111 to "дней",
            114 to "дней",
            121 to "день",
        )
        cases.forEach { (count, expected) ->
            assertEquals("$count", expected, forms().of(count))
        }
    }

    @Test
    fun negativeCountsUseAbsoluteValue() {
        assertEquals("дня", forms().of(-3))
        assertEquals("дней", forms().of(-5))
        assertEquals("день", forms().of(-1))
    }

    @Test
    fun formatsCountWithWord() {
        assertEquals("1 тренировка", 1.plural(Plurals.sessions))
        assertEquals("5 тренировок", 5.plural(Plurals.sessions))
        assertEquals("3 подхода", 3.plural(Plurals.sets))
        assertEquals("11 упражнений", 11.plural(Plurals.exercises))
    }
}
