package ru.gigagym.app.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.components.LineChart
import ru.gigagym.app.ui.util.DateField
import java.time.LocalDate

@Composable
fun GoalDetailScreen(
    viewModel: GoalDetailViewModel,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    Scaffold(
        topBar = { ScreenTopBar(title = state.goal?.title ?: "Цель", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            LoadingScreen(modifier = Modifier.padding(padding))
            return@Scaffold
        }
        if (state.missingGoal || state.goal == null) {
            Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
                Text("Цель не найдена. Возможно, её удалили.")
                BigButton(text = "К списку целей", onClick = onBack, modifier = Modifier.fillMaxWidth())
            }
            return@Scaffold
        }
        val goal = state.goal!!
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                AppCard(Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(goal.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        if (goal.description.isNotBlank()) Text(goal.description)
                        if (goal.note.isNotBlank()) Text("Заметка: ${goal.note}")
                        Text("Статус: ${goalStatus(goal.status)}")
                        Text("Начало: ${dateLabel(goal.startEpochDay)}")
                        Text("Срок: ${goal.deadlineEpochDay?.let(::dateLabel) ?: "не указан"}")
                        if (goal.achievedAtEpochDay != null) {
                            Text("Достигнута: ${dateLabel(goal.achievedAtEpochDay)}")
                        }
                        Text("Общий прогресс · ${state.progress}%", style = MaterialTheme.typography.titleMedium)
                        LinearProgressIndicator(
                            progress = { state.progress / 100f },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            BigButton("Изменить", { onEdit(goal.id) }, modifier = Modifier.weight(1f), tonal = true)
                            when (goal.status) {
                                "ACTIVE" -> QuietButton(
                                    text = "Отложить",
                                    onClick = viewModel::defer,
                                    modifier = Modifier.weight(1f),
                                )
                                else -> BigButton(
                                    text = "Возобновить",
                                    onClick = viewModel::resume,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        QuietButton(
                            text = "Удалить цель",
                            onClick = { confirmDelete = true },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            item { SectionTitle("Критерии") }
            if (state.criteria.isEmpty()) {
                item { Text("У цели пока нет критериев.") }
            } else {
                items(state.criteria, key = { it.criterion.id }) { item ->
                    CriterionCard(item, viewModel::recordTest)
                }
            }
        }
        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Удалить цель?") },
                text = { Text("Цель, её критерии, ручные тесты и история статусов будут удалены безвозвратно.") },
                confirmButton = {
                    TextButton(
                        onClick = {
                            confirmDelete = false
                            viewModel.delete(onDeleted = onBack)
                        },
                    ) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
                },
                dismissButton = {
                    TextButton(onClick = { confirmDelete = false }) { Text("Отмена") }
                },
            )
        }
    }
}

@Composable
private fun CriterionCard(
    item: GoalCriterionUi,
    recordTest: (Long, Long, Double, String, String, String) -> Unit,
) {
    var showForm by remember(item.criterion.id) { mutableStateOf(false) }
    var date by remember(item.criterion.id) { mutableStateOf(LocalDate.now()) }
    var value by remember(item.criterion.id) { mutableStateOf("") }
    var comment by remember(item.criterion.id) { mutableStateOf("") }
    var feeling by remember(item.criterion.id) { mutableStateOf("") }
    var pain by remember(item.criterion.id) { mutableStateOf("") }
    var error by remember(item.criterion.id) { mutableStateOf<String?>(null) }
    AppCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("Сейчас: ${item.progress.currentLabel} · цель: ${item.progress.targetLabel}")
            Text("Выполнено: ${item.progress.percent}%")
            LinearProgressIndicator(
                progress = { item.progress.percent / 100f },
                modifier = Modifier.fillMaxWidth(),
            )
            if (item.observations.isEmpty()) {
                Text("Пока нет наблюдений для этого критерия.")
            } else if (item.progress.points.size >= 2) {
                LineChart(
                    points = item.progress.points.map { it.percent.toFloat() },
                    chartDescription = buildString {
                        append("График прогресса: ")
                        append(item.progress.points.joinToString("; ") {
                            "${dateLabel(it.epochDay.toLong())}, ${it.currentLabel}, ${it.percent}%"
                        })
                    },
                )
            } else {
                Text("Для графика нужна ещё одна запись.")
            }
            if (item.criterion.type == "MANUAL_TEST") {
                SectionTitle("История тестов")
                if (item.tests.isEmpty()) {
                    Text("Тестов пока нет.")
                } else {
                    item.tests.asReversed().forEach { test ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${dateLabel(test.epochDay)} · ${test.value}")
                            if (test.comment.isNotBlank()) Text("Комментарий: ${test.comment}")
                            if (test.feeling.isNotBlank()) Text("Самочувствие: ${test.feeling}")
                            if (test.pain.isNotBlank()) Text("Боль: ${test.pain}")
                        }
                    }
                }
                BigButton(
                    text = if (showForm) "Скрыть форму" else "Записать тест",
                    onClick = { showForm = !showForm },
                    modifier = Modifier.fillMaxWidth(),
                    tonal = !showForm,
                )
                if (showForm) {
                    DateField(
                        label = "Дата",
                        date = date,
                        onChange = { date = it; error = null },
                    )
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it; error = null },
                        label = { Text("Результат") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = comment,
                        onValueChange = { comment = it },
                        label = { Text("Комментарий") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = feeling,
                        onValueChange = { feeling = it },
                        label = { Text("Самочувствие") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = pain,
                        onValueChange = { pain = it },
                        label = { Text("Боль") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    BigButton(
                        text = "Сохранить тест",
                        onClick = {
                            val parsedValue = value.replace(',', '.').toDoubleOrNull()
                            if (parsedValue == null || !parsedValue.isFinite()) {
                                error = "Введи числовой результат."
                            } else {
                                recordTest(item.criterion.id, date.toEpochDay(), parsedValue, comment, feeling, pain)
                                value = ""
                                comment = ""
                                feeling = ""
                                pain = ""
                                error = null
                                showForm = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private fun goalStatus(value: String): String = when (value) {
    "ACHIEVED" -> "Достигнута"
    "DEFERRED" -> "Отложена"
    else -> "Активна"
}

private fun dateLabel(epochDay: Long): String = runCatching {
    ru.gigagym.app.util.Dates.shortWithYear(LocalDate.ofEpochDay(epochDay))
}.getOrDefault("—")
