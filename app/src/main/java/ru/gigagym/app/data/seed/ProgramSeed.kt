package ru.gigagym.app.data.seed

/**
 * Стартовая программа пользователя из ТЗ (раздел 6).
 * Веса — стартовые, они попадают в карточку упражнения как «прошлый результат»,
 * дальше подсказка веса работает по истории подходов.
 */
data class SeedProgramItem(
    val exerciseName: String,
    val sets: Int,
    val repMin: Int,
    val repMax: Int,
    val startWeightKg: Double? = null,
    val note: String = "",
)

data class SeedProgramDay(
    val name: String,
    val dayOfWeek: Int,
    val items: List<SeedProgramItem>,
)

object ProgramSeed {

    val days: List<SeedProgramDay> = listOf(
        SeedProgramDay(
            name = "Ноги + жимы",
            dayOfWeek = 2,
            items = listOf(
                SeedProgramItem(
                    "Становая тяга", 3, 5, 5, 40.0,
                    "Первые недели: румынская тяга со штангой 3×8–10, 30 кг",
                ),
                SeedProgramItem("Жим ногами", 3, 10, 12, 55.0),
                SeedProgramItem("Жим лёжа со штангой", 3, 8, 10, 27.5),
                SeedProgramItem("Жим гантелей сидя", 3, 10, 12, 9.0, "Гантели указаны на одну руку"),
                SeedProgramItem("Разгибания рук на верхнем блоке", 2, 12, 12, 8.0, "8-я плитка блока"),
                SeedProgramItem("Подъём на носки сидя в тренажёре", 3, 12, 15, 20.0),
                SeedProgramItem("Планка", 3, 50, 60, null, "Время в секундах"),
            ),
        ),
        SeedProgramDay(
            name = "Тяги + переноски",
            dayOfWeek = 4,
            items = listOf(
                SeedProgramItem("Присед со штангой на плечах", 3, 8, 10, 20.0),
                SeedProgramItem("Подтягивания (с весом)", 3, 8, 8, 5.0, "Добавочный вес на поясе"),
                SeedProgramItem("Тяга нижнего блока сидя", 3, 10, 12, 34.0),
                SeedProgramItem("Жим гантелей на наклонной скамье", 3, 10, 12, 10.0, "Гантели указаны на одну руку"),
                SeedProgramItem("Сгибания рук с гантелями", 2, 12, 12, 9.0, "Гантели указаны на одну руку"),
                SeedProgramItem("Скручивания с отягощением", 3, 12, 15, 12.5),
                SeedProgramItem("Прогулка фермера", 3, 30, 40, 20.0, "20 кг в руке, время в секундах"),
                SeedProgramItem("Переноска груза у груди", 4, 20, 20, 20.0, "20 м, 20–25 кг"),
            ),
        ),
        SeedProgramDay(
            name = "Всё тело, легче",
            dayOfWeek = 6,
            items = listOf(
                SeedProgramItem("Румынская тяга со штангой", 2, 8, 10, 24.0),
                SeedProgramItem("Подъём на носки в жиме ногами", 3, 12, 15, 40.0),
                SeedProgramItem("Подтягивания (с весом)", 3, 6, 8, 2.5, "Добавочный вес на поясе"),
                SeedProgramItem("Жим в тренажёре от груди", 3, 10, 12, 27.0),
                SeedProgramItem("Тяга нижнего блока сидя", 2, 12, 12, 30.0),
                SeedProgramItem("Прогулка фермера", 3, 30, 30, 18.0, "18 кг в руке"),
                SeedProgramItem("Подъём гантелей в стороны", 3, 12, 15, 7.0, "Гантели указаны на одну руку"),
                SeedProgramItem("Сведение рук в тренажёре «бабочка»", 2, 15, 15, 27.0),
                SeedProgramItem("Вис на турнике", 2, 45, 45, null, "На максимум, до 45 с"),
            ),
        ),
    )
}