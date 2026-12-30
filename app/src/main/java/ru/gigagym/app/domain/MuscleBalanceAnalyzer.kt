package ru.gigagym.app.domain

import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.repo.HistoryMapper
import java.time.LocalDate

enum class BalanceStatus(val label: String) {
    BALANCED("Баланс"),
    LEFT_DOMINANT("Перекос влево"),
    RIGHT_DOMINANT("Перекос вправо"),
    NO_DATA("Мало данных"),
}

data class BalanceAxis(
    val title: String,
    val leftLabel: String,
    val rightLabel: String,
    val leftSets: Int,
    val rightSets: Int,
    val ratio: Double?,
    val status: BalanceStatus,
    val hint: String,
) {
    val totalSets: Int get() = leftSets + rightSets
    val leftFraction: Float
        get() = if (totalSets == 0) 0.5f else leftSets.toFloat() / totalSets.toFloat()
}

data class MuscleBalanceReport(
    val windowDays: Int,
    val axes: List<BalanceAxis>,
    val overallSummary: String,
)

/**
 * Диагностика баланса тренировочного объёма (рабочих подходов) за период:
 * Тяга / Жим, Квадрицепс / Задняя поверхность, Верх / Низ.
 */
object MuscleBalanceAnalyzer {

    private val rearDeltStems = listOf("задн", "лицу", "фейспул", "обратн", "разведение рук назад", "w-подъем")
    private val quadStems = listOf("присед", "жим ногами", "разгибание ног", "выпад", "гакк", "зашагиван", "пистолет", "стульчик")
    private val posteriorLegStems = listOf("становая", "румын", "сгибание ног", "ягодичн", "хип-траст", "мостик", "мост", "нордик", "кик", "отведение ноги")

