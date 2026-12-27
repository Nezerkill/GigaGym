package ru.gigagym.app.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.gigagym.app.data.db.entity.GoalEntity
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.DividerLine
import ru.gigagym.app.ui.components.LineChart
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.util.DateField
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun GoalDetailScreen(
    viewModel: GoalDetailViewModel,
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    val goal = state.goal
    Scaffold(
        topBar = {
            ScreenTopBar(
                title = goal?.title ?: "Цель",
                subtitle = goal?.let { goalStatus(it.status) },
                onBack = onBack,
                actions = {
                    if (goal != null) {
                        IconButton(
                            onClick = { onEdit(goal.id) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Edit,
                                contentDescription = "Изменить цель",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        IconButton(
                            onClick = { confirmDelete = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Удалить цель",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            LoadingScreen(modifier = Modifier.padding(padding))
            return@Scaffold
        }
        if (state.missingGoal || goal == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Цель не найдена. Возможно, её удалили.", style = MaterialTheme.typography.bodyLarge)
                BigButton(text = "К списку целей", onClick = onBack, modifier = Modifier.fillMaxWidth())
            }
            return@Scaffold
        }
        val today = LocalDate.now()
        val earliestPreStart = state.earliestPreStartEpochDay
            ?.takeIf { state.criteria.any { criterion -> criterion.baselinePoint != null } }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding(),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                GoalHeroCard(
                    goal = goal,
                    progress = state.progress,
                    completedCount = state.completedCriteriaCount,
                    totalCount = state.criteria.size,
                    today = today,
                    onDefer = viewModel::defer,
                    onResume = viewModel::resume,
                )
            }
            if (earliestPreStart != null) {
                item {
                    PreStartHistoryBanner(
                        progress = state.progress,
                        startEpochDay = goal.startEpochDay,
                        earliestPreStartEpochDay = earliestPreStart,
                        onIncludeHistory = viewModel::includePreStartHistory,
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionTitle("Критерии")
                    if (state.criteria.isNotEmpty()) {
                        Text(
                            text = "${state.completedCriteriaCount} из ${state.criteria.size} выполнено",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 4.dp, top = 6.dp),
                        )
                    }
                }
            }
            if (state.criteria.isEmpty()) {
                item {
                    AppCard(Modifier.fillMaxWidth()) {
                        Text(
                            text = "У цели пока нет критериев. Нажми на карандаш вверху, чтобы добавить упражнения или замеры.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(state.criteria, key = { it.criterion.id }) { item ->
                    CriterionCard(
                        item = item,
                        goalStartEpochDay = goal.startEpochDay,
                        recordTest = viewModel::recordTest,
                    )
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
private fun GoalHeroCard(
    goal: GoalEntity,
    progress: Int,
    completedCount: Int,
    totalCount: Int,
    today: LocalDate,
    onDefer: () -> Unit,
    onResume: () -> Unit,
) {
    val isAchieved = goal.status == "ACHIEVED"
    val containerColor = if (isAchieved) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val primaryTextColor = if (isAchieved) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryTextColor = if (isAchieved) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    AppCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = containerColor,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "$progress%",
                        style = MaterialTheme.typography.displaySmall.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = if (progress > 0 && !isAchieved) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            primaryTextColor
                        },
                    )
                    Text(
                        text = if (totalCount == 0) {
                            "Общий прогресс"
                        } else {
                            "Выполнено $completedCount из $totalCount"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = secondaryTextColor,
                    )
                }
                GoalStatusPill(status = goal.status)
            }

            LinearProgressIndicator(
                progress = { (progress / 100f).coerceIn(0f, 1f) },
                gapSize = 0.dp,
                drawStopIndicator = {},
                color = if (isAchieved) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary,
                trackColor = if (isAchieved) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp)),
            )

            if (goal.description.isNotBlank()) {
                Text(
                    text = goal.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = primaryTextColor,
                )
            }
            if (goal.note.isNotBlank()) {
                Text(
                    text = "Заметка: ${goal.note}",
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryTextColor,
                )
            }

            DividerLine(
                modifier = Modifier.padding(vertical = 2.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MetaPair(
                    label = "Начало",
                    value = dateLabel(goal.startEpochDay),
                    labelColor = secondaryTextColor,
                    valueColor = primaryTextColor,
                    modifier = Modifier.weight(1f),
                )
                MetaPair(
                    label = "Срок",
                    value = deadlineDetailLabel(goal, today),
                    labelColor = secondaryTextColor,
                    valueColor = if (goal.status == "ACTIVE" && goal.deadlineEpochDay != null && goal.deadlineEpochDay < today.toEpochDay()) {
                        MaterialTheme.colorScheme.error
                    } else {
                        primaryTextColor
                    },
                    modifier = Modifier.weight(1f),
                )
                MetaPair(
                    label = "Расчёт",
                    value = if (goal.progressAggregation == "MINIMUM") "Минимум" else "Среднее",
                    labelColor = secondaryTextColor,
                    valueColor = primaryTextColor,
                    modifier = Modifier.weight(1f),
                )
            }

            if (goal.achievedAtEpochDay != null) {
                Text(
                    text = "Достигнута: ${dateLabel(goal.achievedAtEpochDay)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = secondaryTextColor,
                )
            }

            when (goal.status) {
                "ACTIVE" -> QuietButton(
                    text = "Отложить цель",
                    onClick = onDefer,
                    modifier = Modifier.fillMaxWidth(),
                )
                else -> BigButton(
                    text = "Возобновить цель",
                    onClick = onResume,
                    modifier = Modifier.fillMaxWidth(),
                    tonal = !isAchieved,
                )
            }
        }
    }
}

@Composable
private fun PreStartHistoryBanner(
    progress: Int,
    startEpochDay: Long,
    earliestPreStartEpochDay: Long,
    onIncludeHistory: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Info,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = if (progress == 0) {
                        "Почему сейчас 0%?"
                    } else {
                        "Есть записи до даты начала"
                    },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            Text(
                text = "В прогресс идут завершённые тренировки и записи начиная с ${dateLabel(startEpochDay)}. " +
                    "Предыдущие результаты показаны ниже как база. Заверши тренировку сегодня или сдвинь дату начала цели назад.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            FilledTonalButton(
                onClick = onIncludeHistory,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "Учитывать тренировки с ${dateLabel(earliestPreStartEpochDay)}",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MetaPair(
    label: String,
    value: String,
    labelColor: androidx.compose.ui.graphics.Color,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = labelColor,
            maxLines = 1,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
            fontWeight = FontWeight.Medium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CriterionCard(
    item: GoalCriterionUi,
    goalStartEpochDay: Long,
    recordTest: (Long, Long, Double, String, String, String) -> Unit,
) {
    var showForm by remember(item.criterion.id) { mutableStateOf(false) }
    var date by remember(item.criterion.id) { mutableStateOf(LocalDate.now()) }
    var value by remember(item.criterion.id) { mutableStateOf("") }
    var comment by remember(item.criterion.id) { mutableStateOf("") }
    var feeling by remember(item.criterion.id) { mutableStateOf("") }
    var pain by remember(item.criterion.id) { mutableStateOf("") }
    var error by remember(item.criterion.id) { mutableStateOf<String?>(null) }

    val isDone = item.progress.percent >= 100
    val baseline = item.baselinePoint

    AppCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.metricSubtitle.isNotBlank()) {
                        Text(
                            text = item.metricSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = when {
                        isDone -> MaterialTheme.colorScheme.primaryContainer
                        item.progress.percent > 0 -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isDone) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                        Text(
                            text = "${item.progress.percent}%",
                            style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = when {
                                isDone -> MaterialTheme.colorScheme.onPrimaryContainer
                                item.progress.percent > 0 -> MaterialTheme.colorScheme.onSecondaryContainer
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }

            LinearProgressIndicator(
                progress = { (item.progress.percent / 100f).coerceIn(0f, 1f) },
                gapSize = 0.dp,
                drawStopIndicator = {},
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (item.progress.currentLabel != "—") {
                        Text(
                            text = "Сейчас",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = item.progress.currentLabel,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else if (baseline != null) {
                        Text(
                            text = "База до старта (${shortDateLabel(baseline.epochDay.toLong())})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                        Text(
                            text = "${baseline.currentLabel} (${baseline.percent}%)",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    } else {
                        Text(
                            text = "Сейчас",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "Нет записей",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Цель",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = item.progress.targetLabel,
                        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.End,
                    )
                }
            }

            if (item.progress.points.size >= 2) {
                LineChart(
                    points = item.progress.points.map { it.percent.toFloat() },
                    xLabels = item.progress.points.map { shortDateLabel(it.epochDay.toLong()) },
                    height = 124.dp,
                    chartDescription = buildString {
                        append("График прогресса: ")
                        append(
                            item.progress.points.joinToString("; ") {
                                "${dateLabel(it.epochDay.toLong())}, ${it.currentLabel}, ${it.percent}%"
                            },
                        )
                    },
                )
            } else {
                val hint = when {
                    item.observations.isEmpty() -> emptyObservationHint(item.criterion.type)
                    baseline != null -> "Записей с ${dateLabel(goalStartEpochDay)} пока нет."
                    else -> "График появится после второй записи."
                }
                Text(
                    text = hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (item.criterion.type == "MANUAL_TEST") {
                DividerLine()
                SectionTitle("История тестов")
                if (item.tests.isEmpty()) {
                    Text(
                        text = "Тестов пока нет.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        item.tests.asReversed().forEach { test ->
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "${dateLabel(test.epochDay)} · ${test.value.format()}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                    fontWeight = FontWeight.Medium,
                                )
                                if (test.comment.isNotBlank()) {
                                    Text(
                                        text = "Комментарий: ${test.comment}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (test.feeling.isNotBlank()) {
                                    Text(
                                        text = "Самочувствие: ${test.feeling}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (test.pain.isNotBlank()) {
                                    Text(
                                        text = "Боль: ${test.pain}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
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
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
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

private fun emptyObservationHint(type: String): String = when (type) {
    "EXERCISE", "EXERCISE_E1RM" -> "Заверши тренировку с этим упражнением, чтобы появился прогресс."
    "BODY_WEIGHT" -> "Добавь запись веса тела в разделе «Прогресс»."
    "BODY_MEASUREMENT" -> "Добавь замер обхвата в разделе «Прогресс»."
    "CARDIO" -> "Добавь кардио-тренировку в разделе «Прогресс»."
    "MANUAL_TEST" -> "Запиши первый результат кнопкой ниже."
    else -> "Пока нет записей для этого критерия."
}

private fun deadlineDetailLabel(goal: GoalEntity, today: LocalDate): String {
    val deadlineEpochDay = goal.deadlineEpochDay ?: return "Не указан"
    val deadlineDate = LocalDate.ofEpochDay(deadlineEpochDay)
    if (goal.status != "ACTIVE") return Dates.shortWithYear(deadlineDate)
    val diff = ChronoUnit.DAYS.between(today, deadlineDate).toInt()
    return when {
        diff < 0 -> "Прошёл"
        diff == 0 -> "Сегодня"
        diff <= 7 -> "Через ${diff.plural(Plurals.days)}"
        else -> Dates.shortWithYear(deadlineDate)
    }
}

private fun goalStatus(value: String): String = when (value) {
    "ACHIEVED" -> "Достигнута"
    "DEFERRED" -> "Отложена"
    else -> "Активна"
}

private fun dateLabel(epochDay: Long): String = runCatching {
    Dates.shortWithYear(LocalDate.ofEpochDay(epochDay))
}.getOrDefault("нет")

private fun shortDateLabel(epochDay: Long): String = runCatching {
    Dates.short(LocalDate.ofEpochDay(epochDay))
}.getOrDefault("")
