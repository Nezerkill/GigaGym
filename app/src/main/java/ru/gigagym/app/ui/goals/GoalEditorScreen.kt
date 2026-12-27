package ru.gigagym.app.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.util.DateField
import java.time.LocalDate

@Composable
fun GoalEditorScreen(
    viewModel: GoalEditorViewModel,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onMissingGoalRecovery: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LaunchedEffect(state.saved) { if (state.saved) onSaved() }
    Scaffold(
        topBar = { ScreenTopBar(title = if (state.draft.id == 0L) "Новая цель" else "Редактирование цели", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            LoadingScreen(modifier = Modifier.padding(padding))
            return@Scaffold
        }
        if (state.missingGoal) {
            Column(
                modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Цель не найдена", style = MaterialTheme.typography.titleLarge)
                Text(
                    state.missingGoalMessage.orEmpty(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodyLarge,
                )
                BigButton(
                    text = "Вернуться к целям",
                    onClick = onMissingGoalRecovery,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            return@Scaffold
        }
        val draft = state.draft
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                AppCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = draft.title,
                            onValueChange = { value -> viewModel.updateDraft { it.copy(title = value) } },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Название цели") },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = draft.description,
                            onValueChange = { value -> viewModel.updateDraft { it.copy(description = value) } },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Описание (необязательно)") },
                            minLines = 2,
                        )
                        DateField(
                            label = "Дата начала",
                            date = LocalDate.ofEpochDay(draft.startEpochDay),
                            onChange = { date ->
                                viewModel.updateDraft {
                                    it.copy(startEpochDay = date.toEpochDay(), startDateText = date.toString())
                                }
                            },
                        )
                        Text(
                            text = "В прогресс цели засчитываются завершённые тренировки и записи начиная с этой даты.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val deadline = draft.deadlineEpochDay
                        if (deadline == null) {
                            OutlinedButton(
                                onClick = {
                                    viewModel.updateDraft {
                                        it.copy(
                                            deadlineEpochDay = it.startEpochDay,
                                            deadlineDateText = LocalDate.ofEpochDay(it.startEpochDay).toString(),
                                        )
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Добавить срок") }
                        } else {
                            DateField(
                                label = "Срок",
                                date = LocalDate.ofEpochDay(deadline),
                                onChange = { date ->
                                    viewModel.updateDraft {
                                        it.copy(deadlineEpochDay = date.toEpochDay(), deadlineDateText = date.toString())
                                    }
                                },
                            )
                            androidx.compose.material3.TextButton(
                                onClick = { viewModel.updateDraft { it.copy(deadlineEpochDay = null, deadlineDateText = "") } },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Убрать срок") }
                        }
                        OutlinedTextField(
                            value = draft.note,
                            onValueChange = { value -> viewModel.updateDraft { it.copy(note = value) } },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Заметка (необязательно)") },
                            minLines = 2,
                        )
                        SelectionField(
                            label = "Расчёт общего прогресса",
                            selected = draft.aggregation,
                            options = listOf("AVERAGE" to "Среднее", "MINIMUM" to "Минимум"),
                            onSelected = { value -> viewModel.updateDraft { it.copy(aggregation = value) } },
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Напоминать о проверке", style = MaterialTheme.typography.bodyLarge)
                                Text("Уведомление придёт в 9:00 по местному времени", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(
                                checked = draft.remindersEnabled,
                                onCheckedChange = { value -> viewModel.updateDraft { it.copy(remindersEnabled = value) } },
                                modifier = Modifier.semantics { contentDescription = "Напоминать о проверке" },
                            )
                        }
                        if (draft.remindersEnabled) {
                            OutlinedTextField(
                                value = draft.reminderIntervalDays,
                                onValueChange = { value -> viewModel.updateDraft { it.copy(reminderIntervalDays = value.filter(Char::isDigit).take(4)) } },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("Интервал, дней") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                            )
                        }
                    }
                }
            }
            item { Text("Критерии", style = MaterialTheme.typography.titleMedium) }
            if (draft.criteria.isEmpty()) {
                item { Text("Добавьте критерий, чтобы определить, как измеряется цель.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            itemsIndexed(
                items = draft.criteria,
                key = { index, item -> if (item.id > 0L) item.id else -(index + 1L) },
            ) { index, criterion ->
                CriterionEditor(
                    criterion = criterion,
                    exercises = state.exercises,
                    onChange = { transform -> viewModel.updateCriterion(index, transform) },
                    onRemove = { viewModel.removeCriterion(index) },
                )
            }
            item {
                OutlinedButton(onClick = viewModel::addCriterion, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text("Добавить критерий")
                }
            }
            if (state.validationError != null || state.saveError != null) {
                item {
                    Text(
                        text = state.validationError ?: state.saveError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
            item {
                BigButton(
                    text = if (state.saving) "Сохраняем…" else "Сохранить цель",
                    onClick = viewModel::save,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !state.saving,
                )
            }
        }
    }
}

@Composable
private fun CriterionEditor(
    criterion: GoalCriterionDraft,
    exercises: List<ExerciseEntity>,
    onChange: ((GoalCriterionDraft) -> GoalCriterionDraft) -> Unit,
    onRemove: () -> Unit,
) {
    AppCard {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Критерий", style = MaterialTheme.typography.titleSmall)
            SelectionField("Тип", criterion.type, criterionTypes, { value ->
                onChange { changeCriterionType(it, value) }
            })
            if (criterion.type == "EXERCISE" || criterion.type == "EXERCISE_E1RM") {
                SelectionField(
                    label = "Упражнение",
                    selected = exercises.firstOrNull { it.id == criterion.exerciseId }?.name ?: "Выберите упражнение",
                    options = exercises.map { it.id.toString() to it.name },
                    onSelected = { id ->
                        val exercise = exercises.firstOrNull { it.id.toString() == id }
                        onChange { current ->
                            val allowed = if (current.type == "EXERCISE") {
                                exerciseMetrics(exercise)
                            } else listOf("e1rm")
                            val metric = current.metricKey.takeIf { it in allowed } ?: allowed.firstOrNull().orEmpty()
                            current.copy(
                                exerciseId = exercise?.id,
                                exerciseIsTimed = exercise?.isTimed == true,
                                exerciseDistanceCapable = exercise?.distanceCapable == true,
                                metricKey = metric,
                                unit = unitsFor(metric).firstOrNull()?.first.orEmpty(),
                            )
                        }
                    },
                )
            }
            val selectedExercise = exercises.firstOrNull { it.id == criterion.exerciseId }
            val metricChoices = if (criterion.type == "EXERCISE") {
                metricsFor(criterion.type).filter { it.first in exerciseMetrics(selectedExercise) }
            } else metricsFor(criterion.type)
            if (metricChoices.isNotEmpty()) {
                SelectionField("Показатель", criterion.metricKey, metricChoices, { value ->
                    onChange { changeMetric(it, value) }
                })
            }
            val availableConditions = if (criterion.type == "EXERCISE") {
                conditionOptions.filter { it.first == "AT_LEAST" }
            } else {
                conditionOptions
            }
            SelectionField("Условие", criterion.condition, availableConditions) { value ->
                onChange {
                    it.copy(
                        condition = value,
                        targetValueMax = if (value == "RANGE") it.targetValueMax else "",
                    )
                }
            }
            when (criterion.type) {
                "EXERCISE" -> {
                    NumberField("Целевой вес, кг", criterion.targetWeightKg) { value -> onChange { it.copy(targetWeightKg = value) } }
                    NumberField("Количество", criterion.targetQuantity) { value -> onChange { it.copy(targetQuantity = value) } }
                    NumberField("Число подходов", criterion.targetSets, wholeNumber = true) { value -> onChange { it.copy(targetSets = value) } }
                }
                else -> {
                    val allowedUnits = unitsFor(criterion.metricKey)
                    if (allowedUnits.size > 1) {
                        SelectionField("Единица измерения", criterion.unit, allowedUnits, { value ->
                            onChange { it.copy(unit = value) }
                        })
                    }
                    NumberField(
                        if (criterion.condition == "RANGE") "Нижняя граница, ${unitName(criterion.unit)}" else "Целевое значение, ${unitName(criterion.unit)}",
                        criterion.targetValue,
                    ) { value -> onChange { it.copy(targetValue = value) } }
                    if (criterion.condition == "RANGE") {
                        NumberField("Верхняя граница, ${unitName(criterion.unit)}", criterion.targetValueMax) { value ->
                            onChange { it.copy(targetValueMax = value) }
                        }
                    }
                }
            }
            androidx.compose.material3.TextButton(onClick = onRemove, modifier = Modifier.fillMaxWidth()) {
                Text("Удалить критерий")
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: String, wholeNumber: Boolean = false, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { text -> onChange(if (wholeNumber) text.filter(Char::isDigit).take(4) else text.filter { it.isDigit() || it == '.' || it == ',' }.take(12)) },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        keyboardOptions = KeyboardOptions(keyboardType = if (wholeNumber) KeyboardType.Number else KeyboardType.Decimal),
        singleLine = true,
    )
}

@Composable
private fun SelectionField(
    label: String,
    selected: String,
    options: List<Pair<String, String>>,
    onSelected: (String) -> Unit,
) {
    var expanded by remember(label, selected) { mutableStateOf(false) }
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.layout.Box {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .semantics { contentDescription = "$label: ${options.firstOrNull { it.first == selected }?.second ?: selected}" },
                enabled = options.isNotEmpty(),
            ) {
                Text(options.firstOrNull { it.first == selected }?.second ?: selected.ifBlank { "Выберите значение" })
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (value, text) ->
                    DropdownMenuItem(
                        text = { Text(text) },
                        onClick = {
                            onSelected(value)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

private val criterionTypes = listOf(
    "EXERCISE" to "Упражнение",
    "EXERCISE_E1RM" to "Расчётный максимум (E1RM)",
    "BODY_WEIGHT" to "Вес тела",
    "BODY_MEASUREMENT" to "Замер тела",
    "CARDIO" to "Кардио",
    "MANUAL_TEST" to "Ручной тест",
)
private val conditionOptions = listOf(
    "AT_LEAST" to "Не меньше",
    "AT_MOST" to "Не больше",
    "RANGE" to "Диапазон",
)

private fun metricsFor(type: String): List<Pair<String, String>> = when (type) {
    "EXERCISE" -> listOf("REPS" to "Повторы", "SECONDS" to "Время", "METERS" to "Расстояние")
    "EXERCISE_E1RM" -> listOf("e1rm" to "Расчётный максимум")
    "BODY_WEIGHT" -> listOf("body_weight" to "Вес тела")
    "BODY_MEASUREMENT" -> ru.gigagym.app.data.model.BodyMeasurementType.entries.map { it.name to it.label }
    "CARDIO" -> listOf("distance" to "Дистанция", "duration" to "Длительность", "pace" to "Темп")
    "MANUAL_TEST" -> listOf("count" to "Количество", "value" to "Значение")
    else -> emptyList()
}

private fun exerciseMetrics(exercise: ExerciseEntity?): List<String> = when {
    exercise == null -> listOf("REPS", "SECONDS", "METERS")
    exercise.isTimed && exercise.distanceCapable -> listOf("SECONDS", "METERS")
    exercise.isTimed -> listOf("SECONDS")
    exercise.distanceCapable -> listOf("SECONDS", "METERS")
    else -> listOf("REPS")
}

private fun unitsFor(metric: String): List<Pair<String, String>> = when (metric) {
    "REPS" -> listOf("REPS" to "Повторы")
    "SECONDS" -> listOf("SECONDS" to "Секунды")
    "METERS" -> listOf("METERS" to "Метры")
    "e1rm", "body_weight" -> listOf("KG" to "Килограммы")
    "SHOULDERS", "CHEST", "WAIST", "HIPS", "ARM", "THIGH", "CALF" -> listOf("CM" to "Сантиметры")
    "distance" -> listOf("KM" to "Километры", "METERS" to "Метры")
    "duration" -> listOf("MINUTES" to "Минуты", "SECONDS" to "Секунды")
    "pace" -> listOf("MINUTES_PER_KM" to "Минуты на километр")
    "count" -> listOf("COUNT" to "Раз")
    "value" -> listOf("KG" to "Килограммы", "CM" to "Сантиметры", "COUNT" to "Раз", "KM" to "Километры", "METERS" to "Метры", "MINUTES" to "Минуты", "SECONDS" to "Секунды", "MINUTES_PER_KM" to "Минуты на километр")
    else -> emptyList()
}

private fun changeCriterionType(draft: GoalCriterionDraft, type: String): GoalCriterionDraft {
    val metric = metricsFor(type).firstOrNull()?.first.orEmpty()
    val unit = unitsFor(metric).firstOrNull()?.first.orEmpty()
    return draft.copy(
        type = type,
        metricKey = metric,
        unit = unit,
        exerciseId = null,
        condition = "AT_LEAST",
        targetValue = "",
        targetValueMax = "",
        targetWeightKg = "",
        targetQuantity = "",
        targetSets = "",
    )
}

private fun changeMetric(draft: GoalCriterionDraft, metric: String): GoalCriterionDraft =
    draft.copy(metricKey = metric, unit = unitsFor(metric).firstOrNull()?.first.orEmpty(), targetValue = "", targetValueMax = "")

private fun unitName(unit: String): String = mapOf(
    "REPS" to "повт.", "SECONDS" to "сек.", "METERS" to "м", "KG" to "кг",
    "CM" to "см", "KM" to "км", "MINUTES" to "мин.", "MINUTES_PER_KM" to "мин./км", "COUNT" to "раз",
)[unit] ?: unit
