package ru.gigagym.app.data.update

import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkDownloaderTest {

    private val release = ReleaseInfo(
        versionName = "1.1",
        tag = "v1.1",
        pageUrl = "https://github.com/Nezerkill/GigaGym/releases/tag/v1.1",
        apkUrl = "https://github.com/Nezerkill/GigaGym/releases/download/v1.1/GigaGym-1.1.apk",
        apkName = "GigaGym-1.1.apk",
        apkSize = 100L,
        apkDigest = "sha256:abc",
    )

    @Test
    fun `allows only HTTPS URLs on GitHub hosts`() {
        assertTrue(isAllowedGitHubUrl("https://github.com/Nezerkill/GigaGym/releases/download/v1.1/a.apk"))
        assertTrue(isAllowedGitHubUrl("https://objects.githubusercontent.com/some/path?token=1"))
        assertTrue(isAllowedGitHubUrl("https://release-assets.githubusercontent.com/asset"))
        assertTrue(isAllowedGitHubUrl("https://codeload.github.com/Nezerkill/GigaGym/zip/refs/tags/v1.1"))
        assertTrue(isAllowedGitHubUrl("HTTPS://GITHUB.COM/a.apk"))

        assertFalse(isAllowedGitHubUrl("http://github.com/a.apk"))
        assertFalse(isAllowedGitHubUrl("https://evil.example/a.apk"))
        assertFalse(isAllowedGitHubUrl("https://github.com.evil.example/a.apk"))
        assertFalse(isAllowedGitHubUrl("https://notgithub.com/a.apk"))
        assertFalse(isAllowedGitHubUrl("ftp://github.com/a.apk"))
        assertFalse(isAllowedGitHubUrl("not a url"))
    }

    @Test
    fun `delegates release URL and destination to the transport`() = runTest {
        val transport = RecordingTransport()
        val destination = File("unused/GigaGym-1.1.apk")

        HttpApkDownloader(transport).download(release, destination) { _, _ -> }

        assertEquals(release.apkUrl, transport.url)
        assertEquals(destination, transport.destination)
        assertEquals(200L * 1024 * 1024, transport.maxBytes)
    }

    @Test
    fun `forwards download progress`() = runTest {
        val transport = RecordingTransport()
        val progress = mutableListOf<Pair<Long, Long?>>()

        HttpApkDownloader(transport).download(release, File("unused/GigaGym-1.1.apk")) { bytes, total ->
            progress += bytes to total
        }

        assertEquals(listOf(50L to 100L, 100L to 100L), progress)
    }

    private class RecordingTransport : HttpDownloadTransport {
        var url: String? = null
        var destination: File? = null
        var maxBytes: Long? = null

        override suspend fun download(
            url: String,
            destination: File,
            maxBytes: Long,
            onProgress: (Long, Long?) -> Unit,
        ) {
            this.url = url
            this.destination = destination
            this.maxBytes = maxBytes
            onProgress(50L, 100L)
            onProgress(100L, 100L)
        }
    }
}
