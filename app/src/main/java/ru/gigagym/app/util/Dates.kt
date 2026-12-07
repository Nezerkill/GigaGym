package ru.gigagym.app.util

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

object Dates {

    private val ru: Locale = Locale.forLanguageTag("ru-RU")

    private val monthsGenitive = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря",
    )

    private val monthsNominative = listOf(
        "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
        "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
    )

    fun full(date: LocalDate): String {
        val month = monthsGenitive[date.monthValue - 1]
        return "${date.dayOfMonth} $month, ${weekday(date)}"
    }

    fun short(date: LocalDate): String =
        "%02d.%02d".format(date.dayOfMonth, date.monthValue)

    fun shortWithYear(date: LocalDate): String =
        "%02d.%02d.%d".format(date.dayOfMonth, date.monthValue, date.year)

    fun monthTitle(date: LocalDate): String =
        "${monthsNominative[date.monthValue - 1]} ${date.year}"

    fun weekday(date: LocalDate): String =
        date.dayOfWeek.getDisplayName(TextStyle.FULL, ru)

    fun weekday(dayOfWeek: Int): String =
        DayOfWeek.of(dayOfWeek.coerceIn(1, 7)).getDisplayName(TextStyle.FULL, ru)

    fun weekdayShort(date: LocalDate): String =
        date.dayOfWeek.getDisplayName(TextStyle.SHORT, ru).replace(".", "")

    fun dayNumber(date: LocalDate): String = date.dayOfMonth.toString()

    fun relativeDay(date: LocalDate, today: LocalDate): String {
        val diff = java.time.temporal.ChronoUnit.DAYS.between(today, date).toInt()
        return when (diff) {
            0 -> "сегодня"
            1 -> "завтра"
            2 -> "послезавтра"
            -1 -> "вчера"
            in 3..7 -> "через ${diff.plural(Plurals.days)}"
            in -7..-2 -> "${(-diff).plural(Plurals.days)} назад"
            else -> full(date)
        }
    }

    fun duration(minutes: Int): String = when {
        minutes <= 0 -> "—"
        minutes < 60 -> "$minutes мин"
        else -> "${minutes / 60} ч ${minutes % 60} мин"
    }

    fun clock(hour: Int, minute: Int): String = "%02d:%02d".format(hour, minute)

    fun clockFromMillis(millis: Long): String {
        val time = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
        return "%02d:%02d".format(time.hour, time.minute)
    }

    fun elapsed(totalSec: Long): String {
        val minutes = (totalSec / 60).toInt()
        val seconds = (totalSec % 60).toInt()
        return "%d:%02d".format(minutes, seconds)
    }

    fun seconds(sec: Int): String {
        val m = sec / 60
        val s = sec % 60
        return if (m > 0) "%d:%02d".format(m, s) else "$s с"
    }

    fun weekdayIso(date: LocalDate): Int = date.dayOfWeek.value

    fun fromIso(iso: Int): DayOfWeek = DayOfWeek.of(iso.coerceIn(1, 7))

    fun daysUntil(targetIso: Int, from: LocalDate): Int {
        val current = from.dayOfWeek.value
        val diff = targetIso - current
        return if (diff >= 0) diff else diff + 7
    }
}