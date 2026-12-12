package ru.gigagym.app.data.settings

import android.content.Context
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
    val deloadEnabled: Boolean = true,
    val deloadWeeks: Int = 6,
    val lastDeloadEpochDay: Long = 0L,
    val deloadSnoozeUntilEpochDay: Long = 0L,
    val deloadWeekStartEpochDay: Long = 0L,
    val autoBackupUri: String? = null,
    val autoBackupEnabled: Boolean = false,
    val lastAutoBackupEpochDay: Long = 0L,
    /** Блины, которые есть в зале: калькулятор подбирает только из них. */
    val plateWeightsKg: Set<Double> = setOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25),
    /** Выгружать завершённую тренировку в Health Connect автоматически. */
    val healthAutoExport: Boolean = false,
    /** Дневная цель по калориям и белку. */
    val nutritionKcalTarget: Int = 2200,
    val nutritionProteinTarget: Int = 120,
) {
    val programStart: LocalDate
        get() = if (programStartEpochDay > 0) LocalDate.ofEpochDay(programStartEpochDay) else LocalDate.now()
}

class AppSettings(context: Context) {

    private val prefs = context.getSharedPreferences("gigagym_settings", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _state = MutableStateFlow(load())
    val state: StateFlow<SettingsState> = _state.asStateFlow()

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
        prefs.edit().putString(KEY, json.encodeToString(SettingsState.serializer(), next)).apply()
        _state.value = next
    }

    fun set(transform: (SettingsState) -> SettingsState) = update(transform)

    /**
     * Применяет настройки из импортированного бэкапа, но не возвращает
     * пользователя в онбординг: этот флаг описывает текущее устройство.
     */
    fun applyImported(imported: SettingsState) = update { current ->
        imported.copy(onboardingDone = current.onboardingDone)
    }

    companion object {
        private const val KEY = "state"
    }
}