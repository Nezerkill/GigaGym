package ru.gigagym.app.data.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class UpdateStoreTest {

    private lateinit var context: Context
    private lateinit var store: UpdateStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = SharedPreferencesUpdateStore(context)
    }

    @Test
    fun `defaults to zero and no release`() {
        assertEquals(0L, store.lastCheckMillis())
        assertNull(store.cachedRelease())
    }

    @Test
    fun `round trips release and check time`() {
        store.saveRelease(RELEASE)
        store.saveLastCheck(123L)

        assertEquals(RELEASE, store.cachedRelease())
        assertEquals(123L, store.lastCheckMillis())
    }

    @Test
    fun `corrupt cached json is ignored`() {
        val prefs = context.getSharedPreferences("gigagym_update", Context.MODE_PRIVATE)
        prefs.edit().putString("cached_release", "{oops").commit()

        assertNull(store.cachedRelease())
    }

    @Test
    fun `clear removes only the cached release`() {
        store.saveRelease(RELEASE)
        store.saveLastCheck(123L)

        store.clearRelease()

        assertNull(store.cachedRelease())
        assertEquals(123L, store.lastCheckMillis())
    }
}

private val RELEASE = ReleaseInfo(
    versionName = "1.1.0",
    tag = "v1.1.0",
    pageUrl = "https://github.com/Nezerkill/GigaGym/releases/tag/v1.1.0",
    apkUrl = "https://example.com/GigaGym-1.1.0.apk",
    apkName = "GigaGym-1.1.0.apk",
    apkSize = 12_345L,
    apkDigest = "sha256:abc",
)
