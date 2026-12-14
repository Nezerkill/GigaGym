package ru.gigagym.app.data.media

import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.model.MuscleGroup

/**
 * Фото упражнений по умолчанию из Free Exercise DB (Unlicense / public domain).
 *
 * Файлы лежат в `assets/exercises`: `{id}_0.webp` — исходное положение
 * (для тренажёров там же виден сам тренажёр), `{id}_1.webp` — рабочая фаза.
 * Пользовательское фото из [ExerciseEntity] всегда имеет приоритет; если его
 * нет, подставляется встроенная картинка. Поэтому база и бэкап не меняются.
 */
object ExerciseMedia {

    private const val PREFIX = "asset:exercises/"

    private val ids: Map<String, String> = mapOf(
        // Базовые 50 упражнений
        "Жим ногами" to "Leg_Press",
        "Присед со штангой на плечах" to "Barbell_Squat",
        "Гоблет-присед" to "Goblet_Squat",
        "Фронтальный присед" to "Front_Barbell_Squat",
        "Болгарский присед" to "Split_Squat_with_Dumbbells",
        "Выпады с гантелями" to "Dumbbell_Lunges",
        "Румынская тяга со штангой" to "Romanian_Deadlift",
        "Румынская тяга с гантелями" to "Stiff-Legged_Dumbbell_Deadlift",
        "Становая тяга" to "Barbell_Deadlift",
        "Сгибание ног лёжа в тренажёре" to "Lying_Leg_Curls",
        "Разгибание ног в тренажёре" to "Leg_Extensions",
        "Ягодичный мостик" to "Barbell_Glute_Bridge",
        "Подъём на носки сидя в тренажёре" to "Seated_Calf_Raise",
        "Подъём на носки стоя" to "Standing_Calf_Raises",
        "Подъём на носки в жиме ногами" to "Calf_Press_On_The_Leg_Press_Machine",
        "Жим лёжа со штангой" to "Barbell_Bench_Press_-_Medium_Grip",
        "Жим гантелей на наклонной скамье" to "Incline_Dumbbell_Press",
        "Жим гантелей лёжа" to "Dumbbell_Bench_Press",
        "Жим в тренажёре от груди" to "Machine_Bench_Press",
        "Сведение рук в тренажёре «бабочка»" to "Butterfly",
        "Отжимания на брусьях" to "Dips_-_Chest_Version",
        "Отжимания от пола" to "Pushups",
        "Сведение рук в кроссовере" to "Cable_Crossover",
        "Подтягивания (с весом)" to "Pullups",
        "Тяга верхнего блока к груди" to "Wide-Grip_Lat_Pulldown",
        "Тяга нижнего блока сидя" to "Seated_Cable_Rows",
        "Тяга штанги в наклоне" to "Bent_Over_Barbell_Row",
        "Тяга гантели одной рукой" to "One-Arm_Dumbbell_Row",
        "Тяга в рычажном тренажёре" to "Leverage_Iso_Row",
        "Гиперэкстензия" to "Hyperextensions_Back_Extensions",
        "Шраги с гантелями" to "Dumbbell_Shrug",
        "Вис на турнике" to "Pullups",
        "Жим гантелей сидя" to "Seated_Dumbbell_Press",
        "Жим штанги стоя" to "Standing_Military_Press",
        "Подъём гантелей в стороны" to "Side_Lateral_Raise",
        "Подъём гантелей в наклоне" to "Reverse_Flyes",
        "Тяга к подбородку на блоке" to "Upright_Cable_Row",
        "Сгибания рук с гантелями" to "Dumbbell_Bicep_Curl",
        "Сгибания рук со штангой" to "Barbell_Curl",
        "Молотковые сгибания" to "Hammer_Curls",
        "Разгибания рук на верхнем блоке" to "Triceps_Pushdown",
        "Французский жим" to "EZ-Bar_Skullcrusher",
        "Жим узким хватом" to "Close-Grip_Barbell_Bench_Press",
        "Планка" to "Plank",
        "Скручивания с отягощением" to "Weighted_Crunches",
        "Подъём ног в висе" to "Hanging_Leg_Raise",
        "Скручивания на блоке" to "Cable_Crunch",
        "Прогулка фермера" to "Farmers_Walk",
        "Переноска груза у груди" to "Rack_Delivery",
        "Боковая планка" to "Side_Bridge",

        // Упражнения 51–100 (собственные кадры из Free Exercise DB)
        "Приседания на ящик со штангой" to "Box_Squat",
        "Зашагивания на платформу с гантелями" to "Dumbbell_Step_Ups",
        "Отведение ноги в кроссовере" to "One-Legged_Cable_Kickback",
        "Отведение ноги в тренажёре" to "Thigh_Abductor",
        "Приведение ноги в тренажёре" to "Thigh_Adductor",
        "Ягодичный мост со штангой" to "Barbell_Hip_Thrust",
        "Румынская тяга на одной ноге" to "Stiff-Legged_Dumbbell_Deadlift",
        "Сгибание ног сидя в тренажёре" to "Seated_Leg_Curl",
        "Подъём на носки в Смите" to "Smith_Machine_Calf_Raise",
        "Подъём на носки с гантелями" to "Calf_Raise_On_A_Dumbbell",
        "Жим в тренажёре «Хаммер»" to "Leverage_Chest_Press",
        "Отжимания на наклонной скамье" to "Incline_Push-Up",
        "Отжимания узким хватом" to "Close-Grip_Push-Up_off_of_a_Dumbbell",
        "Пуловер с гантелью" to "Straight-Arm_Dumbbell_Pullover",
        "Разведение гантелей на наклонной скамье" to "Incline_Dumbbell_Flyes",
        "Жим штанги на наклонной скамье" to "Barbell_Incline_Bench_Press_-_Medium_Grip",
        "Становая тяга с гантелями" to "Stiff-Legged_Dumbbell_Deadlift",
        "Тяга Т-грифа" to "T-Bar_Row_with_Handle",
        "Тяга штанги обратным хватом" to "Reverse_Grip_Bent-Over_Rows",
        "Подтягивания обратным хватом" to "Chin-Up",
        "Австралийские подтягивания" to "Inverted_Row",
        "Тяга верхнего блока узким хватом" to "Close-Grip_Front_Lat_Pulldown",
        "Шраги со штангой" to "Barbell_Shrug",
        "Жим в тренажёре на плечи" to "Leverage_Shoulder_Press",
        "Жим Арнольда" to "Arnold_Dumbbell_Press",
        "Подъём гантелей в стороны сидя" to "Side_Lateral_Raise",
        "Махи в кроссовере" to "Cable_Seated_Lateral_Raise",
        "Задняя дельта в тренажёре" to "Reverse_Machine_Flyes",
        "Протяжка со штангой" to "Upright_Barbell_Row",
        "Сгибания рук на нижнем блоке" to "High_Cable_Curls",
        "Сгибания рук на скамье Скотта" to "Preacher_Curl",
        "Концентрированные сгибания" to "Concentration_Curls",
        "Обратные сгибания рук" to "Reverse_Barbell_Curl",
        "Разгибания рук с гантелью из-за головы" to "Overhead_Triceps",
        "Разгибания рук в кроссовере" to "Cable_One_Arm_Tricep_Extension",
        "Кикбэк с гантелью" to "Tricep_Dumbbell_Kickback",
        "Сгибания запястий со штангой" to "Palms-Up_Barbell_Wrist_Curl_Over_A_Bench",
        "Подъём ног лёжа" to "Flat_Bench_Lying_Leg_Raise",
        "Велосипед" to "Air_Bike",
        "Русский твист" to "Russian_Twist",
        "Колесо для пресса" to "Ab_Roller",
        "Скручивания на наклонной скамье" to "Decline_Crunch",
        "«Дровосек» на блоке" to "Standing_Cable_Wood_Chop",
        "Дед-баг" to "Dead_Bug",
        "Паллоф-пресс" to "Pallof_Press",
        "Прыжки на скакалку" to "Rope_Jumping",
        "Ходьба на дорожке" to "Walking_Treadmill",
        "Бег на дорожке" to "Running_Treadmill",
        "Гребной тренажёр" to "Rowing_Stationary",
        "Альпинист" to "Mountain_Climbers",

        // Расширенный каталог — Грудь
        "Жим штанги лёжа на полу" to "Floor_Press",
        "Жим гантелей на полу" to "Dumbbell_Floor_Press",
        "Жим в Смите" to "Smith_Machine_Bench_Press",
        "Жим одной гантели лёжа" to "Dumbbell_Bench_Press",
        "Разведение гантелей лёжа" to "Dumbbell_Flyes",
        "Разведение в кроссовере с верхнего блока" to "Cable_Crossover",
        "Сведение рук в тренажёре сидя" to "Butterfly",
        "Отжимания с широкой постановкой" to "Pushups",
        "Отжимания «алмаз»" to "Close-Grip_Push-Up_off_of_a_Dumbbell",
        "Отжимания с поднятыми ногами" to "Decline_Push-Up",
        "Отжимания с хлопком" to "Plyo_Push-up",
        "Жим штанги лёжа с паузой" to "Barbell_Bench_Press_-_Medium_Grip",
        "Жим штанги лёжа обратным хватом" to "Barbell_Bench_Press_-_Medium_Grip",
        "Жим гантелей под углом 45 градусов" to "Incline_Dumbbell_Press",
        "Пуловер на блоке" to "Straight-Arm_Pulldown",
        "Кроссовер с нижнего блока вверх" to "Low_Cable_Crossover",
        "Бабочка обратным хватом" to "Reverse_Machine_Flyes",
        "Жим от груди одной рукой в тренажёре" to "Leverage_Chest_Press",
        "Отжимания от скамьи с весом" to "Bench_Dips",
        "Жим в Смите на наклонной" to "Smith_Machine_Bench_Press",
        "Разведение гантелей лёжа на полу" to "Dumbbell_Flyes",
        "Отжимания в тренажёре" to "Dip_Machine",
        "Жим штанги с мостом" to "Barbell_Bench_Press_-_Medium_Grip",

        // Расширенный каталог — Спина
        "Тяга гантели двумя руками в наклоне" to "Bent_Over_Two-Dumbbell_Row",
        "Тяга нижнего блока одной рукой" to "Seated_Cable_Rows",
        "Тяга верхнего блока за голову" to "Wide-Grip_Lat_Pulldown",
        "Тяга верхнего блока обратным хватом" to "Underhand_Cable_Pulldowns",
        "Тяга блока к лицу" to "Face_Pull",
        "Тяга в тренажёре горизонтальная" to "Leverage_Iso_Row",
        "Тяга в тренажёре вертикальная" to "Wide-Grip_Lat_Pulldown",
        "Подтягивания широким хватом" to "Wide-Grip_Rear_Pull-Up",
        "Подтягивания с резинкой" to "Band_Assisted_Pull-Up",
        "Подтягивания «коммандос»" to "Chin-Up",
        "Подтягивания нейтральным хватом" to "Chin-Up",
        "Становая тяга с плинтов" to "Rack_Pulls",
        "Становая тяга сумо" to "Sumo_Deadlift",
        "Румынская тяга с грифом EZ" to "Romanian_Deadlift",
        "Гиперэкстензия с блином" to "Hyperextensions_Back_Extensions",
        "Обратная гиперэкстензия" to "Hyperextensions_Back_Extensions",
        "Тяга Т-грифа с упором" to "Lying_T-Bar_Row",
        "Шраги со штангой за спиной" to "Barbell_Shrug_Behind_The_Back",
        "Шраги в тренажёре" to "Barbell_Shrug",
        "Шраги с гантелями сидя" to "Dumbbell_Shrug",
        "Тяга гантелей лёжа на скамье" to "Bent_Over_Two-Dumbbell_Row",
        "Тяга штанги с упором в скамью" to "Lying_T-Bar_Row",
        "Тяга блока стоя прямыми руками" to "Straight-Arm_Pulldown",
        "Тяга одной рукой в рычажном тренажёре" to "Leverage_Iso_Row",
        "Тяга нижнего блока широким хватом" to "Seated_Cable_Rows",
        "Тяга гантели в планке" to "Alternating_Renegade_Row",
        "Тяга штанги в наклоне 45 градусов" to "Bent_Over_Barbell_Row",
        "Гиперэкстензия на полу" to "Superman",
        "Разведение рук назад в тренажёре" to "Reverse_Machine_Flyes",

        // Расширенный каталог — Плечи
        "Жим штанги сидя с груди" to "Seated_Barbell_Military_Press",
        "Жим штанги из-за головы сидя" to "Seated_Barbell_Military_Press",
        "Жим гантелей нейтральным хватом" to "Seated_Dumbbell_Press",
        "Жим одной гантели вверх" to "Seated_Dumbbell_Press",
        "Подъём гантелей в стороны с наклоном" to "Side_Lateral_Raise",
        "Подъём гантелей в стороны одной рукой" to "Side_Lateral_Raise",
        "Махи гантелей перед собой" to "Front_Dumbbell_Raise",
        "Махи блином перед собой" to "Front_Dumbbell_Raise",
        "Задняя дельта с гантелями в наклоне сидя" to "Reverse_Flyes",
        "Задняя дельта в кроссовере" to "Face_Pull",
        "Обратная бабочка" to "Reverse_Machine_Flyes",
        "Тяга к подбородку с гантелями" to "Upright_Barbell_Row",
        "Тяга к подбородку в кроссовере" to "Upright_Cable_Row",
        "Жим на плечи в тренажёре «Хаммер»" to "Leverage_Shoulder_Press",
        "Жим в Смите сидя" to "Smith_Machine_Overhead_Shoulder_Press",
        "Протяжка в кроссовере" to "Upright_Cable_Row",
        "Подъём руки в сторону в кроссовере лёжа" to "Lying_One-Arm_Lateral_Raise",
        "Жим штанги толчком" to "Push_Press",
        "Протяжка с EZ-грифом" to "Upright_Barbell_Row",
        "Жим гантелей сидя с паузой" to "Seated_Dumbbell_Press",

        // Расширенный каталог — Руки
        "Сгибания рук с гантелями поочерёдно" to "Dumbbell_Bicep_Curl",
        "Сгибания рук с гантелями сидя на наклонной" to "Incline_Dumbbell_Curl",
        "Сгибания рук с EZ-грифом" to "Barbell_Curl",
        "Сгибания рук на блоке с канатом" to "Cable_Hammer_Curls_-_Rope_Attachment",
        "Сгибания рук на верхнем блоке лёжа" to "High_Cable_Curls",
        "Сгибания рук в тренажёре" to "Preacher_Curl",
        "Сгибания рук одной рукой на блоке" to "High_Cable_Curls",
        "Сгибания рук «паук» на скамье" to "Spider_Curl",
        "Сгибания рук обратным хватом на блоке" to "Reverse_Barbell_Curl",
        "Сгибания рук «молоток» на блоке" to "Cable_Hammer_Curls_-_Rope_Attachment",
        "Сгибания рук на скамье Скотта одной рукой" to "Preacher_Curl",
        "Сгибания рук «21» со штангой" to "Barbell_Curl",
        "Сгибания рук «молот» сидя" to "Hammer_Curls",
        "Разгибания рук на блоке с канатом" to "Triceps_Pushdown",
        "Разгибания рук одной рукой над головой" to "Overhead_Triceps",
        "Разгибания рук с EZ-грифом лёжа" to "EZ-Bar_Skullcrusher",
        "Разгибания рук в наклоне с гантелями" to "Tricep_Dumbbell_Kickback",
        "Разгибания рук сидя с одной гантелью" to "Overhead_Triceps",
        "Отжимания от скамьи узким хватом" to "Bench_Dips",
        "Отжимания от пола трицепсом" to "Close-Grip_Push-Up_off_of_a_Dumbbell",
        "Разгибания рук в тренажёре" to "Dip_Machine",
        "Разгибания рук за головой на блоке с канатом" to "Cable_Rope_Overhead_Triceps_Extension",
        "Разгибания рук в наклоне одной рукой" to "Tricep_Dumbbell_Kickback",
        "Разгибания рук с гантелью одной рукой в наклоне" to "Tricep_Dumbbell_Kickback",
        "Разгибания рук в упоре сзади" to "Bench_Dips",
        "Разгибания рук из-за головы двумя гантелями" to "Overhead_Triceps",
        "Сгибания запястий за спиной" to "Palms-Up_Barbell_Wrist_Curl_Over_A_Bench",
        "Разгибания запястий со штангой" to "Palms-Up_Barbell_Wrist_Curl_Over_A_Bench",
        "Сгибания запястий с гантелями" to "Palms-Up_Barbell_Wrist_Curl_Over_A_Bench",

        // Расширенный каталог — Ноги и ягодицы
        "Присед со штангой на груди с паузой" to "Front_Barbell_Squat",
        "Присед в Смите" to "Smith_Machine_Squat",
        "Присед с гантелью" to "Goblet_Squat",
        "Присед плие с гантелью" to "Goblet_Squat",
        "Присед сумо со штангой" to "Barbell_Squat",
        "Приседания без веса" to "Bodyweight_Squat",
        "Выпрыгивания из приседа" to "Freehand_Jump_Squat",
        "Выпады на месте со штангой" to "Barbell_Lunge",
        "Выпады шагающие с гантелями" to "Dumbbell_Lunges",
        "Выпады в ходьбе с штангой" to "Barbell_Walking_Lunge",
        "Выпады назад с гантелями" to "Dumbbell_Lunges",
        "Выпады в Смите" to "Barbell_Lunge",
        "Зашагивания на ящик со штангой" to "Dumbbell_Step_Ups",
        "Болгарский присед со штангой" to "Split_Squat_with_Dumbbells",
        "Болгарский присед с гантелями" to "Split_Squat_with_Dumbbells",
        "Жим ногами узкой постановкой" to "Leg_Press",
        "Жим ногами одной ногой" to "Leg_Press",
        "Жим ногами с паузой" to "Leg_Press",
        "Присед с паузой внизу" to "Barbell_Squat",
        "Гакк-присед" to "Hack_Squat",
        "Разгибание ног одной ногой" to "Leg_Extensions",
        "Сгибание ног лёжа одной ногой" to "Lying_Leg_Curls",
        "Сгибание ног стоя" to "Standing_Leg_Curl",
        "Становая тяга на прямых ногах с гантелями" to "Stiff-Legged_Dumbbell_Deadlift",
        "Румынская тяга в Смите" to "Romanian_Deadlift",
        "Тяга сумо с гантелью" to "Sumo_Deadlift",
        "Ягодичный мост одной ногой" to "Single_Leg_Glute_Bridge",
        "Ягодичный мост с гантелью" to "Barbell_Glute_Bridge",
        "Хип-траст со штангой" to "Barbell_Hip_Thrust",
        "Хип-траст в тренажёре" to "Barbell_Hip_Thrust",
        "Отведение ноги назад в тренажёре" to "Glute_Kickback",
        "Ягодичный кик в кроссовере" to "One-Legged_Cable_Kickback",
        "Ягодичный кик с резинкой" to "Glute_Kickback",
        "Становая тяга на одной ноге со штангой" to "Romanian_Deadlift",
        "Подъём таза лёжа на скамье" to "Barbell_Glute_Bridge",

        // Расширенный каталог — Икры
        "Подъём на носки стоя одной ногой" to "Standing_Calf_Raises",
        "Подъём на носки сидя одной ногой" to "Dumbbell_Seated_One-Leg_Calf_Raise",
        "Подъём на носки с блином" to "Calf_Raise_On_A_Dumbbell",
        "Подъём на носки в гакке" to "Donkey_Calf_Raises",
        "Подъём на носки в Смите сидя" to "Seated_Calf_Raise",
        "Подъём на носки на одной ноге" to "Standing_Calf_Raises",
        "Подъём на носки в жиме ногами одной ногой" to "Calf_Press_On_The_Leg_Press_Machine",
        "Подъём на носки сидя с гантелями" to "Dumbbell_Seated_One-Leg_Calf_Raise",

        // Расширенный каталог — Кор и кардио
        "Подъём корпуса из положения лёжа" to "Crunches",
        "Скручивания на полу" to "Crunches",
        "Обратные скручивания" to "Reverse_Crunch",
        "Подъём ног на наклонной скамье" to "Decline_Crunch",
        "Подъём коленей в висе" to "Hanging_Leg_Raise",
        "Подъём ног в упоре на брусьях" to "Hanging_Leg_Raise",
        "«Ножницы»" to "Scissor_Kick",
        "V-складка" to "Jackknife_Sit-Up",
        "«Складной нож»" to "Jackknife_Sit-Up",
        "Удержание подъёма ног на 30 см" to "Flutter_Kicks",
        "Удержание лодочки" to "Superman",
        "Супермен" to "Superman",
        "Скручивания на блоке стоя" to "Cable_Crunch",
        "Скручивания на блоке сидя" to "Cable_Crunch",
        "Дровосек сверху вниз" to "Standing_Cable_Wood_Chop",
        "Дровосек снизу вверх" to "Standing_Cable_Wood_Chop",
        "Боковой дровосек" to "Standing_Cable_Wood_Chop",
        "Паллоф-пресс на коленях" to "Pallof_Press",
        "Антиротация в кроссовере" to "Pallof_Press",
        "Боковые наклоны с гантелью" to "Dumbbell_Side_Bend",
        "Наклоны в стороны с гантелью стоя" to "Dumbbell_Side_Bend",
        "Ролик для пресса стоя" to "Ab_Roller",
        "Подъём ног к перекладине" to "Hanging_Leg_Raise",
        "«Мёртвый жук» с гантелью" to "Dead_Bug",
        "Скручивания «лягушка»" to "Frog_Sit-Ups",
        "Скалолаз медленный" to "Mountain_Climbers",
        "Медвежий шаг" to "Bear_Crawl_Sled_Drags",
        "Эллиптический тренажёр" to "Elliptical_Trainer",
        "Велотренажёр" to "Bicycling_Stationary",
        "Велосипед на улице" to "Bicycling_Stationary",
        "Скакалка двойные прыжки" to "Rope_Jumping",
        "Скакалка вперёд-назад" to "Rope_Jumping",
        "Ходьба по лестнице" to "Stairmaster",
        "Гребля интервалами" to "Rowing_Stationary",
        "Ходьба на улице" to "Walking_Treadmill",
        "Бег на улице" to "Running_Treadmill",
        "Бег на месте" to "Running_Treadmill",
    )

