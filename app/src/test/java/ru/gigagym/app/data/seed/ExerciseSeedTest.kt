package ru.gigagym.app.data.seed

import org.junit.Assert.assertTrue
import org.junit.Test

class ExerciseSeedTest {

    @Test
    fun `переноски в каталоге изначально поддерживают расстояние`() {
        val carries = ExerciseSeed.all.filter {
            it.name in setOf("Прогулка фермера", "Переноска груза у груди")
        }

        assertTrue(carries.size == 2)
        assertTrue(carries.all { it.isTimed && it.distanceCapable })
    }

    @Test
    fun `досеиваются только отсутствующие упражнения`() {
        val existing = ExerciseSeed.all.take(3).map { it.name }.toSet()

        val missing = ExerciseSeed.missing(existing)

        assertTrue(missing.size == ExerciseSeed.all.size - 3)
        assertTrue(ExerciseSeed.missing(ExerciseSeed.all.map { it.name }.toSet()).isEmpty())
        assertTrue(missing.none { it.name in existing })
    }

    @Test
    fun `каталог содержит 350+ уникальных упражнений и покрывает программы`() {
        val names = ExerciseSeed.all.map { it.name }
        val nameSet = names.toSet()

        assertTrue("в каталоге ${names.size} упражнений", names.size >= 350)
        assertTrue("дубли имён: ${names.size - nameSet.size}", names.size == nameSet.size)
        assertTrue(ExerciseSeed.all.all { it.repMax >= it.repMin && it.repMin > 0 })
        assertTrue(ExerciseSeed.all.all { it.instructions.isNotBlank() })
        ProgramSeed.all.forEach { program ->
            program.days.flatMap { it.items }.forEach { item ->
                assertTrue("отсутствует ${item.exerciseName}", item.exerciseName in nameSet)
            }
        }
    }
}
