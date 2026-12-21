package ru.gigagym.app.ui.workout

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.data.reminder.ExactAlarms
import ru.gigagym.app.data.media.previewPhoto
import ru.gigagym.app.domain.PlateCalculator
import ru.gigagym.app.domain.WarmupCalculator
import ru.gigagym.app.domain.format
import ru.gigagym.app.domain.PainZone
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.ExercisePhoto
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.RestProgress
import ru.gigagym.app.ui.library.ExercisePickerSheet
import ru.gigagym.app.ui.util.FinishWorkoutDialog
import ru.gigagym.app.ui.util.NumberInputDialog
import ru.gigagym.app.ui.util.ConfirmDialog
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural

@Composable
fun WorkoutScreen(
    viewModel: WorkoutViewModel,
    keepScreenOn: Boolean,
    plateWeightsKg: Set<Double>,
    onBack: () -> Unit,
    onOpenExercise: (Long) -> Unit,
    onFinished: (Long) -> Unit,
    onDiscarded: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val painState by viewModel.painState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    var showFinish by remember { mutableStateOf(false) }
    var showCancel by remember { mutableStateOf(false) }
    var showEmptyFinish by remember { mutableStateOf(false) }
    var showDiscardedFinish by remember { mutableStateOf(false) }
    // Пустую тренировку не отправляем в диалог заметки: сразу объясняем выбор.
    val requestFinish = {
        if (!state.loading && !state.hasWorkingSets) {
            showEmptyFinish = true
        } else {
            showFinish = true
        }
    }
    var showGeneralWarmup by rememberSaveable { mutableStateOf(true) }
    var editingSet by remember { mutableStateOf<WorkSetUi?>(null) }
    var editingNote by remember { mutableStateOf<WorkoutItemUi?>(null) }
    var askedExactAlarm by remember { mutableStateOf(false) }
    val isResting by remember(viewModel) {
        viewModel.rest.map { it.isResting }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = false)
    val sortedPlates = remember(plateWeightsKg) { plateWeightsKg.sortedDescending() }
    val exactAlarmLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        if (!ExactAlarms.isGranted(context)) {
            scope.launch { snackbar.showSnackbar("Без точного будильника сигнал отдыха может опоздать") }
        }
    }

    LaunchedEffect(isResting) {
        if (isResting && !askedExactAlarm && !ExactAlarms.isGranted(context)) {
            askedExactAlarm = true
            val result = snackbar.showSnackbar(
                message = "Точный будильник выключен: сигнал отдыха может опоздать",
                actionLabel = "Разрешить",
            )
            if (result == SnackbarResult.ActionPerformed) {
                runCatching { ExactAlarms.requestIntent(context)?.let(exactAlarmLauncher::launch) }
            }
        }
    }
    var pickerForAdd by remember { mutableStateOf(false) }
    var pickerForReplace by remember { mutableStateOf<Long?>(null) }
    var pendingReplace by remember { mutableStateOf<Pair<Long, Long>?>(null) }
    // Стабильный список для пикера: не пересоздаётся на каждую рекомпозицию.
    val allExercises = remember(state.exerciseById) { state.exerciseById.values.toList() }

    DisposableEffect(keepScreenOn, state.hasSession) {
        view.keepScreenOn = keepScreenOn && state.hasSession
        onDispose { view.keepScreenOn = false }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is WorkoutEvent.RestFinished -> {
                    if (viewModel.vibrationEnabled) vibrate(context)
                    scope.launch {
                        snackbar.showSnackbar("Отдых закончился — следующий подход")
                    }
                }
                is WorkoutEvent.Failed -> scope.launch {
                    snackbar.showSnackbar(event.message)
                }
                is WorkoutEvent.SetDeleted -> scope.launch {
                    val result = snackbar.showSnackbar("Подход удалён", actionLabel = "Отменить")
                    if (result == SnackbarResult.ActionPerformed) viewModel.restoreSet(event.set)
                }
                is WorkoutEvent.PersonalRecord -> scope.launch {
                    snackbar.showSnackbar(
                        "Новый рекорд: ${event.exercise} · ${event.weightKg.format()} кг × ${event.reps}",
                    )
                }
                WorkoutEvent.EmptyWorkout -> showEmptyFinish = true
                WorkoutEvent.WorkoutDiscarded -> showDiscardedFinish = true
            }
        }
    }

    Scaffold(
        topBar = {
            // Тик хронометра читаем внутри topBar: иначе он рекомпозировал бы весь экран.
            val elapsedSec by viewModel.elapsedSec.collectAsStateWithLifecycle()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Назад")
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        state.title.ifBlank { "Тренировка" },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "${Dates.elapsed(elapsedSec)} · ${state.totalWorkingSets}/${state.plannedSets.plural(Plurals.sets)}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.hasSession) {
                    TextButton(onClick = requestFinish) {
                        Text("Завершить", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            // Отдых тикает отдельно и не должен пересобирать список подходов.
            val rest by viewModel.rest.collectAsStateWithLifecycle()
            if (rest.isResting) {
                RestBar(
                    remaining = rest.remaining,
                    total = rest.total,
                    exercise = rest.exerciseName,
                    onSkip = viewModel::skipRest,
                    onAdd = { viewModel.addRest(30) },
                    onSubtract = { viewModel.subtractRest(30) },
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            LoadingScreen(Modifier.padding(padding))
        } else if (!state.hasSession) {
            Box(Modifier.padding(padding)) {
                EmptyState(
                    title = "Активной тренировки нет",
                    text = "Начни тренировку с главного экрана — и подходы будут записываться здесь.",
                    actionText = "На главный",
                    onAction = onBack,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (showGeneralWarmup) {
                    item(key = "general-warmup") {
                        GeneralWarmupCard(
                            onStartTimer = { viewModel.startWarmupTimer() },
                            onDone = { showGeneralWarmup = false },
                        )
                    }
                }

                if (state.deloadActive) {
                    item {
                        AppCard(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                            Text(
                                "Разгрузочная неделя",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            Text(
                                "Веса снижены до 75 %, подходов на один меньше. Так и задумано.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                    }
                }

                itemsIndexed(state.items, key = { _, it -> it.sessionExerciseId }) { index, item ->
                    val canMoveUp = index > 0
                    val canMoveDown = index < state.items.lastIndex
                    if (item.isSkipped) {
                        SkippedExerciseCard(
                            item = item,
                            onUnskip = { viewModel.setSkipped(item, false) },
                            onRemove = { viewModel.removeExercise(item.sessionExerciseId) },
                        )
                    } else {
                        WorkoutExerciseCard(
                            item = item,
                            canMoveUp = canMoveUp,
                            canMoveDown = canMoveDown,
                            onMoveUp = { viewModel.moveExercise(item.sessionExerciseId, -1) },
                            onMoveDown = { viewModel.moveExercise(item.sessionExerciseId, 1) },
                            painToday = painState.today[item.exercise.id].orEmpty(),
                            painWarning = painState.warnings[item.exercise.id],
                            onTogglePain = { zone -> viewModel.togglePain(item.exercise.id, zone) },
                            onLog = { weight, reps, seconds, meters, rir, warmup ->
                                viewModel.logSet(
                                    item, weight, reps, rir, warmup,
                                    durationSeconds = seconds,
                                    distanceMeters = meters,
                                )
                            },
                            onWarmup = { weight -> viewModel.addWarmup(item, weight) },
                            onDeleteSet = viewModel::deleteSet,
                            onEditSet = { editingSet = it },
                            onEditNote = { editingNote = it },
                            availablePlates = sortedPlates,
                            onReplace = { pickerForReplace = item.sessionExerciseId },
                            onOpenDetail = { onOpenExercise(item.exercise.id) },
                            onRemove = { viewModel.removeExercise(item.sessionExerciseId) },
                            onSkip = { viewModel.setSkipped(item, true) },
                            onNeedWeight = { },
                            onMessage = { scope.launch { snackbar.showSnackbar(it) } },
                        )
                    }
                }

                item {
                    QuietButton(
                        text = "Добавить упражнение",
                        onClick = { pickerForAdd = true },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                item {
                    BigButton(
                        text = "Завершить тренировку",
                        onClick = requestFinish,
                        modifier = Modifier.fillMaxWidth(),
                        tonal = true,
                    )
                }

                item {
                    QuietButton(
                        text = "Отменить тренировку",
                        onClick = { showCancel = true },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }

    if (showFinish) {
        FinishWorkoutDialog(
            onDismiss = { showFinish = false },
            onConfirm = { note, feeling ->
                showFinish = false
                viewModel.finish(note, feeling, onFinished)
            },
        )
    }

    if (showEmptyFinish) {
        ConfirmDialog(
            title = "Нет рабочих подходов",
            text = "Тренировка без рабочих подходов не попадёт в историю. " +
                "Выйти без записи или вернуться и записать подход?",
            confirmText = "Выйти без записи",
            dismissText = "Продолжить",
            destructive = true,
            onConfirm = {
                showEmptyFinish = false
                viewModel.cancel(onDiscarded)
            },
            onDismiss = { showEmptyFinish = false },
        )
    }

    if (showDiscardedFinish) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("Тренировка не сохранена") },
            text = {
                Text(
                    "В ней не было рабочих подходов, поэтому она удалена и не попадёт " +
                        "в историю, объём и серию.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showDiscardedFinish = false
                    onDiscarded()
                }) { Text("Понятно") }
            },
        )
    }

    if (showCancel) {
        ConfirmDialog(
            title = "Отменить тренировку?",
            text = "Записанные подходы будут удалены, тренировка не попадёт в историю.",
            confirmText = "Отменить тренировку",
            dismissText = "Продолжить",
            destructive = true,
            onConfirm = {
                showCancel = false
                viewModel.cancel(onBack)
            },
            onDismiss = { showCancel = false },
        )
    }

    if (pickerForAdd) {
        ExercisePickerSheet(
            exercises = allExercises,
            title = "Добавить упражнение",
            onDismiss = { pickerForAdd = false },
            onPick = { exercise ->
                pickerForAdd = false
                viewModel.addExercise(exercise.id)
            },
        )
    }

    pickerForReplace?.let { sessionExerciseId ->
        ExercisePickerSheet(
            exercises = allExercises,
            title = "Заменить упражнение",
            onDismiss = { pickerForReplace = null },
            onPick = { exercise ->
                pickerForReplace = null
                pendingReplace = sessionExerciseId to exercise.id
            },
        )
    }

    pendingReplace?.let { (sessionExerciseId, newExerciseId) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingReplace = null },
            title = { Text("Заменить упражнение") },
            text = { Text("Только на сегодня или поменять этот день в расписании навсегда?") },
            confirmButton = {
                TextButton(onClick = {
                    pendingReplace = null
                    viewModel.replaceExercise(sessionExerciseId, newExerciseId, forever = true)
                }) { Text("Навсегда") }
            },
            dismissButton = {
                TextButton(onClick = {
                    pendingReplace = null
                    viewModel.replaceExercise(sessionExerciseId, newExerciseId, forever = false)
                }) { Text("Только сегодня") }
            },
        )
    }

    editingSet?.let { set ->
        EditSetDialog(
            set = set,
            onDismiss = { editingSet = null },
            onConfirm = { weight, reps, distance, rir, note ->
                editingSet = null
                viewModel.editSet(set.id, weight, reps, rir, note, distance)
            },
        )
    }

    editingNote?.let { item ->
        var note by remember(item.sessionExerciseId) { mutableStateOf(item.note) }
        AlertDialog(
            onDismissRequest = { editingNote = null },
            title = { Text("Заметка · ${item.exercise.name}") },
            text = {
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text("Техника, ощущения, настройки тренажёра") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.setExerciseNote(item, note)
                    editingNote = null
                }) { Text("Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { editingNote = null }) { Text("Отмена") }
            },
        )
    }
}

@Composable
private fun EditSetDialog(
    set: WorkSetUi,
    onDismiss: () -> Unit,
    onConfirm: (weightKg: Double, reps: Int, distanceMeters: Double?, rir: RirLevel?, note: String) -> Unit,
) {
    var weight by remember(set.id) { mutableStateOf(set.weightKg.format()) }
    var reps by remember(set.id) { mutableStateOf((set.durationSeconds ?: set.reps).toString()) }
    var distance by remember(set.id) {
        mutableStateOf(set.distanceMeters?.format().orEmpty())
    }
    var rir by remember(set.id) { mutableStateOf(set.rir) }
    var note by remember(set.id) { mutableStateOf(set.note) }
    val weightValue = weight.replace(',', '.').toDoubleOrNull()
    val repsValue = reps.toIntOrNull()
    val distanceValue = if (set.distanceMeters != null) {
        distance.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
    } else {
        null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (set.isWarmup) "Разминка" else "Подход ${set.setNumber}") },
        text = {
            Column {
                OutlinedTextField(
                    value = weight,
                    onValueChange = { value ->
                        weight = value.filter { it.isDigit() || it == ',' || it == '.' }.take(7)
                    },
                    label = { Text("Вес, кг") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                if (set.distanceMeters != null) {
                    OutlinedTextField(
                        value = distance,
                        onValueChange = { value ->
                            distance = value.filter { it.isDigit() || it == ',' || it == '.' }.take(7)
                        },
                        label = { Text("Дистанция, м") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    OutlinedTextField(
                        value = reps,
                        onValueChange = { value -> reps = value.filter(Char::isDigit).take(4) },
                        label = { Text(if (set.durationSeconds != null) "Секунды" else "Повторы") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RirLevel.entries.forEach { option ->
                        FilterChip(
                            selected = rir == option,
                            onClick = { rir = if (rir == option) null else option },
                            label = { Text(option.shortLabel) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text("Заметка") },
                    minLines = 1,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            val quantityOk = if (set.distanceMeters != null) distanceValue != null else repsValue != null
            TextButton(
                onClick = { onConfirm(weightValue ?: 0.0, repsValue ?: 0, distanceValue, rir, note) },
                enabled = weightValue != null && quantityOk,
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun RestBar(
    remaining: Int,
    total: Int,
    exercise: String?,
    onSkip: () -> Unit,
    onAdd: () -> Unit,
    onSubtract: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        tonalElevation = 3.dp,
        shadowElevation = 8.dp,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Dates.elapsed(remaining.toLong()),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.widthIn(min = 64.dp),
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("Отдых", style = MaterialTheme.typography.labelLarge)
                    Text(
                        exercise.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                    )
                }
                TextButton(onClick = onSubtract) {
                    Text("−30 с", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                TextButton(onClick = onAdd) {
                    Text("+30 с", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                TextButton(onClick = onSkip) {
                    Text("Пропустить", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
            }
            Spacer(Modifier.height(2.dp))
            RestProgress(remainingSec = remaining, totalSec = total, modifier = Modifier.padding(end = 8.dp))
        }
    }
}

@Composable
private fun SkippedExerciseCard(
    item: WorkoutItemUi,
    onUnskip: () -> Unit,
    onRemove: () -> Unit,
) {
    var confirmRemove by remember { mutableStateOf(false) }
    AppCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExercisePhoto(
                path = item.exercise.previewPhoto(),
                equipment = item.exercise.equipment,
                modifier = Modifier
                    .size(60.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(14.dp)),
                caption = item.exercise.name,
                maxPhotoDimensionPx = 192,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${item.plannedSets.plural(Plurals.sets)} · ${item.repMin}–${item.repMax} " +
                        if (item.exercise.isTimed) "с" else "повт.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.small,
            ) {
                Text(
                    "Пропущено",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "В этой тренировке упражнение пропущено. В шаблоне и истории оно осталось.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onUnskip) {
                Text("Вернуть", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { confirmRemove = true }) {
                Text(
                    "Убрать",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (confirmRemove) {
        ConfirmDialog(
            title = "Убрать упражнение?",
            text = "Оно останется в базе и в расписании, но пропадёт из этой тренировки.",
            confirmText = "Убрать",
            destructive = true,
            onConfirm = {
                confirmRemove = false
                onRemove()
            },
            onDismiss = { confirmRemove = false },
        )
    }
}


@Composable
private fun WorkoutExerciseCard(
    item: WorkoutItemUi,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    painToday: Set<PainZone>,
    painWarning: PainZone?,
    onTogglePain: (PainZone) -> Unit,
    onLog: (Double, Int, Int?, Double?, RirLevel?, Boolean) -> Unit,
    onWarmup: (Double) -> Unit,
    onDeleteSet: (Long) -> Unit,
    onEditSet: (WorkSetUi) -> Unit,
    onEditNote: (WorkoutItemUi) -> Unit,
    availablePlates: List<Double>,
    onReplace: () -> Unit,
    onOpenDetail: () -> Unit,
    onRemove: () -> Unit,
    onSkip: () -> Unit,
    onNeedWeight: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val step = item.exercise.weightStepKg
    // В первую очередь держим вес, с которым уже работали в этой тренировке.
    val defaultWeight = item.workingSets.lastOrNull()?.weightKg
        ?: item.suggestion.weightKg
        ?: item.suggestion.lastWeightKg
        ?: item.startWeightKg
        ?: 0.0
    val workingCount = item.workingSets.size
    var weight by rememberSaveable(item.sessionExerciseId, workingCount) { mutableDoubleStateOf(defaultWeight) }
    var reps by rememberSaveable(item.sessionExerciseId, workingCount) {
        mutableIntStateOf(
            item.workingSets.lastOrNull()?.let {
                it.distanceMeters?.toInt() ?: it.durationSeconds ?: it.reps
            } ?: item.suggestion.lastReps ?: item.repMin,
        )
    }
    var useMeters by rememberSaveable(item.sessionExerciseId, workingCount) {
        mutableStateOf(item.workingSets.lastOrNull()?.distanceMeters != null)
    }
    var rir by rememberSaveable(item.sessionExerciseId, workingCount) { mutableStateOf<RirLevel?>(null) }
    var showPainChips by rememberSaveable(item.sessionExerciseId) { mutableStateOf(false) }
    val painExpanded = showPainChips || painToday.isNotEmpty() || painWarning != null
    var editWeight by remember { mutableStateOf(false) }
    var editReps by remember { mutableStateOf(false) }
    var showPlates by remember { mutableStateOf(false) }
    var showWarmup by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    val timed = item.exercise.isTimed
    val distanceMode = timed && item.exercise.distanceCapable && useMeters
    val showWeight = !(timed && item.exercise.equipment == ru.gigagym.app.data.model.Equipment.BODYWEIGHT)
    val done = item.workingSets.size
    val complete = done >= item.plannedSets

    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ExercisePhoto(
                path = item.exercise.previewPhoto(),
                equipment = item.exercise.equipment,
                modifier = Modifier
                    .size(60.dp)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp)),
                caption = item.exercise.name,
                maxPhotoDimensionPx = 192,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (item.supersetGroup != null) {
                    Text(
                        "Суперсет ${('A' + (item.supersetGroup - 1) % 26)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
                Text(
                    "${item.plannedSets.plural(Plurals.sets)} · ${item.repMin}–${item.repMax} " +
                        if (timed) "с" else "повт.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.replacedFromName != null) {
                    Text(
                        "Заменено: ${item.replacedFromName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "$done/${item.plannedSets}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (complete) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CheckMarkInline(complete)
                if (canMoveUp || canMoveDown) {
                    Row {
                        IconButton(
                            onClick = onMoveUp,
                            enabled = canMoveUp,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                Icons.Filled.KeyboardArrowUp,
                                contentDescription = "Поднять упражнение выше",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = onMoveDown,
                            enabled = canMoveDown,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Опустить упражнение ниже",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Surface(
                onClick = { showPainChips = !painExpanded },
                shape = RoundedCornerShape(8.dp),
                color = if (painToday.isNotEmpty() || painWarning != null) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
            ) {
                Text(
                    text = if (painToday.isNotEmpty()) {
                        "Дискомфорт: ${painToday.joinToString(", ") { it.label }}"
                    } else {
                        "Отметить дискомфорт"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (painToday.isNotEmpty() || painWarning != null) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Text(
                text = item.note.ifBlank { "Заметка" },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clickable { onEditNote(item) }
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
        AnimatedVisibility(visible = painExpanded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PainZone.entries.forEach { zone ->
                    FilterChip(
                        selected = zone in painToday,
                        onClick = { onTogglePain(zone) },
                        label = { Text(zone.label) },
                    )
                }
            }
        }
        painWarning?.let { zone ->
            Spacer(Modifier.height(4.dp))
            Text(
                "${zone.label} отмечено 2 тренировки подряд: снизь вес на шаг или замени упражнение",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        if (!complete && !item.suggestion.reason.isBlank()) {
            Spacer(Modifier.height(10.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp))
                    .padding(10.dp),
            ) {
                Text(
                    item.suggestion.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Text(
                    item.suggestion.advice,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        if (item.sets.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            item.sets.forEach { set ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEditSet(set) }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (set.isWarmup) "разминка" else "${set.setNumber}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.width(if (set.isWarmup) 76.dp else 24.dp),
                    )
                    Text(
                        buildString {
                            if (set.weightKg > 0) append("${set.weightKg.format()} кг × ")
                            append(set.quantityLabel())
                            set.rir?.let { append(" · ${it.shortLabel}") }
                            if (set.note.isNotBlank()) append(" · ${set.note}")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (set.isWarmup) FontWeight.Normal else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { onDeleteSet(set.id) }, modifier = Modifier.size(48.dp)) {
                        Icon(
                            Icons.Filled.Clear,
                            contentDescription = "Удалить подход",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        if (!complete || done == 0) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showWeight) {
                    CompactStepper(
                        label = "Вес",
                        value = weight.format(),
                        unit = "кг",
                        onMinus = { weight = (weight - step).coerceAtLeast(0.0) },
                        onPlus = { weight += step },
                        onClick = { editWeight = true },
                        modifier = Modifier.weight(1f),
                    )
                }
                CompactStepper(
                    label = if (distanceMode) "Расстояние" else if (timed) "Время" else "Повторы",
                    value = reps.toString(),
                    unit = if (distanceMode) "м" else if (timed) "с" else "повт.",
                    onMinus = { reps = (reps - 1).coerceAtLeast(0) },
                    onPlus = { reps += 1 },
                    onClick = { editReps = true },
                    modifier = Modifier.weight(1f),
                )
            }
            if (timed && item.exercise.distanceCapable) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !useMeters,
                        onClick = { useMeters = false },
                        label = { Text("Время, с") },
                    )
                    FilterChip(
                        selected = useMeters,
                        onClick = { useMeters = true },
                        label = { Text("Расстояние, м") },
                    )
                }
            }
            if (timed && !distanceMode) {
                TimedSetStopwatch(
                    targetMinSec = item.repMin,
                    targetMaxSec = item.repMax,
                    onApplySeconds = { measured -> reps = measured },
                )
            }
            if (showWeight && item.exercise.equipment == Equipment.BARBELL) {
                TextButton(
                    onClick = { showPlates = true },
                    modifier = Modifier.align(Alignment.End),
                ) {
                    Text("Калькулятор блинов", style = MaterialTheme.typography.bodySmall)
                }
            } else {
                Spacer(Modifier.height(8.dp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RirLevel.entries.forEach { level ->
                    val selected = rir == level
                    Surface(
                        onClick = { rir = if (selected) null else level },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                            Text(
                                level.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            BigButton(
                text = if (done == 0) "Записать подход" else "Записать подход ${done + 1}",
                onClick = {
                    if (reps <= 0) {
                        onMessage(if (distanceMode) "Укажи расстояние" else if (timed) "Укажи время" else "Укажи повторы")
                    } else if (showWeight && weight <= 0 && updateNeedsWeight(item)) {
                        onMessage("Укажи вес или добавь снаряд в карточке")
                    } else {
                        onLog(
                            if (showWeight) weight else 0.0,
                            if (timed) 0 else reps,
                            if (timed && !distanceMode) reps else null,
                            if (distanceMode) reps.toDouble() else null,
                            rir,
                            false,
                        )
                        rir = null
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (WarmupCalculator.needsWarmup(
                        item.exercise.equipment,
                        item.exercise.muscleGroup,
                        item.exercise.isTimed,
                    )
                ) {
                    TextButton(onClick = { showWarmup = true }) {
                        Text("Разминка", style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(onClick = onReplace) {
                    Text("Заменить", style = MaterialTheme.typography.bodySmall)
                }
                TextButton(onClick = onOpenDetail) {
                    Text("Как делать", style = MaterialTheme.typography.bodySmall)
                }
                if (item.sets.isEmpty()) {
                    TextButton(onClick = onSkip) {
                        Text("Пропустить", style = MaterialTheme.typography.bodySmall)
                    }
                }
                TextButton(onClick = { confirmRemove = true }) {
                    Text(
                        "Убрать",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "Все подходы записаны",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = {
                    onLog(
                        if (showWeight) weight else 0.0,
                        if (timed) 0 else reps,
                        if (timed && !distanceMode) reps else null,
                        if (distanceMode) reps.toDouble() else null,
                        rir,
                        false,
                    )
                }) {
                    Text("Ещё подход", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }

    if (editWeight) {
        NumberInputDialog(
            title = "Вес, кг",
            initial = weight,
            unit = "кг",
            onDismiss = { editWeight = false },
            onConfirm = {
                weight = it
                editWeight = false
            },
        )
    }
    if (editReps) {
        NumberInputDialog(
            title = if (distanceMode) "Расстояние, метры" else if (timed) "Время, секунды" else "Повторы",
            initial = reps.toDouble(),
            unit = if (distanceMode) "м" else if (timed) "с" else "повт.",
            allowDecimal = false,
            onDismiss = { editReps = false },
            onConfirm = {
                reps = it.toInt()
                editReps = false
            },
        )
    }
    if (showPlates) {
        val barKg = item.exercise.barWeightKg ?: 20.0
        val load = PlateCalculator.calculate(weight, barKg, available = availablePlates)
        AlertDialog(
            onDismissRequest = { showPlates = false },
            title = { Text("Блины на штангу") },
            text = {
                Column {
                    Text("Цель: ${weight.format()} кг")
                    Spacer(Modifier.height(6.dp))
                    Text(PlateCalculator.describe(load))
                    if (!load.exact) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Точный вес не набирается — возьми ближайший.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPlates = false }) { Text("Закрыть") }
            },
        )
    }
    if (showWarmup) {
        val barKg = if (item.exercise.equipment == ru.gigagym.app.data.model.Equipment.BARBELL) {
            item.exercise.barWeightKg ?: 20.0
        } else {
            0.0
        }
        val warmups = WarmupCalculator.sets(
            workingWeightKg = if (showWeight) weight else 0.0,
            stepKg = item.exercise.weightStepKg,
            timed = item.exercise.isTimed,
            repMax = item.repMax,
            minWeightKg = barKg,
            includeBar = barKg > 0.0,
            loadStepKg = if (barKg > 0.0) (availablePlates.minOrNull() ?: 0.0) * 2 else 0.0,
        )
        AlertDialog(
            onDismissRequest = { showWarmup = false },
            title = { Text("Разминка") },
            text = {
                Column {
                    if (warmups.isEmpty()) {
                        Text("Укажи рабочий вес — и покажу разминочные подходы.")
                    } else {
                        Text(
                            "Перед рабочими подходами:",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(6.dp))
                        warmups.forEach { warmup ->
                            Text(
                                "${warmup.weightKg.format()} кг × ${warmup.reps}" +
                                    if (item.exercise.isTimed) " с" else "",
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = warmups.isNotEmpty(),
                    onClick = {
                        showWarmup = false
                        onWarmup(if (showWeight) weight else 0.0)
                    },
                ) { Text("Добавить") }
            },
            dismissButton = {
                TextButton(onClick = { showWarmup = false }) { Text("Отмена") }
            },
        )
    }
    if (confirmRemove) {
        ConfirmDialog(
            title = "Убрать упражнение?",
            text = "Оно останется в базе и в расписании, но пропадёт из этой тренировки.",
            confirmText = "Убрать",
            destructive = true,
            onConfirm = {
                confirmRemove = false
                onRemove()
            },
            onDismiss = { confirmRemove = false },
        )
    }
}

/**
 * Изолированный секундомер подхода для упражнений на время (планка, вис, переноска).
 * Тикает на монотонном времени и не рекомпозит остальной экран тренировки.
 */
@Composable
private fun TimedSetStopwatch(
    targetMinSec: Int,
    targetMaxSec: Int,
    onApplySeconds: (Int) -> Unit,
) {
    var running by rememberSaveable { mutableStateOf(false) }
    var accumulatedMs by rememberSaveable { mutableLongStateOf(0L) }
    var startedElapsedMs by rememberSaveable { mutableLongStateOf(0L) }
    var displaySec by remember { mutableIntStateOf((accumulatedMs / 1000L).toInt()) }

    LaunchedEffect(running, startedElapsedMs, accumulatedMs) {
        if (!running) {
            displaySec = (accumulatedMs / 1000L).toInt()
            return@LaunchedEffect
        }
        while (running) {
            val totalMs = accumulatedMs + (SystemClock.elapsedRealtime() - startedElapsedMs).coerceAtLeast(0L)
            displaySec = (totalMs / 1000L).toInt()
            kotlinx.coroutines.delay(200L)
        }
    }

    val reachedTarget = displaySec >= targetMinSec && targetMinSec > 0
    Spacer(Modifier.height(6.dp))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (reachedTarget) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                Dates.seconds(displaySec),
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.SemiBold,
                color = if (reachedTarget) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                if (reachedTarget) "Цель достигнута ($targetMinSec–$targetMaxSec с)"
                else "Секундомер · цель $targetMinSec–$targetMaxSec с",
                style = MaterialTheme.typography.labelSmall,
                color = if (reachedTarget) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = {
                if (running) {
                    val totalMs = accumulatedMs + (SystemClock.elapsedRealtime() - startedElapsedMs).coerceAtLeast(0L)
                    accumulatedMs = totalMs
                    running = false
                    val sec = (totalMs / 1000L).toInt()
                    displaySec = sec
                    if (sec > 0) onApplySeconds(sec)
                } else {
                    startedElapsedMs = SystemClock.elapsedRealtime()
                    running = true
                }
            },
        ) {
            Text(if (running) "Стоп" else if (displaySec > 0) "Дальше" else "Старт")
        }
        if (displaySec > 0 && !running) {
            TextButton(
                onClick = {
                    accumulatedMs = 0L
                    displaySec = 0
                },
            ) {
                Text("Сброс")
            }
        }
    }
}

private fun updateNeedsWeight(item: WorkoutItemUi): Boolean =
    // Собственный вес можно записать с 0 кг: вес — необязательная добавка.
    item.exercise.equipment != ru.gigagym.app.data.model.Equipment.BODYWEIGHT

@Composable
private fun CompactStepper(
    label: String,
    value: String,
    unit: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(14.dp))
            .padding(4.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            onClick = onMinus,
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.size(44.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .width(14.dp)
                        .height(2.dp)
                        .background(MaterialTheme.colorScheme.onSurface, RoundedCornerShape(1.dp)),
                )
            }
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .clickableNoRipple(onClick)
                .heightIn(min = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    value,
                    style = MaterialTheme.typography.titleLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    unit,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(start = 3.dp, bottom = 2.dp),
                )
            }
        }
        Surface(
            onClick = onPlus,
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.size(44.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = "Увеличить $label",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private fun Modifier.clickableNoRipple(onClick: () -> Unit): Modifier =
    this.clickable(onClick = onClick)

@Composable
private fun CheckMarkInline(visible: Boolean) {
    if (visible) {
        Icon(
            Icons.Filled.Check,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
        )
    }
}

private fun vibrate(context: Context) {
    val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    } ?: return
    vibrator.vibrate(VibrationEffect.createOneShot(500, VibrationEffect.DEFAULT_AMPLITUDE))
}

/** Короткая общая разминка в начале тренировки, вместо разминки на каждое упражнение. */
@Composable
private fun GeneralWarmupCard(onStartTimer: () -> Unit, onDone: () -> Unit) {
    AppCard(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
        Text(
            "Общая разминка · 5–10 мин",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "3–5 мин лёгкого кардио, суставная гимнастика и 1–2 лёгких подхода " +
                "первого упражнения. Дальше тяжёлые базовые можно добить разминочной лестницей.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onStartTimer) {
                Text("Таймер 5 мин", style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDone) {
                Text("Готово", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
