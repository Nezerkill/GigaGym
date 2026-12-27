package ru.gigagym.app.domain

import androidx.compose.runtime.Immutable

@Immutable
data class TechniqueMistake(
    val id: String,
    val title: String,
    val cue: String,
)

@Immutable
data class TechniqueVariant(
    val id: String,
    val label: String,
)

@Immutable
data class Technique3dSpec(
    val slug: String,
    val primaryMuscles: List<String>,
    val secondaryMuscles: List<String> = emptyList(),
    val mistakes: List<TechniqueMistake> = emptyList(),
    val variants: List<TechniqueVariant> = emptyList(),
)

/**
 * Каталог 3D-анимаций техники и частых ошибок для 50 основных упражнений GigaGym.
 * Ключи (slug) и id ошибок строго синхронизированы с assets/technique3d/exercises.js и mistakes.js.
 */
object Technique3dCatalog {

    private val muscleLabels: Map<String, String> = mapOf(
        "quads" to "Квадрицепсы",
        "hamstrings" to "Бицепс бедра",
        "glutes" to "Ягодицы",
        "calves" to "Икры",
        "chest" to "Грудь",
        "lats" to "Широчайшие",
        "upper_back" to "Верх спины",
        "lower_back" to "Поясница",
        "traps" to "Трапеции",
        "front_delts" to "Передние дельты",
        "side_delts" to "Средние дельты",
        "rear_delts" to "Задние дельты",
        "biceps" to "Бицепс",
        "triceps" to "Трицепс",
        "forearms" to "Предплечья",
        "abs" to "Пресс",
        "obliques" to "Косые пресса",
    )

    private fun m(id: String, title: String, cue: String) = TechniqueMistake(id, title, cue)

