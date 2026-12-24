package ru.gigagym.app.data.nutrition

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlin.math.roundToInt

/** Одно блюдо или продукт из оценки Gemini. */
data class NutritionItem(
    val name: String,
    val grams: Double,
    val kcal: Int,
    val proteinG: Double,
    val fatG: Double,
    val carbsG: Double,
)

sealed interface NutritionAnalysis {
    data class Success(val items: List<NutritionItem>) : NutritionAnalysis
    data class Failure(val message: String) : NutritionAnalysis
}

/**
 * Оценка съеденного через Gemini API с ключом пользователя: приложение не
 * платит за запросы, расходуется бесплатный лимит его ключа. Без ключа
 * анализ недоступен, дневник можно вести вручную.
 */
class GeminiNutritionClient(
    private val send: suspend (url: String, apiKey: String, body: String) -> String = ::httpPost,
) {

    constructor(transport: suspend (url: String, body: String) -> String) : this(
        send = { url, _, body -> transport(url, body) },
    )

    suspend fun analyze(
        description: String,
        apiKey: String,
        imageBase64: String? = null,
        mimeType: String = "image/jpeg",
    ): NutritionAnalysis {
        val trimmedKey = apiKey.trim()
        if (trimmedKey.isBlank()) return NutritionAnalysis.Failure("Добавь ключ Gemini API в настройках")
        if (description.isBlank() && imageBase64 == null) {
            return NutritionAnalysis.Failure("Опиши еду или приложи фото")
        }
        val prompt = buildString {
            append("Ты помощник по питанию. Оцени съеденное за приём пищи.")
            if (imageBase64 != null) {
                append("\nПриложено фото еды: определи блюда на нём.")
                if (description.isNotBlank()) {
                    append("\nУточнения пользователя к фото: \"")
                    append(description.take(500))
                    append("\".")
                }
            } else {
                append("\nОписание: \"")
                append(description.take(500))
                append("\".")
            }
            append("\nВерни СТРОГО JSON-массив без пояснений, по объекту на продукт или блюдо:\n")
            append("[{\"name\":\"...\",\"grams\":0,\"kcal\":0,\"protein\":0,\"fat\":0,\"carbs\":0}]\n")
            append("Если количество не указано, возьми разумную среднюю порцию.")
        }
        val body = buildJsonObject {
            putJsonArray("contents") {
                addJsonObject {
                    putJsonArray("parts") {
                        addJsonObject { put("text", prompt) }
                        if (imageBase64 != null) {
                            addJsonObject {
                                putJsonObject("inline_data") {
                                    put("mime_type", mimeType)
                                    put("data", imageBase64)
                                }
                            }
                        }
                    }
                }
            }
            putJsonObject("generationConfig") {
                put("temperature", 0.2)
                put("responseMimeType", "application/json")
            }
        }.toString()
        // Модели Gemini часто переименовывают и отключают. Идём по списку:
        // быстрая дешёвая модель, затем запасная, если первая недоступна (404).
        var lastFailure: NutritionAnalysis.Failure? = null
        for ((index, model) in MODELS.withIndex()) {
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            val result = try {
                parse(sendWithRetry(url, trimmedKey, body))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                NutritionAnalysis.Failure(formatFailureMessage(failure))
            }
            if (result is NutritionAnalysis.Success) return result
            lastFailure = result as NutritionAnalysis.Failure
            val modelGone = lastFailure.message.contains("404") ||
                lastFailure.message.contains("not found", ignoreCase = true)
            if (!modelGone || index == MODELS.lastIndex) break
        }
        return lastFailure ?: NutritionAnalysis.Failure("Модель Gemini недоступна")
    }

    /** Повторяет запрос один раз при обрыве keep-alive соединения (EOF / сброс сокета). */
    private suspend fun sendWithRetry(url: String, apiKey: String, body: String): String {
        var attempt = 0
        while (true) {
            try {
                return send(url, apiKey, body)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val transient = isTransientStreamError(failure)
                if (!transient || attempt >= 1) throw failure
                attempt++
            }
        }
    }

    /** Разбирает ответ Gemini: текст с JSON-массивом лежит в candidates[0].content.parts[0]. */
    fun parse(raw: String): NutritionAnalysis {
        val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
            ?: return NutritionAnalysis.Failure("Непонятный ответ Gemini")
        val candidates = root["candidates"] as? JsonArray
        val firstCandidate = candidates?.firstOrNull() as? JsonObject
        val content = firstCandidate?.get("content") as? JsonObject
        val parts = content?.get("parts") as? JsonArray
        // Пропускаем внутренние thought-блоки thinking-моделей и берём первый текстовый ответ.
        val answerPart = parts
            ?.mapNotNull { it as? JsonObject }
            ?.firstOrNull { part ->
                val isThought = (part["thought"] as? JsonPrimitive)?.contentOrNull == "true"
                !isThought && (part["text"] as? JsonPrimitive)?.contentOrNull != null
            }
            ?: parts?.mapNotNull { it as? JsonObject }?.lastOrNull { (it["text"] as? JsonPrimitive)?.contentOrNull != null }
        val text = (answerPart?.get("text") as? JsonPrimitive)?.contentOrNull
            ?: return NutritionAnalysis.Failure("Gemini не вернул оценку")

        val cleaned = text.trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val array = runCatching { Json.parseToJsonElement(cleaned) as? JsonArray }.getOrNull()
            ?: return NutritionAnalysis.Failure("Gemini вернул не JSON")

        val items = array.mapNotNull { element ->
            val o = element as? JsonObject ?: return@mapNotNull null
            val name = (o["name"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotBlank() }?.take(120)
                ?: return@mapNotNull null
            val grams = nonNegativeDouble(o["grams"]).coerceAtMost(10_000.0)
            val kcal = nonNegativeDouble(o["kcal"]).roundToInt().coerceIn(0, 20_000)
            val protein = nonNegativeDouble(o["protein"]).coerceAtMost(2_000.0)
            val fat = nonNegativeDouble(o["fat"]).coerceAtMost(2_000.0)
            val carbs = nonNegativeDouble(o["carbs"]).coerceAtMost(2_000.0)
            NutritionItem(
                name = name,
                grams = grams,
                kcal = kcal,
                proteinG = protein,
                fatG = fat,
                carbsG = carbs,
            )
        }
        return if (items.isEmpty()) {
            NutritionAnalysis.Failure("Не удалось разобрать блюда")
        } else {
            NutritionAnalysis.Success(items)
        }
    }

    private fun nonNegativeDouble(element: kotlinx.serialization.json.JsonElement?): Double =
        (element as? JsonPrimitive)?.doubleOrNull
            ?.takeIf(Double::isFinite)
            ?.coerceAtLeast(0.0)
            ?: 0.0

    internal companion object {
        /** Актуальные модели на декабрь 2026: сначала дешёвая, затем запасная. */
        val MODELS = listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen")

        fun isTransientStreamError(failure: Throwable): Boolean {
            if (failure is javax.net.ssl.SSLHandshakeException || failure is javax.net.ssl.SSLPeerUnverifiedException) {
                return false
            }
            if (failure is EOFException || failure is SSLException) return true
            val msg = failure.message.orEmpty()
            return failure is IOException && (
                msg.contains("unexpected end of stream", ignoreCase = true) ||
                    msg.contains("connection reset", ignoreCase = true) ||
                    msg.contains("broken pipe", ignoreCase = true)
                )
        }

        fun formatFailureMessage(failure: Throwable): String {
            val raw = failure.message.orEmpty()
            return when {
                failure is UnknownHostException -> "Нет подключения к интернету"
                failure is SocketTimeoutException -> "Gemini не ответил вовремя — попробуй ещё раз"
                isTransientStreamError(failure) -> "Соединение с Gemini прервалось — попробуй ещё раз"
                raw.startsWith("Gemini API:") -> raw
                failure is IOException -> "Ошибка сети при обращении к Gemini — попробуй ещё раз"
                raw.isNotBlank() -> raw
                else -> "Нет связи с Gemini"
            }
        }
    }
}

private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024

private fun readLimitedUtf8(stream: InputStream?, maxBytes: Int = MAX_RESPONSE_BYTES): String {
    if (stream == null) return ""
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    stream.use { input ->
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            val allowed = minOf(read, maxBytes - total)
            if (allowed > 0) {
                out.write(buffer, 0, allowed)
                total += allowed
            }
            if (total >= maxBytes) break
        }
    }
    return out.toString(Charsets.UTF_8.name())
}

private suspend fun httpPost(url: String, apiKey: String, body: String): String =
    withContext(Dispatchers.IO) {
        val payload = body.toByteArray(Charsets.UTF_8)
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 45_000
            useCaches = false
            doOutput = true
            setFixedLengthStreamingMode(payload.size)
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            // Отключаем keep-alive пул системного okhttp: при загрузке фото
            // старое соединение часто обрывается с EOFException ("unexpected end of stream").
            setRequestProperty("Connection", "close")
            setRequestProperty("x-goog-api-key", apiKey)
        }
        try {
            connection.outputStream.use {
                it.write(payload)
                it.flush()
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = readLimitedUtf8(stream)
            if (code !in 200..299) error("Gemini API: $code ${text.take(160)}")
            text
        } finally {
            connection.disconnect()
        }
    }
