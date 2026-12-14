package ru.gigagym.app.ui.workout

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import ru.gigagym.app.data.db.entity.ExerciseEntity
import ru.gigagym.app.data.db.entity.SetLogEntity
import ru.gigagym.app.data.db.relation.SessionWithData
import ru.gigagym.app.data.repo.HistoryMapper
import ru.gigagym.app.domain.Metrics
import ru.gigagym.app.domain.format
import ru.gigagym.app.domain.model.WorkSet
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.components.StatTile
import ru.gigagym.app.ui.rememberAppContainer
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

private data class ExerciseSummary(
    val exerciseId: Long,
    val name: String,
    val summary: String,
    val volumeKg: Double,
    val sets: Int,
    val record: Boolean,
)

private data class SummaryData(
    val session: SessionWithData,
    val exercises: List<ExerciseSummary>,
    val skipped: List<Pair<Long, String>>,
    val durationMinutes: Int,
    val volumeKg: Double,
    val workingSets: Int,
    val records: Int,
)

private sealed interface SummaryLoadState {
    data object Loading : SummaryLoadState
    data object NotFound : SummaryLoadState
    data class Ready(val data: SummaryData) : SummaryLoadState
}

@Composable
fun WorkoutSummaryScreen(
    sessionId: Long,
    onDone: () -> Unit,
    onOpenHistory: () -> Unit,
) {
    val container = rememberAppContainer()
    val context = LocalContext.current
    val loadState by produceState<SummaryLoadState>(initialValue = SummaryLoadState.Loading, key1 = sessionId) {
        // produceState по умолчанию живёт на главном потоке, а здесь разбирается
        // вся история тренировок — уводим расчёт на Default, чтобы не морозить UI.
        value = withContext(Dispatchers.Default) {
            val session = container.repository.sessionById(sessionId)
                ?: return@withContext SummaryLoadState.NotFound
            val catalog = container.repository.exercisesOnce().associateBy { it.id }
            val allSessions = container.repository.sessions.first()
            val otherSessions = allSessions.filter {
                it.session.id != sessionId && it.session.finishedAt != null
            }
            val oldByExercise = HistoryMapper.byExercise(
                otherSessions,
                catalog.values.filter { it.isTimed }.map { it.id }.toSet(),
            )

            val working = session.workingSets
            val byExercise = working.groupBy { it.exerciseId }
            val rows = byExercise.map { (exerciseId, sets) ->
                val exercise = catalog[exerciseId]
                val domainSets = sets.map { HistoryMapper.toWorkSet(it, exercise?.isTimed == true) }
                val bestE1 = Metrics.bestE1rm(domainSets) ?: 0.0
                val old = Metrics.exerciseRecord(exerciseId, oldByExercise[exerciseId].orEmpty())
                ExerciseSummary(
                    exerciseId = exerciseId,
                    name = exercise?.name ?: "Удалённое упражнение",
                    summary = HistoryMapper.summary(domainSets),
                    volumeKg = Metrics.volumeKg(domainSets),
                    sets = sets.size,
                    record = exercise?.isTimed != true && bestE1 > 0.0 &&
                        (old == null || bestE1 > old.bestE1rmKg + 0.001),
                )
            }.sortedBy { it.name }

            SummaryLoadState.Ready(
                SummaryData(
                    session = session,
                    exercises = rows,
                    skipped = session.sessionExercises
                        .filter { it.isSkipped }
                        .map { it.id to (catalog[it.exerciseId]?.name ?: "Удалённое упражнение") },
                    durationMinutes = Metrics.sessionDurationMinutes(
                        session.session.startedAt,
                        session.session.finishedAt,
                    ),
                    volumeKg = rows.sumOf { it.volumeKg },
                    workingSets = working.size,
                    records = rows.count { it.record },
                ),
            )
        }
    }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = "Итог тренировки",
                onBack = if (loadState is SummaryLoadState.NotFound) onDone else null,
                actions = {
                    (loadState as? SummaryLoadState.Ready)?.data?.let { summary ->
                        IconButton(onClick = { shareSummary(context, summary) }) {
                            Icon(Icons.Filled.Share, contentDescription = "Поделиться итогом")
                        }
                    }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        val summary = when (val current = loadState) {
            SummaryLoadState.Loading -> {
                LoadingScreen(Modifier.padding(padding))
                return@Scaffold
            }
            SummaryLoadState.NotFound -> {
                Box(Modifier.padding(padding)) {
                    EmptyState(
                        title = "Тренировка не найдена",
                        text = "Возможно, она была удалена или отменена.",
                        actionText = "На главный",
                        onAction = onDone,
                    )
                }
                return@Scaffold
            }
            is SummaryLoadState.Ready -> current.data
        }
        val date = Instant.ofEpochMilli(summary.session.session.startedAt)
            .atZone(ZoneId.systemDefault()).toLocalDate()
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        summary.session.session.title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        "${Dates.full(date)} · ${Dates.clockFromMillis(summary.session.session.startedAt)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(Modifier.fillMaxWidth()) {
                        StatTile(
                            label = "объём",
                            value = "${summary.volumeKg.format()} кг",
                            modifier = Modifier.weight(1f),
                        )
                        StatTile(
                            label = "время",
                            value = Dates.duration(summary.durationMinutes),
                            modifier = Modifier.weight(1f),
                        )
                        StatTile(
                            label = "подходы",
                            value = summary.workingSets.toString(),
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (summary.records > 0) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Обновлено ${summary.records.plural(Plurals.records)}",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (summary.skipped.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "Пропущено ${summary.skipped.size.plural(Plurals.exercises)}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    if (summary.session.session.note.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            summary.session.session.note,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            item { SectionTitle("Упражнения") }

            if (summary.exercises.isEmpty()) {
                item {
                    AppCard {
                        Text(
                            "Ни одного рабочего подхода. Бывает: размялся и ушёл.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }

            items(summary.exercises, key = { it.exerciseId }) { item ->
                AppCard {
                    Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(item.name, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${item.sets} подх. · ${item.volumeKg.format()} кг объёма",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (item.record) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(
                                    "рекорд",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(item.summary, style = MaterialTheme.typography.bodyLarge)
                }
            }

            if (summary.skipped.isNotEmpty()) {
                item { SectionTitle("Пропущено") }
                items(summary.skipped, key = { "skipped-${it.first}" }) { (_, name) ->
                    AppCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text(
                                name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(
                                    "Пропущено",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            item {
                Spacer(Modifier.height(4.dp))
                BigButton(
                    text = "На главный",
                    onClick = onDone,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                QuietButton(
                    text = "Открыть историю",
                    onClick = onOpenHistory,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** Текстовая сводка через системный Share: без сети и без сервера. */
private fun shareSummary(context: Context, summary: SummaryData) {
    val date = Instant.ofEpochMilli(summary.session.session.startedAt)
        .atZone(ZoneId.systemDefault()).toLocalDate()
    val text = buildString {
        appendLine("GigaGym · ${Dates.full(date)}")
        appendLine(summary.session.session.title)
        appendLine(
            "${summary.workingSets.plural(Plurals.sets)} · ${summary.durationMinutes} мин · " +
                "${summary.volumeKg.roundToInt()} кг",
        )
        if (summary.records > 0) appendLine("Рекордов: ${summary.records}")
        if (summary.exercises.isNotEmpty()) {
            appendLine()
            summary.exercises.forEach { appendLine("${it.name}: ${it.summary}") }
        }
    }
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text.trimEnd())
    }
    context.startActivity(Intent.createChooser(send, "Поделиться тренировкой"))
}
