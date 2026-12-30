package ru.gigagym.app.domain

import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.model.Equipment
import kotlin.math.pow

enum class LifterSex(val label: String) {
    MALE("Муж."),
    FEMALE("Жен."),
}

enum class StrengthTier(val label: String) {
    BEGINNER("Новичок"),
    NOVICE("Любитель"),
    INTERMEDIATE("Средний"),
    ADVANCED("Продвинутый"),
    ELITE("Элита"),
}

data class LiftStandardResult(
    val liftLabel: String,
    val exerciseName: String,
    val e1rmKg: Double,
    val bwRatio: Double,
    val tier: StrengthTier,
    val nextTier: StrengthTier?,
    val nextTargetKg: Double?,
    val progressToNext: Float,
)

data class StrengthStandardsSummary(
    val bodyWeightKg: Double,
    val sex: LifterSex,
    val lifts: List<LiftStandardResult>,
    val big3TotalKg: Double?,
    val dots: Double?,
    val wilks: Double?,
)

/**
 * Расчёт силовых индексов DOTS / Wilks и уровней по базовым движениям
 * (отношение расчётного 1ПМ к весу тела).
 */
object StrengthStandards {

    private data class Thresholds(
        val novice: Double,
        val intermediate: Double,
        val advanced: Double,
        val elite: Double,
    )

    private val maleThresholds = mapOf(
        "Присед" to Thresholds(1.0, 1.5, 2.0, 2.5),
        "Жим лёжа" to Thresholds(0.75, 1.15, 1.5, 1.9),
        "Становая тяга" to Thresholds(1.25, 1.75, 2.25, 2.75),
        "Жим стоя" to Thresholds(0.5, 0.75, 1.0, 1.25),
    )

    private val femaleThresholds = mapOf(
        "Присед" to Thresholds(0.75, 1.15, 1.55, 2.0),
        "Жим лёжа" to Thresholds(0.5, 0.75, 1.05, 1.35),
        "Становая тяга" to Thresholds(0.95, 1.35, 1.8, 2.25),
        "Жим стоя" to Thresholds(0.35, 0.55, 0.75, 0.95),
    )

    /** Официальный коэффициент DOTS (IPF / OpenPowerlifting). */
    fun dots(totalKg: Double, bodyWeightKg: Double, sex: LifterSex = LifterSex.MALE): Double {
        if (!totalKg.isFinite() || totalKg <= 0.0 || !bodyWeightKg.isFinite() || bodyWeightKg <= 0.0) {
            return 0.0
        }
        val bw = bodyWeightKg.coerceIn(40.0, 210.0)
        val denom = when (sex) {
            LifterSex.MALE ->
                -0.000001093 * bw.pow(4) +
                    0.0007391293 * bw.pow(3) -
                    0.1918759221 * bw.pow(2) +
                    24.0900756 * bw -
                    307.75076
            LifterSex.FEMALE ->
                -0.0000010706 * bw.pow(4) +
                    0.0005158568 * bw.pow(3) -
                    0.1126655495 * bw.pow(2) +
                    13.6175032 * bw -
                    57.96288
        }
        if (denom <= 0.0) return 0.0
        return (totalKg * (500.0 / denom)).roundTo(1)
    }

    /** Классический коэффициент Wilks. */
    fun wilks(totalKg: Double, bodyWeightKg: Double, sex: LifterSex = LifterSex.MALE): Double {
        if (!totalKg.isFinite() || totalKg <= 0.0 || !bodyWeightKg.isFinite() || bodyWeightKg <= 0.0) {
            return 0.0
        }
        val bw = bodyWeightKg.coerceIn(40.0, 200.0)
        val denom = when (sex) {
            LifterSex.MALE ->
                -216.0475144 +
                    16.2606339 * bw -
                    0.002388645 * bw.pow(2) -
                    0.00113732 * bw.pow(3) +
                    7.01863e-6 * bw.pow(4) -
                    1.291e-8 * bw.pow(5)
            LifterSex.FEMALE ->
                594.31747775582 -
                    27.23842536447 * bw +
                    0.82112226871 * bw.pow(2) -
                    0.00930733913 * bw.pow(3) +
                    4.731582e-5 * bw.pow(4) -
                    9.054e-8 * bw.pow(5)
        }
        if (denom <= 0.0) return 0.0
        return (totalKg * (500.0 / denom)).roundTo(1)
    }

