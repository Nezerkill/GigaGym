package ru.gigagym.app.data.reminder

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReminderPauseTest {

    @Test
    fun `pause lasts exactly the requested number of days`() {
        val today = 20_000L

        assertTrue(isReminderPauseActive(today + 3, today))
        assertTrue(isReminderPauseActive(today + 1, today))
        // День возобновления уже не пауза: «на 3 дня» не растягивается на 4-й.
        assertFalse(isReminderPauseActive(today, today))
        assertFalse(isReminderPauseActive(0L, today))
    }
}
