package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup

class PlanGeneratorTest {

    private val catalog: List<PlanExercise> = MuscleGroup.entries.flatMap { group ->
        (1..3).map { index ->
            PlanExercise("${group.name} $index", group, Equipment.DUMBBELL)
        }
    }

    @Test
    fun `один день программы на каждый выбранный день`() {
        val program = PlanGenerator.generate(
            trainingDays = listOf(1, 3, 5),
            available = Equipment.entries.toSet(),
            goal = TrainingGoal.HYPERTROPHY,
            catalog = catalog,
        )

        assertEquals(3, program.days.size)
        assertTrue(program.days.all { it.items.isNotEmpty() })
    }

    @Test
    fun `в дне нет повторяющихся упражнений`() {
        val program = PlanGenerator.generate(
            trainingDays = listOf(1, 2, 3, 4),
            available = Equipment.entries.toSet(),
            goal = TrainingGoal.GENERAL,
            catalog = catalog,
        )

        program.days.forEach { day ->
            val names = day.items.map { it.exerciseName }
            assertEquals(names.size, names.toSet().size)
        }
    }

    @Test
    fun `использует только доступное оборудование`() {
        val mixed = catalog + MuscleGroup.entries.map {
            PlanExercise("${it.name} штанга", it, Equipment.BARBELL)
        }
        val program = PlanGenerator.generate(
            trainingDays = listOf(1, 2, 3),
            available = setOf(Equipment.BARBELL),
            goal = TrainingGoal.STRENGTH,
            catalog = mixed,
        )

        val byName = mixed.associateBy { it.name }
        program.days.flatMap { it.items }.forEach { item ->
            val equipment = byName.getValue(item.exerciseName).equipment
            assertTrue(equipment == Equipment.BARBELL || equipment == Equipment.BODYWEIGHT)
        }
    }

    @Test
    fun `цель задаёт подходы и повторы`() {
        val strength = PlanGenerator.generate(listOf(1), Equipment.entries.toSet(), TrainingGoal.STRENGTH, catalog)
        val hypertrophy = PlanGenerator.generate(listOf(1), Equipment.entries.toSet(), TrainingGoal.HYPERTROPHY, catalog)

        val strengthItem = strength.days.single().items.first()
        val hypertrophyItem = hypertrophy.days.single().items.first()
        assertEquals(4, strengthItem.sets)
        assertEquals(3, strengthItem.repMin)
        assertEquals(5, strengthItem.repMax)
        assertEquals(3, hypertrophyItem.sets)
        assertEquals(8, hypertrophyItem.repMin)
        assertEquals(12, hypertrophyItem.repMax)
    }

    @Test
    fun `пустой каталог даёт пустые дни без падения`() {
        val program = PlanGenerator.generate(
            trainingDays = listOf(1, 2, 3),
            available = emptySet(),
            goal = TrainingGoal.GENERAL,
            catalog = emptyList(),
        )

        assertEquals(3, program.days.size)
        assertTrue(program.days.all { it.items.isEmpty() })
    }
}
