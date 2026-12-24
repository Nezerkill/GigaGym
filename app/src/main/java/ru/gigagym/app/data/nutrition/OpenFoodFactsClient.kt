package ru.gigagym.app.data.nutrition

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import ru.gigagym.app.BuildConfig
import ru.gigagym.app.data.db.entity.FoodProductEntity
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

/** Результат поиска продукта по штрихкоду. */
sealed interface BarcodeLookupResult {
    data class Found(val product: FoodProductEntity) : BarcodeLookupResult
    data class NotFound(val barcode: String) : BarcodeLookupResult
    data class Failure(val message: String) : BarcodeLookupResult
}

/**
 * Клиент Open Food Facts (публичная база продуктов без API-ключа).
 * Запрос выполняется только по явному действию пользователя при поиске штрихкода.
 */
class OpenFoodFactsClient(
    private val fetcher: (String) -> Pair<Int, String> = ::defaultFetch,
) {

    suspend fun lookup(rawBarcode: String): BarcodeLookupResult = withContext(Dispatchers.IO) {
        val barcode = normalizeBarcode(rawBarcode)
            ?: return@withContext BarcodeLookupResult.Failure("Штрихкод должен содержать от 6 до 18 цифр")

        val url = "https://world.openfoodfacts.org/api/v2/product/$barcode.json" +
            "?fields=product_name,product_name_ru,brands,nutriments,serving_quantity"

        val (code, body) = try {
            fetcher(url)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            return@withContext BarcodeLookupResult.Failure("Нет связи с Open Food Facts: ${failure.message ?: "ошибка сети"}")
        }
        if (code == 404) return@withContext BarcodeLookupResult.NotFound(barcode)
        if (code !in 200..299) {
            return@withContext BarcodeLookupResult.Failure("Open Food Facts ответил кодом $code")
        }
        parseProductJson(barcode, body)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** Оставляет только цифры и проверяет длину стандартных штрихкодов (EAN-8..ITF-14). */
        fun normalizeBarcode(raw: String): String? {
            val digits = raw.filter(Char::isDigit)
            return digits.takeIf { it.length in 6..18 }
        }

        /** Чистый разбор ответа API v2 Open Food Facts; покрывается unit-тестами без сети. */
        fun parseProductJson(barcode: String, body: String): BarcodeLookupResult {
            val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
                ?: return BarcodeLookupResult.Failure("Не удалось разобрать ответ Open Food Facts")

            val status = (root["status"] as? JsonPrimitive)?.intOrNull ?: 0
            val productObj = root["product"] as? JsonObject
            if (status != 1 || productObj == null) {
                return BarcodeLookupResult.NotFound(barcode)
            }

            val nameRu = productObj.str("product_name_ru")
            val nameGeneric = productObj.str("product_name")
            val name = nameRu.ifBlank { nameGeneric }.trim().take(120)
            if (name.isBlank()) {
                return BarcodeLookupResult.NotFound(barcode)
            }
            val brand = productObj.str("brands").substringBefore(',').trim().take(80)
            val nutriments = productObj["nutriments"] as? JsonObject ?: JsonObject(emptyMap())

            val kcalRaw = nutriments.num("energy-kcal_100g")
                ?: nutriments.num("energy-kcal")
                ?: nutriments.num("energy_100g")?.div(4.184)
                ?: 0.0
            val protein = nutriments.num("proteins_100g") ?: nutriments.num("proteins") ?: 0.0
            val fat = nutriments.num("fat_100g") ?: nutriments.num("fat") ?: 0.0
            val carbs = nutriments.num("carbohydrates_100g") ?: nutriments.num("carbohydrates") ?: 0.0
            val serving = productObj.num("serving_quantity")?.takeIf { it in 5.0..2_000.0 } ?: 100.0

            return BarcodeLookupResult.Found(
                FoodProductEntity(
                    barcode = barcode,
                    name = name,
                    brand = brand,
                    kcalPer100g = kcalRaw.roundToInt().coerceIn(0, 1_500),
                    proteinPer100g = round1(protein.coerceIn(0.0, 100.0)),
                    fatPer100g = round1(fat.coerceIn(0.0, 100.0)),
                    carbsPer100g = round1(carbs.coerceIn(0.0, 100.0)),
                    defaultGrams = round1(serving),
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }

        private fun JsonObject.str(key: String): String =
            (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

        private fun JsonObject.num(key: String): Double? {
            val primitive = this[key] as? JsonPrimitive ?: return null
            val raw = primitive.doubleOrNull
                ?: primitive.contentOrNull?.replace(',', '.')?.toDoubleOrNull()
            return raw?.takeIf(Double::isFinite)
        }

        private fun round1(value: Double): Double =
            if (value.isFinite()) (value * 10.0).roundToInt() / 10.0 else 0.0

        private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024

        private fun readLimited(stream: InputStream?): String {
            if (stream == null) return ""
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            stream.use { input ->
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    val allowed = minOf(read, MAX_RESPONSE_BYTES - total)
                    if (allowed > 0) {
                        out.write(buf, 0, allowed)
                        total += allowed
                    }
                    if (total >= MAX_RESPONSE_BYTES) break
                }
            }
            return out.toString(Charsets.UTF_8.name())
        }

        private fun defaultFetch(url: String): Pair<Int, String> {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "GigaGym/${BuildConfig.VERSION_NAME} (Android; offline fitness diary)")
            }
            return try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                code to readLimited(stream)
            } finally {
                conn.disconnect()
            }
        }
    }
}
