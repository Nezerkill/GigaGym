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
}