    fun evaluate(
        sessions: List<SessionWithData>,
        exercisesById: Map<Long, ExerciseEntity>,
        bodyWeightKg: Double?,
        sex: LifterSex = LifterSex.MALE,
    ): StrengthStandardsSummary? {
        val bw = bodyWeightKg?.takeIf { it.isFinite() && it >= 25.0 } ?: return null
        val finished = sessions.filter { it.session.finishedAt != null }
        val bestByLift = mutableMapOf<String, Pair<String, Double>>()

        finished.forEach { session ->
            session.sets.forEach { set ->
                if (!set.isCompleted || set.isWarmup || set.weightKg <= 0.0 || set.reps <= 0) return@forEach
                if (set.durationSeconds != null || set.distanceMeters != null) return@forEach
                val exercise = exercisesById[set.exerciseId] ?: return@forEach
                val liftKey = classifyBenchmarkLift(exercise) ?: return@forEach
                val e1rm = Metrics.epley1Rm(set.weightKg, set.reps)
                val current = bestByLift[liftKey]
                if (current == null || e1rm > current.second) {
                    bestByLift[liftKey] = exercise.name to e1rm
                }
            }
        }

        if (bestByLift.isEmpty()) return null
        val table = if (sex == LifterSex.MALE) maleThresholds else femaleThresholds
        val order = listOf("Присед", "Жим лёжа", "Становая тяга", "Жим стоя")

        val lifts = order.mapNotNull { label ->
            val (exName, e1rm) = bestByLift[label] ?: return@mapNotNull null
            val thresholds = table[label] ?: return@mapNotNull null
            val ratio = (e1rm / bw).roundTo(2)
            val (tier, nextTier, lower, upper) = when {
                ratio < thresholds.novice -> Quad(StrengthTier.BEGINNER, StrengthTier.NOVICE, 0.0, thresholds.novice)
                ratio < thresholds.intermediate -> Quad(StrengthTier.NOVICE, StrengthTier.INTERMEDIATE, thresholds.novice, thresholds.intermediate)
                ratio < thresholds.advanced -> Quad(StrengthTier.INTERMEDIATE, StrengthTier.ADVANCED, thresholds.intermediate, thresholds.advanced)
                ratio < thresholds.elite -> Quad(StrengthTier.ADVANCED, StrengthTier.ELITE, thresholds.advanced, thresholds.elite)
                else -> Quad(StrengthTier.ELITE, null, thresholds.elite, thresholds.elite)
            }
            val progress = if (nextTier == null || upper <= lower) {
                1f
            } else {
                ((ratio - lower) / (upper - lower)).toFloat().coerceIn(0f, 1f)
            }
            LiftStandardResult(
                liftLabel = label,
                exerciseName = exName,
                e1rmKg = e1rm.roundTo(1),
                bwRatio = ratio,
                tier = tier,
                nextTier = nextTier,
                nextTargetKg = nextTier?.let { (upper * bw).roundTo(1) },
                progressToNext = progress,
            )
        }

        val squat = bestByLift["Присед"]?.second
        val bench = bestByLift["Жим лёжа"]?.second
        val deadlift = bestByLift["Становая тяга"]?.second
        val big3 = if (squat != null && bench != null && deadlift != null) {
            (squat + bench + deadlift).roundTo(1)
        } else {
            null
        }

        return StrengthStandardsSummary(
            bodyWeightKg = bw,
            sex = sex,
            lifts = lifts,
            big3TotalKg = big3,
            dots = big3?.let { dots(it, bw, sex) },
            wilks = big3?.let { wilks(it, bw, sex) },
        )
    }

    private fun classifyBenchmarkLift(exercise: ExerciseEntity): String? {
        if (exercise.equipment != Equipment.BARBELL) return null
        val n = exercise.name.lowercase().replace('ё', 'е')
        return when {
            "жим лежа" in n || "жим штанги лежа" in n -> "Жим лёжа"
            "становая тяга" in n && "румын" !in n && "на одной ноге" !in n -> "Становая тяга"
            ("присед" in n && "болгарск" !in n && "выпад" !in n && "пистолет" !in n) -> "Присед"
            "жим штанги стоя" in n || "армейск" in n -> "Жим стоя"
            else -> null
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
