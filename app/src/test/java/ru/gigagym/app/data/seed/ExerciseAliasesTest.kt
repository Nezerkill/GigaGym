package ru.gigagym.app.data.seed

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.ui.library.filterExercises

class ExerciseAliasesTest {

    @Test
    fun `каждое из 350 упражнений каталога имеет минимум два непустых синонима без лишних ключей`() {
        val seedNames = ExerciseSeed.all.map { it.name }.toSet()
        val missing = seedNames - ExerciseAliases.keys
        val extra = ExerciseAliases.keys - seedNames
        assertEquals("Не должно быть упражнений без синонимов: $missing", emptySet<String>(), missing)
        assertEquals("Не должно быть синонимов для несуществующих упражнений: $extra", emptySet<String>(), extra)

        ExerciseSeed.all.forEach { exercise ->
            val aliases = ExerciseAliases.aliasesOf(exercise.name)
            assertTrue(
                "У «${exercise.name}» должно быть >= 2 синонимов, получено ${aliases.size}",
                aliases.size >= 2,
            )
            assertTrue(
                "У «${exercise.name}» не должно быть пустых синонимов",
                aliases.all { it.isNotBlank() },
            )
            val normalizedName = ExerciseAliases.normalize(exercise.name)
            assertFalse(
                "Синоним «${exercise.name}» не должен дублировать основное название",
                aliases.any { ExerciseAliases.normalize(it) == normalizedName },
            )
        }
    }

    @Test
    fun `поиск находит упражнения по зальным названиям, альтернативам и английским терминам`() {
        assertTrue(ExerciseAliases.matches("Скручивания на блоке", "молитва"))
        assertTrue(ExerciseAliases.matches("Скручивания на блоке", "сгибания на блоке на пресс"))
        assertTrue(ExerciseAliases.matches("Скручивания на блоке", "cable crunch"))
        assertTrue(ExerciseAliases.matches("Скручивания на блоке стоя", "молитва стоя"))
        assertTrue(ExerciseAliases.matches("Сведение рук в тренажёре «бабочка»", "пек дек"))
        assertTrue(ExerciseAliases.matches("Тяга блока к лицу", "фейспул"))
        assertTrue(ExerciseAliases.matches("Тяга блока к лицу", "face pull"))
        assertTrue(ExerciseAliases.matches("Румынская тяга со штангой", "румынка"))
        assertTrue(ExerciseAliases.matches("Румынская тяга со штангой", "рдл"))
        assertTrue(ExerciseAliases.matches("Французский жим", "черепокрушитель"))
        assertTrue(ExerciseAliases.matches("Жим штанги стоя", "армейский жим"))
        assertTrue(ExerciseAliases.matches("Отжимания на брусьях", "брусья"))
        assertFalse(ExerciseAliases.matches("Планка", "молитва"))
    }

    @Test
    fun `нормализация игнорирует ё-е, регистр, кавычки и порядок слов`() {
        assertTrue(ExerciseAliases.matches("Бёрпи с отжиманием", "берпи"))
        assertTrue(ExerciseAliases.matches("Жим лёжа со штангой", "жим лежа"))
        assertTrue(ExerciseAliases.matches("Скручивания на блоке", "пресс блок сгибания"))
        assertTrue(ExerciseAliases.matches("Отжимания «алмаз»", "алмазные отжимания"))
    }

    @Test
    fun `подпись ставит совпавший синоним первым и filterExercises ищет по синонимам`() {
        assertEquals("Молитва", ExerciseAliases.matchedAlias("Скручивания на блоке", "молитва"))
        assertNull(ExerciseAliases.matchedAlias("Скручивания на блоке", "скручивания"))
        val sub = ExerciseAliases.subtitle("Скручивания на блоке", "cable")
        assertNotNull(sub)
        assertTrue(sub!!.startsWith("Cable crunch"))

        val list = listOf(
            ExerciseEntity(
                id = 1,
                name = "Скручивания на блоке",
                muscleGroup = MuscleGroup.CORE,
                equipment = Equipment.CABLE,
                weightStepKg = 2.5,
                repMin = 12,
                repMax = 20,
                restSeconds = 60,
                instructions = "",
            ),
            ExerciseEntity(
                id = 2,
                name = "Жим лёжа со штангой",
                muscleGroup = MuscleGroup.CHEST,
                equipment = Equipment.BARBELL,
                weightStepKg = 2.5,
                repMin = 6,
                repMax = 10,
                restSeconds = 120,
                instructions = "",
            ),
        )
        val found = filterExercises(list, query = "молитва", muscle = null, equipment = null, showArchived = false)
        assertEquals(listOf("Скручивания на блоке"), found.map { it.name })
    }
}
