package ru.gigagym.app.domain

/** Зона боли, которую можно отметить одним касанием. */
enum class PainZone(val label: String) {
    KNEE("Колено"),
    LOWER_BACK("Поясница"),
    SHOULDER("Плечо"),
    ELBOW("Локоть"),
    WRIST("Запястье"),
    FOOT("Стопа"),
    NECK("Шея"),
}

/** Отметка боли по упражнению на конкретный день. */
data class PainMark(
    val exerciseId: Long,
    val epochDay: Long,
    val zone: PainZone,
)

object PainTracking {

    /**
     * Зона, которая отмечена в двух последних разных датах с метками.
     * Две метки за один день повтором не считаются.
     */
    fun warningZone(marks: List<PainMark>): PainZone? {
        val lastTwoDays = marks
            .groupBy { it.epochDay }
            .entries
            .sortedByDescending { it.key }
            .take(2)
        if (lastTwoDays.size < 2) return null
        val zones = lastTwoDays.map { (_, dayMarks) -> dayMarks.mapTo(mutableSetOf()) { it.zone } }
        return PainZone.entries.firstOrNull { it in zones[0] && it in zones[1] }
    }

    fun parseZone(value: String): PainZone? = PainZone.entries.firstOrNull { it.name == value }
}
