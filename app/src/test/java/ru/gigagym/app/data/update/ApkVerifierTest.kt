package ru.gigagym.app.data.update

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class ApkVerifierTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `computes SHA-256 of a file`() {
        val file = tempFolder.newFile("payload.bin")
        file.writeText("abc")

        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            sha256Hex(file),
        )
    }

    @Test
    fun `matches digest with or without prefix and skips when absent`() {
        val digest = "ABC123"

        assertTrue(isDigestMatch("sha256:abc123", digest))
        assertTrue(isDigestMatch("abc123", digest))
        assertTrue(isDigestMatch("SHA256:ABC123", "abc123"))
        assertTrue(isDigestMatch(null, digest))
        assertFalse(isDigestMatch("sha256:deadbeef", digest))
        assertFalse(isDigestMatch("sha512:abc123", digest))
    }

    @Test
    fun `verifier rejects a missing file`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val verifier = AndroidApkVerifier(context)
        val release = ReleaseInfo(
            versionName = "1.1",
            tag = "v1.1",
            pageUrl = "https://github.com/Nezerkill/GigaGym/releases/tag/v1.1",
            apkUrl = "https://github.com/Nezerkill/GigaGym/releases/download/v1.1/GigaGym-1.1.apk",
            apkName = "GigaGym-1.1.apk",
            apkSize = 100L,
        )

        val result = verifier.verify(File(tempFolder.root, "missing.apk"), release)

        assertEquals(ApkVerification.Invalid("Не удалось проверить APK"), result)
    }

    @Test
    fun `installer rejects non-GitHub release pages`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val installer = AndroidApkInstaller(context)

        assertFalse(installer.openReleasePage("https://evil.example/update"))
        assertFalse(installer.openReleasePage("http://github.com/Nezerkill/GigaGym"))
        assertFalse(installer.openReleasePage("file:///data/local/tmp/x"))
    }

}
