package ru.gigagym.app.data.media

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.seed.ExerciseSeed
import java.io.File

class ExerciseMediaTest {

    @Test
    fun `every catalog exercise has both bundled photos`() {
        ExerciseSeed.all.forEach { seed ->
            val start = requireNotNull(ExerciseMedia.defaultStart(seed.name)) {
                "Нет стартового фото: ${seed.name}"
            }
            val finish = requireNotNull(ExerciseMedia.defaultFinish(seed.name)) {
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

    private fun assetFile(path: String): File =
        File("src/main/assets/exercises/" + path.removePrefix("asset:exercises/"))
}
