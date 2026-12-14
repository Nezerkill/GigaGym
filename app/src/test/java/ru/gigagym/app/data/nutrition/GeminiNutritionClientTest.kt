package ru.gigagym.app.data.nutrition

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiNutritionClientTest {

    private fun geminiResponse(text: String): String = buildJsonObject {
        putJsonArray("candidates") {
            addJsonObject {
                putJsonObject("content") {
                    putJsonArray("parts") { addJsonObject { put("text", text) } }
                }
            }
        }
    }.toString()

    @Test
    fun `parses items from gemini json`() = runBlocking {
        val client = GeminiNutritionClient(
            transport = { _, _ ->
                geminiResponse(
                    """[{"name":"Борщ","grams":300,"kcal":180,"protein":6,"fat":8,"carbs":20},
                       {"name":"Хлеб","grams":30,"kcal":80,"protein":2.5,"fat":1,"carbs":15}]""",
                )
            },
        )

        val result = client.analyze("борщ с хлебом", "key")

        assertTrue(result is NutritionAnalysis.Success)
        val items = (result as NutritionAnalysis.Success).items
        assertEquals(2, items.size)
        assertEquals("Борщ", items[0].name)
        assertEquals(180, items[0].kcal)
        assertEquals(6.0, items[0].proteinG, 0.001)
        assertEquals(30.0, items[1].grams, 0.001)
    }

    @Test
    fun `image is sent as inline data and text is optional`() = runBlocking {
        var captured: String? = null
        val client = GeminiNutritionClient(
            transport = { _, body ->
                captured = body
                geminiResponse(
                    """[{"name":"Салат","grams":150,"kcal":90,"protein":3,"fat":5,"carbs":7}]""",
                )
            },
        )

        val result = client.analyze("", "key", imageBase64 = "AAAA", mimeType = "image/jpeg")

        assertTrue(result is NutritionAnalysis.Success)
        assertTrue(captured!!.contains("inline_data"))
        assertTrue(captured!!.contains("image/jpeg"))
        assertTrue(captured!!.contains("AAAA"))
    }

    @Test
    fun `falls back to the next model when the first is gone`() = runBlocking {
        val urls = mutableListOf<String>()
        val client = GeminiNutritionClient(
            transport = { url, _ ->
                urls += url
                if (urls.size == 1) error("Gemini API: 404 NOT_FOUND")
                geminiResponse(
                    """[{"name":"Суп","grams":250,"kcal":120,"protein":5,"fat":4,"carbs":14}]""",
                )
            },
        )

        val result = client.analyze("суп", "key")

        assertTrue(result is NutritionAnalysis.Success)
        assertEquals(2, urls.size)
        assertTrue(urls[0] != urls[1])
    }

    @Test
    fun `no text and no photo is rejected`() = runBlocking {
        var called = false
        val client = GeminiNutritionClient(transport = { _, _ -> called = true; "" })

        assertTrue(client.analyze("", "key") is NutritionAnalysis.Failure)
        assertFalse(called)
    }

    @Test
    fun `blank key fails without calling the network`() = runBlocking {
        var called = false
        val client = GeminiNutritionClient(
            transport = { _, _ -> called = true; "" },
        )

        val result = client.analyze("борщ", "")

        assertTrue(result is NutritionAnalysis.Failure)
        assertFalse(called)
    }

    @Test
    fun `fenced json in the answer is accepted`() {
        val client = GeminiNutritionClient()
        val raw = geminiResponse(
            "```json\n[{\"name\":\"Яйцо\",\"grams\":55,\"kcal\":78,\"protein\":6,\"fat\":5,\"carbs\":1}]\n```",
        )

        val result = client.parse(raw)

        assertTrue(result is NutritionAnalysis.Success)
        assertEquals("Яйцо", (result as NutritionAnalysis.Success).items.single().name)
    }

    @Test
    fun `malformed answer reports an error`() {
        val client = GeminiNutritionClient()

        assertTrue(client.parse("не json") is NutritionAnalysis.Failure)
        assertTrue(client.parse(geminiResponse("не json")) is NutritionAnalysis.Failure)
        assertTrue(client.parse(geminiResponse("[]")) is NutritionAnalysis.Failure)
        assertTrue(client.parse("[]") is NutritionAnalysis.Failure)
        assertTrue(client.parse("""{"candidates":null}""") is NutritionAnalysis.Failure)
    }

    @Test
    fun `api key is passed separately and never embedded in url`() = runBlocking {
        var capturedUrl: String? = null
        var capturedKey: String? = null
        val client = GeminiNutritionClient(
            send = { url, apiKey, _ ->
                capturedUrl = url
                capturedKey = apiKey
                geminiResponse(
                    """[{"name":"Творог","grams":150,"kcal":165.6,"protein":24,"fat":-2,"carbs":4}]""",
                )
            },
        )

        val result = client.analyze("творог", "  secret-key  ")

        assertTrue(result is NutritionAnalysis.Success)
        assertEquals("secret-key", capturedKey)
        assertFalse(capturedUrl!!.contains("secret-key"))
        assertFalse(capturedUrl!!.contains("?key="))
        val item = (result as NutritionAnalysis.Success).items.single()
        assertEquals(166, item.kcal)
        assertEquals(0.0, item.fatG, 0.001)
    }

    @Test
    fun `non 404 error does not fall back to another model`() = runBlocking {
        var calls = 0
        val client = GeminiNutritionClient(
            transport = { _, _ ->
                calls++
                error("Gemini API: 401 UNAUTHENTICATED")
            },
        )

        val result = client.analyze("суп", "bad-key")

        assertTrue(result is NutritionAnalysis.Failure)
        assertEquals(1, calls)
    }

    @Test
    fun `transient eof stream error is retried once and succeeds`() = runBlocking {
        var calls = 0
        val client = GeminiNutritionClient(
            transport = { _, _ ->
                calls++
                if (calls == 1) throw java.io.IOException("unexpected end of stream on com.android.okhttp.Address@1234")
                geminiResponse(
                    """[{"name":"Бутерброд","grams":90,"kcal":210,"protein":9,"fat":8,"carbs":24}]""",
                )
            },
        )

        val result = client.analyze("", "key", imageBase64 = "AAAA")

        assertTrue(result is NutritionAnalysis.Success)
        assertEquals(2, calls)
    }

    @Test
    fun `repeated eof error shows friendly russian message instead of okhttp internals`() = runBlocking {
        val client = GeminiNutritionClient(
            transport = { _, _ ->
                throw java.io.IOException("unexpected end of stream on com.android.okhttp.Address@58e1c85a")
            },
        )

        val result = client.analyze("суп", "key")

        assertTrue(result is NutritionAnalysis.Failure)
        val message = (result as NutritionAnalysis.Failure).message
        assertFalse(message.contains("okhttp", ignoreCase = true))
        assertTrue(message.contains("прервалось", ignoreCase = true))
    }
}
