package ru.gigagym.app.data.settings

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import ru.gigagym.app.data.model.ThemeMode
import java.time.LocalDate

@Serializable
data class SettingsState(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = false,
    val keepScreenOn: Boolean = true,
    val onboardingDone: Boolean = false,
    val programStartEpochDay: Long = 0L,
    val remindersEnabled: Boolean = false,
    val reminderHour: Int = 18,
    val reminderMinute: Int = 0,
    val reminderDays: Set<Int> = setOf(2, 4, 6),
    val remindersPausedUntilEpochDay: Long = 0L,
    val vibrationEnabled: Boolean = true,
    val restNotificationEnabled: Boolean = true,
    val defaultRestSeconds: Int = 90,
    val defaultStepKg: Double = 2.5,
    /** Автоматически завершать забытую тренировку после периода бездействия. */
    val autoFinishEnabled: Boolean = true,
    val autoFinishMinutes: Int = 60,
    val deloadEnabled: Boolean = true,
    val deloadWeeks: Int = 6,
    val lastDeloadEpochDay: Long = 0L,
    val deloadSnoozeUntilEpochDay: Long = 0L,
    val deloadWeekStartEpochDay: Long = 0L,
    /** Блины, которые есть в зале: калькулятор подбирает только из них. */
    val plateWeightsKg: Set<Double> = setOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25),
    /** Выгружать завершённую тренировку в Health Connect автоматически. */
    val healthAutoExport: Boolean = false,
    /** Дневная цель шагов для карточки на главном экране. */
    val dailyStepsTarget: Int = 10_000,
    /** Опциональный трекер воды (включается в настройках). */
    val waterTrackerEnabled: Boolean = false,
    /** Дневная цель воды в миллилитрах. */
    val waterTargetMl: Int = 2_500,
    /** Дневная цель по калориям и БЖУ. */
    val nutritionKcalTarget: Int = 2200,
    val nutritionProteinTarget: Int = 120,
    val nutritionFatTarget: Int = 70,
    val nutritionCarbsTarget: Int = 250,
    /** Автоматический локальный бэкап в выбранную SAF-папку. */
    val autoBackupEnabled: Boolean = false,
    val autoBackupTreeUri: String = "",
    val autoBackupIntervalDays: Int = 7,
    val autoBackupKeepCount: Int = 5,
    val autoBackupLastEpochMillis: Long = 0L,
    val autoBackupLastError: String = "",
) {
    val programStart: LocalDate
        get() = if (programStartEpochDay > 0) {
            runCatching { LocalDate.ofEpochDay(programStartEpochDay) }.getOrElse { LocalDate.now() }
        } else {
            LocalDate.now()
        }
}

class AppSettings(context: Context) {

    private val prefs = context.getSharedPreferences("gigagym_settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

    private val _warmupDoneSessionId = MutableStateFlow(prefs.getLong(KEY_WARMUP_DONE_SESSION, 0L))
    /** ID активной тренировки, для которой общая разминка уже отмечена выполненной. */
    val warmupDoneSessionId: StateFlow<Long> = _warmupDoneSessionId.asStateFlow()

    fun markWarmupDone(sessionId: Long) {
        if (sessionId <= 0L) return
        prefs.edit { putLong(KEY_WARMUP_DONE_SESSION, sessionId) }
        _warmupDoneSessionId.value = sessionId
    }

    fun clearWarmupDone() {
        prefs.edit { remove(KEY_WARMUP_DONE_SESSION) }
        _warmupDoneSessionId.value = 0L
    }

    val current: SettingsState get() = _state.value

    private fun load(): SettingsState {
        val raw = prefs.getString(KEY, null) ?: return SettingsState()
        return runCatching { json.decodeFromString<SettingsState>(raw) }.getOrElse { SettingsState() }
    }

    /**
     * Атомарно применяет [transform]: блокировка сериализует read-modify-write
     * state и запись в prefs, иначе параллельные вызовы из IO и UI теряли бы
     * изменения друг друга.
     */
    @Synchronized
    fun update(transform: (SettingsState) -> SettingsState) {
        val next = transform(_state.value)
        prefs.edit { putString(KEY, json.encodeToString(SettingsState.serializer(), next)) }
        _state.value = next
    }

    fun set(transform: (SettingsState) -> SettingsState) = update(transform)

    /**
     * Применяет настройки из импортированного бэкапа, но не возвращает
     * пользователя в онбординг и санитизирует числовые границы.
     */
    fun applyImported(imported: SettingsState) = update { current ->
        val validPlates = imported.plateWeightsKg
            .filter { it.isFinite() && it in 0.25..100.0 }
            .toSet()
            .ifEmpty { SettingsState().plateWeightsKg }
        val validStep = imported.defaultStepKg
            .takeIf { it.isFinite() }
            ?.coerceIn(0.25, 50.0)
            ?: SettingsState().defaultStepKg
        val maxEpochDay = LocalDate.of(2100, 1, 1).toEpochDay()
        imported.copy(
            onboardingDone = current.onboardingDone,
            programStartEpochDay = imported.programStartEpochDay.coerceIn(0L, maxEpochDay),
            reminderHour = imported.reminderHour.coerceIn(0, 23),
            reminderMinute = imported.reminderMinute.coerceIn(0, 59),
            reminderDays = imported.reminderDays.filter { it in 1..7 }.toSet(),
            remindersPausedUntilEpochDay = imported.remindersPausedUntilEpochDay.coerceIn(0L, maxEpochDay),
            defaultRestSeconds = imported.defaultRestSeconds.coerceIn(10, 900),
            defaultStepKg = validStep,
            autoFinishEnabled = imported.autoFinishEnabled,
            autoFinishMinutes = imported.autoFinishMinutes.coerceIn(15, 720),
            deloadWeeks = imported.deloadWeeks.coerceIn(2, 52),
            lastDeloadEpochDay = imported.lastDeloadEpochDay.coerceIn(0L, maxEpochDay),
            deloadSnoozeUntilEpochDay = imported.deloadSnoozeUntilEpochDay.coerceIn(0L, maxEpochDay),
            deloadWeekStartEpochDay = imported.deloadWeekStartEpochDay.coerceIn(0L, maxEpochDay),
            plateWeightsKg = validPlates,
            dailyStepsTarget = imported.dailyStepsTarget.coerceIn(500, 100_000),
            waterTrackerEnabled = imported.waterTrackerEnabled,
            waterTargetMl = imported.waterTargetMl.coerceIn(500, 10_000),
            nutritionKcalTarget = imported.nutritionKcalTarget.coerceIn(800, 10_000),
            nutritionProteinTarget = imported.nutritionProteinTarget.coerceIn(20, 500),
            nutritionFatTarget = imported.nutritionFatTarget.coerceIn(15, 300),
            nutritionCarbsTarget = imported.nutritionCarbsTarget.coerceIn(20, 1_000),
            // SAF-URI и локальный статус автобэкапа привязаны к конкретному устройству.
            autoBackupEnabled = current.autoBackupEnabled,
            autoBackupTreeUri = current.autoBackupTreeUri,
            autoBackupIntervalDays = imported.autoBackupIntervalDays.coerceIn(1, 30),
            autoBackupKeepCount = imported.autoBackupKeepCount.coerceIn(1, 30),
            autoBackupLastEpochMillis = current.autoBackupLastEpochMillis,
            autoBackupLastError = current.autoBackupLastError,
        )
    }

    companion object {
        private const val KEY = "state"
        private const val KEY_WARMUP_DONE_SESSION = "warmup_done_session_id"
    }
}
