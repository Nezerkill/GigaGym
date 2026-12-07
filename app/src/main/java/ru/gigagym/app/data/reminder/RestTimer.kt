package ru.gigagym.app.data.reminder

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Состояние отдыха между подходами. `remaining == 0` — отдыха нет. */
data class RestTimerState(
    val remaining: Int = 0,
    val total: Int = 0,
    val exerciseName: String? = null,
) {
    val isResting: Boolean get() = remaining > 0
}

/** Побочные эффекты таймера отдыха: будильник и уведомление-отсчёт. */
interface RestTimerHost {
    fun scheduleAlarm(seconds: Int, exerciseName: String)
    fun cancelAlarm()
    fun showCountdown(remaining: Int, total: Int, exerciseName: String?)
    fun hideCountdown()
}

/**
 * Единый источник состояния отдыха: живёт в AppContainer, тик — корутина
 * в application-scope, поэтому отсчёт не зависит от экрана тренировки.
 * Финиш по тику и по будильнику дублируется — `finalizeLocked` эмитит
 * finished только один раз, на переходе «отдых → конец».
 *
 * Оставшееся время считается не вычитанием единицы за тик, а от дедлайна
 * по монотонным часам: система может заморозить процесс (выключенный экран,
 * Doze), и тогда корутина тика просыпается позже или сразу с опозданием.
 * Пересчёт от дедлайна не теряет секунды и не показывает устаревшее значение
 * после возврата в приложение.
 *
 * Все переходы состояния синхронизированы: тик идёт в background-потоке,
 * а будильник приходит в main — без блокировки оба могут увидеть
 * `isResting == true` и задублировать finished (двойная вибрация).
 */
class RestTimer(
    private val scope: CoroutineScope,
    private val host: RestTimerHost,
    private val now: () -> Long = { SystemClock.elapsedRealtime() },
) {
    private val lock = Any()

    private val _state = MutableStateFlow(RestTimerState())
    val state: StateFlow<RestTimerState> = _state.asStateFlow()

    private val _finished = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val finished: SharedFlow<Unit> = _finished.asSharedFlow()

    private var ticker: Job? = null

    /** Дедлайн отдыха по монотонным часам; null — отдыха нет. */
    private var deadlineMs: Long? = null

    fun start(seconds: Int, exerciseName: String) = synchronized(lock) {
        if (seconds <= 0) return
        deadlineMs = now() + seconds * 1000L
        _state.value = RestTimerState(remaining = seconds, total = seconds, exerciseName = exerciseName)
        host.showCountdown(seconds, seconds, exerciseName)
        host.scheduleAlarm(seconds, exerciseName)
        runTicker()
    }

    /**
     * Безусловная отмена отдыха: сброс состояния, будильника и уведомления.
     * Условия важны и когда состояние уже пусто — после смерти процесса
     * «Пропустить» из уведомления обязан убрать уведомление и будильник.
     */
    fun skip() = synchronized(lock) {
        ticker?.cancel()
        ticker = null
        deadlineMs = null
        _state.value = RestTimerState()
        host.cancelAlarm()
        host.hideCountdown()
    }

    fun add(seconds: Int) = synchronized(lock) {
        val current = _state.value
        if (!current.isResting) return
        deadlineMs = (deadlineMs ?: now()) + seconds * 1000L
        val newRemaining = remainingLocked()
        _state.value = current.copy(remaining = newRemaining, total = maxOf(current.total, newRemaining))
        host.showCountdown(newRemaining, _state.value.total, current.exerciseName)
        host.scheduleAlarm(newRemaining, current.exerciseName.orEmpty())
    }

    /**
     * Пересчитывает состояние отдыха от текущего момента. Вызывается при
     * возврате приложения на передний план: даже если замороженный тик ещё не
     * успел проснуться, экран сразу показывает актуальное время (уведомление
     * рисует системный хронометр и не требует перепостановки).
     */
    fun refresh() = synchronized(lock) {
        val current = _state.value
        if (!current.isResting) return
        val remaining = remainingLocked()
        if (remaining <= 0) {
            ticker?.cancel()
            ticker = null
            finalizeLocked()
        } else if (remaining != current.remaining) {
            _state.value = current.copy(remaining = remaining)
        }
    }

    /** Вызывается RestTimerReceiver, когда сработал будильник конца отдыха. */
    fun onAlarmFired() = synchronized(lock) {
        ticker?.cancel()
        ticker = null
        finalizeLocked()
    }

    private fun runTicker() = synchronized(lock) {
        ticker?.cancel()
        ticker = scope.launch {
            while (true) {
                delay(1_000)
                if (tickOnce()) break
            }
        }
    }

    /** Один тик; true — отдых закончился. */
    private fun tickOnce(): Boolean = synchronized(lock) {
        val current = _state.value
        if (!current.isResting) return true
        val remaining = remainingLocked()
        if (remaining <= 0) {
            finalizeLocked()
            true
        } else {
            // Читаем актуальный дедлайн: «+30 с» увеличивает его на ходу.
            _state.value = current.copy(remaining = remaining)
            false
        }
    }

    /** Оставшиеся секунды с округлением вверх, чтобы «90» не гасло раньше. */
    private fun remainingLocked(): Int {
        val deadline = deadlineMs ?: return 0
        val diff = deadline - now()
        return if (diff <= 0) 0 else ((diff + 999L) / 1000L).toInt()
    }

    private fun finalizeLocked() {
        val wasResting = _state.value.isResting
        deadlineMs = null
        _state.value = RestTimerState()
        if (wasResting) _finished.tryEmit(Unit)
    }
}
