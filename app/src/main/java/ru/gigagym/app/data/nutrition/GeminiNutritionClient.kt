package ru.gigagym.app.data.nutrition

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.net.HttpURLConnection
import java.net.URL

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
    private val transport: suspend (url: String, body: String) -> String = ::httpPost,
) {

    suspend fun analyze(
        description: String,
        apiKey: String,
        imageBase64: String? = null,
        mimeType: String = "image/jpeg",
    ): NutritionAnalysis {
        if (apiKey.isBlank()) return NutritionAnalysis.Failure("Добавь ключ Gemini API в настройках")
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
            val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
            val result = runCatching { transport(url, body) }.fold(
                onSuccess = ::parse,
                onFailure = { NutritionAnalysis.Failure(it.message ?: "Нет связи с Gemini") },
            )
            if (result is NutritionAnalysis.Success) return result
            lastFailure = result as NutritionAnalysis.Failure
            val modelGone = lastFailure.message.contains("404") ||
                lastFailure.message.contains("not found", ignoreCase = true)
            if (!modelGone || index == MODELS.lastIndex) break
        }
        return lastFailure ?: NutritionAnalysis.Failure("Модель Gemini недоступна")
    }

    /** Разбирает ответ Gemini: текст с JSON-массивом лежит в candidates[0].content.parts[0]. */
    fun parse(raw: String): NutritionAnalysis {
        val root = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
            ?: return NutritionAnalysis.Failure("Непонятный ответ Gemini")
        val text = root.jsonObject["candidates"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("content")?.jsonObject?.get("parts")?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("text")?.jsonPrimitive?.contentOrNull
            ?: return NutritionAnalysis.Failure("Gemini не вернул оценку")

        val cleaned = text.trim()
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val array = runCatching { Json.parseToJsonElement(cleaned).jsonArray }.getOrNull()
            ?: return NutritionAnalysis.Failure("Gemini вернул не JSON")

        val items = array.mapNotNull { element ->
            runCatching {
                val o = element.jsonObject
                NutritionItem(
                    name = o["name"]?.jsonPrimitive?.contentOrNull?.take(120) ?: return@runCatching null,
                    grams = o["grams"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    kcal = o["kcal"]?.jsonPrimitive?.intOrNull ?: 0,
                    proteinG = o["protein"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    fatG = o["fat"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                    carbsG = o["carbs"]?.jsonPrimitive?.doubleOrNull ?: 0.0,
                )
            }.getOrNull()
        }
        return if (items.isEmpty()) {
            NutritionAnalysis.Failure("Не удалось разобрать блюда")
        } else {
            NutritionAnalysis.Success(items)
        }
    }

    private companion object {
        /** Актуальные модели на декабрь 2026: сначала дешёвая, затем запасная. */
        val MODELS = listOf("gemini-3.5-flash-lite", "gemini-4-hydrogen")
    }
}

private suspend fun httpPost(url: String, body: String): String = withContext(Dispatchers.IO) {
    val connection = (URL(url).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15_000
        readTimeout = 30_000
        doOutput = true
        setRequestProperty("Content-Type", "application/json")
    }
    try {
        connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error("Gemini API: $code ${text.take(160)}")
        text
    } finally {
        connection.disconnect()
    }
}
