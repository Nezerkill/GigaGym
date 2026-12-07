package ru.gigagym.app.ui.today

import android.graphics.Bitmap
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.gigagym.app.data.model.MuscleGroup

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MuscleBodyPathsTest {

    @Test
    fun frontCoversAllSevenGroups() {
        assertEquals(
            MuscleGroup.entries.toSet(),
            MuscleBodyPaths.groups(BodySide.FRONT).toSet(),
        )
    }

    @Test
    fun backCoversOnlyGroupsVisibleFromBehind() {
        assertEquals(
            setOf(
                MuscleGroup.LEGS,
                MuscleGroup.CALVES,
                MuscleGroup.BACK,
                MuscleGroup.SHOULDERS,
                MuscleGroup.ARMS,
            ),
            MuscleBodyPaths.groups(BodySide.BACK).toSet(),
        )
    }

    @Test
    fun everyPathParsesAndStaysInsideViewBox() {
        BodySide.entries.forEach { side ->
            val originX = MuscleBodyPaths.originX(side)
            val parts = MuscleBodyPaths.parts(side)
            assertTrue("$side: no parts", parts.isNotEmpty())
            parts.forEach { part ->
                assertTrue("$side/${part.slug}: no paths", part.paths.isNotEmpty())
                part.paths.forEach { data ->
                    val path = PathParser().parsePathString(data).toPath()
                    val bounds = path.getBounds()
                    assertTrue("$side/${part.slug}: empty bounds", bounds.width > 0f)
                    assertTrue("$side/${part.slug}: empty bounds", bounds.height > 0f)
                    assertTrue(
                        "$side/${part.slug}: left ${bounds.left - originX}",
                        bounds.left - originX >= -2f,
                    )
                    assertTrue(
                        "$side/${part.slug}: top ${bounds.top}",
                        bounds.top - MuscleBodyPaths.ORIGIN_Y >= -2f,
                    )
                    assertTrue(
                        "$side/${part.slug}: right ${bounds.right - originX}",
                        bounds.right - originX <= MuscleBodyPaths.VIEW_WIDTH + 2f,
                    )
                    assertTrue(
                        "$side/${part.slug}: bottom ${bounds.bottom}",
                        bounds.bottom - MuscleBodyPaths.ORIGIN_Y <= MuscleBodyPaths.VIEW_HEIGHT + 2f,
                    )
                }
            }
        }
    }

    @Test
    fun transformMapsViewBoxOriginToCanvasCorner() {
        val front = bodyTransform(BodySide.FRONT, 727f, 1280f)
        assertEquals(1f, front.scale, 0.0001f)
        assertEquals(0f, front.dx, 0.0001f)
        assertEquals(-MuscleBodyPaths.ORIGIN_Y, front.dy, 0.0001f)

        val back = bodyTransform(BodySide.BACK, 727f, 1280f)
        assertEquals(-718f, back.dx, 0.0001f)
        assertEquals(-MuscleBodyPaths.ORIGIN_Y, back.dy, 0.0001f)

        // Весь viewBox (включая origin) ложится ровно в холст того же размера.
        val top = MuscleBodyPaths.ORIGIN_Y * front.scale + front.dy
        val bottom = (MuscleBodyPaths.ORIGIN_Y + MuscleBodyPaths.VIEW_HEIGHT) * front.scale + front.dy
        assertEquals(0f, top, 0.001f)
        assertEquals(MuscleBodyPaths.VIEW_HEIGHT, bottom, 0.001f)
    }

    @Test
    fun hitMaskResolvesKnownBodyPoint() {
        val mask = buildHitMask(BodySide.FRONT, IntSize(1454, 2560))
        assertEquals(727, mask.width)
        assertEquals(1280, mask.height)
        // Левая грудная мышца с учётом originY: исходная точка (300, 375).
        assertEquals(MuscleGroup.CHEST, groupAt(mask, 300, 280))
        mask.recycle()
    }

    @Test
    fun neutralHeadStaysVisibleWithoutSelection() {
        val head = ParsedPart("head", null, emptyList())
        val chest = ParsedPart("chest", MuscleGroup.CHEST, emptyList())
        val parts = listOf(head, chest)

        // Без выбора видны все части, подсветки нет.
        assertEquals(parts, baseParts(parts, null))
        assertEquals(emptyList<ParsedPart>(), highlightedParts(parts, null))

        // С выбранной группой нейтральная голова остаётся, грудь уходит в подсветку.
        assertEquals(listOf(head), baseParts(parts, MuscleGroup.CHEST))
        assertEquals(listOf(chest), highlightedParts(parts, MuscleGroup.CHEST))
    }

    @Test
    fun hitMaskMapsPixelAndNearbyTapToGroup() {
        val mask = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        val code = MuscleGroup.LEGS.ordinal + 1
        mask.setPixel(16, 16, 0xFF000000.toInt() or code)

        assertEquals(MuscleGroup.LEGS, groupAt(mask, 16, 16))
        assertEquals(MuscleGroup.LEGS, groupAt(mask, 18, 18))
        assertNull(groupAt(mask, 0, 0))
        assertNull(groupAt(mask, 100, 100))
    }
}
