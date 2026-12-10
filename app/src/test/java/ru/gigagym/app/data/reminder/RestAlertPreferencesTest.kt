package ru.gigagym.app.data.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RestAlertPreferencesTest {

    @Test
    fun `уведомление отдыха требует и настройку, и разрешение`() {
        val defaults = RestAlertPreferences()
        assertTrue(defaults.shouldPostNotification(canPost = true))
        assertFalse(defaults.shouldPostNotification(canPost = false))

        val disabled = defaults.copy(notificationEnabled = false)
        assertFalse(disabled.shouldPostNotification(canPost = true))
    }

    @Test
    fun `без уведомления остаётся сигнал в приложении`() {
        assertEquals(
            RestFallback.NONE,
            restFallback(notificationEnabled = true, canPostNotification = true, vibrationEnabled = true),
        )
        assertEquals(
            RestFallback.VIBRATE,
            restFallback(notificationEnabled = true, canPostNotification = false, vibrationEnabled = true),
        )
        assertEquals(
            RestFallback.TONE,
            restFallback(notificationEnabled = true, canPostNotification = false, vibrationEnabled = false),
        )
    }

    @Test
    fun `выключенные уведомления отдыха не включают звук без разрешения`() {
        assertEquals(
            RestFallback.VIBRATE,
            restFallback(notificationEnabled = false, canPostNotification = true, vibrationEnabled = true),
        )
        assertEquals(
            RestFallback.SNACKBAR,
            restFallback(notificationEnabled = false, canPostNotification = true, vibrationEnabled = false),
        )
    }
}