    private data class Frames(val start: String, val finish: String)

    /**
     * У статических движений общие кадры не подходят: у планки первый кадр —
     * это ещё не планка, а у виса второй кадр — уже подтягивание. Берём
     * корректные кадры вручную, в том числе из соседних упражнений.
     */
    private val specialFrames: Map<String, Frames> = mapOf(
        "Вис на турнике" to Frames("Pullups_0", "Hanging_Leg_Raise_0"),
        "Планка" to Frames("Plank_1", "Plank_1"),
        "Планка с попеременным подъёмом ног" to Frames("Plank_1", "Plank_1"),
        "Планка на одной руке" to Frames("Plank_1", "Plank_1"),
        "Планка с касанием плеча" to Frames("Plank_1", "Plank_1"),
        "Медвежья планка" to Frames("Plank_1", "Plank_1"),
    )

    /**
     * Для упражнений без отдельной съёмки берём ближайший кадр той же группы:
     * лучше показать типичное движение группы, чем пустую плитку.
     */
    private val fallbackByGroup: Map<MuscleGroup, String> = mapOf(
        MuscleGroup.CHEST to "Machine_Bench_Press",
        MuscleGroup.BACK to "Seated_Cable_Rows",
        MuscleGroup.SHOULDERS to "Seated_Dumbbell_Press",
        MuscleGroup.ARMS to "Dumbbell_Bicep_Curl",
        MuscleGroup.LEGS to "Barbell_Squat",
        MuscleGroup.CALVES to "Standing_Calf_Raises",
        MuscleGroup.CORE to "Weighted_Crunches",
    )

