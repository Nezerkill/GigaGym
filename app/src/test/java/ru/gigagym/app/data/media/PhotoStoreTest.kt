package ru.gigagym.app.data.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class PhotoStoreTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Test
    fun `file and delete reject paths outside the photo directory`() {
        val store = PhotoStore(context)
        val outside = File(context.filesDir, "secret.txt").apply { writeText("private") }

        assertNull(store.file(outside.absolutePath))
        store.delete(outside.absolutePath)

        assertTrue(outside.exists())
    }

    @Test
    fun `traversal out of the photo directory is rejected`() {
        val store = PhotoStore(context)
        val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
        val outside = File(context.filesDir, "settings.json").apply { writeText("private") }
        val disguised = File(photosDir, "../settings.json")

        assertNull(store.file(disguised.absolutePath))
        store.delete(disguised.absolutePath)

        assertTrue(outside.exists())
    }

    @Test
    fun `clearAll removes only files inside the photo directory`() {
        val store = PhotoStore(context)
        val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
        val inside = File(photosDir, "photo.jpg").apply { writeText("image") }
        val outside = File(context.filesDir, "settings.json").apply { writeText("private") }

        store.clearAll()

        assertFalse(inside.exists())
        assertTrue(outside.exists())
    }

    @Test
    fun `file and delete work inside the photo directory`() {
        val store = PhotoStore(context)
        val photosDir = File(context.filesDir, "photos").apply { mkdirs() }
        val inside = File(photosDir, "photo.jpg").apply { writeText("image") }

        assertEquals(inside.canonicalFile, store.file(inside.absolutePath)?.canonicalFile)

        store.delete(inside.absolutePath)

        assertFalse(inside.exists())
    }
}
