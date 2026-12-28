package ru.gigagym.app.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ru.gigagym.app.R
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.DividerLine
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.LineChart
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.components.TextAction
import ru.gigagym.app.ui.util.ConfirmDialog
import ru.gigagym.app.ui.util.EditSetLogDialog
import ru.gigagym.app.ui.util.FinishWorkoutDialog
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.time.LocalDate

@Composable
fun HistoryScreen(
    viewModel: HistoryViewModel,
    onBack: (() -> Unit)?,
    onOpenExercise: (Long) -> Unit,
    onOpenWorkout: () -> Unit = {},
    onOpenSummary: (Long) -> Unit = {},
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var pendingDelete by remember { mutableStateOf<SessionUi?>(null) }
    var editingMeta by remember { mutableStateOf<SessionUi?>(null) }
    var editingSet by remember { mutableStateOf<SetLineUi?>(null) }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // Раскрытие карточки — чисто UI-состояние: при переключении дня оно сбрасывается.
    var expandedSessionId by rememberSaveable(state.selectedDate) { mutableStateOf<Long?>(null) }

    fun handleRepeat(sessionId: Long) {
        if (state.hasActiveSession) {
            scope.launch { snackbar.showSnackbar("Уже идёт тренировка: сначала заверши текущую") }
            return
        }
        viewModel.repeatSession(sessionId) { started ->
            if (started) {
                onOpenWorkout()
            } else {
                scope.launch { snackbar.showSnackbar("Не удалось повторить тренировку") }
            }
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = "История",
                subtitle = state.monthTitle,
                onBack = onBack,
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            LoadingScreen(Modifier.padding(padding))
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            state.exerciseFocus?.let { focus ->
                item(key = "focus") {
                    ExerciseFocusCard(focus = focus, onOpenExercise = onOpenExercise)
                }
            }

            item(key = "mode") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !state.listMode,
                        onClick = { viewModel.setListMode(false) },
                        label = { Text("День") },
                    )
                    FilterChip(
                        selected = state.listMode,
                        onClick = { viewModel.setListMode(true) },
                        label = { Text("Список") },
                    )
                }
            }

            if (state.listMode) {
                item(key = "filters") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = state.query,
                            onValueChange = viewModel::setQuery,
                            label = { Text("Поиск по упражнению") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item(key = "all") {
                                FilterChip(
                                    selected = state.filterExerciseId == null,
                                    onClick = { viewModel.setExerciseFilter(null) },
                                    label = { Text("Все упражнения") },
                                )
                            }
                            items(state.filterOptions, key = { it.id }) { option ->
                                FilterChip(
                                    selected = state.filterExerciseId == option.id,
                                    onClick = { viewModel.setExerciseFilter(option.id) },
                                    label = { Text(option.name) },
                                )
                            }
                        }
                    }
                }
                if (state.months.isEmpty()) {
                    item(key = "list-empty") {
                        val filtered = state.query.isNotBlank() || state.filterExerciseId != null
                        if (filtered) {
                            EmptyState(
                                title = "Ничего не найдено",
                                text = "Под этот поиск и фильтр тренировок нет. Попробуй другое упражнение.",
                                actionText = "Сбросить фильтры",
                                onAction = viewModel::clearFilters,
                                iconRes = R.drawable.ic_nav_history,
                            )
                        } else {
                            EmptyState(
                                title = "Пока пусто",
                                text = "Завершённых тренировок нет. Начни тренировку с главного экрана.",
                                iconRes = R.drawable.ic_nav_history,
                            )
                        }
                    }
                } else {
                    state.months.forEach { group ->
                        item(key = "month-${group.month}") {
                            SectionTitle(group.title)
                        }
                        items(group.sessions, key = { "list-${it.id}" }) { session ->
                            SessionCard(
                                session = session,
                                expanded = expandedSessionId == session.id,
                                onToggle = {
                                    expandedSessionId =
                                        if (expandedSessionId == session.id) null else session.id
                                },
                                onOpenExercise = onOpenExercise,
                                onEditSet = { editingSet = it },
                                onEditMeta = { editingMeta = session },
                                onOpenSummary = { onOpenSummary(session.id) },
                                onRepeat = { handleRepeat(session.id) },
                                onDelete = { pendingDelete = session },
                            )
                        }
                    }
                }
            } else {
                item(key = "calendar") {
                    CalendarCard(
                        monthTitle = state.monthTitle,
                        weeks = state.weeks,
                        monthSessionCount = state.monthSessionCount,
                        onPrevious = viewModel::previousMonth,
                        onNext = viewModel::nextMonth,
                        onSelectDate = viewModel::selectDate,
                    )
                }

                item(key = "day-title") {
                    SectionTitle(Dates.full(state.selectedDate))
                }

                if (state.selectedSessions.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            title = "Пока пусто",
                            text = "В этот день завершённых тренировок нет. Выбери другой день в календаре.",
                            iconRes = R.drawable.ic_nav_history,
                        )
                    }
                } else {
                    items(state.selectedSessions, key = { it.id }) { session ->
                        SessionCard(
                            session = session,
                            expanded = expandedSessionId == session.id,
                            onToggle = {
                                expandedSessionId =
                                    if (expandedSessionId == session.id) null else session.id
                            },
                            onOpenExercise = onOpenExercise,
                            onEditSet = { editingSet = it },
                            onEditMeta = { editingMeta = session },
                            onOpenSummary = { onOpenSummary(session.id) },
                            onRepeat = { handleRepeat(session.id) },
                            onDelete = { pendingDelete = session },
                        )
                    }
                }
            }
        }
    }

    editingMeta?.let { session ->
        FinishWorkoutDialog(
            title = "Заметка и самочувствие",
            confirmText = "Сохранить",
            initialNote = session.note,
            initialFeeling = session.feeling,
            onDismiss = { editingMeta = null },
            onConfirm = { note, feeling ->
                viewModel.updateSessionMeta(session.id, note, feeling)
                editingMeta = null
            },
        )
    }

    editingSet?.let { line ->
        EditSetLogDialog(
            initialWeightKg = line.weightKg,
            initialReps = line.reps,
            durationSeconds = line.durationSeconds,
            distanceMeters = line.distanceMeters,
            initialRir = line.rirLevel,
            initialNote = line.note,
            onDismiss = { editingSet = null },
            onConfirm = { weight, reps, distance, rir, note ->
                viewModel.updateSet(line.id, weight, reps, distance, rir, note)
                editingSet = null
            },
            onDelete = {
                viewModel.deleteSet(line.id)
                editingSet = null
            },
        )
    }

    pendingDelete?.let { session ->
        ConfirmDialog(
            title = "Удалить тренировку?",
            text = "«${session.title}», ${session.workingSets.plural(Plurals.sets)}. " +
                "Запись исчезнет из истории, прогресса и рекордов. Отменить нельзя.",
            confirmText = "Удалить",
            destructive = true,
            onConfirm = {
                viewModel.deleteSession(session.id)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

@Composable
private fun CalendarCard(
    monthTitle: String,
    weeks: List<List<HistoryDayCell>>,
    monthSessionCount: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Предыдущий месяц")
            }
            Text(
                text = monthTitle,
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onNext) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Следующий месяц")
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            Schedule.dayShort.forEach { day ->
                Text(
                    text = day,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        weeks.forEach { week ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                week.forEach { cell ->
                    val date = cell.date
                    if (date == null) {
                        Spacer(Modifier.weight(1f).height(48.dp))
                    } else {
                        DayCell(cell = cell, onClick = { onSelectDate(date) })
                    }
                }
            }
        }

        if (monthSessionCount > 0) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "${monthSessionCount.plural(Plurals.sessions)} в этом месяце",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun RowScope.DayCell(cell: HistoryDayCell, onClick: () -> Unit) {
    val date = cell.date ?: return
    val shape = RoundedCornerShape(12.dp)
    val background = when {
        cell.selected -> MaterialTheme.colorScheme.primary
        cell.hasSession -> MaterialTheme.colorScheme.surfaceContainerHighest
        else -> Color.Transparent
    }
    val contentColor = when {
        cell.selected -> MaterialTheme.colorScheme.onPrimary
        cell.today -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val dotColor = when {
        cell.selected -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.primary
    }

    Box(
        modifier = Modifier
            .weight(1f)
            .height(48.dp)
            .clip(shape)
            .background(background)
            .then(
                if (cell.today) {
                    Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, shape)
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = date.dayOfMonth.toString(),
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (cell.selected || cell.today) FontWeight.SemiBold else FontWeight.Normal,
                color = contentColor,
            )
            Spacer(Modifier.height(2.dp))
            Box(
                Modifier
                    .size(4.dp)
                    .background(if (cell.hasSession) dotColor else Color.Transparent, CircleShape),
            )
        }
    }
}

@Composable
private fun ExerciseFocusCard(
    focus: ExerciseFocusUi,
    onOpenExercise: (Long) -> Unit,
) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "История упражнения",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = focus.name,
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(10.dp))

        Row {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Прошлый раз",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(focus.lastSummary, style = MaterialTheme.typography.titleMedium)
                focus.lastDate?.let { date ->
                    Text(
                        text = Dates.short(date),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Рекорд",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val record = focus.record
                Text(
                    text = if (record != null) {
                        "${record.bestWeightKg.format()} кг × ${record.bestWeightReps}"
                    } else {
                        "—"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                record?.let {
                    Text(
                        text = "расчётный максимум ${it.bestE1rmKg.format()} кг",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (focus.points.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Максимальный рабочий вес по тренировкам",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LineChart(
                points = focus.points,
                height = 130.dp,
                xLabels = focus.pointDates.map { Dates.short(it) },
            )
        } else {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Пока нет завершённых тренировок с этим упражнением.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        TextAction(text = "Открыть упражнение", onClick = { onOpenExercise(focus.exerciseId) })
    }
}

@Composable
private fun SessionCard(
    session: SessionUi,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpenExercise: (Long) -> Unit,
    onEditSet: (SetLineUi) -> Unit,
    onEditMeta: () -> Unit,
    onOpenSummary: () -> Unit = {},
    onRepeat: () -> Unit,
    onDelete: () -> Unit,
) {
    AppCard(onClick = onToggle) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${session.displayTime} · ${Dates.duration(session.durationMinutes)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = if (session.volumeKg > 0) "${session.volumeKg.format()} кг" else "—",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = session.workingSets.plural(Plurals.sets),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (session.note.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Заметка: ${session.note}",
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        if (session.feeling.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Самочувствие: ${session.feeling}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        if (expanded) {
            DividerLine(Modifier.padding(top = 12.dp, bottom = 4.dp))
            Text(
                text = "Нажми на подход, чтобы исправить вес или повторы",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
            session.exercises.forEach { exercise ->
                ExerciseBlock(
                    exercise = exercise,
                    onOpenExercise = onOpenExercise,
                    onEditSet = onEditSet,
                )
            }
        }

        if (expanded) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Свернуть",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(end = 4.dp),
                )
                SessionActionChip(
                    label = "Итог",
                    color = MaterialTheme.colorScheme.primary,
                    onClick = onOpenSummary,
                )
                SessionActionChip(
                    label = "Заметка",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onEditMeta,
                )
                SessionActionChip(
                    label = "Повторить",
                    color = MaterialTheme.colorScheme.primary,
                    onClick = onRepeat,
                )
                SessionActionChip(
                    label = "Удалить",
                    color = MaterialTheme.colorScheme.error,
                    onClick = onDelete,
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Подробнее",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                )
                SessionActionChip(
                    label = "Итог",
                    color = MaterialTheme.colorScheme.primary,
                    onClick = onOpenSummary,
                )
            }
        }
    }
}

@Composable
private fun SessionActionChip(
    label: String,
    color: Color,
    onClick: () -> Unit,
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = color,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun ExerciseBlock(
    exercise: ExerciseResultUi,
    onOpenExercise: (Long) -> Unit,
    onEditSet: (SetLineUi) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable { onOpenExercise(exercise.exerciseId) }
                .heightIn(min = 48.dp)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = exercise.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = if (exercise.timed) {
                        exercise.workingSets.plural(Plurals.sets)
                    } else {
                        exercise.workingSets.plural(Plurals.sets) + " · " +
                            "${exercise.volumeKg.format()} кг"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = "Открыть",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }

        exercise.working.forEach { line ->
            SetLine(line = line, onClick = if (line.id > 0L) ({ onEditSet(line) }) else null)
        }

        if (exercise.warmups.isNotEmpty()) {
            Text(
                text = "Разминка: " + exercise.warmups.joinToString(", ") { it.text },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun SetLine(line: SetLineUi, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(vertical = 4.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "•",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = line.text,
            style = MaterialTheme.typography.bodyMedium,
        )
        line.rir?.let { rir ->
            Spacer(Modifier.width(6.dp))
            Text(
                text = "· $rir",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

