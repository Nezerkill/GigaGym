package ru.gigagym.app.ui.progress

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.domain.BalanceAxis
import ru.gigagym.app.domain.BalanceStatus
import ru.gigagym.app.domain.DigestPeriod
import ru.gigagym.app.domain.HeatmapDayCell
import ru.gigagym.app.domain.LifterSex
import ru.gigagym.app.domain.MuscleBalanceReport
import ru.gigagym.app.domain.PeriodDigest
import ru.gigagym.app.domain.StrengthStandardsSummary
import ru.gigagym.app.domain.YearHeatmapData
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.DividerLine
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.components.StatTile
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToLong

// --------------------------------------------------------- #12 Отчёт за неделю / месяц

@Composable
internal fun PeriodDigestCard(
    period: DigestPeriod,
    digest: PeriodDigest?,
    onSelectPeriod: (DigestPeriod) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    var sharing by remember { mutableStateOf(false) }

    AppCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Отчёт за период", style = MaterialTheme.typography.titleMedium)
                if (digest != null) {
                    Text(
                        "${Dates.short(digest.startDate)} – ${Dates.short(digest.endDate)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DigestPeriod.entries.forEach { option ->
                    FilterChip(
                        selected = period == option,
                        onClick = { onSelectPeriod(option) },
                        label = { Text(option.label) },
                    )
                }
            }
        }

        if (digest == null) return@AppCard

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val wDelta = deltaCaption(digest.workoutsDelta)
            StatTile(
                label = "Тренировок",
                value = digest.workouts.toString(),
                hint = wDelta,
                modifier = Modifier.weight(1f),
            )
            val sDelta = deltaCaption(digest.setsDelta)
            StatTile(
                label = "Подходов",
                value = digest.workingSets.toString(),
                hint = sDelta,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val volLabel = if (digest.volumeKg >= 1000.0) {
                "${(digest.volumeKg / 1000.0).format()} т"
            } else {
                "${digest.volumeKg.roundToLong()} кг"
            }
            val pctCaption = digest.volumeDeltaPct?.let { pct ->
                val sign = if (pct > 0) "+" else ""
                "$sign$pct% к прошл."
            }
            StatTile(
                label = "Тоннаж",
                value = volLabel,
                hint = pctCaption,
                modifier = Modifier.weight(1f),
            )
            StatTile(
                label = "Рекордов",
                value = digest.newRecords.toString(),
                hint = if (digest.newRecords > 0) "новые 1ПМ" else "без новых",
                modifier = Modifier.weight(1f),
            )
        }

        if (digest.topMuscles.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Text(
                "Топ мышц: " + digest.topMuscles.joinToString(" · ") { (g, c) -> "${g.label} ($c)" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (digest.avgKcal != null || digest.todaySteps != null) {
            Spacer(Modifier.height(4.dp))
            val extraLine = buildList {
                digest.avgKcal?.let { kcal ->
                    val prot = digest.avgProteinG?.let { ", белок $it г" }.orEmpty()
                    add("Питание: ~$kcal ккал/д$prot")
                }
                digest.todaySteps?.let { steps ->
                    add("Шаги сегодня: $steps")
                }
            }.joinToString(" · ")
            Text(
                extraLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(12.dp))
        QuietButton(
            text = if (sharing) "Готовлю карточку…" else "Поделиться карточкой (PNG)",
            enabled = !sharing,
            onClick = {
                sharing = true
                scope.launch {
                    PeriodDigestShareRenderer.share(context, digest, dark = isDark)
                    sharing = false
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun deltaCaption(delta: Int): String = when {
    delta > 0 -> "+$delta к прошл."
    delta < 0 -> "−${abs(delta)} к прошл."
    else -> "как в прошл."
}

// --------------------------------------------------------- #9 Силовые стандарты и DOTS / Wilks

@Composable
internal fun StrengthStandardsCard(
    summary: StrengthStandardsSummary?,
    hasBodyWeight: Boolean,
    sex: LifterSex,
    onSelectSex: (LifterSex) -> Unit,
) {
    var useWilks by remember { mutableStateOf(false) }

    AppCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Силовые стандарты", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LifterSex.entries.forEach { option ->
                    FilterChip(
                        selected = sex == option,
                        onClick = { onSelectSex(option) },
                        label = { Text(option.label) },
                    )
                }
            }
        }

        if (!hasBodyWeight) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Запиши свой вес тела во вкладке «Тело», чтобы рассчитать индекс DOTS / Wilks и уровни силы по базовым движениям.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@AppCard
        }

        if (summary == null || summary.lifts.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Заверши тренировки с базовыми движениями со штангой (присед, жим лёжа, становая, жим стоя) — здесь появятся уровни силы и индекс DOTS.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@AppCard
        }

        Spacer(Modifier.height(8.dp))
        if (summary.big3TotalKg != null && summary.dots != null && summary.wilks != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text(
                            text = if (useWilks) "Индекс Wilks" else "Индекс DOTS",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = (if (useWilks) summary.wilks else summary.dots).format(),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            text = "Сумма троеборья ~${summary.big3TotalKg.format()} кг · вес ${summary.bodyWeightKg.format()} кг",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                        )
                    }
                    FilterChip(
                        selected = useWilks,
                        onClick = { useWilks = !useWilks },
                        label = { Text(if (useWilks) "DOTS" else "Wilks") },
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
        } else {
            Text(
                "Вес тела: ${summary.bodyWeightKg.format()} кг. Для расчёта DOTS/Wilks нужны результаты в приседе, жиме лёжа и становой тяге.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
        }

        summary.lifts.forEachIndexed { index, lift ->
            if (index > 0) Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = lift.liftLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = lift.tier.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "1ПМ ~${lift.e1rmKg.format()} кг (${lift.bwRatio.format()}× веса)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (lift.nextTier != null && lift.nextTargetKg != null) {
                        Text(
                            text = "→ ${lift.nextTier.label}: ${lift.nextTargetKg.format()} кг",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                LinearProgressIndicator(
                    progress = { lift.progressToNext },
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(3.dp)),
                )
            }
        }
    }
}

// --------------------------------------------------------- #10 Календарь-тепловая карта года

@Composable
internal fun YearActivityHeatmapCard(
    data: YearHeatmapData,
    selectedMuscle: MuscleGroup?,
    onSelectMuscle: (MuscleGroup?) -> Unit,
) {
    var selectedCell by remember(data, selectedMuscle) { mutableStateOf<HeatmapDayCell?>(null) }
    val scrollState = rememberScrollState()
    LaunchedEffect(data.weeks.size) {
        // Прокручиваем вправо к текущему месяцу.
        scrollState.scrollTo(scrollState.maxValue)
    }

    val emptyColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val level1 = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
    val level2 = MaterialTheme.colorScheme.primary.copy(alpha = 0.48f)
    val level3 = MaterialTheme.colorScheme.primary.copy(alpha = 0.74f)
    val level4 = MaterialTheme.colorScheme.primary
    val today = remember { LocalDate.now() }

    AppCard {
        Text("Активность за год", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        val volText = if (data.totalVolumeKg >= 1000.0) {
            "${(data.totalVolumeKg / 1000.0).format()} т"
        } else {
            "${data.totalVolumeKg.roundToLong()} кг"
        }
        Text(
            "${data.totalWorkouts.plural(Plurals.sessions)} · $volText · серия ${data.longestStreakDays.plural(Plurals.days)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterChip(
                selected = selectedMuscle == null,
                onClick = { onSelectMuscle(null) },
                label = { Text("Все") },
            )
            MuscleGroup.entries.forEach { group ->
                FilterChip(
                    selected = selectedMuscle == group,
                    onClick = { onSelectMuscle(if (selectedMuscle == group) null else group) },
                    label = { Text(group.label) },
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(scrollState),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            data.weeks.forEach { week ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    week.forEach { cell ->
                        val isFuture = cell.date.isAfter(today)
                        val color = when {
                            isFuture -> emptyColor.copy(alpha = 0.35f)
                            cell.level <= 0 -> emptyColor
                            cell.level == 1 -> level1
                            cell.level == 2 -> level2
                            cell.level == 3 -> level3
                            else -> level4
                        }
                        Box(
                            modifier = Modifier
                                .size(11.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(color)
                                .clickable(enabled = !isFuture) { selectedCell = cell },
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = selectedCell?.let { cell ->
                    if (cell.workingSets == 0) {
                        "${Dates.shortWithYear(cell.date)} · день отдыха"
                    } else {
                        val title = cell.sessionTitles.firstOrNull().orEmpty()
                        "${Dates.short(cell.date)} · $title · ${cell.workingSets.plural(Plurals.sets)}"
                    }
                } ?: "Нажми на клетку для подробностей",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                listOf(emptyColor, level1, level2, level3, level4).forEach { swatch ->
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(swatch),
                    )
                }
            }
        }
    }
}

// --------------------------------------------------------- #11 Баланс мышц

@Composable
internal fun MuscleBalanceCard(
    report: MuscleBalanceReport,
    windowDays: Int,
    onSelectWindow: (Int) -> Unit,
) {
    AppCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Баланс мышц", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = windowDays == 7,
                    onClick = { onSelectWindow(7) },
                    label = { Text("7 дн.") },
                )
                FilterChip(
                    selected = windowDays == 28,
                    onClick = { onSelectWindow(28) },
                    label = { Text("28 дн.") },
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            report.overallSummary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        report.axes.forEachIndexed { index, axis ->
            if (index > 0) {
                Spacer(Modifier.height(10.dp))
                DividerLine()
                Spacer(Modifier.height(10.dp))
            }
            BalanceAxisRow(axis)
        }
    }
}

@Composable
private fun BalanceAxisRow(axis: BalanceAxis) {
    val pillBg = when (axis.status) {
        BalanceStatus.BALANCED -> MaterialTheme.colorScheme.primaryContainer
        BalanceStatus.LEFT_DOMINANT, BalanceStatus.RIGHT_DOMINANT -> MaterialTheme.colorScheme.tertiaryContainer
        BalanceStatus.NO_DATA -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val pillFg = when (axis.status) {
        BalanceStatus.BALANCED -> MaterialTheme.colorScheme.onPrimaryContainer
        BalanceStatus.LEFT_DOMINANT, BalanceStatus.RIGHT_DOMINANT -> MaterialTheme.colorScheme.onTertiaryContainer
        BalanceStatus.NO_DATA -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(axis.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Surface(shape = RoundedCornerShape(8.dp), color = pillBg) {
                Text(
                    text = axis.ratio?.let { "${axis.status.label} · ${it.format()}:1" } ?: axis.status.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = pillFg,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            if (axis.totalSets > 0) {
                val leftW = axis.leftFraction.coerceIn(0.05f, 0.95f)
                val rightW = (1f - leftW).coerceAtLeast(0.05f)
                Box(
                    modifier = Modifier
                        .weight(leftW)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.primary),
                )
                Box(
                    modifier = Modifier
                        .width(2.dp)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.surface),
                )
                Box(
                    modifier = Modifier
                        .weight(rightW)
                        .fillMaxHeight()
                        .background(MaterialTheme.colorScheme.secondary),
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "${axis.leftLabel}: ${axis.leftSets} подх.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                "${axis.rightLabel}: ${axis.rightSets} подх.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary,
            )
        }
        Text(
            axis.hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
