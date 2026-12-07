package ru.gigagym.app.data.reminder

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeHost : RestTimerHost {
    val calls = mutableListOf<String>()

    override fun scheduleAlarm(seconds: Int, exerciseName: String) {
        calls += "scheduleAlarm($seconds, $exerciseName)"
    }

    override fun cancelAlarm() {
        calls += "cancelAlarm"
    }

    override fun showCountdown(remaining: Int, total: Int, exerciseName: String?) {
        calls += "showCountdown($remaining, $total, $exerciseName)"
    }

    override fun hideCountdown() {
        calls += "hideCountdown"
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class RestTimerTest {

    @Test
    fun `start sets state, shows countdown and schedules alarm`() = runTest {
        val host = FakeHost()
        val timer = RestTimer(backgroundScope, host) { testScheduler.currentTime }

        timer.start(90, "Жим лёжа")

        assertEquals(RestTimerState(90, 90, "Жим лёжа"), timer.state.value)
        assertTrue(host.calls.contains("showCountdown(90, 90, Жим лёжа)"))
        assertTrue(host.calls.contains("scheduleAlarm(90, Жим лёжа)"))
        backgroundScope.coroutineContext.cancelChildren()
    }

    @Test
    fun `ticker counts down to zero and emits finished once`() = runTest {
        val host = FakeHost()
        val timer = RestTimer(backgroundScope, host) { testScheduler.currentTime }
        val finished = mutableListOf<Unit>()
        val job = launch { timer.finished.collect { finished += Unit } }

        timer.start(3, "Тяга")
        advanceTimeBy(3_000)
        runCurrent()

        assertFalse(timer.state.value.isResting)
        assertEquals(1, finished.size)
        job.cancel()
    }

    @Test
    fun `skip clears state, cancels alarm and hides countdown`() = runTest {
        val host = FakeHost()
        val timer = RestTimer(backgroundScope, host) { testScheduler.currentTime }
        val finished = mutableListOf<Unit>()
        val job = launch { timer.finished.collect { finished += Unit } }

        timer.start(60, "Присед")
        advanceTimeBy(5_000)
        timer.skip()

        assertFalse(timer.state.value.isResting)
        assertTrue(host.calls.contains("cancelAlarm"))
        assertTrue(host.calls.contains("hideCountdown"))
        assertEquals(0, finished.size)
        job.cancel()
    }

    @Test
    fun `add extends remaining and re-schedules alarm`() = runTest {
        val host = FakeHost()
        val timer = RestTimer(backgroundScope, host) { testScheduler.currentTime }

        timer.start(60, "Становая")
        advanceTimeBy(10_000)
        runCurrent()
        timer.add(30)

        assertEquals(80, timer.state.value.remaining)
        assertEquals(80, timer.state.value.total)
        assertTrue(host.calls.contains("scheduleAlarm(80, Становая)"))
        assertTrue(host.calls.contains("showCountdown(80, 80, Становая)"))
        backgroundScope.coroutineContext.cancelChildren()
    }

    @Test
    fun `frozen ticker recomputes remaining from the wall clock`() = runTest {
        val host = FakeHost()
        var now = 0L
        val timer = RestTimer(backgroundScope, host) { now }

        timer.start(60, "Жим лёжа")
        now = 45_000
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(15, timer.state.value.remaining)
    }

    @Test
    fun `delayed tick finalizes once the wall clock passed the deadline`() = runTest {
        val host = FakeHost()
        var now = 0L
        val timer = RestTimer(backgroundScope, host) { now }
        val finished = mutableListOf<Unit>()
        val job = launch { timer.finished.collect { finished += Unit } }

        timer.start(5, "Присед")
        now = 10_000
        advanceTimeBy(1_000)
        runCurrent()

        assertFalse(timer.state.value.isResting)
        assertEquals(1, finished.size)
        job.cancel()
    }

    @Test
    fun `ceil keeps the last partial second and finalizes just after the deadline`() = runTest {
        val host = FakeHost()
        var now = 0L
        val timer = RestTimer(backgroundScope, host) { now }
        val finished = mutableListOf<Unit>()
        val job = launch { timer.finished.collect { finished += Unit } }

        timer.start(60, "Жим")
        now = 44_500
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(16, timer.state.value.remaining)

        timer.start(5, "Жим") // дедлайн 49 500 при текущем now = 44 500
        now = 49_499
        advanceTimeBy(1_000)
        runCurrent()
        assertEquals(1, timer.state.value.remaining)

        now = 49_501
        advanceTimeBy(1_000)
        runCurrent()
        assertFalse(timer.state.value.isResting)
        assertEquals(1, finished.size)
        job.cancel()
    }

    @Test
    fun `refresh recomputes immediately without waiting for a tick`() = runTest {
        val host = FakeHost()
        var now = 0L
        val timer = RestTimer(backgroundScope, host) { now }

        timer.start(60, "Присед")
        now = 30_000
        timer.refresh()

        assertEquals(30, timer.state.value.remaining)
        backgroundScope.coroutineContext.cancelChildren()
    }

    @Test
    fun `refresh past the deadline finalizes once`() = runTest {
        val host = FakeHost()
        var now = 0L
        val timer = RestTimer(backgroundScope, host) { now }
        val finished = mutableListOf<Unit>()
        val job = launch { timer.finished.collect { finished += Unit } }
        runCurrent()

        timer.start(5, "Тяга")
        now = 6_000
        timer.refresh()
        runCurrent()
        timer.refresh()
        runCurrent()

        assertFalse(timer.state.value.isResting)
        assertEquals(1, finished.size)
        job.cancel()
    }

    @Test
    fun `refresh without active rest does nothing`() = runTest {
        val host = FakeHost()
        val timer = RestTimer(backgroundScope, host) { testScheduler.currentTime }
        val finished = mutableListOf<Unit>()
        val job = launch { timer.finished.collect { finished += Unit } }
        runCurrent()

        timer.refresh()
        runCurrent()

        assertEquals(RestTimerState(), timer.state.value)
        assertEquals(0, finished.size)
        assertEquals(emptyList<String>(), host.calls)
        job.cancel()
    }

    @Test
    fun `added time survives the next tick`() = runTest {
        val host = FakeHost()
        val timer = RestTimer(backgroundScope, host) { testScheduler.currentTime }

        timer.start(60, "Становая")
        advanceTimeBy(10_000)
        runCurrent()
        timer.add(30)
        advanceTimeBy(1_000)
        runCurrent()

        assertEquals(79, timer.state.value.remaining)
        backgroundScope.coroutineContext.cancelChildren()
    }

    @Test
    fun `skip without active rest still cancels alarm and hides countdown`() = runTest {
        // Процесс мог умереть во время отдыха: состояние пусто, но уведомление
        // и будильник остались. «Пропустить» из уведомления обязан их убрать.
        val host = FakeHost()
        val timer = RestTimer(backgroundScope, host) { testScheduler.currentTime }

        timer.skip()

        assertTrue(host.calls.contains("cancelAlarm"))
        assertTrue(host.calls.contains("hideCountdown"))
        backgroundScope.coroutineContext.cancelChildren()
    }

    @Test
    fun `onAlarmFired after ticker finished emits finished exactly once`() = runTest {
        val host = FakeHost()
        val timer = RestTimer(backgroundScope, host) { testScheduler.currentTime }
        val finished = mutableListOf<Unit>()
        val job = launch { timer.finished.collect { finished += Unit } }

        timer.start(2, "Жим")
        advanceTimeBy(2_000)
        runCurrent()
        timer.onAlarmFired()

        assertEquals(1, finished.size)
        job.cancel()
    }

    @Test
    fun `onAlarmFired without active rest emits nothing`() = runTest {
        val host = FakeHost()
        val timer = RestTimer(backgroundScope, host) { testScheduler.currentTime }
        val finished = mutableListOf<Unit>()
        val job = launch { timer.finished.collect { finished += Unit } }

        timer.onAlarmFired()

        assertEquals(0, finished.size)
        assertFalse(timer.state.value.isResting)
        job.cancel()
    }
}
