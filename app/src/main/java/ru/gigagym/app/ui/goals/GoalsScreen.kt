package ru.gigagym.app.ui.goals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import java.time.LocalDate

@Composable
fun GoalsScreen(
    viewModel: GoalsViewModel,
    onBack: () -> Unit,
    onCreate: () -> Unit,
    onOpen: (Long) -> Unit,
    onEdit: (Long) -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    Scaffold(
        topBar = { ScreenTopBar(title = "Цели", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            LoadingScreen(modifier = Modifier.padding(padding))
            return@Scaffold
        }
        val goals = if (state.showArchived) state.archivedGoals else state.activeGoals
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                BigButton(
                    text = "Создать цель",
                    onClick = onCreate,
                    modifier = Modifier.fillMaxWidth(),
                    icon = { androidx.compose.material3.Icon(Icons.Filled.Add, contentDescription = null) },
                )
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
                        text = if (state.showArchived) "Достигнутые и отложенные цели появятся здесь."
                        else "Создай свою цель и добавь критерии, по которым будешь отслеживать результат.",
                    )
                }
            } else {
                item { SectionTitle(if (state.showArchived) "Архивные цели" else "Активные цели") }
                items(goals, key = { it.goal.id }) { item ->
                    GoalCard(
                        item = item,
                        onOpen = { onOpen(item.goal.id) },
                        onEdit = { onEdit(item.goal.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GoalCard(item: GoalListItemUi, onOpen: () -> Unit, onEdit: () -> Unit) {
    AppCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpen,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(item.goal.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(statusLabel(item.goal.status), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${item.percent}%", style = MaterialTheme.typography.labelLarge)
            }
            LinearProgressIndicator(progress = { item.percent / 100f }, modifier = Modifier.fillMaxWidth())
            Text(
                text = when {
                    item.nearestDeadlineEpochDay != null -> "Ближайший срок: ${ru.gigagym.app.util.Dates.shortWithYear(LocalDate.ofEpochDay(item.nearestDeadlineEpochDay))}"
                    item.goal.deadlineEpochDay != null && item.goal.status == "ACTIVE" -> "Срок прошёл"
                    else -> "Без срока"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = if (item.criteriaCount == 0) "Критериев нет" else "Критериев: ${item.criteriaCount}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BigButton(text = "Изменить", onClick = onEdit, modifier = Modifier.fillMaxWidth(), tonal = true)
        }
    }
}

private fun statusLabel(status: String): String = when (status) {
    "ACHIEVED" -> "Достигнута"
    "DEFERRED" -> "Отложена"
    else -> "Активна"
}
