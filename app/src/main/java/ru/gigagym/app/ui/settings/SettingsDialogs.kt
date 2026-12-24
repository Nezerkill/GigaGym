package ru.gigagym.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import ru.gigagym.app.domain.format

private val PLATE_OPTIONS = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25, 0.5, 0.25)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReminderTimeDialog(
    hour: Int,
    minute: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit,
) {
    val picker = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Время напоминания") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TimePicker(state = picker)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(picker.hour, picker.minute) }) { Text("Готово") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlateWeightsDialog(
    initial: Set<Double>,
    onDismiss: () -> Unit,
    onConfirm: (Set<Double>) -> Unit,
) {
    var weights by remember(initial) { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Блины в зале") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Калькулятор подберёт только отмеченные блины.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    (PLATE_OPTIONS + initial).distinct().sortedDescending().forEach { plate ->
                        FilterChip(
                            selected = plate in weights,
                            onClick = {
                                weights = if (plate in weights) weights - plate else weights + plate
                            },
                            label = { Text(plate.format()) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(weights) },
                enabled = weights.isNotEmpty(),
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

/** Ввод ключа Gemini API: маскируется, хранится вне бэкапа. */
@Composable
internal fun GeminiKeyDialog(
    hasKey: Boolean,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Ключ Gemini API") },
        text = {
            Column {
                Text(
                    "Ключ можно получить бесплатно в Google AI Studio. Он останется " +
                        "на этом устройстве и не попадёт в резервную копию.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it.take(200) },
                    label = { Text("API key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (hasKey) {
                    TextButton(onClick = onClear) {
                        Text("Удалить ключ", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = value.isNotBlank(), onClick = { onSave(value) }) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
internal fun ImportBackupConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Импортировать бэкап?") },
        text = {
            Text(
                "Импорт заменит все данные: тренировки, историю подходов, шаблоны, " +
                    "метрики, цели и настройки из файла. Текущие данные будут удалены.",
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text("Импортировать") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
internal fun ResetDataStepOneDialog(
    onDismiss: () -> Unit,
    onContinue: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Удалить все данные?") },
        text = {
            Text(
                "Будут удалены все тренировки и подходы, шаблоны, вес, кардио, " +
                    "обхваты, цели с критериями и тестами, метки боли, свои упражнения " +
                    "и их фото. Встроенный каталог и стартовая программа восстановятся, " +
                    "отсчёт программы начнётся с сегодня. Настройки приложения " +
                    "(тема, напоминания) останутся.",
            )
        },
        confirmButton = {
            TextButton(onClick = onContinue) { Text("Продолжить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
internal fun ResetDataStepTwoDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Точно удалить?") },
        text = {
            Text(
                "Это действие нельзя отменить. Сначала сделай экспорт JSON, " +
                    "если хочешь сохранить данные.",
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error,
                ),
            ) { Text("Удалить навсегда") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
internal fun LicensesDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Лицензии") },
        text = {
            Column {
                Text("GigaGym: MIT License, © 2026 Nezerkill.")
                Spacer(Modifier.height(8.dp))
                Text(
                    "Иллюстрации упражнений: Free Exercise DB " +
                        "(Unlicense, public domain).",
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Пути карты мышц: MuscleMap, MIT License, " +
                        "© 2026 Melih Colpan.",
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        },
    )
}
