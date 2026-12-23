package ru.gigagym.app.ui.workout

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.domain.PlateCalculator
import ru.gigagym.app.domain.WarmupCalculator
import ru.gigagym.app.domain.format

@Composable
internal fun ReplaceScopeDialog(
    onDismiss: () -> Unit,
    onTodayOnly: () -> Unit,
    onForever: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Заменить упражнение") },
        text = { Text("Только на сегодня или поменять этот день в расписании навсегда?") },
        confirmButton = {
            TextButton(onClick = onForever) { Text("Навсегда") }
        },
        dismissButton = {
            TextButton(onClick = onTodayOnly) { Text("Только сегодня") }
        },
    )
}

@Composable
internal fun ExerciseNoteDialog(
    item: WorkoutItemUi,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var note by remember(item.sessionExerciseId) { mutableStateOf(item.note) }
    AlertDialog(
        onDismissRequest = onDismiss,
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
            TextButton(onClick = { onSave(note) }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
internal fun PlateLoadDialog(
    weightKg: Double,
    barKg: Double,
    availablePlates: List<Double>,
    onDismiss: () -> Unit,
) {
    val load = PlateCalculator.calculate(weightKg, barKg, available = availablePlates)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Блины на штангу") },
        text = {
            Column {
                Text("Цель: ${weightKg.format()} кг")
                Spacer(Modifier.height(6.dp))
                Text(PlateCalculator.describe(load))
                if (!load.exact) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Точный вес не набирается, возьми ближайший.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        },
    )
}

@Composable
internal fun WarmupPreviewDialog(
    item: WorkoutItemUi,
    workingWeightKg: Double,
    availablePlates: List<Double>,
    onDismiss: () -> Unit,
    onAdd: () -> Unit,
) {
    val barKg = if (item.exercise.equipment == Equipment.BARBELL) {
        item.exercise.barWeightKg ?: 20.0
    } else {
        0.0
    }
    val warmups = WarmupCalculator.sets(
        workingWeightKg = workingWeightKg,
        stepKg = item.exercise.weightStepKg,
        timed = item.exercise.isTimed,
        repMax = item.repMax,
        minWeightKg = barKg,
        includeBar = barKg > 0.0,
        loadStepKg = if (barKg > 0.0) (availablePlates.minOrNull() ?: 0.0) * 2 else 0.0,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Разминка") },
        text = {
            Column {
                if (warmups.isEmpty()) {
                    Text("Укажи рабочий вес, и покажу разминочные подходы.")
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
                onClick = onAdd,
            ) { Text("Добавить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}
