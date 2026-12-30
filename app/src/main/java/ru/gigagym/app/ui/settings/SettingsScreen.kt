package ru.gigagym.app.ui.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.util.Locale
import ru.gigagym.app.BuildConfig
import ru.gigagym.app.data.health.HealthAvailability
import ru.gigagym.app.data.reminder.ExactAlarms
import ru.gigagym.app.data.reminder.WorkoutAutoFinishPolicy
import ru.gigagym.app.data.model.ThemeMode
import ru.gigagym.app.data.update.UpdateState
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.DividerLine
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.components.TextAction
import ru.gigagym.app.ui.util.NumberInputDialog
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural

@Composable
fun SettingsScreen(viewModel: SettingsViewModel, onBack: (() -> Unit)?) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val health by viewModel.healthState.collectAsStateWithLifecycle()
    val update by viewModel.update.collectAsStateWithLifecycle()
    val hasGeminiKey by viewModel.hasGeminiKey.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }

    var editRest by remember { mutableStateOf(false) }
    var editStep by remember { mutableStateOf(false) }
    var editWeeks by remember { mutableStateOf(false) }
    var editPlates by remember { mutableStateOf(false) }
    var editTime by remember { mutableStateOf(false) }
    var editKcal by remember { mutableStateOf(false) }
    var editStepsTarget by remember { mutableStateOf(false) }
    var editWaterTarget by remember { mutableStateOf(false) }
    var editProtein by remember { mutableStateOf(false) }
    var editFat by remember { mutableStateOf(false) }
    var editCarbs by remember { mutableStateOf(false) }
    var editAutoBackupKeep by remember { mutableStateOf(false) }
    var editGeminiKey by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    // 0 — нет диалога, 1 — первое подтверждение, 2 — окончательное.
    var resetStep by remember { mutableIntStateOf(0) }
    var showLicenses by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { snackbar.showSnackbar(it) }
    }

    var exactAlarmGranted by remember { mutableStateOf(ExactAlarms.isGranted(context)) }
    val exactAlarmSettings = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        exactAlarmGranted = ExactAlarms.isGranted(context)
        if (exactAlarmGranted) {
            viewModel.rescheduleReminders()
        } else {
            viewModel.notify("Без точного будильника уведомления могут опоздать")
        }
    }

    fun requestExactAlarmIfNeeded() {
        if (!ExactAlarms.isGranted(context)) {
            runCatching { ExactAlarms.requestIntent(context)?.let(exactAlarmSettings::launch) }
        }
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            viewModel.setRemindersEnabled(true)
            requestExactAlarmIfNeeded()
        } else {
            viewModel.notify("Без разрешения уведомления не придут")
        }
    }

    val exportJson = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri -> uri?.let(viewModel::exportJson) }

    val exportCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> uri?.let(viewModel::exportCsv) }

    val importJson = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> pendingImport = uri }

    val pickAutoBackupFolder = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri -> uri?.let(viewModel::setAutoBackupFolder) }

    val healthPermissions = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { granted -> viewModel.onHealthPermissionsResult(granted) }

    val healthReadPermissions = rememberLauncherForActivityResult(
        PermissionController.createRequestPermissionResultContract(),
    ) { granted ->
        if (granted.any { it in viewModel.healthReadPermissions }) {
            viewModel.importHealth()
        } else {
            viewModel.notify("Без доступа к чтению данные из Health Connect не придут")
        }
    }

    fun toggleReminders(checked: Boolean) {
        val needsPermission = Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (checked && needsPermission) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.setRemindersEnabled(checked)
            if (checked) requestExactAlarmIfNeeded()
        }
    }

    Scaffold(
        topBar = { ScreenTopBar(title = "Настройки", onBack = onBack) },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (update is UpdateState.Available ||
                update is UpdateState.Downloading ||
                update is UpdateState.ReadyToInstall
            ) {
                item {
                    UpdateBanner(
                        state = update,
                        onDownload = viewModel::downloadUpdate,
                        onCancel = viewModel::cancelUpdateDownload,
                        onInstall = viewModel::installUpdate,
                    )
                }
            }

            item { SectionTitle("Оформление") }
            item {
                AppCard {
                    Text("Тема", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = state.themeMode == mode,
                                onClick = { viewModel.setTheme(mode) },
                                label = { Text(mode.label) },
                            )
                        }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Spacer(Modifier.height(8.dp))
                        SwitchRow(
                            title = "Цвета обоев (Material You)",
                            subtitle = "По умолчанию используется фирменная зелёная палитра",
                            checked = state.dynamicColor,
                            onCheckedChange = viewModel::setDynamicColor,
                        )
                    }
                }
            }

            item { SectionTitle("Тренировка") }
            item {
                AppCard {
                    SwitchRow(
                        title = "Не гасить экран",
                        subtitle = "Пока идёт тренировка",
                        checked = state.keepScreenOn,
                        onCheckedChange = viewModel::setKeepScreenOn,
                    )
                    SwitchRow(
                        title = "Вибрация в отдыхе",
                        subtitle = "Короткий сигнал в конце отдыха",
                        checked = state.vibrationEnabled,
                        onCheckedChange = viewModel::setVibrationEnabled,
                    )
                    SwitchRow(
                        title = "Уведомление отдыха",
                        subtitle = "Отсчёт и сигнал, когда отдых закончился",
                        checked = state.restNotificationEnabled,
                        onCheckedChange = viewModel::setRestNotificationEnabled,
                    )
                    SwitchRow(
                        title = "Автозавершение тренировки",
                        subtitle = if (state.autoFinishEnabled) {
                            "Через ${formatAutoFinishTimeout(state.autoFinishMinutes)} без новых подходов"
                        } else {
                            "Если забыл завершить после тренировки"
                        },
                        checked = state.autoFinishEnabled,
                        onCheckedChange = viewModel::setAutoFinishEnabled,
                    )
                    if (state.autoFinishEnabled) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            WorkoutAutoFinishPolicy.presetMinutes.forEach { minutes ->
                                FilterChip(
                                    selected = state.autoFinishMinutes == minutes,
                                    onClick = { viewModel.setAutoFinishMinutes(minutes) },
                                    label = { Text(formatAutoFinishTimeout(minutes)) },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    ValueRow(
                        title = "Отдых для новых упражнений",
                        value = "${state.defaultRestSeconds} с",
                        onClick = { editRest = true },
                    )
                    ValueRow(
                        title = "Шаг веса для новых упражнений",
                        value = "${state.defaultStepKg.format()} кг",
                        onClick = { editStep = true },
                    )
                    ValueRow(
                        title = "Блины в зале",
                        value = state.plateWeightsKg.sortedDescending()
                            .joinToString(" · ") { it.format() },
                        onClick = { editPlates = true },
                    )
                    Text(
                        "У существующих упражнений отдых и шаг задаются в карточке. Шаг применяется в подсказке веса.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item { SectionTitle("Напоминания") }
            item {
                AppCard {
                    SwitchRow(
                        title = "Напоминать о тренировке",
                        subtitle = "В выбранные дни и время",
                        checked = state.remindersEnabled,
                        onCheckedChange = { toggleReminders(it) },
                    )
                    if (!exactAlarmGranted) {
                        TextAction("Разрешить точные будильники", onClick = { requestExactAlarmIfNeeded() })
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        (1..7).forEach { day ->
                            val selected = day in state.reminderDays
                            Surface(
                                onClick = { viewModel.toggleReminderDay(day) },
                                shape = MaterialTheme.shapes.small,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                contentColor = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                ) {
                                    Text(
                                        Schedule.dayShortName(day),
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                    ValueRow(
                        title = "Время напоминания",
                        value = Dates.clock(state.reminderHour, state.reminderMinute),
                        onClick = { editTime = true },
                    )
                    val paused = state.remindersPausedUntilEpochDay > LocalDate.now().toEpochDay()
                    if (paused) {
                        Text(
                            "Пауза до ${Dates.shortWithYear(LocalDate.ofEpochDay(state.remindersPausedUntilEpochDay))}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    if (paused) {
                        QuietButton(
                            text = "Возобновить напоминания",
                            onClick = viewModel::resumeReminders,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        QuietButton(
                            text = "Пауза на 2 недели",
                            onClick = { viewModel.pauseReminders(14) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item { SectionTitle("Разгрузка") }
            item {
                AppCard {
                    SwitchRow(
                        title = "Предлагать разгрузку",
                        subtitle = "Веса 70–80 % и на подход меньше",
                        checked = state.deloadEnabled,
                        onCheckedChange = viewModel::setDeloadEnabled,
                    )
                    ValueRow(
                        title = "Каждые",
                        value = state.deloadWeeks.plural(Plurals.weeks),
                        onClick = { editWeeks = true },
                    )
                    if (!state.deloadEnabled) {
                        Text(
                            "Разгрузка отключена: приложение не будет предлагать облегчённые недели.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item { SectionTitle("Данные") }
            item {
                AppCard {
                    Text(
                        "JSON: полный бэкап (упражнения, фото, расписание, история, вес тела и кардио). " +
                            "CSV: таблица истории подходов.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        BigButton(
                            text = "Экспорт JSON",
                            onClick = { exportJson.launch(viewModel.jsonFileName()) },
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                        )
                        QuietButton(
                            text = "Экспорт CSV",
                            onClick = { exportCsv.launch(viewModel.csvFileName()) },
                            enabled = !busy,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    QuietButton(
                        text = "Импорт JSON",
                        onClick = {
                            importJson.launch(
                                arrayOf("application/json", "text/plain", "application/octet-stream"),
                            )
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (busy) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Работаю с файлом…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Импорт заменяет всё содержимое базы, включая настройки из файла. " +
                            "Сначала сделай экспорт, если не уверен.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Spacer(Modifier.height(14.dp))
                    DividerLine()
                    Spacer(Modifier.height(14.dp))
                    Text("Автобэкап в папку (офлайн)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Периодически сохраняет JSON-копию в выбранную локальную папку " +
                            "(можно выбрать папку, синхронизируемую через Syncthing/облако).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    val folderSelected = state.autoBackupTreeUri.isNotBlank()
                    SwitchRow(
                        title = "Включить автобэкап",
                        subtitle = if (folderSelected) {
                            "Каждые ${state.autoBackupIntervalDays} дн. · хранить ${state.autoBackupKeepCount} копий"
                        } else {
                            "Сначала выбери папку"
                        },
                        checked = state.autoBackupEnabled && folderSelected,
                        onCheckedChange = { checked ->
                            if (checked && !folderSelected) {
                                pickAutoBackupFolder.launch(null)
                            } else {
                                viewModel.setAutoBackupEnabled(checked)
                            }
                        },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = state.autoBackupIntervalDays == 1,
                            onClick = { viewModel.setAutoBackupIntervalDays(1) },
                            label = { Text("Раз в день") },
                        )
                        FilterChip(
                            selected = state.autoBackupIntervalDays == 7,
                            onClick = { viewModel.setAutoBackupIntervalDays(7) },
                            label = { Text("Раз в неделю") },
                        )
                    }
                    ValueRow(
                        title = "Хранить копий",
                        value = state.autoBackupKeepCount.toString(),
                        onClick = { editAutoBackupKeep = true },
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        QuietButton(
                            text = if (folderSelected) "Сменить папку" else "Выбрать папку",
                            onClick = { pickAutoBackupFolder.launch(null) },
                            modifier = Modifier.weight(1f),
                        )
                        if (folderSelected) {
                            BigButton(
                                text = "Сделать сейчас",
                                onClick = viewModel::runAutoBackupNow,
                                tonal = true,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (state.autoBackupLastEpochMillis > 0L) {
                        val lastDate = java.time.Instant.ofEpochMilli(state.autoBackupLastEpochMillis)
                            .atZone(java.time.ZoneId.systemDefault())
                            .toLocalDate()
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Последний автобэкап: ${ru.gigagym.app.util.Dates.shortWithYear(lastDate)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (state.autoBackupLastError.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            state.autoBackupLastError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    DividerLine()
                    Spacer(Modifier.height(14.dp))
                    QuietButton(
                        text = "Удалить все данные",
                        onClick = { resetStep = 1 },
                        enabled = !busy,
                        destructive = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Удалит дневник, историю, цели, метрики и свои упражнения. " +
                            "Встроенный каталог и стартовая программа восстановятся автоматически.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item { SectionTitle("Шаги и Health Connect") }
            item {
                AppCard {
                    ValueRow(
                        title = "Дневная цель шагов",
                        value = state.dailyStepsTarget.toString(),
                        onClick = { editStepsTarget = true },
                    )
                    Spacer(Modifier.height(10.dp))
                    DividerLine()
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Синхронизация с Health Connect",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    when {
                        health.checking -> Text(
                            "Проверяю доступность…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        health.availability == HealthAvailability.AVAILABLE -> {
                            Text(
                                "Health Connect доступен. GigaGym записывает завершённые " +
                                    "тренировки и вес тела, а с твоего разрешения читает " +
                                    "шаги за сегодня и вес.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            SwitchRow(
                                title = "Выгружать после тренировки",
                                subtitle = if (health.granted) {
                                    "Автоматически в Health Connect"
                                } else {
                                    "Потребуется разрешение на запись"
                                },
                                checked = state.healthAutoExport,
                                onCheckedChange = { checked ->
                                    viewModel.setHealthAutoExport(checked)
                                    if (checked && !health.granted) {
                                        healthPermissions.launch(viewModel.healthPermissions)
                                    }
                                },
                            )
                            Spacer(Modifier.height(12.dp))
                            BigButton(
                                text = when {
                                    health.exporting -> "Выгружаю…"
                                    health.granted -> "Выгрузить в Health Connect"
                                    else -> "Разрешить и выгрузить"
                                },
                                onClick = {
                                    if (health.granted) {
                                        viewModel.exportHealth()
                                    } else {
                                        healthPermissions.launch(viewModel.healthPermissions)
                                    }
                                },
                                enabled = !health.exporting,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            TextAction(
                                "Импортировать шаги и вес",
                                onClick = {
                                    healthReadPermissions.launch(viewModel.healthReadPermissions)
                                },
                            )
                            health.result?.let { result ->
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    result,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Выгружаются только завершённые тренировки и замеры веса; " +
                                    "повторная выгрузка обновляет те же записи. Импорт чтения " +
                                    "запускается вручную.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        health.availability == HealthAvailability.UPDATE_REQUIRED -> Text(
                            "Health Connect установлен, но его нужно обновить. " +
                                "Обнови приложение Health Connect и вернись сюда.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )

                        health.availability == HealthAvailability.NOT_INSTALLED -> {
                            Text(
                                "Health Connect не установлен. Без него экспорт недоступен, " +
                                    "остальные функции работают как обычно.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(8.dp))
                            QuietButton(
                                text = "Открыть Play Маркет",
                                onClick = { openHealthConnectStore(context, viewModel) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }

                        else -> Text(
                            "На этом устройстве Health Connect недоступен. " +
                                "Остальные функции работают как обычно.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            item { SectionTitle("Питание") }
            item {
                AppCard {
                    ValueRow(
                        title = "Цель, ккал",
                        value = state.nutritionKcalTarget.toString(),
                        onClick = { editKcal = true },
                    )
                    ValueRow(
                        title = "Белок, г",
                        value = state.nutritionProteinTarget.toString(),
                        onClick = { editProtein = true },
                    )
                    ValueRow(
                        title = "Жиры, г",
                        value = state.nutritionFatTarget.toString(),
                        onClick = { editFat = true },
                    )
                    ValueRow(
                        title = "Углеводы, г",
                        value = state.nutritionCarbsTarget.toString(),
                        onClick = { editCarbs = true },
                    )
                    Spacer(Modifier.height(10.dp))
                    DividerLine()
                    Spacer(Modifier.height(10.dp))
                    SwitchRow(
                        title = "Трекер воды",
                        subtitle = "Показывать карточку воды на главном и в «Питании»",
                        checked = state.waterTrackerEnabled,
                        onCheckedChange = viewModel::setWaterTrackerEnabled,
                    )
                    if (state.waterTrackerEnabled) {
                        ValueRow(
                            title = "Цель воды, мл",
                            value = "${state.waterTargetMl} мл",
                            onClick = { editWaterTarget = true },
                        )
                        TextAction(
                            "Рассчитать от веса тела (35 мл/кг)",
                            onClick = viewModel::autoCalculateWaterTarget,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    DividerLine()
                    Spacer(Modifier.height(6.dp))
                    ValueRow(
                        title = "Ключ Gemini API",
                        value = if (hasGeminiKey) "задан" else "не задан",
                        onClick = { editGeminiKey = true },
                    )
                    Text(
                        "Ключ хранится только на устройстве и не попадает в резервную копию. " +
                            "Оценка еды идёт в Gemini с твоим ключом и твоим лимитом.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            item { SectionTitle("О приложении") }
            item {
                AppCard {
                    Text(
                        "GigaGym ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Офлайн-дневник тренировок. Данные и фото не уходят в сеть: " +
                            "для обновлений приложение обращается только к GitHub.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    UpdateBlock(
                        state = update,
                        onCheck = viewModel::checkUpdates,
                        onDownload = viewModel::downloadUpdate,
                        onCancel = viewModel::cancelUpdateDownload,
                        onRetry = viewModel::retryUpdate,
                        onInstall = viewModel::installUpdate,
                        onOpenRelease = {
                            if (!viewModel.openReleasePage()) {
                                viewModel.notify("Не удалось открыть страницу релиза")
                            }
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    TextAction(
                        text = "Исходный код на GitHub",
                        onClick = { openLink(context, GITHUB_URL, viewModel) },
                    )
                    TextAction(
                        text = "Сообщить о проблеме",
                        onClick = { openLink(context, "$GITHUB_URL/issues", viewModel) },
                    )
                    TextAction(text = "Лицензии", onClick = { showLicenses = true })
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Единицы: килограммы, секунды, километры.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (editRest) {
        NumberInputDialog(
            title = "Отдых по умолчанию",
            initial = state.defaultRestSeconds.toDouble(),
            unit = "секунд",
            allowDecimal = false,
            onDismiss = { editRest = false },
            onConfirm = {
                editRest = false
                viewModel.setDefaultRest(it.toInt())
            },
        )
    }
    if (editStep) {
        NumberInputDialog(
            title = "Шаг веса",
            initial = state.defaultStepKg,
            unit = "кг",
            onDismiss = { editStep = false },
            onConfirm = {
                editStep = false
                viewModel.setDefaultStep(it)
            },
        )
    }
    if (editWeeks) {
        NumberInputDialog(
            title = "Разгрузка каждые",
            initial = state.deloadWeeks.toDouble(),
            unit = "недель",
            allowDecimal = false,
            onDismiss = { editWeeks = false },
            onConfirm = {
                editWeeks = false
                viewModel.setDeloadWeeks(it.toInt())
            },
        )
    }
    if (editPlates) {
        PlateWeightsDialog(
            initial = state.plateWeightsKg,
            onDismiss = { editPlates = false },
            onConfirm = { weights ->
                editPlates = false
                viewModel.setPlateWeights(weights)
            },
        )
    }
    if (editStepsTarget) {
        NumberInputDialog(
            title = "Дневная цель шагов",
            initial = state.dailyStepsTarget.toDouble(),
            unit = "шагов",
            allowDecimal = false,
            onDismiss = { editStepsTarget = false },
            onConfirm = {
                editStepsTarget = false
                viewModel.setDailyStepsTarget(it.toInt())
            },
        )
    }
    if (editWaterTarget) {
        NumberInputDialog(
            title = "Дневная цель воды",
            initial = state.waterTargetMl.toDouble(),
            unit = "мл",
            allowDecimal = false,
            onDismiss = { editWaterTarget = false },
            onConfirm = {
                editWaterTarget = false
                viewModel.setWaterTargetMl(it.toInt())
            },
        )
    }
    if (editKcal) {
        NumberInputDialog(
            title = "Цель по калориям",
            initial = state.nutritionKcalTarget.toDouble(),
            unit = "ккал",
            allowDecimal = false,
            onDismiss = { editKcal = false },
            onConfirm = {
                editKcal = false
                viewModel.setNutritionKcalTarget(it.toInt())
            },
        )
    }
    if (editProtein) {
        NumberInputDialog(
            title = "Цель по белку",
            initial = state.nutritionProteinTarget.toDouble(),
            unit = "грамм",
            allowDecimal = false,
            onDismiss = { editProtein = false },
            onConfirm = {
                editProtein = false
                viewModel.setNutritionProteinTarget(it.toInt())
            },
        )
    }
    if (editFat) {
        NumberInputDialog(
            title = "Цель по жирам",
            initial = state.nutritionFatTarget.toDouble(),
            unit = "грамм",
            allowDecimal = false,
            onDismiss = { editFat = false },
            onConfirm = {
                editFat = false
                viewModel.setNutritionFatTarget(it.toInt())
            },
        )
    }
    if (editCarbs) {
        NumberInputDialog(
            title = "Цель по углеводам",
            initial = state.nutritionCarbsTarget.toDouble(),
            unit = "грамм",
            allowDecimal = false,
            onDismiss = { editCarbs = false },
            onConfirm = {
                editCarbs = false
                viewModel.setNutritionCarbsTarget(it.toInt())
            },
        )
    }
    if (editAutoBackupKeep) {
        NumberInputDialog(
            title = "Хранить автобэкапов",
            initial = state.autoBackupKeepCount.toDouble(),
            unit = "копий",
            allowDecimal = false,
            onDismiss = { editAutoBackupKeep = false },
            onConfirm = {
                editAutoBackupKeep = false
                viewModel.setAutoBackupKeepCount(it.toInt())
            },
        )
    }
    if (editGeminiKey) {
        GeminiKeyDialog(
            hasKey = hasGeminiKey,
            onDismiss = { editGeminiKey = false },
            onSave = {
                viewModel.setGeminiKey(it)
                editGeminiKey = false
            },
            onClear = {
                viewModel.clearGeminiKey()
                editGeminiKey = false
            },
        )
    }
    if (editTime) {
        ReminderTimeDialog(
            hour = state.reminderHour,
            minute = state.reminderMinute,
            onDismiss = { editTime = false },
            onConfirm = { hour, minute ->
                editTime = false
                viewModel.setReminderTime(hour, minute)
            },
        )
    }

    pendingImport?.let { uri ->
        ImportBackupConfirmDialog(
            onDismiss = { pendingImport = null },
            onConfirm = {
                pendingImport = null
                viewModel.importJson(uri)
            },
        )
    }

    if (resetStep == 1) {
        ResetDataStepOneDialog(
            onDismiss = { resetStep = 0 },
            onContinue = { resetStep = 2 },
        )
    }

    if (resetStep == 2) {
        ResetDataStepTwoDialog(
            onDismiss = { resetStep = 0 },
            onConfirm = {
                resetStep = 0
                viewModel.resetAllData()
            },
        )
    }

    if (showLicenses) {
        LicensesDialog(onDismiss = { showLicenses = false })
    }
}

@Composable
private fun UpdateBanner(
    state: UpdateState,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onInstall: () -> Unit,
) {
    val title = when (state) {
        is UpdateState.Available -> "Доступно обновление ${state.release.versionName}"
        is UpdateState.Downloading -> "Скачивается ${state.release.versionName}…"
        is UpdateState.ReadyToInstall -> "Версия ${state.release.versionName} готова к установке"
        else -> return
    }
    AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "Обновление из GitHub Releases.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
        Spacer(Modifier.height(8.dp))
        when (state) {
            is UpdateState.Available -> BigButton(
                text = "Скачать",
                onClick = onDownload,
                modifier = Modifier.fillMaxWidth(),
            )

            is UpdateState.Downloading -> QuietButton(
                text = "Отменить",
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
            )

            is UpdateState.ReadyToInstall -> BigButton(
                text = "Установить",
                onClick = onInstall,
                modifier = Modifier.fillMaxWidth(),
                tonal = true,
            )

            else -> Unit
        }
    }
}

@Composable
private fun UpdateBlock(
    state: UpdateState,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onInstall: () -> Unit,
    onOpenRelease: () -> Unit,
) {
    val hintStyle = MaterialTheme.typography.bodySmall
    val hintColor = MaterialTheme.colorScheme.onSurfaceVariant
    when (state) {
        UpdateState.Idle -> {
            Text(
                "Обновления проверяются при запуске, но не чаще раза в сутки.",
                style = hintStyle,
                color = hintColor,
            )
            Spacer(Modifier.height(8.dp))
            QuietButton(
                text = "Проверить обновления",
                onClick = onCheck,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        UpdateState.Checking -> {
            Text("Проверяем обновления…", style = hintStyle, color = hintColor)
            Spacer(Modifier.height(8.dp))
            QuietButton(
                text = "Проверить обновления",
                onClick = onCheck,
                modifier = Modifier.fillMaxWidth(),
                enabled = false,
            )
        }

        is UpdateState.UpToDate -> {
            Text("Установлена последняя версия.", style = hintStyle, color = hintColor)
            Spacer(Modifier.height(8.dp))
            QuietButton(
                text = "Проверить ещё раз",
                onClick = onCheck,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is UpdateState.Available -> {
            Text(
                "Доступна версия ${state.release.versionName}.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                "Скачай обновление — установку подтвердишь в системном окне.",
                style = hintStyle,
                color = hintColor,
            )
            Spacer(Modifier.height(8.dp))
            BigButton(
                text = "Скачать ${state.release.versionName}",
                onClick = onDownload,
                modifier = Modifier.fillMaxWidth(),
            )
            TextAction(text = "Что нового", onClick = onOpenRelease)
        }

        is UpdateState.Downloading -> {
            Text(
                "Скачиваем версию ${state.release.versionName}…",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                downloadProgressText(state.bytes, state.totalBytes),
                style = hintStyle,
                color = hintColor,
            )
            Spacer(Modifier.height(8.dp))
            QuietButton(
                text = "Отменить",
                onClick = onCancel,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        is UpdateState.ReadyToInstall -> {
            Text(
                "Версия ${state.release.versionName} скачана и проверена.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                "Откроется системный установщик — подтверди установку.",
                style = hintStyle,
                color = hintColor,
            )
            Spacer(Modifier.height(8.dp))
            BigButton(
                text = "Установить",
                onClick = onInstall,
                modifier = Modifier.fillMaxWidth(),
                tonal = true,
            )
            TextAction(text = "Открыть страницу релиза", onClick = onOpenRelease)
        }

        is UpdateState.Error -> {
            Text(
                state.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(8.dp))
            BigButton(
                text = "Повторить",
                onClick = onRetry,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun downloadProgressText(bytes: Long, totalBytes: Long?): String =
    if (totalBytes != null && totalBytes > 0L) {
        val percent = (bytes * 100 / totalBytes).toInt().coerceIn(0, 100)
        "$percent% — ${megabytes(bytes)} из ${megabytes(totalBytes)}"
    } else {
        "Скачано ${megabytes(bytes)}"
    }

private fun megabytes(bytes: Long): String =
    String.format(Locale.ROOT, "%.1f МБ", bytes / (1024.0 * 1024.0))

private const val GITHUB_URL = "https://github.com/Nezerkill/GigaGym"

private fun openLink(context: Context, url: String, viewModel: SettingsViewModel) {
    val opened = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    }.isSuccess
    if (!opened) viewModel.notify("Не удалось открыть ссылку")
}

private fun openHealthConnectStore(context: Context, viewModel: SettingsViewModel) {
    val packageId = "com.google.android.apps.healthdata"
    val opened = runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=$packageId".toUri()))
    }.isSuccess || runCatching {
        context.startActivity(
            Intent(
                Intent.ACTION_VIEW,
                "https://play.google.com/store/apps/details?id=$packageId".toUri(),
            ),
        )
    }.isSuccess
    if (!opened) viewModel.notify("Не удалось открыть Play Маркет")
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun ValueRow(title: String, value: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

private fun formatAutoFinishTimeout(minutes: Int): String = when {
    minutes % 60 == 0 && minutes >= 120 -> "${minutes / 60} ч"
    else -> "$minutes мин"
}
