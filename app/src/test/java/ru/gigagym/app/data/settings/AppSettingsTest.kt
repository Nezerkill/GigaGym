package ru.gigagym.app.data.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import ru.gigagym.app.data.model.ThemeMode
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class AppSettingsTest {

    private fun settings(): AppSettings =
        AppSettings(ApplicationProvider.getApplicationContext<Context>())

    @Test
    fun `update applies and persists the transform`() {
        val settings = settings()

        settings.update { it.copy(keepScreenOn = false, defaultRestSeconds = 45) }

        assertEquals(false, settings.current.keepScreenOn)
        assertEquals(45, settings.current.defaultRestSeconds)
        // Новый экземпляр читает сохранённое из prefs.
        assertFalse(settings().current.keepScreenOn)
        assertEquals(45, settings().current.defaultRestSeconds)
    }

    @Test
    fun `applyImported keeps the local onboarding flag`() {
        val settings = settings()
        settings.update { it.copy(onboardingDone = true, themeMode = ThemeMode.LIGHT) }

        settings.applyImported(
            SettingsState(
                onboardingDone = false,
                themeMode = ThemeMode.DARK,
                vibrationEnabled = false,
            ),
        )

        assertEquals(true, settings.current.onboardingDone)
        assertEquals(ThemeMode.DARK, settings.current.themeMode)
        assertEquals(false, settings.current.vibrationEnabled)
    }

    @Test
    fun `applyImported clamps autoFinishMinutes into valid bounds`() {
        val settings = settings()

        settings.applyImported(
            SettingsState(
                autoFinishEnabled = false,
                autoFinishMinutes = 2,
            ),
        )
        assertFalse(settings.current.autoFinishEnabled)
        assertEquals(15, settings.current.autoFinishMinutes)

        settings.applyImported(
            SettingsState(
                autoFinishEnabled = true,
                autoFinishMinutes = 9999,
            ),
        )
        assertEquals(true, settings.current.autoFinishEnabled)
        assertEquals(720, settings.current.autoFinishMinutes)
    }

    @Test
    fun `concurrent updates do not lose increments`() {
        val settings = settings()
        val start = settings.current.defaultRestSeconds
        val threads = 4
        val perThread = 100
        val workers = List(threads) {
            Thread {
                repeat(perThread) {
                    settings.update { it.copy(defaultRestSeconds = it.defaultRestSeconds + 1) }
                }
            }
        }

        workers.forEach(Thread::start)
        workers.forEach(Thread::join)

        assertEquals(start + threads * perThread, settings.current.defaultRestSeconds)
    }
}
