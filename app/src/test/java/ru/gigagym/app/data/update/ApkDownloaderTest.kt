package ru.gigagym.app.data.update

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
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

        assertTrue(isAllowedGitHubUrl("https://github.com:443/a.apk"))

        assertFalse(isAllowedGitHubUrl("http://github.com/a.apk"))
        assertFalse(isAllowedGitHubUrl("https://evil.example/a.apk"))
        assertFalse(isAllowedGitHubUrl("https://github.com.evil.example/a.apk"))
        assertFalse(isAllowedGitHubUrl("https://notgithub.com/a.apk"))
        assertFalse(isAllowedGitHubUrl("https://github.com@evil.example/a.apk"))
        assertFalse(isAllowedGitHubUrl("https://github.com./a.apk"))
        assertFalse(isAllowedGitHubUrl("//evil.example/a.apk"))
        assertFalse(isAllowedGitHubUrl("ftp://github.com/a.apk"))
        assertFalse(isAllowedGitHubUrl("not a url"))
    }

    @Test
    fun `resolves absolute, relative and protocol-relative redirects`() {
        val current = "https://github.com/Nezerkill/GigaGym/releases/download/v1.1/a.apk"

        assertEquals(
            "https://objects.githubusercontent.com/asset",
            resolveRedirect(current, "https://objects.githubusercontent.com/asset"),
        )
        assertEquals(
            "https://github.com/releases/download/v1.1/b.apk",
            resolveRedirect(current, "/releases/download/v1.1/b.apk"),
        )
        assertEquals(
            "https://objects.githubusercontent.com/x",
            resolveRedirect(current, "//objects.githubusercontent.com/x"),
        )
        assertEquals(null, resolveRedirect(current, "http://[broken"))
    }

    @Test
    fun `copy rejects a body larger than the limit without writing past it`() = runTest {
        val output = ByteArrayOutputStream()
        val error = runCatching {
            copyWithLimit(ChunkedInputStream(1000), output, maxBytes = 250, totalBytes = null) { _, _ -> }
        }.exceptionOrNull()

        assertTrue(error is IOException)
        assertTrue("written=${output.size()}", output.size() <= 250)
    }

    @Test
    fun `copy rejects truncated and empty bodies`() = runTest {
        val truncated = runCatching {
            copyWithLimit(ByteArrayInputStream(ByteArray(4)), ByteArrayOutputStream(), 100, 10) { _, _ -> }
        }.exceptionOrNull()
        val empty = runCatching {
            copyWithLimit(ByteArrayInputStream(ByteArray(0)), ByteArrayOutputStream(), 100, null) { _, _ -> }
        }.exceptionOrNull()

        assertTrue(truncated is IOException)
        assertTrue(empty is IOException)
    }

    @Test
    fun `copy writes all bytes and reports the final size`() = runTest {
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<Pair<Long, Long?>>()

        val copied = copyWithLimit(
            ByteArrayInputStream("abcd".toByteArray()),
            output,
            maxBytes = 100,
            totalBytes = 4,
            onProgress = { bytes, total -> progress += bytes to total },
        )

        assertEquals(4L, copied)
        assertEquals("abcd", output.toString("UTF-8"))
        assertEquals(listOf(4L to 4L), progress)
    }

    @Test
    fun `copy stops after cancellation`() = runTest {
        val output = ByteArrayOutputStream()
        var job: Job? = null
        job = launch {
            copyWithLimit(ChunkedInputStream(1000), output, 1000, 1000) { _, _ -> job?.cancel() }
        }
        advanceUntilIdle()
        job.join()

        assertTrue("copied=${output.size()}", output.size() in 1 until 1000)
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

    private class ChunkedInputStream(private val size: Int) : InputStream() {
        private var position = 0

        override fun read(): Int = if (position < size) {
            position++
            0
        } else {
            -1
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= size) return -1
            val count = minOf(CHUNK, size - position, length)
            position += count
            return count
        }

        private companion object {
            const val CHUNK = 100
        }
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
