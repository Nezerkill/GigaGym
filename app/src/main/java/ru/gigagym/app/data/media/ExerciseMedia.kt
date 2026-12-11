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
        // Дополнение каталога до 100: кадры из ближайших по движению упражнений
        // Free Exercise DB, как и для остальных строк без отдельной съёмки.
        "Приседания на ящик со штангой" to "Barbell_Squat",
        "Зашагивания на платформу с гантелями" to "Dumbbell_Lunges",
        "Отведение ноги в кроссовере" to "Barbell_Glute_Bridge",
        "Отведение ноги в тренажёре" to "Barbell_Glute_Bridge",
        "Приведение ноги в тренажёре" to "Leg_Extensions",
        "Ягодичный мост со штангой" to "Barbell_Glute_Bridge",
        "Румынская тяга на одной ноге" to "Stiff-Legged_Dumbbell_Deadlift",
        "Сгибание ног сидя в тренажёре" to "Lying_Leg_Curls",
        "Подъём на носки в Смите" to "Standing_Calf_Raises",
        "Подъём на носки с гантелями" to "Standing_Calf_Raises",
        "Жим в тренажёре «Хаммер»" to "Machine_Bench_Press",
        "Отжимания на наклонной скамье" to "Pushups",
        "Отжимания узким хватом" to "Close-Grip_Barbell_Bench_Press",
        "Пуловер с гантелью" to "Dumbbell_Bench_Press",
        "Разведение гантелей на наклонной скамье" to "Butterfly",
        "Жим штанги на наклонной скамье" to "Incline_Dumbbell_Press",
        "Становая тяга с гантелями" to "Stiff-Legged_Dumbbell_Deadlift",
        "Тяга Т-грифа" to "Bent_Over_Barbell_Row",
        "Тяга штанги обратным хватом" to "Bent_Over_Barbell_Row",
        "Подтягивания обратным хватом" to "Pullups",
        "Австралийские подтягивания" to "Pullups",
        "Тяга верхнего блока узким хватом" to "Wide-Grip_Lat_Pulldown",
        "Шраги со штангой" to "Dumbbell_Shrug",
        "Жим в тренажёре на плечи" to "Seated_Dumbbell_Press",
        "Жим Арнольда" to "Seated_Dumbbell_Press",
        "Подъём гантелей в стороны сидя" to "Side_Lateral_Raise",
        "Махи в кроссовере" to "Side_Lateral_Raise",
        "Задняя дельта в тренажёре" to "Reverse_Flyes",
        "Протяжка со штангой" to "Upright_Cable_Row",
        "Сгибания рук на нижнем блоке" to "Barbell_Curl",
        "Сгибания рук на скамье Скотта" to "Barbell_Curl",
        "Концентрированные сгибания" to "Dumbbell_Bicep_Curl",
        "Обратные сгибания рук" to "Hammer_Curls",
        "Разгибания рук с гантелью из-за головы" to "EZ-Bar_Skullcrusher",
        "Разгибания рук в кроссовере" to "Triceps_Pushdown",
        "Кикбэк с гантелью" to "Triceps_Pushdown",
        "Сгибания запястий со штангой" to "Barbell_Curl",
        "Подъём ног лёжа" to "Hanging_Leg_Raise",
        "Велосипед" to "Weighted_Crunches",
        "Русский твист" to "Cable_Crunch",
        "Колесо для пресса" to "Plank",
        "Скручивания на наклонной скамье" to "Weighted_Crunches",
        "«Дровосек» на блоке" to "Cable_Crunch",
        "Дед-баг" to "Plank",
        "Паллоф-пресс" to "Cable_Crunch",
        "Прыжки на скакалку" to "Standing_Calf_Raises",
        "Ходьба на дорожке" to "Farmers_Walk",
        "Бег на дорожке" to "Dumbbell_Lunges",
        "Гребной тренажёр" to "Seated_Cable_Rows",
        "Альпинист" to "Plank",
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
        // У Plank есть только рабочий кадр, остальные упражнения на пресс
        // показывают его же.
        "Колесо для пресса" to Frames("Plank_1", "Plank_1"),
        "Дед-баг" to Frames("Plank_1", "Plank_1"),
        "Альпинист" to Frames("Plank_1", "Plank_1"),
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
