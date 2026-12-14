package ru.gigagym.app.data.nutrition

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenFoodFactsClientTest {

    @Test
    fun `нормализация штрихкода фильтрует нецифровые символы и проверяет длину`() {
        assertEquals("4607004891234", OpenFoodFactsClient.normalizeBarcode(" 460-7004-891234 "))
        assertNull(OpenFoodFactsClient.normalizeBarcode("12345"))
        assertNull(OpenFoodFactsClient.normalizeBarcode("abc"))
    }

    @Test
    fun `парсер предпочитает русское название и переводит кДж в ккал при отсутствии kcal`() {
        val body = """
            {
              "status": 1,
              "product": {
                "product_name": "Cottage cheese",
                "product_name_ru": "Творог 5%",
                "brands": "Простоквашино, Danone",
                "serving_quantity": "180",
                "nutriments": {
                  "energy_100g": 506,
                  "proteins_100g": 18.0,
                  "fat_100g": 5.0,
                  "carbohydrates_100g": 3.0
                }
              }
            }
        """.trimIndent()
        val result = OpenFoodFactsClient.parseProductJson("4607004891234", body)
        assertTrue(result is BarcodeLookupResult.Found)
        val product = (result as BarcodeLookupResult.Found).product
        assertEquals("Творог 5%", product.name)
        assertEquals("Простоквашино", product.brand)
        assertEquals(121, product.kcalPer100g)
        assertEquals(18.0, product.proteinPer100g, 0.01)
        assertEquals(5.0, product.fatPer100g, 0.01)
        assertEquals(3.0, product.carbsPer100g, 0.01)
        assertEquals(180.0, product.defaultGrams, 0.01)
    }

    @Test
    fun `клиент возвращает NotFound при статусе 0 и Failure при битом JSON`() = runBlocking {
        val notFoundClient = OpenFoodFactsClient { _ -> 200 to """{"status":0}""" }
        val r1 = notFoundClient.lookup("4607004891234")
        assertTrue(r1 is BarcodeLookupResult.NotFound)

        val brokenClient = OpenFoodFactsClient { _ -> 200 to "not-json" }
        val r2 = brokenClient.lookup("4607004891234")
        assertTrue(r2 is BarcodeLookupResult.Failure)

        val err404Client = OpenFoodFactsClient { _ -> 404 to "" }
        val r3 = err404Client.lookup("4607004891234")
        assertTrue(r3 is BarcodeLookupResult.NotFound)
    }
}
