package ru.gigagym.app.data.seed

/**
 * Готовые программы для первого запуска. Веса у стартовой программы из ТЗ
 * указаны явно, у остальных подсказка веса работает по истории подходов.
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

/** Программа целиком: имя, описание и дни, которые раскладываются по выбранным дням недели. */
data class SeedProgram(
    val id: String,
    val name: String,
    val description: String,
    val days: List<SeedProgramDay>,
)

object ProgramSeed {

    /** Стартовая программа из ТЗ (раздел 6). */
    val starter: SeedProgram = SeedProgram(
        id = "starter",
        name = "Стартовая",
        description = "Ноги + жимы, тяги + переноски и облегчённое всё тело.",
        days = listOf(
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
        ),
    )

    val fullBody: SeedProgram = SeedProgram(
        id = "fullbody",
        name = "Фулбади",
        description = "Всё тело три раза в неделю: базовые движения на каждой тренировке.",
        days = listOf(
            SeedProgramDay(
                name = "Всё тело A",
                dayOfWeek = 1,
                items = listOf(
                    SeedProgramItem("Присед со штангой на плечах", 3, 8, 10),
                    SeedProgramItem("Жим лёжа со штангой", 3, 8, 10),
                    SeedProgramItem("Тяга штанги в наклоне", 3, 8, 12),
                    SeedProgramItem("Подъём гантелей в стороны", 2, 12, 15),
                    SeedProgramItem("Планка", 3, 40, 60, null, "Время в секундах"),
                ),
            ),
            SeedProgramDay(
                name = "Всё тело B",
                dayOfWeek = 3,
                items = listOf(
                    SeedProgramItem("Румынская тяга со штангой", 3, 8, 10),
                    SeedProgramItem("Жим в тренажёре от груди", 3, 10, 12),
                    SeedProgramItem("Тяга верхнего блока к груди", 3, 10, 12),
                    SeedProgramItem("Сгибания рук с гантелями", 2, 12, 12),
                    SeedProgramItem("Скручивания с отягощением", 3, 12, 15),
                ),
            ),
            SeedProgramDay(
                name = "Всё тело C",
                dayOfWeek = 5,
                items = listOf(
                    SeedProgramItem("Жим ногами", 3, 10, 12),
                    SeedProgramItem("Жим гантелей сидя", 3, 10, 12),
                    SeedProgramItem("Тяга нижнего блока сидя", 3, 10, 12),
                    SeedProgramItem("Разгибания рук на верхнем блоке", 2, 12, 12),
                    SeedProgramItem("Подъём на носки стоя", 3, 12, 15),
                ),
            ),
        ),
    )

    val upperLower: SeedProgram = SeedProgram(
        id = "upper_lower",
        name = "Верх / низ",
        description = "Четыре дня: верх и низ тела чередуются, больше объёма на группу.",
        days = listOf(
            SeedProgramDay(
                name = "Верх A",
                dayOfWeek = 1,
                items = listOf(
                    SeedProgramItem("Жим лёжа со штангой", 3, 8, 10),
                    SeedProgramItem("Тяга штанги в наклоне", 3, 8, 12),
                    SeedProgramItem("Жим гантелей сидя", 3, 10, 12),
                    SeedProgramItem("Тяга верхнего блока к груди", 3, 10, 12),
                    SeedProgramItem("Сгибания рук с гантелями", 2, 12, 12),
                    SeedProgramItem("Разгибания рук на верхнем блоке", 2, 12, 12),
                ),
            ),
            SeedProgramDay(
                name = "Низ A",
                dayOfWeek = 2,
                items = listOf(
                    SeedProgramItem("Присед со штангой на плечах", 3, 8, 10),
                    SeedProgramItem("Румынская тяга со штангой", 3, 8, 10),
                    SeedProgramItem("Жим ногами", 3, 10, 12),
                    SeedProgramItem("Подъём на носки стоя", 3, 12, 15),
                    SeedProgramItem("Планка", 3, 40, 60, null, "Время в секундах"),
                ),
            ),
            SeedProgramDay(
                name = "Верх B",
                dayOfWeek = 4,
                items = listOf(
                    SeedProgramItem("Жим в тренажёре от груди", 3, 10, 12),
                    SeedProgramItem("Тяга нижнего блока сидя", 3, 10, 12),
                    SeedProgramItem("Подъём гантелей в стороны", 3, 12, 15),
                    SeedProgramItem("Подтягивания (с весом)", 3, 6, 10),
                    SeedProgramItem("Молотковые сгибания", 2, 12, 12),
                    SeedProgramItem("Французский жим", 2, 10, 12),
                ),
            ),
            SeedProgramDay(
                name = "Низ B",
                dayOfWeek = 5,
                items = listOf(
                    SeedProgramItem("Становая тяга", 3, 5, 6),
                    SeedProgramItem("Болгарский присед", 3, 8, 12),
                    SeedProgramItem("Сгибание ног лёжа в тренажёре", 3, 10, 15),
                    SeedProgramItem("Ягодичный мостик", 3, 12, 15),
                    SeedProgramItem("Боковая планка", 2, 30, 45, null, "Время в секундах"),
                ),
            ),
        ),
    )

    val pushPullLegs: SeedProgram = SeedProgram(
        id = "ppl",
        name = "Push / Pull / Legs",
        description = "Три дня: жимы, тяги и ноги по отдельности.",
        days = listOf(
            SeedProgramDay(
                name = "Push",
                dayOfWeek = 1,
                items = listOf(
                    SeedProgramItem("Жим лёжа со штангой", 3, 8, 10),
                    SeedProgramItem("Жим гантелей сидя", 3, 10, 12),
                    SeedProgramItem("Жим в тренажёре от груди", 3, 10, 12),
                    SeedProgramItem("Подъём гантелей в стороны", 3, 12, 15),
                    SeedProgramItem("Разгибания рук на верхнем блоке", 3, 12, 12),
                ),
            ),
            SeedProgramDay(
                name = "Pull",
                dayOfWeek = 3,
                items = listOf(
                    SeedProgramItem("Становая тяга", 3, 5, 6),
                    SeedProgramItem("Подтягивания (с весом)", 3, 6, 10),
                    SeedProgramItem("Тяга нижнего блока сидя", 3, 10, 12),
                    SeedProgramItem("Шраги с гантелями", 3, 12, 15),
                    SeedProgramItem("Сгибания рук со штангой", 3, 10, 12),
                ),
            ),
            SeedProgramDay(
                name = "Legs",
                dayOfWeek = 5,
                items = listOf(
                    SeedProgramItem("Присед со штангой на плечах", 3, 8, 10),
                    SeedProgramItem("Жим ногами", 3, 10, 12),
                    SeedProgramItem("Румынская тяга со штангой", 3, 8, 10),
                    SeedProgramItem("Подъём на носки стоя", 3, 12, 15),
                    SeedProgramItem("Скручивания с отягощением", 3, 12, 15),
                ),
            ),
        ),
    )

    val all: List<SeedProgram> = listOf(starter, fullBody, upperLower, pushPullLegs)

    fun byId(id: String): SeedProgram = all.firstOrNull { it.id == id } ?: starter
}
