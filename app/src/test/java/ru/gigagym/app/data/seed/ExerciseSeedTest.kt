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
    fun `каталог содержит сто уникальных упражнений`() {
        val names = ExerciseSeed.all.map { it.name }

        assertTrue("в каталоге ${names.size} упражнений", names.size >= 100)
        assertTrue("дубли имён: ${names.size - names.toSet().size}", names.size == names.toSet().size)
        assertTrue(ExerciseSeed.all.all { it.repMax >= it.repMin && it.repMin > 0 })
        assertTrue(ExerciseSeed.all.all { it.instructions.isNotBlank() })
    }
}
