package ru.gigagym.app.data.model

import kotlinx.serialization.Serializable

/**
 * Группы мышц в том же порядке и с теми же названиями, что в базе упражнений.
 */
enum class MuscleGroup(val label: String, val shortLabel: String) {
    LEGS("Ноги и ягодицы", "Ноги"),
    CALVES("Икры", "Икры"),
    CHEST("Грудь", "Грудь"),
    BACK("Спина", "Спина"),
    SHOULDERS("Плечи", "Плечи"),
    ARMS("Руки", "Руки"),
    CORE("Кор и переноски", "Кор"),
}

enum class Equipment(val label: String) {
    BARBELL("Штанга"),
    DUMBBELL("Гантели"),
    MACHINE("Тренажёр"),
    CABLE("Блок"),
    BODYWEIGHT("Свой вес"),
    OTHER("Другое"),
}

/**
 * Запас повторов в подходе. Число — сколько повторов осталось «в баке»,
 * нужно только для правил подсказки веса.
 */
enum class RirLevel(val label: String, val shortLabel: String) {
    WITH_RESERVE("С запасом", "запас"),
    CLOSE("Впритык", "впритык"),
    FAILURE("До отказа", "отказ"),
}

/** Как подсказка веса прогрессирует упражнение. */
enum class Progression(val label: String, val hint: String) {
    DOUBLE("Двойная", "Сначала повторы до верха диапазона, затем вес"),
    LINEAR("Линейная", "Прибавлять вес каждую тренировку"),
    FIXED("Фиксированный вес", "Не менять вес автоматически"),
}

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("Как в системе"),
    LIGHT("Светлая"),
    DARK("Тёмная"),
}

enum class WeightUnit(val label: String, val suffix: String) {
    KG("Килограммы", "кг"),
}