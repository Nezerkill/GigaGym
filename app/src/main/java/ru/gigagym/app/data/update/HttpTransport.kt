package ru.gigagym.app.data.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val CONNECT_TIMEOUT_MS = 10_000
private const val READ_TIMEOUT_MS = 20_000
private const val MAX_JSON_BYTES = 2L * 1024 * 1024
private const val MAX_REDIRECTS = 5
private const val BUFFER_SIZE = 8 * 1024
private const val PROGRESS_INTERVAL_NANOS = 100_000_000L

/** Хосты, с которых GitHub отдаёт страницы релизов и файлы ассетов. */
private val ALLOWED_GITHUB_HOSTS = setOf(
    "github.com",
    "objects.githubusercontent.com",
    "release-assets.githubusercontent.com",
    "codeload.github.com",
)

private val ALLOWED_TEXT_HOSTS = ALLOWED_GITHUB_HOSTS + "api.github.com"

private fun isAllowedTextUrl(url: String): Boolean = runCatching {
    val uri = URI(url)
    uri.scheme.equals("https", ignoreCase = true) &&
        uri.host?.lowercase() in ALLOWED_TEXT_HOSTS
}.getOrDefault(false)

/** Проверяет, что адрес безопасен для загрузки APK: только HTTPS и известные хосты GitHub. */
internal fun isAllowedGitHubUrl(url: String): Boolean = runCatching {
    val uri = URI(url)
    uri.scheme.equals("https", ignoreCase = true) &&
        uri.host?.lowercase() in ALLOWED_GITHUB_HOSTS
}.getOrDefault(false)

/** Разрешает `Location` относительно текущего адреса; null — адрес не разобрался. */
internal fun resolveRedirect(current: String, location: String): String? = runCatching {
    URI(current).resolve(location).toString()
}.getOrNull()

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
        val connection = openFollowingRedirects(url, headers, ::isAllowedTextUrl)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
            runCatching { connection.disconnect() }
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) throw HttpStatusException(code)
            readBody(connection, maxBytes)
        } finally {
            cancelHandle?.dispose()
            connection.disconnect()
        }
    }

    override suspend fun download(
        url: String,
        destination: File,
        maxBytes: Long,
        onProgress: (Long, Long?) -> Unit,
    ) = withContext(Dispatchers.IO) {
        if (!isAllowedGitHubUrl(url)) throw IOException("Недопустимый адрес загрузки")
        destination.parentFile?.mkdirs()
        val part = File(destination.parentFile, "${destination.name}.${UUID.randomUUID()}.part")
        part.delete()
        var connection: HttpURLConnection? = null
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion {
            runCatching { connection?.disconnect() }
        }
        try {
            connection = openFollowingRedirects(
                url = url,
                headers = mapOf("Accept-Encoding" to "identity"),
                allowed = ::isAllowedGitHubUrl,
            )
            val code = connection.responseCode
            if (code !in 200..299) throw HttpStatusException(code)

            val total = connection.contentLengthLong.takeIf { it > 0L }
            if (total != null && total > maxBytes) {
                throw IOException("Файл превышает допустимый размер")
            }

            part.outputStream().use { output ->
                connection.inputStream.use { input ->
                    copyWithLimit(input, output, maxBytes, total, onProgress)
                }
            }

            // Отмена, пришедшая на последнем чтении, не должна создать destination.
            currentCoroutineContext().ensureActive()
            if (!part.renameTo(destination)) {
                try {
                    part.copyTo(destination, overwrite = true)
                } catch (error: Throwable) {
                    destination.delete()
                    throw error
                }
                part.delete()
            }
        } finally {
            cancelHandle?.dispose()
            connection?.disconnect()
            if (part.exists()) part.delete()
        }
    }

    /**
     * Открывает соединение, вручную проходя редиректы: каждый следующий адрес
     * снова проверяется на HTTPS и допустимый хост.
     */
    private fun openFollowingRedirects(
        url: String,
        headers: Map<String, String>,
        allowed: (String) -> Boolean,
    ): HttpURLConnection {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            if (!allowed(current)) throw IOException("Недопустимый адрес загрузки")
            val connection = openConnection(current, headers)
            connection.instanceFollowRedirects = false
            val location = try {
                val code = connection.responseCode
                if (code !in 300..399) return connection
                connection.getHeaderField("Location") ?: throw IOException("Редирект без адреса")
            } catch (error: Throwable) {
                connection.disconnect()
                throw error
            }
            connection.disconnect()
            current = resolveRedirect(current, location) ?: throw IOException("Редирект без адреса")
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

    private suspend fun readBody(connection: HttpURLConnection, maxBytes: Long): String {
        if (connection.contentLengthLong > maxBytes) {
            throw IOException("Ответ превышает допустимый размер")
        }
        val output = ByteArrayOutputStream()
        connection.inputStream.use { input ->
            copyWithLimit(input, output, maxBytes, null) { _, _ -> }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    private companion object {
        val DEFAULT_HEADERS = mapOf(
            "User-Agent" to "GigaGym",
        )
    }
}

/**
 * Потоково копирует [input] в [output], не превышая [maxBytes], с проверкой
 * отмены на каждом блоке и сообщением прогресса не чаще 1% или 100 мс.
 * Бросает [IOException], если ответ пустой или короче заявленного размера.
 */
internal suspend fun copyWithLimit(
    input: InputStream,
    output: OutputStream,
    maxBytes: Long,
    totalBytes: Long?,
    onProgress: (Long, Long?) -> Unit,
): Long {
    var downloaded = 0L
    var lastPercent = -1
    var lastReportedBytes = -1L
    var lastReportNanos = 0L
    val buffer = ByteArray(BUFFER_SIZE)
    while (true) {
        currentCoroutineContext().ensureActive()
        val read = input.read(buffer)
        if (read < 0) break
        if (downloaded + read > maxBytes) {
            throw IOException("Файл превышает допустимый размер")
        }
        output.write(buffer, 0, read)
        downloaded += read

        val percent = totalBytes?.let { (downloaded * 100 / it).toInt() } ?: -1
        val now = System.nanoTime()
        val percentChanged = percent >= 0 && percent != lastPercent
        val timeElapsed = lastReportNanos == 0L || now - lastReportNanos >= PROGRESS_INTERVAL_NANOS
        if (percentChanged || timeElapsed) {
            lastPercent = percent
            lastReportedBytes = downloaded
            lastReportNanos = now
            onProgress(downloaded, totalBytes)
        }
    }
    if (downloaded == 0L) throw IOException("Загрузка прервана")
    if (totalBytes != null && downloaded != totalBytes) throw IOException("Загрузка прервана")
    if (downloaded != lastReportedBytes) onProgress(downloaded, totalBytes)
    return downloaded
}
