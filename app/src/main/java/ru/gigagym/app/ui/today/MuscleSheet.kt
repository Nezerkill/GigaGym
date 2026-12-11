package ru.gigagym.app.ui.today

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.domain.PlanDay
import ru.gigagym.app.domain.Schedule
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural

/**
 * Нижний лист с упражнениями выбранной группы. «+» открывает выбор дня
 * недели, после подтверждения упражнение добавляется в тренировку дня.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MuscleSheet(
    group: MuscleGroup,
    exercises: List<ExerciseEntity>,
    plans: List<PlanDay>,
    defaultDay: Int,
    onDismiss: () -> Unit,
    onAdd: (ExerciseEntity, Int) -> Unit,
    onOpen: (ExerciseEntity) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var picked by remember { mutableStateOf<ExerciseEntity?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text(group.label, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                if (exercises.isEmpty()) {
                    "В каталоге пока нет упражнений этой группы."
                } else {
                    "${exercises.size.plural(Plurals.exercises)} · «+» добавит упражнение в программу"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(exercises, key = { it.id }) { exercise ->
                    ExerciseAddRow(
                        exercise = exercise,
                        onAdd = { picked = exercise },
                        onOpen = { onOpen(exercise) },
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    picked?.let { exercise ->
        DayPickerDialog(
            exercise = exercise,
            plans = plans,
            defaultDay = defaultDay,
            onDismiss = { picked = null },
            onConfirm = { day ->
                picked = null
                onAdd(exercise, day)
            },
        )
    }
}

@Composable
private fun ExerciseAddRow(
    exercise: ExerciseEntity,
    onAdd: () -> Unit,
    onOpen: () -> Unit,
) {
    Surface(
        onClick = onOpen,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    exercise.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${exercise.equipment.label} · ${exercise.repMin}–${exercise.repMax} " +
                        (if (exercise.isTimed) "сек" else "повт."),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalIconButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = "Добавить в программу")
            }
        }
    }
}

@Composable
private fun DayPickerDialog(
    exercise: ExerciseEntity,
    plans: List<PlanDay>,
    defaultDay: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    var day by remember(defaultDay) { mutableIntStateOf(defaultDay.coerceIn(1, 7)) }
    val plan = plans.firstOrNull { it.dayOfWeek == day }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Куда добавить?") },
        text = {
            Column {
                Text(
                    "«${exercise.name}» появится в тренировке выбранного дня.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (1..4).forEach { d ->
                        DayChip(d, day == d, Modifier.weight(1f)) { day = d }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (5..7).forEach { d ->
                        DayChip(d, day == d, Modifier.weight(1f)) { day = d }
                    }
                    Spacer(Modifier.weight(1f))
                }
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text(
                            plan?.name ?: "Новая тренировка",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            if (plan != null) "Уже в расписании" else "Создадим автоматически",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(day) }) { Text("Добавить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun DayChip(
    day: Int,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onSelect: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onSelect,
        label = { Text(Schedule.dayShortName(day)) },
        modifier = modifier,
    )
}
