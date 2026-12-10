package ru.gigagym.app.ui.history

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HistorySearchTest {

    @Test
    fun `пустой запрос совпадает со всем`() {
        assertTrue(matchesSearch("", "Жим лёжа"))
        assertTrue(matchesSearch("   ", null))
    }

    @Test
    fun `поиск не зависит от регистра и ищет по любому полю`() {
        assertTrue(matchesSearch("жим", "Жим лёжа", "Трицепс"))
        assertTrue(matchesSearch("ТРИЦЕПС", "Жим лёжа", "Трицепс"))
        assertFalse(matchesSearch("присед", "Жим лёжа", "Трицепс"))
    }

    @Test
    fun `запрос с пробелами по краям обрезается`() {
        assertTrue(matchesSearch("  тяга  ", "Тяга блока"))
    }
}