    /** Исходное положение / тренажёр. */
    fun defaultStart(name: String, group: MuscleGroup? = null): String? {
        val file = specialFrames[name]?.start
            ?: ids[name]?.let { "${it}_0" }
            ?: group?.let { fallbackByGroup[it] }?.let { "${it}_0" }
            ?: return null
        return "$PREFIX$file.webp"
    }

    /** Рабочая фаза движения. */
    fun defaultFinish(name: String, group: MuscleGroup? = null): String? {
        val file = specialFrames[name]?.finish
            ?: ids[name]?.let { "${it}_1" }
            ?: group?.let { fallbackByGroup[it] }?.let { "${it}_1" }
            ?: return null
        return "$PREFIX$file.webp"
    }
}

/** Фото для плитки «Тренажёр / исходное положение». */
fun ExerciseEntity.machinePhoto(): String? =
    machinePhotoPath ?: ExerciseMedia.defaultStart(name, muscleGroup)

/** Фото для плитки «Техника / рабочая фаза». */
fun ExerciseEntity.techniquePhoto(): String? =
    techniquePhotoPath ?: ExerciseMedia.defaultFinish(name, muscleGroup)

/** Миниатюра для списков: своё фото, затем встроенное. */
fun ExerciseEntity.previewPhoto(): String? =
    machinePhotoPath ?: techniquePhotoPath ?: ExerciseMedia.defaultStart(name, muscleGroup)
