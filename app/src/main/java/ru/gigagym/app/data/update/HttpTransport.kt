package ru.gigagym.app.data.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val CONNECT_TIMEOUT_MS = 10_000
private const val READ_TIMEOUT_MS = 20_000
private const val MAX_JSON_BYTES = 2L * 1024 * 1024
private const val MAX_REDIRECTS = 5
private const val PROGRESS_INTERVAL_NANOS = 100_000_000L

/** Хосты, с которых GitHub отдаёт страницы релизов и файлы ассетов. */
private val ALLOWED_GITHUB_HOSTS = setOf(
    "github.com",
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
    "codeload.github.com",
)

/** Проверяет, что адрес безопасен для загрузки APK: только HTTPS и известные хосты GitHub. */
internal fun isAllowedGitHubUrl(url: String): Boolean = runCatching {
    val uri = URI(url)
    uri.scheme.equals("https", ignoreCase = true) &&
        uri.host?.lowercase() in ALLOWED_GITHUB_HOSTS
}.getOrDefault(false)

/** Чтение текстового ответа по HTTPS. [maxBytes] ограничивает размер тела ответа. */
interface HttpTextTransport {
    suspend fun getText(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Long = MAX_JSON_BYTES,
    ): String
}

/**
 * Загрузка файла по HTTPS. Объявлен здесь, реализуется вместе с загрузчиком APK.
 * [onProgress] получает скачанные байты и общий размер, если сервер его сообщил.
 */
interface HttpDownloadTransport {
    suspend fun download(
        url: String,
        destination: File,
        maxBytes: Long = 200L * 1024 * 1024,
        onProgress: (Long, Long?) -> Unit,
    )
}

/** Неуспешный HTTP-статус ответа. */
class HttpStatusException(val code: Int) : IOException("HTTP $code")

/** Простая реализация HTTP-запросов через [HttpURLConnection]: только HTTPS и без токена. */
class UrlConnectionHttpTransport : HttpTextTransport, HttpDownloadTransport {

    override suspend fun getText(
        url: String,
        headers: Map<String, String>,
        maxBytes: Long,
    ): String = withContext(Dispatchers.IO) {
        val connection = openConnection(url, headers)
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw HttpStatusException(code)
            readBody(connection, maxBytes)
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun download(
        url: String,
        destination: File,
        maxBytes: Long,
        onProgress: (Long, Long?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        require(isAllowedGitHubUrl(url)) { "Недопустимый адрес загрузки" }
        destination.parentFile?.mkdirs()
        val part = File(destination.parentFile, "${destination.name}.part")
        part.delete()
        var connection: HttpURLConnection? = null
        try {
            connection = openFollowingRedirects(url)
            val code = connection.responseCode
            if (code !in 200..299) throw HttpStatusException(code)

            val total = connection.contentLengthLong.takeIf { it > 0L }
            if (total != null && total > maxBytes) {
                throw IOException("Файл превышает допустимый размер")
            }

            var downloaded = 0L
            var lastPercent = -1
            var lastReportNanos = 0L
            part.outputStream().use { output ->
                connection.inputStream.use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (downloaded + read > maxBytes) {
                            throw IOException("Файл превышает допустимый размер")
                        }
                        output.write(buffer, 0, read)
                        downloaded += read

                        val percent = total?.let { (downloaded * 100 / it).toInt() } ?: -1
                        val now = System.nanoTime()
                        val percentChanged = percent >= 0 && percent != lastPercent
                        val timeElapsed = lastReportNanos == 0L ||
                            now - lastReportNanos >= PROGRESS_INTERVAL_NANOS
                        if (percentChanged || timeElapsed) {
                            lastPercent = percent
                            lastReportNanos = now
                            onProgress(downloaded, total)
                        }
                    }
                }
            }
            onProgress(downloaded, total)

            if (!part.renameTo(destination)) {
                part.copyTo(destination, overwrite = true)
                part.delete()
            }
        } finally {
            connection?.disconnect()
            if (part.exists()) part.delete()
        }
    }

    /**
     * Открывает соединение, вручную проходя редиректы: каждый следующий адрес
     * снова проверяется на HTTPS и допустимый хост GitHub.
     */
    private fun openFollowingRedirects(url: String): HttpURLConnection {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            require(isAllowedGitHubUrl(current)) { "Недопустимый адрес загрузки" }
            val connection = openConnection(current, emptyMap())
            connection.instanceFollowRedirects = false
            val code = connection.responseCode
            if (code !in 300..399) return connection
            val location = connection.getHeaderField("Location")
                ?: throw IOException("Редирект без адреса")
            connection.disconnect()
            current = URI(current).resolve(location).toString()
        }
        throw IOException("Слишком много редиректов")
    }

    private fun openConnection(url: String, headers: Map<String, String>): HttpURLConnection {
        val parsed = URI(url).toURL()
        require(parsed.protocol.equals("https", ignoreCase = true)) { "Разрешён только HTTPS" }
        val connection = parsed.openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        DEFAULT_HEADERS.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        return connection
    }

    private fun readBody(connection: HttpURLConnection, maxBytes: Long): String {
        if (connection.contentLengthLong > maxBytes) {
            throw IOException("Ответ превышает допустимый размер")
        }
        val buffer = ByteArray(BUFFER_SIZE)
        val output = ByteArrayOutputStream()
        connection.inputStream.use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (output.size() + read > maxBytes) {
                    throw IOException("Ответ превышает допустимый размер")
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private companion object {
        const val BUFFER_SIZE = 8 * 1024

        val DEFAULT_HEADERS = mapOf(
            "Accept" to "application/vnd.github+json",
            "X-GitHub-Api-Version" to "2022-11-28",
            "User-Agent" to "GigaGym",
        )
    }
}
