package ru.gigagym.app.data.update

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

private class FakeTransport(
    private val body: String = "",
    private val status: Int = 200,
) : HttpTextTransport {
    override suspend fun getText(
        url: String,
        headers: Map<String, String>,
        maxBytes: Long,
    ): String {
        if (status !in 200..299) throw HttpStatusException(status)
        return body
    }
}

private val FIXTURE = """
    {
      "tag_name": "v1.1.0",
      "html_url": "https://github.com/Nezerkill/GigaGym/releases/tag/v1.1.0",
      "assets": [
        {
          "name": "notes.txt",
          "browser_download_url": "https://example.com/notes.txt",
          "size": 10
        },
        {
          "name": "GigaGym-1.1.0.apk",
          "browser_download_url": "https://example.com/GigaGym-1.1.0.apk",
          "size": 12345,
          "digest": "sha256:abc"
        }
      ]
    }
""".trimIndent()

private val FIXTURE_WITHOUT_APK = """
    {
      "tag_name": "v1.1.0",
      "html_url": "https://github.com/Nezerkill/GigaGym/releases/tag/v1.1.0",
      "assets": [
        {
          "name": "GigaGym-1.1.0.apk.sha256",
          "browser_download_url": "https://example.com/GigaGym-1.1.0.apk.sha256",
          "size": 64
        }
      ]
    }
""".trimIndent()

class GitHubReleaseSourceTest {

    @Test
    fun `reads latest release and chooses the apk asset`() = runTest {
        val release = GitHubReleaseSource(FakeTransport(FIXTURE)).latest()

        assertEquals("v1.1.0", release!!.tag)
        assertEquals("1.1.0", release.versionName)
        assertEquals("GigaGym-1.1.0.apk", release.apkName)
        assertEquals("https://example.com/GigaGym-1.1.0.apk", release.apkUrl)
        assertEquals("https://github.com/Nezerkill/GigaGym/releases/tag/v1.1.0", release.pageUrl)
        assertEquals(12345L, release.apkSize)
        assertEquals("sha256:abc", release.apkDigest)
    }

    @Test
    fun `no releases returns null`() = runTest {
        assertNull(GitHubReleaseSource(FakeTransport(status = 404)).latest())
    }

    @Test
    fun `release without apk fails with Russian message`() = runTest {
        val error = runCatching {
            GitHubReleaseSource(FakeTransport(FIXTURE_WITHOUT_APK)).latest()
        }.exceptionOrNull()

        assertEquals("В релизе нет APK", error!!.message)
    }

    @Test
    fun `rate limit maps to a clear message`() = runTest {
        val error = runCatching {
            GitHubReleaseSource(FakeTransport(status = 403)).latest()
        }.exceptionOrNull()

        assertEquals("GitHub временно ограничил проверку обновлений, попробуй позже", error!!.message)
    }

    @Test
    fun `too many requests also maps to the rate limit message`() = runTest {
        val error = runCatching {
            GitHubReleaseSource(FakeTransport(status = 429)).latest()
        }.exceptionOrNull()

        assertEquals("GitHub временно ограничил проверку обновлений, попробуй позже", error!!.message)
    }

    @Test
    fun `invalid json maps to the generic message`() = runTest {
        val error = runCatching {
            GitHubReleaseSource(FakeTransport("not json")).latest()
        }.exceptionOrNull()

        assertEquals("Не удалось проверить обновления", error!!.message)
    }

    @Test
    fun `other non-2xx status maps to the generic message`() = runTest {
        val error = runCatching {
            GitHubReleaseSource(FakeTransport(status = 500)).latest()
        }.exceptionOrNull()

        assertEquals("Не удалось проверить обновления", error!!.message)
    }

    @Test
    fun `invalid tag maps to the generic message`() = runTest {
        val error = runCatching {
            GitHubReleaseSource(FakeTransport(FIXTURE.replace("\"v1.1.0\"", "\"v1.1-beta\""))).latest()
        }.exceptionOrNull()

        assertEquals("Не удалось проверить обновления", error!!.message)
    }

    @Test
    fun `apk suffix is matched ignoring case and digest is optional`() = runTest {
        val json = """
            {
              "tag_name": "v2.0",
              "html_url": "https://example.com/v2.0",
              "assets": [
                {
                  "name": "GigaGym-2.0.APK",
                  "browser_download_url": "https://example.com/GigaGym-2.0.APK",
                  "size": 99
                }
              ]
            }
        """.trimIndent()

        val release = GitHubReleaseSource(FakeTransport(json)).latest()

        assertEquals("2.0", release!!.versionName)
        assertEquals("GigaGym-2.0.APK", release.apkName)
        assertNull(release.apkDigest)
    }
}
