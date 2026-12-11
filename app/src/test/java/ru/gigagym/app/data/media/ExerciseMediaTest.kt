package ru.gigagym.app.data.media

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.data.seed.ExerciseSeed
import java.io.File

class ExerciseMediaTest {

    @Test
    fun `every catalog exercise has both bundled photos`() {
        ExerciseSeed.all.forEach { seed ->
            val start = requireNotNull(ExerciseMedia.defaultStart(seed.name, seed.muscleGroup)) {
                "Нет стартового фото: ${seed.name}"
            }
            val finish = requireNotNull(ExerciseMedia.defaultFinish(seed.name, seed.muscleGroup)) {
                "Нет фото рабочей фазы: ${seed.name}"
            }
            assertTrue("Нет файла $start", assetFile(start).isFile)
            assertTrue("Нет файла $finish", assetFile(finish).isFile)
        }
    }

    @Test
    fun `custom exercise has no bundled photos`() {
        assertNull(ExerciseMedia.defaultStart("Моё упражнение"))
        assertNull(ExerciseMedia.defaultFinish("Моё упражнение"))
    }

    @Test
    fun `unknown exercise falls back to its muscle group`() {
        assertNotNull(ExerciseMedia.defaultStart("Незнакомое движение", MuscleGroup.CHEST))
        assertNotNull(ExerciseMedia.defaultFinish("Незнакомое движение", MuscleGroup.CORE))
    }

    private fun assetFile(path: String): File =
        File("src/main/assets/exercises/" + path.removePrefix("asset:exercises/"))
}