    private val byName: Map<String, Technique3dSpec> = linkedMapOf(
        // Ноги и ягодицы (1–12)
        "Жим ногами" to Technique3dSpec(
            "leg_press",
            listOf("quads", "glutes"),
            listOf("hamstrings", "calves"),
            listOf(
                m("hips_lift", "Таз отрывается от спинки", "Опускай платформу только до точки, где поясница остаётся прижатой"),
                m("knee_valgus", "Колени заваливаются внутрь", "Держи колени строго по направлению носков"),
                m("half_rom", "Неполная амплитуда", "Опускай платформу глубже, без коротких «полужимов»"),
            ),
        ),
        "Присед со штангой на плечах" to Technique3dSpec(
            "barbell_squat",
            listOf("quads", "glutes"),
            listOf("hamstrings", "lower_back", "abs"),
            listOf(
                m("knee_valgus", "Колени заваливаются внутрь", "Разводи колени чуть наружу по линии стоп"),
                m("rounded_back", "Округление поясницы", "Держи грудь раскрытой и пресс в напряжении"),
                m("half_rom", "Недосед выше параллели", "Опускайся до параллели бёдер с полом"),
            ),
        ),
        "Гоблет-присед" to Technique3dSpec(
            "goblet_squat",
            listOf("quads", "glutes"),
            listOf("abs", "upper_back"),
            listOf(
                m("knee_valgus", "Колени сводятся внутрь", "Толкай колени в стороны, локти идут между ними"),
                m("forward_lean", "Сильный завал корпуса вперёд", "Удерживай грудь высоко, а вес на всей стопе"),
                m("half_rom", "Неглубокий присед", "Садись минимум до параллели бёдер"),
            ),
        ),
        "Фронтальный присед" to Technique3dSpec(
            "front_squat",
            listOf("quads"),
            listOf("glutes", "abs", "upper_back"),
            listOf(
                m("elbows_drop", "Локти падают вниз", "Держи локти высоко, иначе гриф скатывается вперёд"),
                m("knee_valgus", "Колени заваливаются внутрь", "Веди колени строго по линии стоп"),
                m("half_rom", "Неполная глубина", "Опускайся глубже, сохраняя вертикальный корпус"),
            ),
        ),
        "Болгарский присед" to Technique3dSpec(
            "bulgarian_split_squat",
            listOf("quads", "glutes"),
            listOf("hamstrings", "calves"),
            listOf(
                m("knee_valgus", "Колено опорной ноги уходит внутрь", "Стабилизируй колено над серединой стопы"),
                m("forward_lean", "Чрезмерный наклон корпуса", "Сохраняй лишь лёгкий контролируемый наклон"),
                m("half_rom", "Короткая амплитуда", "Опускайся до параллели переднего бедра с полом"),
            ),
        ),
        "Выпады с гантелями" to Technique3dSpec(
            "dumbbell_lunges",
            listOf("quads", "glutes"),
            listOf("hamstrings", "calves"),
            listOf(
                m("knee_valgus", "Завал переднего колена внутрь", "Удерживай колено строго по линии стопы"),
                m("forward_lean", "Наклон корпуса вперёд", "Держи спину прямой, взгляд вперёд"),
                m("half_rom", "Мелкий шаг и полувыпад", "Опускай оба колена примерно до 90°"),
            ),
        ),
        "Румынская тяга со штангой" to Technique3dSpec(
            "barbell_rdl",
            listOf("hamstrings", "glutes"),
            listOf("lower_back", "forearms"),
            listOf(
                m("rounded_back", "Округление спины", "Сведи лопатки и держи нейтральную поясницу"),
                m("bar_away", "Гриф уходит далеко от ног", "Веди штангу вплотную вдоль бёдер и голеней"),
                m("overextend_back", "Переразгибание поясницы наверху", "Выпрямляйся за счёт сжатия ягодиц, без откидывания назад"),
            ),
        ),
        "Румынская тяга с гантелями" to Technique3dSpec(
            "dumbbell_rdl",
            listOf("hamstrings", "glutes"),
            listOf("lower_back", "forearms"),
            listOf(
                m("rounded_back", "Округление поясницы", "Отводи таз назад с идеально ровной спиной"),
                m("bar_away", "Гантели отходят от бёдер", "Веди гантели близко к передней поверхности ног"),
                m("half_rom", "Неполный наклон", "Опускайся до отчётливого растяжения бицепса бедра"),
            ),
        ),
        "Становая тяга" to Technique3dSpec(
            "deadlift",
            listOf("hamstrings", "glutes", "lower_back"),
            listOf("quads", "traps", "lats", "forearms"),
            listOf(
                m("rounded_back", "Тяга с круглой спиной", "Выпрями спину и натяни широчайшие перед съёмом"),
                m("bar_away", "Штанга отходит от голеней", "Веди гриф строго вертикально вплотную к ногам"),
                m("overextend_back", "Откидывание назад в верхней точке", "Завершай подъём сжатием ягодиц в прямой стойке"),
            ),
        ),
        "Сгибание ног лёжа в тренажёре" to Technique3dSpec(
            "lying_leg_curl",
            listOf("hamstrings"),
            listOf("calves", "glutes"),
            listOf(
                m("hips_lift", "Таз отрывается от скамьи", "Прижми бёдра и таз к подушке на всём движении"),
                m("half_rom", "Неполное сгибание", "Подводи валик ближе к ягодицам без рывка"),
                m("head_forward", "Подъём груди и рывок корпусом", "Держи корпус и шею в нейтральном положении"),
            ),
        ),
        "Разгибание ног в тренажёре" to Technique3dSpec(
            "leg_extension",
            listOf("quads"),
            listOf("abs"),
            listOf(
                m("half_rom", "Недоразгибание в верхней точке", "Выпрямляй ноги полностью с секундной паузой наверху"),
                m("hips_lift", "Таз приподнимается со скамьи", "Держись за рукоятки и прижимай таз к сиденью"),
                m("body_swing", "Рывок корпусом на старте", "Начинай движение плавно, без инерции"),
            ),
        ),
        "Ягодичный мостик" to Technique3dSpec(
            "glute_bridge",
            listOf("glutes"),
            listOf("hamstrings", "abs"),
            listOf(
                m("overextend_back", "Переразгибание в пояснице", "Останавливайся на прямой линии от плеч до колен"),
                m("half_rom", "Неполный подъём таза", "Выводи таз до полного разгибания и сжимай ягодицы"),
                m("knee_valgus", "Колени сводятся внутрь", "Держи колени на ширине стоп"),
            ),
        ),

        // Икры (13–15)
        "Подъём на носки сидя в тренажёре" to Technique3dSpec(
            "seated_calf_raise",
            listOf("calves"),
            emptyList(),
            listOf(
                m("half_rom", "Короткие пружинящие рывки", "Опускай пятки до полного растяжения и поднимай до максимума"),
                m("body_swing", "Раскачка корпусом", "Корпус неподвижен, работают только икры"),
            ),
        ),
        "Подъём на носки стоя" to Technique3dSpec(
            "standing_calf_raise",
            listOf("calves"),
            emptyList(),
            listOf(
                m("bent_knees", "Сгибание коленей", "Держи колени почти прямыми, не приседай"),
                m("half_rom", "Неполная амплитуда", "Пауза наверху и глубокое растяжение пяток внизу"),
                m("body_swing", "Раскачка корпусом", "Поднимайся строго вертикально вверх"),
            ),
        ),
        "Подъём на носки в жиме ногами" to Technique3dSpec(
            "leg_press_calf_raise",
            listOf("calves"),
            listOf("quads"),
            listOf(
                m("half_rom", "Слишком короткое движение", "Работай всей амплитудой голеностопа с паузой"),
                m("hips_lift", "Отрыв таза и помощь бёдрами", "Колени и таз зафиксированы, двигаются только носки"),
            ),
        ),

        // Грудь (16–23)
        "Жим лёжа со штангой" to Technique3dSpec(
            "bench_press",
            listOf("chest"),
            listOf("front_delts", "triceps"),
            listOf(
                m("flared_elbows", "Локти разведены в стороны", "Держи локти под углом ~45° к корпусу, чтобы беречь плечи"),
                m("half_rom", "Вниз только наполовину", "Опускай гриф под контролем до лёгкого касания груди"),
                m("hips_lift", "Таз отрывается от скамьи", "Ягодицы всегда плотно прижаты к скамье"),
            ),
        ),
        "Жим гантелей на наклонной скамье" to Technique3dSpec(
            "incline_dumbbell_press",
            listOf("chest", "front_delts"),
            listOf("triceps"),
            listOf(
                m("flared_elbows", "Локти разведены под 90°", "Отводи локти чуть вперёд под 45° к корпусу"),
                m("half_rom", "Неполное опускание", "Опускай гантели до уровня верха груди для растяжения"),
                m("hips_lift", "Отрыв таза и сильный прогиб", "Держи спину и таз прижатыми к скамье"),
            ),
        ),
        "Жим гантелей лёжа" to Technique3dSpec(
            "flat_dumbbell_press",
            listOf("chest"),
            listOf("front_delts", "triceps"),
            listOf(
                m("flared_elbows", "Локти разведены в стороны", "Держи предплечья вертикально, локти под 45°"),
                m("half_rom", "Вниз только наполовину", "Опускай гантели до уровня груди"),
                m("hips_lift", "Таз отрывается от скамьи", "Стопы устойчиво на полу, таз на скамье"),
            ),
        ),
        "Жим в тренажёре от груди" to Technique3dSpec(
            "chest_press_machine",
            listOf("chest"),
            listOf("front_delts", "triceps"),
            listOf(
                m("flared_elbows", "Локти задраны слишком высоко", "Опусти локти чуть ниже линии плеч"),
                m("half_rom", "Короткая амплитуда", "Отводи рукояти до комфортного растяжения груди"),
                m("shrugged_shoulders", "Плечи поднимаются к ушам", "Опусти и сведи лопатки к спинке тренажёра"),
            ),
        ),
        "Сведение рук в тренажёре «бабочка»" to Technique3dSpec(
            "pec_deck",
            listOf("chest"),
            listOf("front_delts"),
            listOf(
                m("shrugged_shoulders", "Плечи подняты к ушам", "Опусти плечи вниз и прижми лопатки к спинке"),
                m("half_rom", "Недосведение перед грудью", "Своди руки полностью с короткой паузой в центре"),
                m("forward_lean", "Отрыв спины от спинки", "Держи грудную клетку прижатой к спинке"),
            ),
        ),
        "Отжимания на брусьях" to Technique3dSpec(
            "dips",
            listOf("chest", "triceps"),
            listOf("front_delts"),
            listOf(
                m("flared_elbows", "Локти расходятся строго в стороны", "Веди локти назад-вбок под углом ~45°"),
                m("half_rom", "Неполное опускание", "Опускайся до параллели плеча с полом"),
                m("shrugged_shoulders", "Плечи проваливаются к ушам", "Активно отталкивайся от брусьев, плечи вниз"),
            ),
        ),
        "Отжимания от пола" to Technique3dSpec(
            "pushups",
            listOf("chest"),
            listOf("triceps", "front_delts", "abs"),
            listOf(
                m("hips_sag", "Поясница провисает вниз", "Напряги пресс и ягодицы, держи корпус прямой линией"),
                m("flared_elbows", "Локти разведены на 90°", "Располагай локти под 45° к корпусу"),
                m("half_rom", "Неполное опускание", "Опускайся грудью почти до касания пола"),
            ),
        ),
        "Сведение рук в кроссовере" to Technique3dSpec(
            "cable_crossover",
            listOf("chest"),
            listOf("front_delts", "abs"),
            listOf(
                m("body_swing", "Раскачка корпусом", "Зафиксируй корпус в разножке, работают только руки"),
                m("half_rom", "Неполное сведение", "Своди кисти перед грудью с паузой"),
                m("shrugged_shoulders", "Плечи задраны вверх", "Опусти плечи вниз и держи грудь раскрытой"),
            ),
        ),

        // Спина (24–32)
        "Подтягивания (с весом)" to Technique3dSpec(
            "pullups",
            listOf("lats", "upper_back"),
            listOf("biceps", "forearms", "abs"),
            listOf(
                m("half_rom", "Неполная амплитуда", "Выпрямляй руки внизу и тянись грудью к перекладине"),
                m("body_swing", "Раскачка и рывки ногами", "Напряги пресс и подтягивайся плавно без инерции"),
                m("shrugged_shoulders", "Плечи зажаты у ушей", "Опусти лопатки вниз перед началом тяги"),
            ),
        ),
        "Тяга верхнего блока к груди" to Technique3dSpec(
            "lat_pulldown",
            listOf("lats", "upper_back"),
            listOf("biceps", "rear_delts", "forearms"),
            listOf(
                m("body_swing", "Сильное отклонение назад", "Удерживай корпус почти вертикально"),
                m("half_rom", "Тяга только до уровня лба", "Доводи рукоять до верхней части груди"),
                m("shrugged_shoulders", "Плечи задраны вверх", "Начинай движение с опускания лопаток вниз"),
            ),
        ),
        "Тяга нижнего блока сидя" to Technique3dSpec(
            "seated_cable_row",
            listOf("upper_back", "lats"),
            listOf("biceps", "rear_delts", "lower_back"),
            listOf(
                m("rounded_back", "Округление поясницы", "Держи спину ровной и грудь раскрытой"),
                m("body_swing", "Раскачка корпусом назад-вперёд", "Корпус стабилен, тяни локтями и лопатками"),
                m("shrugged_shoulders", "Плечи подняты к ушам", "Опусти плечи вниз и своди лопатки к центру"),
            ),
        ),
        "Тяга штанги в наклоне" to Technique3dSpec(
            "barbell_row",
            listOf("lats", "upper_back"),
            listOf("lower_back", "rear_delts", "biceps"),
            listOf(
                m("rounded_back", "Округление спины", "Сохраняй прогиб в пояснице и напряжённый кор"),
                m("body_swing", "Подъём корпуса рывком", "Угол наклона корпуса остаётся постоянным"),
                m("half_rom", "Недотягивание грифа", "Веди гриф до касания низа живота"),
            ),
        ),
        "Тяга гантели одной рукой" to Technique3dSpec(
            "one_arm_dumbbell_row",
            listOf("lats", "upper_back"),
            listOf("rear_delts", "biceps"),
            listOf(
                m("torso_twist", "Разворот корпуса за гантелью", "Плечи и таз остаются параллельны полу"),
                m("rounded_back", "Круглая спина", "Вытяни спину в прямую линию от таза до макушки"),
                m("half_rom", "Неполная тяга", "Веди локоть к поясу и плавно растягивай спину внизу"),
            ),
        ),
        "Тяга в рычажном тренажёре" to Technique3dSpec(
            "lever_row",
            listOf("upper_back", "lats"),
            listOf("rear_delts", "biceps"),
            listOf(
                m("shrugged_shoulders", "Плечи подняты вверх", "Опусти плечи вниз и своди лопатки назад"),
                m("half_rom", "Короткая амплитуда", "Тяни локти максимально назад с паузой"),
                m("body_swing", "Отрыв груди от подушки", "Грудь постоянно прижата к упору"),
            ),
        ),
        "Гиперэкстензия" to Technique3dSpec(
            "hyperextension",
            listOf("lower_back", "glutes"),
            listOf("hamstrings"),
            listOf(
                m("overextend_back", "Сильный переразгиб наверху", "Поднимайся ровно до прямой линии тела"),
                m("rounded_back", "Округление спины внизу", "Двигайся в тазобедренном суставе с ровной спиной"),
                m("half_rom", "Слишком короткий наклон", "Опускай корпус ниже под контролем"),
            ),
        ),
        "Шраги с гантелями" to Technique3dSpec(
            "dumbbell_shrugs",
            listOf("traps"),
            listOf("forearms"),
            listOf(
                m("half_rom", "Неполный подъём плеч", "Поднимай плечи максимально высоко с паузой 1 сек"),
                m("head_forward", "Голова выдвигается вперёд", "Держи шею ровно и взгляд перед собой"),
                m("body_swing", "Помощь корпусом и рывки", "Двигаются только плечи строго вверх-вниз"),
            ),
        ),
        "Вис на турнике" to Technique3dSpec(
            "dead_hang",
            listOf("forearms", "lats"),
            listOf("upper_back", "abs"),
            listOf(
                m("shrugged_shoulders", "Полностью проваленные плечи", "Слегка подтяни лопатки вниз для активного виса"),
                m("body_swing", "Раскачка корпуса", "Собери пресс и держи тело спокойно"),
            ),
        ),

        // Плечи (33–37)
        "Жим гантелей сидя" to Technique3dSpec(
            "seated_dumbbell_press",
            listOf("front_delts", "side_delts"),
            listOf("triceps", "traps"),
            listOf(
                m("overextend_back", "Отрыв поясницы от спинки", "Прижми спину и напряги пресс на всём движении"),
                m("half_rom", "Неполное опускание гантелей", "Опускай гантели до уровня ушей/плеч"),
                m("flared_elbows", "Локти слишком далеко назад", "Держи локти чуть впереди плоскости туловища"),
            ),
        ),
        "Жим штанги стоя" to Technique3dSpec(
            "overhead_barbell_press",
            listOf("front_delts", "side_delts"),
            listOf("triceps", "traps", "abs"),
            listOf(
                m("overextend_back", "Сильный прогиб в пояснице", "Сожми ягодицы и пресс, не отклоняйся назад"),
                m("half_rom", "Неполная амплитуда", "Опускай к ключицам и выпрямляй над макушкой"),
                m("bar_away", "Гриф уходит далеко вперёд", "Веди штангу максимально близко к лицу вертикально вверх"),
            ),
        ),
        "Подъём гантелей в стороны" to Technique3dSpec(
            "lateral_raises",
            listOf("side_delts"),
            listOf("traps", "front_delts"),
            listOf(
                m("shrugged_shoulders", "Плечи поднимаются к ушам", "Держи плечи опущенными, работай средними дельтами"),
                m("body_swing", "Раскачка корпусом", "Поднимай гантели плавно без читинга спиной"),
                m("half_rom", "Подъём только до половины", "Доводи локти до уровня плеч"),
            ),
        ),
        "Подъём гантелей в наклоне" to Technique3dSpec(
            "bent_over_lateral_raises",
            listOf("rear_delts"),
            listOf("upper_back", "side_delts"),
            listOf(
                m("body_swing", "Выпрямление корпуса рывком", "Держи корпус неподвижным в наклоне"),
                m("rounded_back", "Округление поясницы", "Сохраняй нейтральный прогиб спины"),
                m("half_rom", "Короткое разведение", "Поднимай локти до линии спины с паузой"),
            ),
        ),
        "Тяга к подбородку на блоке" to Technique3dSpec(
            "cable_upright_row",
            listOf("side_delts", "traps"),
            listOf("front_delts", "biceps"),
            listOf(
                m("shrugged_shoulders", "Задирание плеч вместо локтей", "Веди движение локтями в стороны, плечи вниз"),
                m("body_swing", "Отклонение корпуса назад", "Держи корпус прямо и стабильно"),
                m("half_rom", "Неполный подъём", "Тяни рукоять до уровня верха груди"),
            ),
        ),

        // Руки (38–43)
        "Сгибания рук с гантелями" to Technique3dSpec(
            "dumbbell_curls",
            listOf("biceps"),
            listOf("forearms"),
            listOf(
                m("body_swing", "Раскачка корпусом", "Спина неподвижна, сгибай руки только бицепсом"),
                m("elbows_drift", "Локти уходят далеко вперёд", "Прижми локти к бокам на всём движении"),
                m("half_rom", "Неполное разгибание внизу", "Опускай гантели почти до прямых рук"),
            ),
        ),
        "Сгибания рук со штангой" to Technique3dSpec(
            "barbell_curls",
            listOf("biceps"),
            listOf("forearms"),
            listOf(
                m("body_swing", "Читинг поясницей", "Не отклоняйся назад при подъёме штанги"),
                m("elbows_drift", "Локти уходят вперёд", "Зафиксируй локти у корпуса"),
                m("half_rom", "Короткая амплитуда", "Полностью опускай и поднимай гриф под контролем"),
            ),
        ),
        "Молотковые сгибания" to Technique3dSpec(
            "hammer_curls",
            listOf("biceps", "forearms"),
            emptyList(),
            listOf(
                m("body_swing", "Раскачка корпусом", "Держи корпус ровно, без инерции"),
                m("elbows_drift", "Локти гуляют вперёд-вбок", "Прижми локти к корпусу"),
                m("half_rom", "Неполное опускание", "Разгибай руки полностью в нижней точке"),
            ),
        ),
        "Разгибания рук на верхнем блоке" to Technique3dSpec(
            "triceps_pushdown",
            listOf("triceps"),
            listOf("forearms"),
            listOf(
                m("elbows_drift", "Локти отрываются от корпуса", "Прижми локти к бокам — двигаются только предплечья"),
                m("body_swing", "Наваливание корпусом на рукоять", "Не дави весом тела, разгибай руки трицепсом"),
                m("half_rom", "Неполное разгибание вниз", "Выпрямляй руки полностью в нижней точке"),
            ),
            variants = listOf(
                TechniqueVariant("rope", "Канат"),
                TechniqueVariant("bar", "Прямая рукоять"),
            ),
        ),
        "Французский жим" to Technique3dSpec(
            "skullcrushers",
            listOf("triceps"),
            listOf("forearms"),
            listOf(
                m("elbows_drift", "Локти расходятся в стороны", "Держи локти на ширине плеч и неподвижно"),
                m("half_rom", "Неполное опускание", "Опускай гриф под контролем ко лбу"),
                m("hips_lift", "Таз отрывается от скамьи", "Корпус и таз прижаты к скамье"),
            ),
        ),
        "Жим узким хватом" to Technique3dSpec(
            "close_grip_bench",
            listOf("triceps", "chest"),
            listOf("front_delts"),
            listOf(
                m("flared_elbows", "Локти уходят широко в стороны", "Веди локти близко к корпусу для акцента на трицепс"),
                m("half_rom", "Вниз только наполовину", "Опускай гриф до касания низа груди"),
                m("hips_lift", "Таз отрывается от скамьи", "Ягодицы прижаты к скамье, стопы на полу"),
            ),
        ),

        // Кор и переноски (44–50)
        "Планка" to Technique3dSpec(
            "plank",
            listOf("abs", "obliques"),
            listOf("lower_back", "front_delts", "glutes"),
            listOf(
                m("hips_sag", "Поясница провисает вниз", "Подкрути таз и сильно напряги пресс с ягодицами"),
                m("hips_high", "Таз задран слишком высоко", "Вытяни тело в одну прямую линию от пяток до макушки"),
                m("head_forward", "Голова опущена вниз", "Смотри в пол перед руками, шея на линии спины"),
            ),
        ),
        "Скручивания с отягощением" to Technique3dSpec(
            "weighted_crunch",
            listOf("abs"),
            listOf("obliques"),
            listOf(
                m("half_rom", "Отрывается только голова", "Скручивай именно грудной отдел и отрывай лопатки"),
                m("head_forward", "Подбородок прижат к груди", "Не тяни шею, смотри по диагонали вверх"),
            ),
        ),
        "Подъём ног в висе" to Technique3dSpec(
            "hanging_leg_raise",
            listOf("abs"),
            listOf("obliques", "forearms", "quads"),
            listOf(
                m("body_swing", "Сильная раскачка корпусом", "Зафиксируй корпус и поднимай ноги без инерции"),
                m("half_rom", "Подъём ног слишком низко", "Поднимай минимум до параллели с подкруткой таза"),
                m("shrugged_shoulders", "Плечи провисают к ушам", "Держи активный вис, опустив лопатки"),
            ),
        ),
        "Скручивания на блоке" to Technique3dSpec(
            "cable_crunch",
            listOf("abs"),
            listOf("obliques"),
            listOf(
                m("half_rom", "Слишком короткое скручивание", "Тяни локти глубже к коленям, скручивая позвоночник"),
                m("hips_sag", "Таз садится на пятки", "Бёдра вертикальны, таз остаётся на месте"),
            ),
        ),
        "Прогулка фермера" to Technique3dSpec(
            "farmers_walk",
            listOf("forearms", "traps", "abs"),
            listOf("obliques", "quads", "calves", "glutes"),
            listOf(
                m("torso_twist", "Раскачка из стороны в сторону", "Напряги пресс и иди ровными короткими шагами"),
                m("forward_lean", "Сутулость и наклон вперёд", "Расправь грудь и сведи лопатки"),
                m("shrugged_shoulders", "Плечи задраны вверх", "Оттяни плечи вниз, держи шею свободной"),
            ),
        ),
        "Переноска груза у груди" to Technique3dSpec(
            "front_rack_carry",
            listOf("abs", "upper_back"),
            listOf("front_delts", "biceps", "quads", "calves"),
            listOf(
                m("overextend_back", "Отклонение назад и прогиб", "Собери пресс, удерживай рёбра над тазом"),
                m("torso_twist", "Завал корпуса вбок", "Шагай ровно, не раскачивая плечи"),
                m("shrugged_shoulders", "Плечи подняты к ушам", "Локти прижаты, плечи опущены"),
            ),
        ),
        "Боковая планка" to Technique3dSpec(
            "side_plank",
            listOf("obliques", "abs"),
            listOf("side_delts", "glutes"),
            listOf(
                m("hips_sag", "Таз проваливается к полу", "Держи таз высоко в одной линии с плечами и стопами"),
                m("torso_twist", "Завал плеча вперёд", "Плечи и таз строго в вертикальной плоскости"),
            ),
        ),
    )

    private val byNormalized: Map<String, Technique3dSpec> = byName.entries.associate { (k, v) ->
        normalize(k) to v
    }

    val entries: Map<String, Technique3dSpec> get() = byName

    fun specFor(exerciseName: String): Technique3dSpec? =
        byName[exerciseName] ?: byNormalized[normalize(exerciseName)]

    fun has3d(exerciseName: String): Boolean = specFor(exerciseName) != null

    fun muscleLabel(key: String): String = muscleLabels[key] ?: key

    private fun normalize(value: String): String = value
        .trim()
        .lowercase()
        .replace('ё', 'е')
        .replace(Regex("\\s+"), " ")
}
