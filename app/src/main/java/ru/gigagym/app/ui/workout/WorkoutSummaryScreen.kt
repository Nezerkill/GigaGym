package ru.gigagym.app.ui.workout

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.DividerLine
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

@Composable
fun WorkoutSummaryScreen(
    viewModel: WorkoutSummaryViewModel,
    onDone: () -> Unit,
    onOpenHistory: () -> Unit,
    fromHistory: Boolean = false,
) {
    val loadState by viewModel.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showShareSheet by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            ScreenTopBar(
                title = "Итог тренировки",
                onBack = if (fromHistory || loadState is SummaryLoadState.NotFound) onDone else null,
                actions = {
                    if (loadState is SummaryLoadState.Ready) {
                        IconButton(
                            onClick = { showShareSheet = true },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(Icons.Filled.Share, contentDescription = "Поделиться карточкой")
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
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
                        actionText = if (fromHistory) "Назад к истории" else "На главный",
                        onAction = onDone,
                    )
                }
                return@Scaffold
            }
            is SummaryLoadState.Ready -> current.data
        }
        val date = Instant.ofEpochMilli(summary.session.session.startedAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "hero") {
                SummaryHeroCard(
                    summary = summary,
                    date = date,
                    onShare = { showShareSheet = true },
                )
            }

            if (summary.prDetails.isNotEmpty()) {
                item(key = "pr-showcase") {
                    PersonalRecordsCard(records = summary.prDetails)
                }
            }

            if (summary.muscleBreakdown.isNotEmpty()) {
                item(key = "muscle-map") {
                    SessionMuscleMapCard(
                        muscleBreakdown = summary.muscleBreakdown,
                        muscleSets = summary.muscleSets,
                    )
                }
            }

            item(key = "exercises-title") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionTitle("Упражнения")
                    if (summary.exercises.isNotEmpty()) {
                        Text(
                            text = summary.exercises.size.plural(Plurals.exercises),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 4.dp, top = 6.dp),
                        )
                    }
                }
            }

            if (summary.exercises.isEmpty()) {
                item(key = "exercises-empty") {
                    AppCard {
                        Text(
                            "Ни одного рабочего подхода. Бывает: размялся и ушёл.",
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            } else {
                items(summary.exercises, key = { it.exerciseId }) { item ->
                    SummaryExerciseCard(item = item)
                }
            }

            if (summary.skipped.isNotEmpty()) {
                item(key = "skipped-title") { SectionTitle("Пропущено") }
                items(summary.skipped, key = { "skipped-${it.first}" }) { (_, name) ->
                    AppCard(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                name,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = MaterialTheme.shapes.small,
                            ) {
                                Text(
                                    "Пропущено",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
            }

            item(key = "actions") {
                Spacer(Modifier.height(4.dp))
                if (fromHistory) {
                    BigButton(
                        text = "Назад к истории",
                        onClick = onDone,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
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

        if (showShareSheet) {
            WorkoutShareSheet(
                summary = summary,
                onDismiss = { showShareSheet = false },
                onMessage = { msg -> scope.launch { snackbar.showSnackbar(msg) } },
            )
        }
    }
}

@Composable
private fun SummaryHeroCard(
    summary: SummaryData,
    date: java.time.LocalDate,
    onShare: () -> Unit,
) {
    val tileValueColor = MaterialTheme.colorScheme.onPrimaryContainer
    val tileLabelColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f)

    AppCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = summary.session.session.title.ifBlank { "Тренировка" },
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = tileValueColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${Dates.full(date)} · ${Dates.clockFromMillis(summary.session.session.startedAt)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = tileLabelColor,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeroMetricTile(
                    label = if (summary.hasVolume) "объём" else "упражнения",
                    value = if (summary.hasVolume) {
                        formatTonnageKg(summary.volumeKg)
                    } else {
                        summary.exercises.size.toString()
                    },
                    valueColor = tileValueColor,
                    labelColor = tileLabelColor,
                    modifier = Modifier.weight(1f),
                )
                HeroMetricTile(
                    label = "время",
                    value = formatSummaryDuration(summary.durationMinutes),
                    valueColor = tileValueColor,
                    labelColor = tileLabelColor,
                    modifier = Modifier.weight(1f),
                )
                HeroMetricTile(
                    label = "подходы",
                    value = summary.workingSets.toString(),
                    valueColor = tileValueColor,
                    labelColor = tileLabelColor,
                    modifier = Modifier.weight(0.75f),
                )
            }

            summary.comparison?.let { comp ->
                val parts = buildList {
                    if (summary.hasVolume && comp.previousVolumeKg > 0.0) {
                        if (abs(comp.deltaVolumeKg) < 0.5) {
                            add("объём без изменений")
                        } else {
                            val pctPart = formatDeltaPercentPart(comp.deltaPercent)
                            add("${formatSignedDeltaKg(comp.deltaVolumeKg)}$pctPart")
                        }
                    }
                    if (comp.deltaWorkingSets != 0) {
                        val sign = if (comp.deltaWorkingSets > 0) "+" else "−"
                        add("$sign${abs(comp.deltaWorkingSets)} подх.")
                    }
                }
                if (parts.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = tileValueColor.copy(alpha = 0.12f),
                    ) {
                        Text(
                            text = "К тренировке ${Dates.short(comp.date)}: ${parts.joinToString(" · ")}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Medium,
                            color = tileValueColor,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            if (summary.skipped.isNotEmpty()) {
                Text(
                    text = "Пропущено ${summary.skipped.size.plural(Plurals.exercises)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tileLabelColor,
                )
            }
            if (summary.session.session.feeling.isNotBlank()) {
                Text(
                    text = "Самочувствие: ${summary.session.session.feeling}",
                    style = MaterialTheme.typography.bodySmall,
                    color = tileLabelColor,
                )
            }
            if (summary.session.session.note.isNotBlank()) {
                Text(
                    text = summary.session.session.note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = tileValueColor,
                )
            }

            Button(
                onClick = onShare,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.size(8.dp))
                Text(
                    text = "Поделиться карточкой",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

/** Компактная плитка KPI, не обрезающая «1 ч 45 мин» и «7 144 кг» на экранах 360dp. */
@Composable
private fun HeroMetricTile(
    label: String,
    value: String,
    valueColor: Color,
    labelColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium.copy(
                fontSize = 18.sp,
                lineHeight = 23.sp,
                fontFeatureSettings = "tnum",
            ),
            fontWeight = FontWeight.Bold,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = labelColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PersonalRecordsCard(records: List<ExercisePrDetail>) {
    AppCard(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
        val fg = MaterialTheme.colorScheme.onTertiaryContainer
        val fgMuted = fg.copy(alpha = 0.8f)

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = null,
                    tint = fg,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = if (records.size == 1) {
                        "Личный рекорд"
                    } else {
                        "Новые рекорды · ${records.size}"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = fg,
                )
            }

            records.forEachIndexed { index, pr ->
                if (index > 0) {
                    DividerLine()
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = pr.exerciseName,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = fg,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "Лучший подход: ${pr.bestSetLabel}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = fgMuted,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "+${pr.deltaKg.format()} кг",
                            style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                            fontWeight = FontWeight.Bold,
                            color = fg,
                        )
                        Text(
                            text = "e1RM ${pr.newE1rmKg.format()} кг",
                            style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                            color = fgMuted,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryExerciseCard(item: ExerciseSummary) {
    AppCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = item.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val deltaLabel = item.volumeDeltaKg?.takeIf { abs(it) >= 0.5 }?.let { delta ->
                        " (${formatSignedDeltaKg(delta)})"
                    }.orEmpty()
                    val subtitleParts = buildList {
                        item.muscleGroup?.let { add(it.shortLabel) }
                        add(item.sets.plural(Plurals.sets))
                        if (item.volumeKg > 0.0) {
                            add("${formatTonnageKg(item.volumeKg)}$deltaLabel")
                        }
                    }
                    Text(
                        text = subtitleParts.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.record) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text(
                            text = "Рекорд",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Text(
                text = item.summary,
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.onSurface,
            )
            item.bestE1rmKg?.let { e1rm ->
                Text(
                    text = "Расчётный максимум (e1RM): ${e1rm.format()} кг",
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
