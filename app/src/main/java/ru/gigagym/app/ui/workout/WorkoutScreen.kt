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
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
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
import ru.gigagym.app.domain.BodyweightSupport
import ru.gigagym.app.domain.WarmupCalculator
import ru.gigagym.app.domain.format
import ru.gigagym.app.domain.roundTo
import ru.gigagym.app.domain.PainZone
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.ExercisePhoto
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.RestProgress
import ru.gigagym.app.ui.library.ExercisePickerSheet
import ru.gigagym.app.ui.util.EditSetLogDialog
import ru.gigagym.app.ui.util.FinishWorkoutDialog
import ru.gigagym.app.ui.util.NumberInputDialog
import ru.gigagym.app.ui.util.ConfirmDialog
import ru.gigagym.app.ui.util.WeightStepDialog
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
    var supersetFocusId by remember { mutableStateOf<Long?>(null) }
    val listState = rememberLazyListState()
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
                is WorkoutEvent.SupersetNext -> {
                    supersetFocusId = event.sessionExerciseId
                    val targetIdx = state.items.indexOfFirst { it.sessionExerciseId == event.sessionExerciseId }
                    if (targetIdx >= 0) {
                        val headerOffset = (if (state.showGeneralWarmup) 1 else 0) + (if (state.deloadActive) 1 else 0)
                        scope.launch { listState.animateScrollToItem(targetIdx + headerOffset) }
                    }
                    scope.launch {
                        snackbar.showSnackbar("Суперсет: переходи к «${event.exerciseName}»")
                    }
                }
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
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.showGeneralWarmup) {
                    item(key = "general-warmup") {
                        GeneralWarmupCard(
                            onStartTimer = { viewModel.startWarmupTimer() },
                            onDone = { viewModel.dismissGeneralWarmup() },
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
                            isSupersetFocused = supersetFocusId == item.sessionExerciseId,
                            canMoveUp = canMoveUp,
                            canMoveDown = canMoveDown,
                            onMoveUp = { viewModel.moveExercise(item.sessionExerciseId, -1) },
                            onMoveDown = { viewModel.moveExercise(item.sessionExerciseId, 1) },
                            painToday = painState.today[item.exercise.id].orEmpty(),
                            painWarning = painState.warnings[item.exercise.id],
                            onTogglePain = { zone -> viewModel.togglePain(item.exercise.id, zone) },
                            onLog = { weight, reps, seconds, meters, rir, warmup ->
                                if (supersetFocusId == item.sessionExerciseId) supersetFocusId = null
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
                            onChangeWeightStep = { stepKg ->
                                viewModel.setExerciseWeightStep(item.exercise.id, stepKg)
                            },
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
        ReplaceScopeDialog(
            onDismiss = { pendingReplace = null },
            onTodayOnly = {
                pendingReplace = null
                viewModel.replaceExercise(sessionExerciseId, newExerciseId, forever = false)
            },
            onForever = {
                pendingReplace = null
                viewModel.replaceExercise(sessionExerciseId, newExerciseId, forever = true)
            },
        )
    }

    editingSet?.let { set ->
        EditSetLogDialog(
            initialWeightKg = set.weightKg,
            initialReps = set.reps,
            durationSeconds = set.durationSeconds,
            distanceMeters = set.distanceMeters,
            initialRir = set.rir,
            initialNote = set.note,
            onDismiss = { editingSet = null },
            onConfirm = { weight, reps, distance, rir, note ->
                editingSet = null
                viewModel.editSet(set.id, weight, reps, rir, note, distance)
            },
        )
    }

    editingNote?.let { item ->
        ExerciseNoteDialog(
            item = item,
            onDismiss = { editingNote = null },
            onSave = { note ->
                viewModel.setExerciseNote(item, note)
                editingNote = null
            },
        )
    }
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
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    Dates.elapsed(remaining.toLong()),
                    style = MaterialTheme.typography.headlineSmall.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.widthIn(min = 58.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("Отдых", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    if (!exercise.isNullOrBlank()) {
                        Text(
                            exercise,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onSubtract,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        "−30 с",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                TextButton(
                    onClick = onAdd,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        "+30 с",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onSkip,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        "Пропустить",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
            Spacer(Modifier.height(2.dp))
            RestProgress(remainingSec = remaining, totalSec = total)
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
    isSupersetFocused: Boolean = false,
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
    onChangeWeightStep: (Double) -> Unit,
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
    val exerciseKey = item.exercise.id
    var weight by rememberSaveable(item.sessionExerciseId, exerciseKey, workingCount) { mutableDoubleStateOf(defaultWeight) }
    var lastNonZeroWeight by rememberSaveable(item.sessionExerciseId, exerciseKey) {
        mutableDoubleStateOf(defaultWeight.takeIf { it > 0.0 } ?: step)
    }
    var reps by rememberSaveable(item.sessionExerciseId, exerciseKey, workingCount) {
        mutableIntStateOf(
            item.workingSets.lastOrNull()?.let {
                it.distanceMeters?.toInt() ?: it.durationSeconds ?: it.reps
            } ?: item.suggestion.lastReps ?: item.repMin,
        )
    }
    var useMeters by rememberSaveable(item.sessionExerciseId, exerciseKey, workingCount) {
        mutableStateOf(
            item.workingSets.lastOrNull()?.distanceMeters != null ||
                (item.workingSets.isEmpty() && item.suggestion.reason.contains(" м")),
        )
    }
    var rir by rememberSaveable(item.sessionExerciseId, exerciseKey, workingCount) { mutableStateOf<RirLevel?>(null) }
    var showPainChips by rememberSaveable(item.sessionExerciseId) { mutableStateOf(false) }
    val painExpanded = showPainChips || painToday.isNotEmpty() || painWarning != null
    var editWeight by remember { mutableStateOf(false) }
    var editStep by remember { mutableStateOf(false) }
    var editReps by remember { mutableStateOf(false) }
    var showPlates by remember { mutableStateOf(false) }
    var showWarmup by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }

    val timed = item.exercise.isTimed
    val distanceMode = timed && item.exercise.distanceCapable && useMeters
    val supportsBodyweight = remember(item.exercise) { BodyweightSupport.isSupported(item.exercise) }
    val showWeight = !(timed && item.exercise.equipment == ru.gigagym.app.data.model.Equipment.BODYWEIGHT)
    val isBodyweightMode = supportsBodyweight && weight <= 0.001
    val done = item.workingSets.size
    val complete = done >= item.plannedSets

    AppCard(
        border = if (isSupersetFocused) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
        },
    ) {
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
                        if (isSupersetFocused) {
                            "Суперсет ${('A' + (item.supersetGroup - 1) % 26)} · твоя очередь"
                        } else {
                            "Суперсет ${('A' + (item.supersetGroup - 1) % 26)}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSupersetFocused) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        },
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
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                Icons.Filled.KeyboardArrowUp,
                                contentDescription = "Поднять упражнение выше",
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        IconButton(
                            onClick = onMoveDown,
                            enabled = canMoveDown,
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Опустить упражнение ниже",
                                modifier = Modifier.size(20.dp),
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
                modifier = Modifier.weight(1f, fill = false),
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
                            if (set.weightKg > 0) {
                                append("${set.weightKg.format()} кг × ")
                            } else if (!timed && item.exercise.equipment != Equipment.BODYWEIGHT) {
                                append("Свой вес · ")
                            }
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
                        value = if (isBodyweightMode) "Свой" else weight.format(),
                        unit = if (isBodyweightMode) "вес" else "кг",
                        onMinus = {
                            val next = ((weight - step).coerceAtLeast(0.0)).roundTo(3)
                            if (next > 0.0) lastNonZeroWeight = next
                            weight = next
                        },
                        onPlus = {
                            val next = (weight + step).roundTo(3)
                            if (next > 0.0) lastNonZeroWeight = next
                            weight = next
                        },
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
                    resetKey = "${item.sessionExerciseId}_${exerciseKey}_$workingCount",
                    targetMinSec = item.repMin,
                    targetMaxSec = item.repMax,
                    onApplySeconds = { measured -> reps = measured },
                )
            }
            if (showWeight) {
                if (supportsBodyweight) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FilterChip(
                            selected = isBodyweightMode,
                            onClick = {
                                if (isBodyweightMode) {
                                    weight = lastNonZeroWeight.takeIf { it > 0.0 } ?: step
                                } else {
                                    if (weight > 0.0) lastNonZeroWeight = weight
                                    weight = 0.0
                                }
                            },
                            leadingIcon = if (isBodyweightMode) {
                                {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            } else {
                                null
                            },
                            label = { Text("Свой вес") },
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    TextButton(onClick = { editStep = true }) {
                        Text("Шаг: ${step.format()} кг", style = MaterialTheme.typography.bodySmall)
                    }
                    if (item.exercise.equipment == Equipment.BARBELL) {
                        TextButton(onClick = { showPlates = true }) {
                            Text("Калькулятор блинов", style = MaterialTheme.typography.bodySmall)
                        }
                    }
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
                if (it > 0.0) lastNonZeroWeight = it
                weight = it
                editWeight = false
            },
        )
    }
    if (editStep) {
        WeightStepDialog(
            initialKg = step,
            exerciseName = item.exercise.name,
            onDismiss = { editStep = false },
            onConfirm = { newStep ->
                editStep = false
                onChangeWeightStep(newStep)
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
        PlateLoadDialog(
            weightKg = weight,
            barKg = item.exercise.barWeightKg ?: 20.0,
            availablePlates = availablePlates,
            onDismiss = { showPlates = false },
        )
    }
    if (showWarmup) {
        WarmupPreviewDialog(
            item = item,
            workingWeightKg = if (showWeight) weight else 0.0,
            availablePlates = availablePlates,
            onDismiss = { showWarmup = false },
            onAdd = {
                showWarmup = false
                onWarmup(if (showWeight) weight else 0.0)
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
    resetKey: String,
    targetMinSec: Int,
    targetMaxSec: Int,
    onApplySeconds: (Int) -> Unit,
) {
    var running by rememberSaveable(resetKey) { mutableStateOf(false) }
    var accumulatedMs by rememberSaveable(resetKey) { mutableLongStateOf(0L) }
    var startedElapsedMs by rememberSaveable(resetKey) { mutableLongStateOf(0L) }
    var displaySec by remember(resetKey) { mutableIntStateOf((accumulatedMs / 1000L).toInt()) }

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

internal fun updateNeedsWeight(item: WorkoutItemUi): Boolean =
    // Упражнения с поддержкой собственного веса можно записать с 0 кг.
    !BodyweightSupport.isSupported(item.exercise)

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
            modifier = Modifier
                .size(40.dp)
                .semantics { contentDescription = "Уменьшить $label" },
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
                .heightIn(min = 48.dp)
                .padding(horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    value,
                    style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                )
                Text(
                    unit,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(start = 2.dp, bottom = 1.dp),
                )
            }
        }
        Surface(
            onClick = onPlus,
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.size(40.dp),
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