    fun analyze(
        sessions: List<SessionWithData>,
        exercisesById: Map<Long, ExerciseEntity>,
        today: LocalDate,
        windowDays: Int = 28,
    ): MuscleBalanceReport {
        val from = today.minusDays((windowDays - 1).toLong())
        var pullSets = 0
        var pushSets = 0
        var quadSets = 0
        var posteriorSets = 0
        var upperSets = 0
        var lowerSets = 0

        sessions.filter { it.session.finishedAt != null }.forEach { swd ->
            val date = HistoryMapper.sessionDate(swd)
            if (date.isBefore(from) || date.isAfter(today)) return@forEach

            swd.sets.forEach { set ->
                if (!set.isCompleted || set.isWarmup) return@forEach
                val exercise = exercisesById[set.exerciseId] ?: return@forEach
                val norm = exercise.name.lowercase().replace('ё', 'е')

                when (exercise.muscleGroup) {
                    MuscleGroup.BACK -> {
                        pullSets++
                        upperSets++
                        if ("гиперэкстенз" in norm) posteriorSets++
                    }
                    MuscleGroup.CHEST -> {
                        pushSets++
                        upperSets++
                    }
                    MuscleGroup.SHOULDERS -> {
                        upperSets++
                        if (rearDeltStems.any { it in norm }) {
                            pullSets++
                        } else if ("жим" in norm || "передн" in norm || "махи" in norm || "в стороны" in norm) {
                            pushSets++
                        }
                    }
                    MuscleGroup.ARMS -> {
                        upperSets++
                    }
                    MuscleGroup.LEGS -> {
                        lowerSets++
                        val isPosterior = posteriorLegStems.any { it in norm }
                        val isQuad = quadStems.any { it in norm }
                        when {
                            isPosterior && !isQuad -> posteriorSets++
                            isQuad && !isPosterior -> quadSets++
                            isPosterior && isQuad -> {
                                quadSets++
                                posteriorSets++
                            }
                            else -> quadSets++
                        }
                    }
                    MuscleGroup.CALVES -> {
                        lowerSets++
                    }
                    MuscleGroup.CORE -> Unit
                }
            }
        }

        val pullPush = evaluateAxis(
            title = "Тяга / Жим",
            leftLabel = "Тяги",
            rightLabel = "Жимы",
            leftSets = pullSets,
            rightSets = pushSets,
            minRatio = 0.85,
            maxRatio = 1.40,
            leftHighHint = "Тяг заметно больше, чем жимов — можно добавить жимовой объём на грудь и плечи.",
            rightHighHint = "Жимы перевешивают тяги — добавь горизонтальные/вертикальные тяги для здоровья плеч.",
            balancedHint = "Хорошее соотношение тяг и жимов для осанки и плечевых суставов.",
        )

        val quadPost = evaluateAxis(
            title = "Квадрицепс / Задняя поверхность",
            leftLabel = "Квадрицепс",
            rightLabel = "Задняя пов.",
            leftSets = quadSets,
            rightSets = posteriorSets,
            minRatio = 0.80,
            maxRatio = 1.50,
            leftHighHint = "Доминирует передняя поверхность бедра — добавь румынскую тягу, сгибания ног или ягодичный мост.",
            rightHighHint = "Доминирует задняя цепь — можно добрать приседаниями, выпадами или разгибаниями ног.",
            balancedHint = "Передняя и задняя цепи ног нагружаются сбалансированно.",
        )

        val upperLower = evaluateAxis(
            title = "Верх / Низ",
            leftLabel = "Верх",
            rightLabel = "Низ",
            leftSets = upperSets,
            rightSets = lowerSets,
            minRatio = 1.15,
            maxRatio = 2.60,
            leftHighHint = "Объём заметно смещён в верх тела — добавь ещё 1–2 упражнения на ноги в неделю.",
            rightHighHint = "Ног больше обычного — проверь восстановление и объём на верх тела.",
            balancedHint = "Разумный баланс между верхом и низом тела.",
        )

        val axes = listOf(pullPush, quadPost, upperLower)
        val issues = axes.count { it.status == BalanceStatus.LEFT_DOMINANT || it.status == BalanceStatus.RIGHT_DOMINANT }
        val hasData = axes.any { it.status != BalanceStatus.NO_DATA }
        val summary = when {
            !hasData -> "За последние $windowDays дн. пока мало завершённых подходов для анализа баланса."
            issues == 0 -> "Объём по всем основным осям сбалансирован."
            issues == 1 -> "Есть один заметный перекос — посмотри подсказку ниже."
            else -> "Найдено $issues перекоса в недельном объёме — стоит выровнять программу."
        }

        return MuscleBalanceReport(
            windowDays = windowDays,
            axes = axes,
            overallSummary = summary,
        )
    }

    private fun evaluateAxis(
        title: String,
        leftLabel: String,
        rightLabel: String,
        leftSets: Int,
        rightSets: Int,
        minRatio: Double,
        maxRatio: Double,
        leftHighHint: String,
        rightHighHint: String,
        balancedHint: String,
    ): BalanceAxis {
        val total = leftSets + rightSets
        if (total < 4) {
            return BalanceAxis(
                title = title,
                leftLabel = leftLabel,
                rightLabel = rightLabel,
                leftSets = leftSets,
                rightSets = rightSets,
                ratio = null,
                status = BalanceStatus.NO_DATA,
                hint = "Нужно минимум 4 рабочих подхода за период.",
            )
        }
        val ratio = if (rightSets == 0) 9.9 else (leftSets.toDouble() / rightSets.toDouble()).roundTo(2)
        val (status, hint) = when {
            ratio > maxRatio -> BalanceStatus.LEFT_DOMINANT to leftHighHint
            ratio < minRatio -> BalanceStatus.RIGHT_DOMINANT to rightHighHint
            else -> BalanceStatus.BALANCED to balancedHint
        }
        return BalanceAxis(
            title = title,
            leftLabel = leftLabel,
            rightLabel = rightLabel,
            leftSets = leftSets,
            rightSets = rightSets,
            ratio = if (rightSets == 0) null else ratio,
            status = status,
            hint = hint,
        )
    }
}
