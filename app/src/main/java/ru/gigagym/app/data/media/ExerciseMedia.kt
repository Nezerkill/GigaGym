package ru.gigagym.app.data.media

import ru.gigagym.app.data.db.entity.ExerciseEntity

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
    )

    /** Исходное положение / тренажёр. */
    fun defaultStart(name: String): String? {
        val file = specialFrames[name]?.start ?: ids[name]?.let { "${it}_0" } ?: return null
        return "$PREFIX$file.webp"
    }

    /** Рабочая фаза движения. */
    fun defaultFinish(name: String): String? {
        val file = specialFrames[name]?.finish ?: ids[name]?.let { "${it}_1" } ?: return null
        return "$PREFIX$file.webp"
    }
}

/** Фото для плитки «Тренажёр / исходное положение». */
fun ExerciseEntity.machinePhoto(): String? = machinePhotoPath ?: ExerciseMedia.defaultStart(name)

/** Фото для плитки «Техника / рабочая фаза». */
fun ExerciseEntity.techniquePhoto(): String? = techniquePhotoPath ?: ExerciseMedia.defaultFinish(name)

/** Миниатюра для списков: своё фото, затем встроенное. */
fun ExerciseEntity.previewPhoto(): String? =
    machinePhotoPath ?: techniquePhotoPath ?: ExerciseMedia.defaultStart(name)
