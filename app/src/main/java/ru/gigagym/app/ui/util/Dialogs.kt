package ru.gigagym.app.ui.util

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.gigagym.app.data.model.RirLevel
import ru.gigagym.app.domain.format
import ru.gigagym.app.util.Dates
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FinishWorkoutDialog(
    onDismiss: () -> Unit,
    onConfirm: (note: String, feeling: String) -> Unit,
    title: String = "Завершить тренировку",
    confirmText: String = "Завершить",
    initialNote: String = "",
    initialFeeling: String = "",
) {
    var note by remember(initialNote) { mutableStateOf(initialNote) }
    var feeling by remember(initialFeeling) { mutableStateOf(initialFeeling) }
    val feelings = listOf("Бодро", "Тяжело", "Болит")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text("Как самочувствие?", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    feelings.forEach { option ->
                        FilterChip(
                            selected = feeling == option,
                            onClick = { feeling = if (feeling == option) "" else option },
                            label = { Text(option) },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(500) },
                    label = { Text("Заметка: колено, спина, техника…") },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(note, feeling) }) { Text(confirmText) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

/** Общий диалог правки подхода: используется и во время тренировки, и в «Истории». */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditSetLogDialog(
    initialWeightKg: Double,
    initialReps: Int,
    durationSeconds: Int?,
    distanceMeters: Double?,
    initialRir: RirLevel?,
    initialNote: String,
    onDismiss: () -> Unit,
    onConfirm: (weightKg: Double, reps: Int, distanceMeters: Double?, rir: RirLevel?, note: String) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var weight by remember(initialWeightKg) { mutableStateOf(initialWeightKg.format()) }
    var reps by remember(initialReps, durationSeconds) {
        mutableStateOf((durationSeconds ?: initialReps).toString())
    }
    var distance by remember(distanceMeters) { mutableStateOf(distanceMeters?.format().orEmpty()) }
    var rir by remember(initialRir) { mutableStateOf(initialRir) }
    var note by remember(initialNote) { mutableStateOf(initialNote) }
    val weightValue = weight.replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0.0 }
    val repsValue = reps.toIntOrNull()?.takeIf { it > 0 }
    val distanceValue = if (distanceMeters != null) {
        distance.replace(',', '.').toDoubleOrNull()?.takeIf { it > 0.0 }
    } else {
        null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Исправить подход") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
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
                if (distanceMeters != null) {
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
                        label = { Text(if (durationSeconds != null) "Секунды" else "Повторы") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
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
                if (onDelete != null) {
                    Spacer(Modifier.height(4.dp))
                    TextButton(onClick = onDelete) {
                        Text("Удалить подход", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            val quantityOk = if (distanceMeters != null) distanceValue != null else repsValue != null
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
fun ConfirmDialog(
    title: String,
    text: String,
    confirmText: String = "Готово",
    dismissText: String = "Отмена",
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    confirmText,
                    color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissText) } },
    )
}

@Composable
fun NumberInputDialog(
    title: String,
    initial: Double?,
    unit: String,
    allowDecimal: Boolean = true,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
) {
    val initialText = remember(initial) { initial?.let { it.format() } ?: "" }
    var field by remember(initialText) {
        // Preselect the pre-filled value so typing replaces it instead of appending.
        mutableStateOf(TextFieldValue(initialText, TextRange(0, initialText.length)))
    }
    val text = field.text
    val parsed = text.replace(',', '.').toDoubleOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = field,
                onValueChange = { value ->
                    val filtered = if (allowDecimal) {
                        value.text.filter { it.isDigit() || it == ',' || it == '.' }.take(7)
                    } else {
                        value.text.filter { it.isDigit() }.take(4)
                    }
                    field = if (filtered == value.text) {
                        value
                    } else {
                        TextFieldValue(filtered, TextRange(filtered.length))
                    }
                },
                label = { Text(unit) },
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (allowDecimal) KeyboardType.Decimal else KeyboardType.Number,
                ),
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.let(onConfirm) },
                enabled = parsed != null,
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

private val WEIGHT_STEP_PRESETS = listOf(0.5, 1.0, 1.25, 2.0, 2.5, 5.0, 7.5, 10.0)

/** Диалог выбора шага веса для конкретного упражнения: пресеты + произвольный ввод (0,25–50 кг). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WeightStepDialog(
    initialKg: Double,
    exerciseName: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (Double) -> Unit,
) {
    val initialText = remember(initialKg) { initialKg.format() }
    var field by remember(initialText) {
        mutableStateOf(TextFieldValue(initialText, TextRange(0, initialText.length)))
    }
    val parsed = field.text.replace(',', '.').toDoubleOrNull()
    val valid = parsed != null && parsed.isFinite() && parsed in 0.25..50.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = if (exerciseName.isNullOrBlank()) "Шаг веса" else "Шаг веса · $exerciseName",
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "На сколько кг менять вес кнопками ± и в подсказке прогрессии для этого упражнения.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    WEIGHT_STEP_PRESETS.forEach { preset ->
                        val selected = parsed != null && kotlin.math.abs(parsed - preset) < 0.001
                        FilterChip(
                            selected = selected,
                            onClick = {
                                val formatted = preset.format()
                                field = TextFieldValue(formatted, TextRange(formatted.length))
                            },
                            label = { Text("${preset.format()} кг") },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = field,
                    onValueChange = { value ->
                        val filtered = value.text.filter { it.isDigit() || it == ',' || it == '.' }.take(6)
                        field = if (filtered == value.text) {
                            value
                        } else {
                            TextFieldValue(filtered, TextRange(filtered.length))
                        }
                    },
                    label = { Text("Свой шаг, кг") },
                    supportingText = {
                        if (field.text.isNotEmpty() && !valid) {
                            Text("От 0,25 до 50 кг")
                        }
                    },
                    isError = field.text.isNotEmpty() && !valid,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { parsed?.takeIf { valid }?.let(onConfirm) },
                enabled = valid,
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
fun PhotoSourceDialog(
    onDismiss: () -> Unit,
    onGallery: () -> Unit,
    onCamera: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Фото") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Выбери готовое фото из галереи или сними на камеру.", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = { onDismiss(); onGallery() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Из галереи") }
                OutlinedButton(
                    onClick = { onDismiss(); onCamera() },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Снять на камеру") }
                if (onDelete != null) {
                    TextButton(
                        onClick = { onDismiss(); onDelete() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Удалить фото", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
    )
}
/** Поле даты: кнопка открывает системный Material DatePicker вместо ручного ввода. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(
    label: String,
    date: LocalDate,
    onChange: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { open = true }, modifier = modifier.fillMaxWidth()) {
        Icon(Icons.Filled.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = "$label: ${Dates.shortWithYear(date)}",
            textAlign = TextAlign.Start,
            modifier = Modifier.weight(1f),
        )
    }
    if (open) {
        // DatePicker работает в UTC-миллисекундах от эпохи, поэтому берём полночь UTC.
        val state = rememberDatePickerState(
            initialSelectedDateMillis = date.toEpochDay() * MILLIS_PER_DAY,
        )
        DatePickerDialog(
            onDismissRequest = { open = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        state.selectedDateMillis?.let {
                            onChange(LocalDate.ofEpochDay(it / MILLIS_PER_DAY))
                        }
                        open = false
                    },
                ) { Text("Готово") }
            },
            dismissButton = {
                TextButton(onClick = { open = false }) { Text("Отмена") }
            },
        ) {
            DatePicker(state = state)
        }
    }
}

private const val MILLIS_PER_DAY = 86_400_000L
