package ru.gigagym.app.ui.settings

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.data.backup.AutoBackupManager
import ru.gigagym.app.data.backup.AutoBackupOutcome
import ru.gigagym.app.data.backup.BackupManager
import ru.gigagym.app.data.health.HealthAvailability
import ru.gigagym.app.data.health.HealthConnectExporter
import ru.gigagym.app.data.model.ThemeMode
import ru.gigagym.app.data.nutrition.GeminiKeyStore
import ru.gigagym.app.data.reminder.GoalReminderScheduler
import ru.gigagym.app.data.reminder.ReminderScheduler
import ru.gigagym.app.data.reminder.RestTimer
import ru.gigagym.app.data.reminder.WorkoutAutoFinishManager
import ru.gigagym.app.data.reminder.WorkoutAutoFinishPolicy
import ru.gigagym.app.data.reminder.WorkoutStatusNotifier
import ru.gigagym.app.data.repo.GymRepository
import ru.gigagym.app.data.settings.AppSettings
import ru.gigagym.app.data.settings.SettingsState
import ru.gigagym.app.data.update.InstallLaunch
import ru.gigagym.app.data.update.UpdateController
import ru.gigagym.app.data.update.UpdateState
import ru.gigagym.app.domain.format
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.time.LocalDate

data class HealthUiState(
    val availability: HealthAvailability = HealthAvailability.UNSUPPORTED,
    val granted: Boolean = false,
    val checking: Boolean = true,
    val exporting: Boolean = false,
    val result: String? = null,
)

