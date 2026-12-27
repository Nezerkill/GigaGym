package ru.gigagym.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.gigagym.app.data.seed.ExerciseSeed
import java.io.File

class Technique3dCatalogTest {

    private fun assetsDir(): File {
        val candidates = listOf(
            File("src/main/assets"),
            File("app/src/main/assets"),
        )
        return candidates.first { it.isDirectory }
    }

    @Test
    fun `all 50 core seed exercises have 3d technique specs`() {
        assertEquals(50, Technique3dCatalog.entries.size)
        val core50 = ExerciseSeed.all.take(50)
        assertEquals(50, core50.size)

        val missing = core50.filter { Technique3dCatalog.specFor(it.name) == null }.map { it.name }
        assertTrue("Missing 3D specs for core exercises: $missing", missing.isEmpty())
    }

    @Test
    fun `catalog slugs match exercises js definitions 1-to-1`() {
        val assets = assetsDir()
        val dir = File(assets, "technique3d")
        assertTrue("three.min.js missing", File(dir, "three.min.js").length() > 100_000)
        assertTrue("viewer.html missing", File(dir, "viewer.html").length() > 200)
        assertTrue("engine.js missing", File(dir, "engine.js").length() > 2_000)
        assertTrue("mistakes.js missing", File(dir, "mistakes.js").length() > 2_000)
        assertTrue("three-LICENSE.txt missing", File(assets, "licenses/three-LICENSE.txt").length() > 200)

        val jsSource = File(dir, "exercises.js").readText(Charsets.UTF_8)
        val jsSlugs = Regex("""EX\.([a-z0-9_]+)\s*=""").findAll(jsSource).map { it.groupValues[1] }.toSet()
        val catalogSlugs = Technique3dCatalog.entries.values.map { it.slug }.toSet()

        assertEquals(50, jsSlugs.size)
        assertEquals("Catalog and exercises.js slugs diverged", jsSlugs, catalogSlugs)

        val mistakesJs = File(dir, "mistakes.js").readText(Charsets.UTF_8)
        Technique3dCatalog.entries.values.forEach { spec ->
            assertTrue("Expected at least 2 mistakes for ${spec.slug}", spec.mistakes.size >= 2)
            assertTrue("Slug ${spec.slug} missing from mistakes.js", mistakesJs.contains("${spec.slug}:"))
            spec.mistakes.forEach { mistake ->
                assertTrue(
                    "Mistake id '${mistake.id}' missing from mistakes.js",
                    mistakesJs.contains("\"${mistake.id}\""),
                )
            }
        }
    }

    @Test
    fun `normalized lookup handles yo and spacing and every muscle has russian label`() {
        assertNotNull(Technique3dCatalog.specFor("жим лежа со штангой"))
        assertNotNull(Technique3dCatalog.specFor("  Скручивания   на блоке "))

        Technique3dCatalog.entries.values.forEach { spec ->
            assertTrue("Empty primary muscles for ${spec.slug}", spec.primaryMuscles.isNotEmpty())
            (spec.primaryMuscles + spec.secondaryMuscles).forEach { muscle ->
                val label = Technique3dCatalog.muscleLabel(muscle)
                assertNotEquals("Missing Russian label for muscle '$muscle'", muscle, label)
            }
        }
    }
}
