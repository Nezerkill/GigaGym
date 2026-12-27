package ru.gigagym.app.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.components.StatTile
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.time.LocalDate
import java.time.temporal.ChronoUnit

@Composable
fun GoalsScreen(
    viewModel: GoalsViewModel,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (Long) -> Unit,
    onEdit: (Long) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    Scaffold(
        topBar = {
            ScreenTopBar(
                title = "Цели",
                onBack = onBack,
            )
        },
        floatingActionButton = {
            if (!state.loading) {
                ExtendedFloatingActionButton(
                    onClick = onCreate,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Новая цель") },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(16.dp),
                )
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            LoadingScreen(modifier = Modifier.padding(padding))
            return@Scaffold
        }
        val goals = if (state.showArchived) state.archivedGoals else state.activeGoals
        val hasAnyGoals = state.activeGoals.isNotEmpty() || state.archivedGoals.isNotEmpty()
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (hasAnyGoals) {
                item {
                    GoalsSummaryCard(
                        activeCount = state.activeGoals.size,
                        averagePercent = state.activeGoals
                            .takeIf { it.isNotEmpty() }
                            ?.map { it.percent }
                            ?.average()
                            ?.toInt(),
                        achievedCount = state.archivedGoals.count { it.goal.status == "ACHIEVED" },
                    )
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !state.showArchived,
                        onClick = { viewModel.showArchived(false) },
                        label = { Text("Активные (${state.activeGoals.size})") },
                    )
                    FilterChip(
                        selected = state.showArchived,
                        onClick = { viewModel.showArchived(true) },
                        label = { Text("Архив (${state.archivedGoals.size})") },
                    )
                }
            }
            if (goals.isEmpty()) {
                item {
                    EmptyState(
                        title = if (state.showArchived) "В архиве пока пусто" else "Целей пока нет",
                        text = if (state.showArchived) {
                            "Достигнутые и отложенные цели появятся здесь."
                        } else {
                            "Задай ориентир по упражнениям, весу тела или кардио и отслеживай прогресс по тренировкам."
                        },
                        actionText = if (state.showArchived) null else "Создать цель",
                        onAction = if (state.showArchived) null else onCreate,
                    )
                }
            } else {
                item { SectionTitle(if (state.showArchived) "Архив" else "В работе") }
                items(goals, key = { it.goal.id }) { item ->
                    GoalCard(
                        item = item,
                        today = today,
                        onOpen = { onOpen(item.goal.id) },
                        onEdit = { onEdit(item.goal.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GoalsSummaryCard(
    activeCount: Int,
    averagePercent: Int?,
    achievedCount: Int,
) {
    AppCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            StatTile(
                label = "Активных",
                value = activeCount.toString(),
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Средний прогресс",
                value = averagePercent?.let { "$it%" } ?: "нет",
                valueColor = if ((averagePercent ?: 0) > 0) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Достигнуто",
                value = achievedCount.toString(),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun GoalCard(
    item: GoalListItemUi,
    today: LocalDate,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
) {
    val startDate = LocalDate.ofEpochDay(item.goal.startEpochDay)
    val deadlineText = formatDeadline(item, today)
    val isOverdue = item.goal.status == "ACTIVE" &&
        item.goal.deadlineEpochDay != null &&
        item.nearestDeadlineEpochDay == null

    AppCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpen,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = item.goal.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.goal.description.isNotBlank()) {
                        Text(
                            text = item.goal.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    GoalStatusPill(status = item.goal.status)
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Edit,
                            contentDescription = "Изменить цель",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = when {
                            item.hasOnlyPreStartData -> "Ждёт запись с ${Dates.short(startDate)}"
                            item.criteriaCount == 0 -> "Критериев нет"
                            else -> "Выполнено ${item.completedCriteriaCount} из ${item.criteriaCount}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (item.hasOnlyPreStartData) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${item.percent}%",
                        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                        fontWeight = FontWeight.Bold,
                        color = when {
                            item.percent >= 100 -> MaterialTheme.colorScheme.primary
                            item.percent > 0 -> MaterialTheme.colorScheme.onSurface
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                LinearProgressIndicator(
                    progress = { (item.percent / 100f).coerceIn(0f, 1f) },
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = deadlineText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOverdue) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "Старт ${Dates.shortWithYear(startDate)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun GoalStatusPill(status: String) {
    val (bg: Color, fg: Color, text: String) = when (status) {
        "ACHIEVED" -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            "Достигнута",
        )
        "DEFERRED" -> Triple(
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            "Отложена",
        )
        else -> Triple(
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant,
            "Активна",
        )
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = bg,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            maxLines = 1,
        )
    }
}

private fun formatDeadline(item: GoalListItemUi, today: LocalDate): String {
    val deadlineEpochDay = item.goal.deadlineEpochDay ?: return "Без срока"
    if (item.goal.status == "ACHIEVED") {
        val achieved = item.goal.achievedAtEpochDay?.let { Dates.shortWithYear(LocalDate.ofEpochDay(it)) }
        return if (achieved != null) "Закрыта $achieved" else "Достигнута"
    }
    val deadlineDate = LocalDate.ofEpochDay(deadlineEpochDay)
    val daysLeft = ChronoUnit.DAYS.between(today, deadlineDate).toInt()
    return when {
        daysLeft < 0 -> "Срок прошёл (${Dates.short(deadlineDate)})"
        daysLeft == 0 -> "Срок сегодня"
        daysLeft <= 14 -> "Осталось ${daysLeft.plural(Plurals.days)}"
        else -> "До ${Dates.shortWithYear(deadlineDate)}"
    }
}
