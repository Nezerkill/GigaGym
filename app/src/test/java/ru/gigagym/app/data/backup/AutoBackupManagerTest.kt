package ru.gigagym.app.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class AutoBackupManagerTest {

    @Test
    fun `ротация оставляет N самых свежих автобэкапов и удаляет старые`() {
        val files = listOf(
            "gigagym-auto-2026-12-01-090000.json" to 100L,
            "gigagym-auto-2026-12-05-090000.json" to 500L,
            "gigagym-auto-2026-12-02-090000.json" to 200L,
            "gigagym-auto-2026-12-04-090000.json" to 400L,
            "gigagym-auto-2026-12-03-090000.json" to 300L,
        )
        val toPrune = AutoBackupManager.selectBackupsToPrune(files, keepCount = 3)
        assertEquals(
            listOf(
                "gigagym-auto-2026-12-02-090000.json",
                "gigagym-auto-2026-12-01-090000.json",
            ),
            toPrune,
        )
    }

    @Test
    fun `ротация ничего не удаляет, если файлов не больше лимита`() {
        val files = listOf("a.json" to 1L, "b.json" to 2L)
        assertTrue(AutoBackupManager.selectBackupsToPrune(files, keepCount = 5).isEmpty())
    }

    @Test
    fun `имя автобэкапа содержит префикс и метку времени`() {
        val name = AutoBackupManager.autoFileName(LocalDateTime.of(2026, 12, 14, 15, 30, 5))
        assertEquals("gigagym-auto-2026-12-14-153005.json", name)
    }
}
