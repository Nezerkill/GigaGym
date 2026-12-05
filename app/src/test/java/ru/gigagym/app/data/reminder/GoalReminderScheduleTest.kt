package ru.gigagym.app.data.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.runBlocking
import java.time.LocalDate
import java.time.LocalDateTime

class GoalReminderScheduleTest {

    @Test
    fun `first reminder is interval days after goal start`() {
        val start = LocalDate.parse("2026-01-01").toEpochDay()

        assertEquals(
            LocalDate.parse("2026-01-15").toEpochDay(),
            GoalReminderSchedule.nextReminderEpochDay(true, "ACTIVE", start, null, 14),
        )
    }

    @Test
    fun `next reminder interval starts from last review`() {
        val start = LocalDate.parse("2026-01-01").toEpochDay()
        val reviewed = LocalDate.parse("2026-02-03").toEpochDay()

        assertEquals(
            LocalDate.parse("2026-02-17").toEpochDay(),
            GoalReminderSchedule.nextReminderEpochDay(true, "ACTIVE", start, reviewed, 14),
        )
    }

    @Test
    fun `disabled achieved and deferred goals have no reminder`() {
        val start = LocalDate.parse("2026-01-01").toEpochDay()

        assertNull(GoalReminderSchedule.nextReminderEpochDay(false, "ACTIVE", start, null, 14))
        assertNull(GoalReminderSchedule.nextReminderEpochDay(true, "ACHIEVED", start, null, 14))
        assertNull(GoalReminderSchedule.nextReminderEpochDay(true, "DEFERRED", start, null, 14))
    }

    @Test
    fun `reactivation date is the fresh interval baseline`() {
        val reactivated = LocalDate.parse("2026-03-10").toEpochDay()

        assertEquals(
            LocalDate.parse("2026-03-24").toEpochDay(),
            GoalReminderSchedule.nextReminderEpochDay(true, "ACTIVE", reactivated, reactivated, 14),
        )
    }

    @Test
    fun `overdue date remains deterministic rather than silently shifting`() {
        val start = LocalDate.parse("2026-01-01").toEpochDay()

        assertEquals(
            LocalDate.parse("2026-01-15").toEpochDay(),
            GoalReminderSchedule.nextReminderEpochDay(true, "ACTIVE", start, null, 14),
        )
    }

    @Test
    fun `trigger time is nine in local time and identity contains full goal id`() {
        val epochDay = LocalDate.parse("2026-01-15").toEpochDay()

        assertEquals(LocalDateTime.parse("2026-01-15T09:00"), GoalReminderSchedule.triggerDateTime(epochDay))
        assertEquals("gigagym://goal-reminder/1234567890123", GoalReminderSchedule.identityUri(1234567890123L))
        assertEquals(
            "gigagym://goal-reminder/1234567890124",
            GoalReminderSchedule.identityUri(1234567890124L),
        )
    }

    @Test
    fun `reschedule reconciliation removes only goal ids missing after import`() {
        assertEquals(
            setOf(10L, 12L),
            GoalReminderSchedule.staleGoalIds(
                scheduledGoalIds = setOf(10L, 11L, 12L),
                existingGoalIds = setOf(11L, 13L),
            ),
        )
    }

    @Test
    fun `receiver work failure is reported and pending result is still finished`() = runBlocking {
        var reported: Exception? = null
        var finished = false

        runGoalReminderWork(
            work = { error("database unavailable") },
            onFailure = { reported = it },
            finish = { finished = true },
        )

        assertTrue(reported is IllegalStateException)
        assertEquals("database unavailable", reported?.message)
        assertTrue(finished)
    }

    @Test
    fun `receiver work success is not reported and pending result is finished`() = runBlocking {
        var failureReported = false
        var finished = false

        runGoalReminderWork(
            work = { Unit },
            onFailure = { failureReported = true },
            finish = { finished = true },
        )

        assertFalse(failureReported)
        assertTrue(finished)
    }
}
