package ru.gigagym.app.domain

import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.seed.SeedProgram
import ru.gigagym.app.data.seed.SeedProgramDay
import ru.gigagym.app.data.seed.SeedProgramItem

enum class TrainingGoal(val label: String) {
    STRENGTH("Сила"),
    HYPERTROPHY("Масса"),
    GENERAL("Общая форма"),
}

/** Минимум данных упражнения, который нужен генератору плана. */
data class PlanExercise(
    val name: String,
    val muscleGroup: MuscleGroup,
    val equipment: Equipment,
    val isTimed: Boolean = false,
    val repMin: Int = 8,
    val repMax: Int = 12,
)

/**
 * Собирает программу под число тренировок в неделю, доступное оборудование
 * и цель. Сплит выбирается по числу дней, упражнения равномерно чередуются
 * между днями, а число подходов и повторов задаёт цель.
 */
object PlanGenerator {

    private data class DayPlan(val name: String, val groups: List<MuscleGroup>)

    fun generate(
        trainingDays: List<Int>,
        available: Set<Equipment>,
        goal: TrainingGoal,
        catalog: List<PlanExercise>,
    ): SeedProgram {
        val days = trainingDays.distinct().sorted()
        val allowed = if (available.isEmpty()) Equipment.entries.toSet() else available + Equipment.BODYWEIGHT
        val usable = catalog.filter { it.equipment in allowed }
        val plans = splitFor(days.size)
        val cursor = mutableMapOf<MuscleGroup, Int>()

        val seedDays = plans.mapIndexed { index, plan ->
            val used = mutableSetOf<String>()
            val items = plan.groups.mapNotNull { group ->
                val options = usable.filter { it.muscleGroup == group && it.name !in used }
                if (options.isEmpty()) return@mapNotNull null
                val position = cursor[group] ?: 0
                val exercise = options[position % options.size]
                cursor[group] = position + 1
                used += exercise.name
                item(goal, exercise)
            }
            SeedProgramDay(
                name = plan.name,
                dayOfWeek = days.getOrNull(index) ?: (index + 1),
                items = items,
            )
        }

        return SeedProgram(
            id = "generated",
            name = "Сгенерированная · ${goal.label}",
            description = "Составлена под доступное оборудование и ${seedDays.size} дн. в неделю.",
            days = seedDays,
        )
    }

    private fun item(goal: TrainingGoal, exercise: PlanExercise): SeedProgramItem {
        if (exercise.isTimed) {
            return SeedProgramItem(
                exerciseName = exercise.name,
                sets = 3,
                repMin = exercise.repMin,
                repMax = exercise.repMax,
                note = "Время в секундах",
            )
        }
        val (sets, repMin, repMax) = when (goal) {
            TrainingGoal.STRENGTH -> Triple(4, 3, 5)
            TrainingGoal.HYPERTROPHY -> Triple(3, 8, 12)
            TrainingGoal.GENERAL -> Triple(3, 10, 12)
        }
        return SeedProgramItem(exercise.name, sets, repMin, repMax)
    }

    private fun splitFor(dayCount: Int): List<DayPlan> {
        val push = listOf(MuscleGroup.CHEST, MuscleGroup.SHOULDERS, MuscleGroup.ARMS)
        val pull = listOf(MuscleGroup.BACK, MuscleGroup.ARMS)
        val legs = listOf(MuscleGroup.LEGS, MuscleGroup.CALVES, MuscleGroup.CORE)
        val upper = listOf(MuscleGroup.CHEST, MuscleGroup.BACK, MuscleGroup.SHOULDERS, MuscleGroup.ARMS)
        val lower = listOf(MuscleGroup.LEGS, MuscleGroup.CALVES, MuscleGroup.CORE)
        val full = listOf(MuscleGroup.LEGS, MuscleGroup.CHEST, MuscleGroup.BACK, MuscleGroup.SHOULDERS, MuscleGroup.CORE)

        return when {
            dayCount <= 3 -> List(dayCount.coerceAtLeast(1)) { index ->
                DayPlan("Всё тело ${('A' + index)}", full)
            }
            dayCount == 4 -> listOf(
                DayPlan("Верх A", upper),
                DayPlan("Низ A", lower),
                DayPlan("Верх B", upper),
                DayPlan("Низ B", lower),
            )
            dayCount == 5 -> listOf(
                DayPlan("Push", push),
                DayPlan("Pull", pull),
                DayPlan("Legs", legs),
                DayPlan("Верх", upper),
                DayPlan("Низ", lower),
            )
            else -> listOf(
                DayPlan("Push A", push),
                DayPlan("Pull A", pull),
                DayPlan("Legs A", legs),
                DayPlan("Push B", push),
                DayPlan("Pull B", pull),
                DayPlan("Legs B", legs),
                DayPlan("Всё тело", full),
            ).take(dayCount)
        }
    }
}
