package ru.gigagym.app.domain

import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.model.Equipment

/**
 * Определяет, можно ли выполнять упражнение с собственным весом (0 кг),
 * даже если его основной снаряд — гантели, штанга, тренажёр или «Другое».
 */
object BodyweightSupport {

    private val freeWeightStems = listOf(
        "присед",
        "выпад",
        "зашагиван",
        "ягодичн",
        "мостик",
        "мост",
        "хип-траст",
        "на носки",
        "скручиван",
        "подъем ног",
        "подъем туловищ",
        "мертвый жук",
        "наклоны",
        "планк",
        "гиперэкстенз",
        "отжиман",
        "подтягиван",
        "брусь",
        "y-подъем",
        "w-подъем",
        "тяга на одной ноге",
    )

    private val loadedCarryStems = listOf(
        "фермер",
        "переноск",
        "груз",
        "удержание блина",
        "гантел",
        "штанг",
    )

    fun isSupported(exercise: ExerciseEntity): Boolean =
        isSupported(
            name = exercise.name,
            equipment = exercise.equipment,
            isTimed = exercise.isTimed,
        )

    fun isSupported(
        name: String,
        equipment: Equipment,
        isTimed: Boolean = false,
    ): Boolean {
        val normalized = name.lowercase().replace('ё', 'е')
        if (equipment == Equipment.BODYWEIGHT) return true

        if (equipment == Equipment.OTHER) {
            // Упражнения с резинкой, роликом, эспандером, уличное кардио и растяжки
            // не требуют веса в кг; вес нужен только там, где держат/жмут блин руками.
            val isPurePlateLift = "блин" in normalized &&
                "на носки" !in normalized &&
                "растяжк" !in normalized &&
                "подъем туловищ" !in normalized
            return !isPurePlateLift
        }

        if (isTimed) {
            // Кардио на тренажёрах (дорожка, эллипс, гребля, лестница, вело) и изометрия
            // не требуют внешнего веса; вес нужен только силовым переноскам/удержаниям.
            return loadedCarryStems.none { it in normalized }
        }

        return when (equipment) {
            Equipment.DUMBBELL, Equipment.BARBELL -> {
                // «Жим штанги с мостом» — это жим лёжа с прогибом, а не ягодичный мост.
                if ("жим" in normalized && "мост" in normalized) return false
                freeWeightStems.any { it in normalized }
            }
            Equipment.MACHINE -> {
                "на носки стоя" in normalized ||
                    "отжиман" in normalized ||
                    "подтягиван" in normalized
            }
            Equipment.CABLE -> false
            Equipment.BODYWEIGHT, Equipment.OTHER -> true
        }
    }
}
