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
class UrlConnectionHttpTransport : HttpTextTransport {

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

    private fun openConnection(url: String, headers: Map<String, String>): HttpURLConnection {
        val parsed = URI(url).toURL()
        require(parsed.protocol == "https") { "Разрешён только HTTPS" }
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
