package ru.gigagym.app.domain

import java.time.LocalDate

/**
 * Серия тренировок по неделям.
 *
 * Считаем законченные календарные недели (пн–вс), в которых была хотя бы одна
 * завершённая тренировка. Текущая неделя учитывается, если в ней уже есть
 * тренировка; иначе серия продолжается с прошлой недели — так она не обнуляется
 * в понедельник утром до первой тренировки.
 */
object Streak {

    fun weeksWithTraining(finishedDates: List<LocalDate>, today: LocalDate): Int {
        val weeks = finishedDates.map { Schedule.weekStart(it) }.toSet()
        if (weeks.isEmpty()) return 0
        var cursor = Schedule.weekStart(today)
        if (cursor !in weeks) cursor = cursor.minusWeeks(1)
        var count = 0
        while (cursor in weeks) {
            count++
            cursor = cursor.minusWeeks(1)
        }
        return count
    }
}
