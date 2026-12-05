package ru.gigagym.app.ui.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetButtonTest {

    @Test
    fun `active workout shows resume`() {
        assertEquals(WidgetButton.RESUME, widgetButton(active = true, finishedToday = false, todayTemplateId = 5L))
    }

    @Test
    fun `today plan without active workout shows start`() {
        assertEquals(WidgetButton.START, widgetButton(active = false, finishedToday = false, todayTemplateId = 5L))
    }

    @Test
    fun `finished today without active hides button`() {
        assertNull(widgetButton(active = false, finishedToday = true, todayTemplateId = 5L))
    }

    @Test
    fun `rest day hides button`() {
        assertNull(widgetButton(active = false, finishedToday = false, todayTemplateId = null))
    }
}