class SettingsViewModel(
    private val repository: GymRepository,
    private val settings: AppSettings,
    private val reminders: ReminderScheduler,
    private val backup: BackupManager,
    private val health: HealthConnectExporter,
    context: Context,
    private val updates: UpdateController,
    private val geminiKeys: GeminiKeyStore,
    private val goalReminders: GoalReminderScheduler? = null,
    private val restTimer: RestTimer? = null,
    private val workoutNotifier: WorkoutStatusNotifier? = null,
    private val autoBackup: AutoBackupManager? = null,
    private val autoFinish: WorkoutAutoFinishManager? = null,
) : ViewModel() {

    private val appContext = context.applicationContext
    private val contentResolver = appContext.contentResolver

    private val _hasGeminiKey = MutableStateFlow(geminiKeys.hasKey)
    val hasGeminiKey: StateFlow<Boolean> = _hasGeminiKey.asStateFlow()

    fun setGeminiKey(value: String) {
        geminiKeys.set(value)
        _hasGeminiKey.value = geminiKeys.hasKey
    }

    fun clearGeminiKey() {
        geminiKeys.clear()
        _hasGeminiKey.value = false
    }

    val state: StateFlow<SettingsState> = settings.state

    /** Состояние проверки и установки обновлений из GitHub. */
    val update: StateFlow<UpdateState> = updates.state

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _health = MutableStateFlow(HealthUiState())
    val healthState: StateFlow<HealthUiState> = _health.asStateFlow()

    val healthPermissions: Set<String> get() = health.permissions

    val healthReadPermissions: Set<String> get() = health.readPermissions

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    init {
        refreshHealth()
    }

    fun notify(message: String) {
        _messages.tryEmit(message)
    }

    // ------------------------------------------------------------- обновления

    fun checkUpdates() = updates.checkNow()

    fun downloadUpdate() = updates.downloadUpdate()

    fun cancelUpdateDownload() = updates.cancelDownload()

    fun retryUpdate() = updates.retry()

    fun openReleasePage(): Boolean = updates.openReleasePage()

    /** Запускает установку и переводит результат в понятное сообщение. */
    fun installUpdate() {
        when (val result = updates.installNow()) {
            InstallLaunch.Started -> Unit
            InstallLaunch.PermissionRequired ->
                _messages.tryEmit("Разреши установку из этого источника и нажми ещё раз")
            is InstallLaunch.Failed -> _messages.tryEmit(result.message)
        }
    }

    // ------------------------------------------------------------ оформление

    fun setTheme(mode: ThemeMode) {
        settings.update { it.copy(themeMode = mode) }
        ru.gigagym.app.ui.widget.WidgetUpdater.request(appContext)
    }

    fun setDynamicColor(value: Boolean) {
        settings.update { it.copy(dynamicColor = value) }
        ru.gigagym.app.ui.widget.WidgetUpdater.request(appContext)
    }

    fun setKeepScreenOn(value: Boolean) = settings.update { it.copy(keepScreenOn = value) }

    // ------------------------------------------------------------ тренировка

    fun setDefaultRest(seconds: Int) =
        settings.update { it.copy(defaultRestSeconds = seconds.coerceIn(10, 900)) }

    fun setDefaultStep(kg: Double) =
        settings.update { it.copy(defaultStepKg = kg.coerceIn(0.25, 50.0)) }

    fun setDeloadEnabled(value: Boolean) =
        settings.update { it.copy(deloadEnabled = value) }

    fun setDeloadWeeks(weeks: Int) =
        settings.update { it.copy(deloadWeeks = weeks.coerceIn(4, 12)) }

    fun setPlateWeights(weights: Set<Double>) =
        settings.update { it.copy(plateWeightsKg = weights.filter { w -> w in 0.25..50.0 }.toSet()) }

    fun setVibrationEnabled(value: Boolean) =
        settings.update { it.copy(vibrationEnabled = value) }

    fun setRestNotificationEnabled(value: Boolean) =
        settings.update { it.copy(restNotificationEnabled = value) }

    fun setAutoFinishEnabled(value: Boolean) {
        settings.update { it.copy(autoFinishEnabled = value) }
        autoFinish?.syncScheduleAsync()
    }

    fun setAutoFinishMinutes(minutes: Int) {
        settings.update {
            it.copy(autoFinishMinutes = WorkoutAutoFinishPolicy.clampTimeoutMinutes(minutes))
        }
        autoFinish?.syncScheduleAsync()
    }

    fun setHealthAutoExport(value: Boolean) =
        settings.update { it.copy(healthAutoExport = value) }

    fun setDailyStepsTarget(value: Int) =
        settings.update { it.copy(dailyStepsTarget = value.coerceIn(500, 100_000)) }

    fun setWaterTrackerEnabled(value: Boolean) =
        settings.update { it.copy(waterTrackerEnabled = value) }

    fun setWaterTargetMl(value: Int) =
        settings.update { it.copy(waterTargetMl = value.coerceIn(500, 10_000)) }

    /** Авторасчёт дневной цели воды по последнему весу тела (35 мл/кг). */
    fun autoCalculateWaterTarget() = viewModelScope.launch {
        val latestWeight = withContext(Dispatchers.IO) {
            repository.bodyWeightsOnce().maxByOrNull { it.epochDay }?.kg
        }
        if (latestWeight == null) {
            _messages.emit("Сначала запиши вес тела в разделе «Прогресс»")
            return@launch
        }
        val recommended = ru.gigagym.app.domain.MealTemplateCodec.recommendedWaterMl(latestWeight)
        setWaterTargetMl(recommended)
        _messages.emit("Цель воды: $recommended мл (по весу ${latestWeight.format()} кг)")
    }

    fun setNutritionKcalTarget(value: Int) =
        settings.update { it.copy(nutritionKcalTarget = value.coerceIn(800, 10_000)) }

    fun setNutritionProteinTarget(value: Int) =
        settings.update { it.copy(nutritionProteinTarget = value.coerceIn(20, 500)) }

    fun setNutritionFatTarget(value: Int) =
        settings.update { it.copy(nutritionFatTarget = value.coerceIn(15, 300)) }

    fun setNutritionCarbsTarget(value: Int) =
        settings.update { it.copy(nutritionCarbsTarget = value.coerceIn(20, 1_000)) }

    // ---------------------------------------------------------- автобэкап в SAF

    fun setAutoBackupFolder(uri: Uri) {
        val manager = autoBackup ?: return
        val persisted = manager.setFolder(uri)
        _messages.tryEmit(
            if (persisted) "Папка автобэкапа выбрана"
            else "Папка выбрана, но система ограничила постоянный доступ",
        )
    }

    fun setAutoBackupEnabled(enabled: Boolean) {
        autoBackup?.setEnabled(enabled)
    }

    fun setAutoBackupIntervalDays(days: Int) {
        autoBackup?.setIntervalDays(days)
    }

    fun setAutoBackupKeepCount(count: Int) {
        autoBackup?.setKeepCount(count)
    }

    fun runAutoBackupNow() = viewModelScope.launch {
        val manager = autoBackup ?: return@launch
        if (_busy.value) return@launch
        _busy.value = true
        when (val outcome = manager.runNow()) {
            is AutoBackupOutcome.Success -> {
                val extra = if (outcome.pruned > 0) " (удалено старых: ${outcome.pruned})" else ""
                _messages.emit("Автобэкап сохранён: ${outcome.fileName}$extra")
            }
            is AutoBackupOutcome.Failure -> {
                _messages.emit(outcome.message)
            }
        }
        _busy.value = false
    }

    /** Читает шаги за сегодня и подтягивает свежий вес из Health Connect. */
    fun importHealth() {
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                runCatching { health.snapshot() }.getOrNull()
            }
            val weight = withContext(Dispatchers.IO) {
                runCatching { health.importLatestWeight() }.getOrNull()
            }
            val parts = buildList {
                snapshot?.steps?.let { add("Шаги сегодня: $it") }
                if (weight != null) add("вес ${weight.format()} кг")
            }
            val text = if (parts.isNotEmpty()) {
                parts.joinToString(" · ")
            } else {
                "Данных о шагах и весе пока нет"
            }
            _health.update { it.copy(result = text) }
            _messages.emit(text)
        }
    }

    // ----------------------------------------------------------- напоминания

    fun setRemindersEnabled(value: Boolean) {
        settings.update { it.copy(remindersEnabled = value) }
        if (value) reminders.reschedule() else reminders.cancelTraining()
    }

    fun toggleReminderDay(day: Int) {
        settings.update {
            val next = if (day in it.reminderDays) it.reminderDays - day else it.reminderDays + day
            it.copy(reminderDays = next)
        }
        reminders.reschedule()
    }

    fun setReminderTime(hour: Int, minute: Int) {
        settings.update {
            it.copy(
                reminderHour = hour.coerceIn(0, 23),
                reminderMinute = minute.coerceIn(0, 59),
            )
        }
        reminders.reschedule()
    }

    fun pauseReminders(days: Int) {
        reminders.pauseUntil(LocalDate.now().plusDays(days.toLong()))
        _messages.tryEmit("Напоминания на паузе $days дней")
    }

    fun resumeReminders() {
        reminders.pauseUntil(null)
        reminders.reschedule()
        _messages.tryEmit("Напоминания снова включены")
    }

    // ---------------------------------------------------------- Health Connect

    fun refreshHealth() {
        viewModelScope.launch {
            _health.update { it.copy(checking = true) }
            val (availability, granted) = withContext(Dispatchers.IO) {
                val status = health.availability()
                val permissions = if (status == HealthAvailability.AVAILABLE) {
                    runCatching { health.grantedPermissions() }.getOrDefault(emptySet())
                } else {
                    emptySet()
                }
                status to permissions
            }
            _health.update {
                it.copy(
                    availability = availability,
                    granted = health.permissions.all { permission -> permission in granted },
                    checking = false,
                )
            }
        }
    }

    fun onHealthPermissionsResult(granted: Set<String>) {
        val allGranted = health.permissions.all { it in granted }
        _health.update { it.copy(granted = allGranted) }
        if (allGranted) {
            exportHealth()
        } else {
            _messages.tryEmit("Без разрешения Health Connect экспорт не начнётся")
        }
    }

    fun exportHealth() {
        viewModelScope.launch {
            _health.update { it.copy(exporting = true) }
            val outcome = withContext(Dispatchers.IO) { runCatching { health.export() } }
            outcome
                .onSuccess { result ->
                    val text = "Выгружено: ${result.sessions.plural(Plurals.sessions)}, " +
                        result.weights.plural(Plurals.weightEntries)
                    _health.update { it.copy(exporting = false, granted = true, result = text) }
                    _messages.emit(text)
                }
                .onFailure { error ->
                    _health.update { it.copy(exporting = false) }
                    _messages.emit(
                        "Health Connect: ${error.message ?: "не удалось выгрузить"}",
                    )
                }
        }
    }

    // ---------------------------------------------------------------- данные

    fun jsonFileName(): String = backup.defaultFileName("backup") + ".json"

    fun csvFileName(): String = backup.defaultFileName("history") + ".csv"

    fun rescheduleReminders() {
        reminders.reschedule()
    }

    fun exportJson(uri: Uri) = viewModelScope.launch {
        if (_busy.value) return@launch
        _busy.value = true
        runCatching {
            val text = backup.exportJson(settings.current)
            withContext(Dispatchers.IO) { write(uri, text) }
        }.onSuccess {
            _messages.emit("JSON-бэкап сохранён")
        }.onFailure {
            _messages.emit("Не удалось сохранить бэкап: ${it.message}")
        }
        _busy.value = false
    }

    fun exportCsv(uri: Uri) = viewModelScope.launch {
        if (_busy.value) return@launch
        _busy.value = true
        runCatching {
            val text = backup.exportCsv()
            withContext(Dispatchers.IO) { write(uri, text) }
        }.onSuccess {
            _messages.emit("CSV с подходами сохранён")
        }.onFailure {
            _messages.emit("Не удалось сохранить CSV: ${it.message}")
        }
        _busy.value = false
    }

    fun importJson(uri: Uri) = viewModelScope.launch {
        if (_busy.value) return@launch
        _busy.value = true
        runCatching {
            withContext(Dispatchers.IO) {
                val text = read(uri) ?: error("Не удалось прочитать файл")
                backup.importJson(text)
            }
        }.onSuccess { result ->
            if (result.success) {
                restTimer?.skip()
                workoutNotifier?.hide()
                result.settings?.let(settings::applyImported)
                repository.ensureCatalogSeeded()
                reminders.reschedule()
                autoFinish?.syncScheduleAsync()
                autoBackup?.syncSchedule()
                _messages.emit(
                    "Импорт готов: ${result.exercises.plural(Plurals.exercises)}, " +
                        "${result.sessions.plural(Plurals.sessions)}, ${result.sets.plural(Plurals.sets)}",
                )
            } else {
                _messages.emit(result.error ?: "Файл не подошёл")
            }
        }.onFailure {
            _messages.emit("Ошибка импорта: ${it.message}")
        }
        _busy.value = false
    }

    /**
     * Полный сброс: репозиторий одной транзакцией чистит дневник и заново
     * засевает каталог с программой, затем удаляются осиротевшие фото,
     * останавливается активный отдых/уведомление и очищаются будильники целей.
     */
    fun resetAllData() = viewModelScope.launch {
        if (_busy.value) return@launch
        _busy.value = true
        runCatching {
            restTimer?.skip()
            workoutNotifier?.hide()
            settings.clearWarmupDone()
            val result = withContext(Dispatchers.IO) {
                repository.resetAllData().also { backup.clearSavedPhotos() }
            }
            settings.update {
                it.copy(
                    programStartEpochDay = LocalDate.now().toEpochDay(),
                    lastDeloadEpochDay = 0L,
                    deloadWeekStartEpochDay = 0L,
                    deloadSnoozeUntilEpochDay = 0L,
                )
            }
            reminders.reschedule()
            goalReminders?.rescheduleAll(clearDelivered = true)
            result
        }.onSuccess { result ->
            _messages.emit(
                "Данные удалены. Каталог восстановлен: " +
                    "${result.exercises.plural(Plurals.exercises)}, программа пересобрана.",
            )
        }.onFailure {
            _messages.emit("Не удалось удалить данные: ${it.message}")
        }
        _busy.value = false
    }

    private fun write(uri: Uri, text: String) {
        contentResolver.openOutputStream(uri)?.use { output ->
            output.write(text.toByteArray(Charsets.UTF_8))
        } ?: error("Файл недоступен для записи")
    }

    private fun read(uri: Uri): String? =
        contentResolver.openInputStream(uri)?.use { BackupManager.readTextLimited(it) }
}
