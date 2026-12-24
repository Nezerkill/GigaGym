package ru.gigagym.app.data.reminder

import android.content.Context
import android.os.SystemClock
import androidx.core.content.edit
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

/** Снимок отдыха, который переживает смерть процесса. */
data class RestTimerSnapshot(
    val remainingSec: Int,
    val total: Int,
    val exerciseName: String,
    /** Момент сохранения по монотонным часам: после перезагрузки он станет больше now(). */
    val savedAtElapsedMs: Long,
)

/** Хранилище снимка отдыха: SharedPreferences в приложении, память в тестах. */
interface RestTimerStore {
    fun load(): RestTimerSnapshot?
    fun save(snapshot: RestTimerSnapshot)
    fun clear()
}

/** По умолчанию ничего не сохраняет: тестам и виджетам это не нужно. */
object NoRestTimerStore : RestTimerStore {
    override fun load(): RestTimerSnapshot? = null
    override fun save(snapshot: RestTimerSnapshot) = Unit
    override fun clear() = Unit
}

/** Настройки сигналов отдыха; значения по умолчанию сохраняют прежнее поведение. */
data class RestAlertPreferences(
    val vibrationEnabled: Boolean = true,
    val notificationEnabled: Boolean = true,
)

/** Уведомление отдыха показываем, только если оно включено и системе разрешено его постить. */
fun RestAlertPreferences.shouldPostNotification(canPost: Boolean): Boolean =
    notificationEnabled && canPost

/** Что делать в приложении, если системное уведомление отдыха не покажется. */
enum class RestFallback { NONE, VIBRATE, TONE, SNACKBAR }

/**
 * Без права на уведомления (или при выключенных уведомлениях отдыха) сигнал
 * дублируется в приложении: вибрация по настройке, звук как последний резерв.
 */
fun restFallback(
    notificationEnabled: Boolean,
    canPostNotification: Boolean,
    vibrationEnabled: Boolean,
): RestFallback = when {
    notificationEnabled && canPostNotification -> RestFallback.NONE
    vibrationEnabled -> RestFallback.VIBRATE
    !canPostNotification -> RestFallback.TONE
    else -> RestFallback.SNACKBAR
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
    private val store: RestTimerStore = NoRestTimerStore,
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

    init {
        restore()
    }

    /**
     * Поднимает отдых после смерти процесса: уведомление и будильник живут
     * в системе, а состояние в памяти теряется. Если отдых уже прошёл или
     * устройство перезагружалось (монотонные часы меньше сохранённых),
     * остатки убираются.
     */
    private fun restore() = synchronized(lock) {
        val snapshot = store.load() ?: return
        val elapsedSec = ((now() - snapshot.savedAtElapsedMs) / 1000L).toInt()
        val remaining = snapshot.remainingSec - elapsedSec
        if (elapsedSec < 0 || remaining <= 0) {
            store.clear()
            host.cancelAlarm()
            host.hideCountdown()
            return
        }
        deadlineMs = now() + remaining * 1000L
        _state.value = RestTimerState(
            remaining = remaining,
            total = maxOf(snapshot.total, remaining),
            exerciseName = snapshot.exerciseName,
        )
        host.showCountdown(remaining, _state.value.total, snapshot.exerciseName)
        host.scheduleAlarm(remaining, snapshot.exerciseName)
        runTicker()
    }

    private fun persistLocked() {
        val current = _state.value
        if (!current.isResting || deadlineMs == null) return
        store.save(
            RestTimerSnapshot(
                remainingSec = remainingLocked(),
                total = current.total,
                exerciseName = current.exerciseName.orEmpty(),
                savedAtElapsedMs = now(),
            ),
        )
    }

    fun start(seconds: Int, exerciseName: String) = synchronized(lock) {
        if (seconds <= 0) return
        deadlineMs = now() + seconds * 1000L
        _state.value = RestTimerState(remaining = seconds, total = seconds, exerciseName = exerciseName)
        host.showCountdown(seconds, seconds, exerciseName)
        host.scheduleAlarm(seconds, exerciseName)
        persistLocked()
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
        store.clear()
        host.cancelAlarm()
        host.hideCountdown()
    }

    fun add(seconds: Int) = synchronized(lock) {
        val current = _state.value
        if (!current.isResting) return
        deadlineMs = (deadlineMs ?: now()) + seconds * 1000L
        val newRemaining = remainingLocked()
        if (newRemaining <= 0) {
            skip()
            return
        }
        _state.value = current.copy(remaining = newRemaining, total = maxOf(current.total, newRemaining))
        host.showCountdown(newRemaining, _state.value.total, current.exerciseName)
        host.scheduleAlarm(newRemaining, current.exerciseName.orEmpty())
        persistLocked()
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

    /**
     * Вызывается RestTimerReceiver, когда сработал будильник конца отдыха.
     * Возвращает false, если будильник запоздал от прошлого отдыха, а сейчас уже
     * идёт новый активный таймер с будущим дедлайном.
     */
    fun onAlarmFired(): Boolean = synchronized(lock) {
        val current = _state.value
        val deadline = deadlineMs
        if (current.isResting && deadline != null && deadline - now() > 1_500L) {
            return@synchronized false
        }
        ticker?.cancel()
        ticker = null
        finalizeLocked(cancelAlarm = false)
        true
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

    private fun finalizeLocked(cancelAlarm: Boolean = true) {
        val wasResting = _state.value.isResting
        deadlineMs = null
        _state.value = RestTimerState()
        store.clear()
        if (cancelAlarm) host.cancelAlarm()
        // Отсчёт снимаем всегда, даже без права на уведомления и когда
        // состояние уже пусто (после смерти процесса уведомление могло
        // остаться висеть).
        host.hideCountdown()
        if (wasResting) _finished.tryEmit(Unit)
    }
}

/** Снимок отдыха в SharedPreferences: переживает смерть процесса приложения. */
class PrefsRestTimerStore(context: Context) : RestTimerStore {

    private val prefs = context.getSharedPreferences("gigagym_rest_timer", Context.MODE_PRIVATE)

    override fun load(): RestTimerSnapshot? {
        val savedAt = prefs.getLong(KEY_SAVED_AT, 0L)
        if (savedAt <= 0L) return null
        return RestTimerSnapshot(
            remainingSec = prefs.getInt(KEY_REMAINING, 0),
            total = prefs.getInt(KEY_TOTAL, 0),
            exerciseName = prefs.getString(KEY_NAME, "").orEmpty(),
            savedAtElapsedMs = savedAt,
        )
    }

    override fun save(snapshot: RestTimerSnapshot) {
        prefs.edit {
            putInt(KEY_REMAINING, snapshot.remainingSec)
            putInt(KEY_TOTAL, snapshot.total)
            putString(KEY_NAME, snapshot.exerciseName)
            putLong(KEY_SAVED_AT, snapshot.savedAtElapsedMs)
        }
    }

    override fun clear() {
        prefs.edit { clear() }
    }

    private companion object {
        const val KEY_REMAINING = "remaining"
        const val KEY_TOTAL = "total"
        const val KEY_NAME = "name"
        const val KEY_SAVED_AT = "saved_at"
    }
}
