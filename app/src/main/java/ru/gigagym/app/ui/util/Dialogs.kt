package ru.gigagym.app.ui.util

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.unit.dp
import ru.gigagym.app.domain.format
import ru.gigagym.app.util.Dates
import java.time.LocalDate

@Composable
fun finishWorkoutDialog(
    onDismiss: () -> Unit,
    onConfirm: (note: String, feeling: String) -> Unit,
) {
    var note by remember { mutableStateOf("") }
    var feeling by remember { mutableStateOf("") }
    val feelings = listOf("Бодро", "Тяжело", "Болит")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Завершить тренировку") },
        text = {
            Column {
                Text("Как самочувствие?", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
            TextButton(onClick = { onConfirm(note, feeling) }) { Text("Завершить") }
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
fun numberInputDialog(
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

@Composable
fun photoSourceDialog(
    onDismiss: () -> Unit,
    onGallery: () -> Unit,
    onCamera: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Фото") },
        text = {
            Column {
                Text("Выбери готовое фото из галереи или сними на камеру.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = {
            Column {
                TextButton(onClick = { onDismiss(); onGallery() }) { Text("Из галереи") }
                TextButton(onClick = { onDismiss(); onCamera() }) { Text("Снять на камеру") }
                if (onDelete != null) {
                    TextButton(onClick = { onDismiss(); onDelete() }) {
                        Text("Удалить фото", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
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
