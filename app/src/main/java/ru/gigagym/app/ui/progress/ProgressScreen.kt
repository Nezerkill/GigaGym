package ru.gigagym.app.ui.progress

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ru.gigagym.app.R
import ru.gigagym.app.data.backup.CARDIO_TYPES
import ru.gigagym.app.data.db.entity.BodyWeightEntity
import ru.gigagym.app.data.db.entity.BodyMeasurementEntity
import ru.gigagym.app.data.db.entity.CardioLogEntity
import ru.gigagym.app.data.db.entity.ProgressPhotoEntity
import ru.gigagym.app.data.model.BodyMeasurementType
import ru.gigagym.app.domain.LoadZone
import ru.gigagym.app.domain.Metrics
import ru.gigagym.app.domain.MuscleGroupVolume
import ru.gigagym.app.domain.TrainingLoad
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BarChart
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.DividerLine
import ru.gigagym.app.ui.components.EmptyState
import ru.gigagym.app.ui.components.LineChart
import ru.gigagym.app.ui.components.LoadingScreen
import ru.gigagym.app.ui.components.ScreenTopBar
import ru.gigagym.app.ui.components.SectionTitle
import ru.gigagym.app.ui.components.StatTile
import ru.gigagym.app.ui.components.TextAction
import ru.gigagym.app.ui.util.ConfirmDialog
import ru.gigagym.app.ui.util.DateField
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.time.LocalDate
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private enum class ProgressTab(val label: String) {
    OVERVIEW("Обзор"),
    BODY("Тело"),
    LOAD("Нагрузка"),
}

@Composable
fun ProgressScreen(
    viewModel: ProgressViewModel,
    onBack: (() -> Unit)?,
    onOpenGoals: () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var activeTab by rememberSaveable { mutableStateOf(ProgressTab.OVERVIEW) }
    var showWeightDialog by remember { mutableStateOf(false) }
    var weightToEdit by remember { mutableStateOf<BodyWeightEntity?>(null) }
    var measurementToEdit by remember { mutableStateOf<BodyMeasurementEntity?>(null) }
    var showMeasurementDialog by remember { mutableStateOf(false) }
    var measurementToDelete by remember { mutableStateOf<BodyMeasurementEntity?>(null) }
    var showCardioDialog by remember { mutableStateOf(false) }
    var cardioToEdit by remember { mutableStateOf<CardioLogEntity?>(null) }
    var weightToDelete by remember { mutableStateOf<BodyWeightEntity?>(null) }
    var cardioToDelete by remember { mutableStateOf<CardioLogEntity?>(null) }
    var photoToDelete by remember { mutableStateOf<ProgressPhotoEntity?>(null) }
    var showAllRecords by remember { mutableStateOf(false) }
    val shownRecords = remember(state.records, showAllRecords) {
        if (showAllRecords) state.records else state.records.take(10)
    }

    Scaffold(
        topBar = { ScreenTopBar(title = "Прогресс", onBack = onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        if (state.loading) {
            LoadingScreen(modifier = Modifier.padding(padding))
            return@Scaffold
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "progress-tabs") {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ProgressTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            Surface(
                                onClick = { activeTab = tab },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 42.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        tab.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            when (activeTab) {
                ProgressTab.OVERVIEW -> {
                    item(key = "overview") { OverviewCard(state) }

                    item(key = "period-digest") {
                        PeriodDigestCard(
                            period = state.digestPeriod,
                            digest = state.periodDigest,
                            onSelectPeriod = viewModel::setDigestPeriod,
                        )
                    }

                    item(key = "year-heatmap") {
                        YearActivityHeatmapCard(
                            data = state.yearHeatmap,
                            selectedMuscle = state.heatmapMuscle,
                            onSelectMuscle = viewModel::setHeatmapMuscle,
                        )
                    }

                    item(key = "strength-standards") {
                        StrengthStandardsCard(
                            summary = state.strengthStandards,
                            hasBodyWeight = state.currentWeightKg != null,
                            sex = state.lifterSex,
                            onSelectSex = viewModel::setLifterSex,
                        )
                    }

                    item(key = "goals-card") {
                        AppCard(onClick = onOpenGoals) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    modifier = Modifier.size(40.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            painter = painterResource(R.drawable.ic_nav_progress),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("Мои цели", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "Силовые рубежи, контрольные тесты и сроки",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    item(key = "records-title") { SectionTitle("Рекорды") }
                    if (state.records.isEmpty()) {
                        item(key = "records-empty") {
                            EmptyState(
                                title = "Рекордов пока нет",
                                text = "Заверши тренировку с рабочими подходами, и здесь появятся личные рекорды.",
                                iconRes = R.drawable.ic_nav_progress,
                            )
                        }
                    } else {
                        items(shownRecords, key = { "record-${it.exerciseId}" }) { record -> RecordCard(record) }
                        if (state.records.size > 10) {
                            item(key = "records-more") {
                                TextAction(
                                    text = if (showAllRecords) "Свернуть" else "Показать все (${state.records.size})",
                                    onClick = { showAllRecords = !showAllRecords },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }

                ProgressTab.BODY -> {
                    item(key = "weight-title") { SectionTitle("Вес тела") }
                    item(key = "weight-card") {
                        BodyWeightCard(
                            state = state,
                            onAdd = { weightToEdit = null; showWeightDialog = true },
                            onEdit = { weightToEdit = it; showWeightDialog = true },
                            onDelete = { weightToDelete = it },
                        )
                    }

                    item(key = "meas-title") { SectionTitle("Замеры тела") }
                    item(key = "meas-card") {
                        BodyMeasurementCard(
                            measurements = state.measurements,
                            onAdd = { measurementToEdit = null; showMeasurementDialog = true },
                            onEdit = { measurementToEdit = it; showMeasurementDialog = true },
                            onDelete = { measurementToDelete = it },
                        )
                    }

                    item(key = "photos-title") { SectionTitle("Фото прогресса") }
                    item(key = "photos-card") {
                        ProgressPhotosCard(
                            photos = state.progressPhotos,
                            onAddPhoto = { uri, date, pose, note ->
                                viewModel.addProgressPhoto(uri, date, pose, note)
                            },
                            onDeletePhoto = { photoToDelete = it },
                        )
                    }

                    item(key = "nutr-title") { SectionTitle("Питание") }
                    item(key = "nutr-card") { NutritionHistoryCard(state.nutritionHistory) }
                }

                ProgressTab.LOAD -> {
                    item(key = "vol-title") { SectionTitle("Объём по неделям") }
                    item(key = "vol-card") { WeeklyVolumeCard(state) }

                    item(key = "mvol-title") { SectionTitle("Объём по группам мышц") }
                    item(key = "mvol-card") { MuscleGroupVolumeCard(state.muscleVolume) }

                    item(key = "balance-card") {
                        MuscleBalanceCard(
                            report = state.muscleBalance,
                            windowDays = state.balanceWindowDays,
                            onSelectWindow = viewModel::setBalanceWindowDays,
                        )
                    }

                    item(key = "acwr-title") { SectionTitle("Нагрузка и восстановление") }
                    item(key = "acwr-card") { TrainingLoadCard(state.trainingLoad) }

                    item(key = "cardio-title") { SectionTitle("Кардио") }
                    item(key = "cardio-add") {
                        BigButton(
                            text = "Добавить кардио",
                            onClick = { cardioToEdit = null; showCardioDialog = true },
                            tonal = true,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                        }
                    }
                    if (state.cardio.isEmpty()) {
                        item(key = "cardio-empty") {
                            EmptyState(
                                title = "Кардио пока нет",
                                text = "Добавь пробежку, велосипед или дорожку: дистанция, время и пульс появятся здесь.",
                                iconRes = R.drawable.ic_cardio,
                            )
                        }
                    } else {
                        items(state.cardio, key = { "cardio-${it.id}" }) { log ->
                            CardioCard(
                                log = log,
                                onEdit = { cardioToEdit = log; showCardioDialog = true },
                                onDelete = { cardioToDelete = log },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showWeightDialog) {
        BodyWeightDialog(
            editing = weightToEdit,
            fallbackKg = state.currentWeightKg,
            onDismiss = { showWeightDialog = false },
            onConfirm = { date, kg ->
                viewModel.saveBodyWeight(date, kg, weightToEdit)
                showWeightDialog = false
            },
        )
    }

    if (showMeasurementDialog) {
        BodyMeasurementDialog(
            measurement = measurementToEdit,
            onDismiss = { showMeasurementDialog = false },
            onConfirm = { type, date, centimeters ->
                viewModel.saveBodyMeasurement(type, date, centimeters, measurementToEdit)
                showMeasurementDialog = false
            },
        )
    }

    if (showCardioDialog) {
        CardioDialog(
            editing = cardioToEdit,
            onDismiss = { showCardioDialog = false },
            onConfirm = { type, date, distanceKm, durationSec, pulse, note ->
                showCardioDialog = false
                viewModel.saveCardio(type, date, distanceKm, durationSec, pulse, note, cardioToEdit)
            },
        )
    }

    weightToDelete?.let { weight ->
        ConfirmDialog(
            title = "Удалить запись веса?",
            text = "${Dates.shortWithYear(LocalDate.ofEpochDay(weight.epochDay))}, " +
                "${weight.kg.format()} кг. Запись исчезнет из графика.",
            confirmText = "Удалить",
            destructive = true,
            onConfirm = {
                viewModel.deleteBodyWeight(weight.id)
                weightToDelete = null
            },
            onDismiss = { weightToDelete = null },
        )
    }

    photoToDelete?.let { photo ->
        ConfirmDialog(
            title = "Удалить фото прогресса?",
            text = "${Dates.shortWithYear(LocalDate.ofEpochDay(photo.epochDay))} — снимок будет удалён с устройства.",
            confirmText = "Удалить",
            destructive = true,
            onConfirm = {
                viewModel.deleteProgressPhoto(photo.id)
                photoToDelete = null
            },
            onDismiss = { photoToDelete = null },
        )
    }

    cardioToDelete?.let { log ->
        ConfirmDialog(
            title = "Удалить кардио?",
            text = "${Dates.shortWithYear(LocalDate.ofEpochDay(log.epochDay))}, " +
                "${log.distanceKm.format()} км. Запись исчезнет из истории.",
            confirmText = "Удалить",
            destructive = true,
            onConfirm = {
                viewModel.deleteCardio(log.id)
                cardioToDelete = null
            },
            onDismiss = { cardioToDelete = null },
        )
    }

    measurementToDelete?.let { measurement ->
        ConfirmDialog(
            title = "Удалить замер?",
            text = "${measurementTypeName(measurement.type)}, " +
                "${Dates.shortWithYear(LocalDate.ofEpochDay(measurement.epochDay))}, " +
                "${measurement.centimeters.format()} см.",
            confirmText = "Удалить",
            destructive = true,
            onConfirm = {
                viewModel.deleteBodyMeasurement(measurement.id)
                measurementToDelete = null
            },
            onDismiss = { measurementToDelete = null },
        )
    }
}

@Composable
private fun OverviewCard(state: ProgressUiState) {
    AppCard {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = state.streakWeeks.toString(),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.padding(bottom = 6.dp)) {
                Text(
                    text = "${state.streakWeeks.plural(Plurals.weeks)} подряд",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "серия тренировок",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        DividerLine()
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile(
                label = "тренировок",
                value = state.totalSessions.toString(),
                modifier = Modifier.weight(1f),
                hint = "завершено",
            )
            StatTile(
                label = "объём",
                value = volumeText(state.totalVolumeKg),
                modifier = Modifier.weight(1f),
                hint = "за всё время",
            )
            StatTile(
                label = "вес",
                value = state.currentWeightKg?.let { "${it.format()} кг" } ?: "—",
                modifier = Modifier.weight(1f),
                hint = weightChangeText(state) ?: "нет динамики",
            )
        }
    }
}

@Composable
private fun RecordCard(record: RecordUi) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = record.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${record.bestWeightKg.format()} кг × ${record.reps}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "расчётный максимум ${record.e1rmKg.format()} кг",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Icon(
                    imageVector = Icons.Filled.Star,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
                record.date?.let {
                    Text(
                        text = Dates.shortWithYear(it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun BodyWeightCard(
    state: ProgressUiState,
    onAdd: () -> Unit,
    onEdit: (BodyWeightEntity) -> Unit,
    onDelete: (BodyWeightEntity) -> Unit,
) {
    AppCard {
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "Текущий вес",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = state.currentWeightKg?.let { "${it.format()} кг" } ?: "—",
                    style = MaterialTheme.typography.headlineSmall,
                )
            }
            weightChangeText(state)?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (state.weights.size >= 2) {
            Spacer(Modifier.height(12.dp))
            val chartWeights = remember(state.weights) { state.weights.takeLast(30) }
            val points = remember(chartWeights) { chartWeights.map { it.kg.toFloat() } }
            val labels = remember(chartWeights) {
                chartWeights.map { Dates.short(LocalDate.ofEpochDay(it.epochDay)) }
            }
            LineChart(
                points = points,
                height = 120.dp,
                xLabels = labels,
            )
        } else {
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (state.weights.isEmpty()) {
                    "Добавь вес, чтобы видеть динамику."
                } else {
                    "Добавь второй замер, чтобы увидеть график."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(12.dp))
        BigButton(
            text = "Записать вес",
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth(),
            tonal = true,
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
        }

        if (state.weights.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            DividerLine()
            val recent = remember(state.weights) { state.weights.takeLast(5).asReversed() }
            recent.forEach { weight ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onEdit(weight) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = Dates.shortWithYear(LocalDate.ofEpochDay(weight.epochDay)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${weight.kg.format()} кг",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    IconButton(
                        onClick = { onDelete(weight) },
                        modifier = Modifier.size(48.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "Удалить запись веса",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BodyMeasurementCard(
    measurements: List<BodyMeasurementEntity>,
    onAdd: () -> Unit,
    onEdit: (BodyMeasurementEntity) -> Unit,
    onDelete: (BodyMeasurementEntity) -> Unit,
) {
    AppCard {
        BodyMeasurementType.entries.forEach { measurementType ->
            val type = measurementType.name
            val latest = measurements.firstOrNull { it.type == type }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(measurementTypeName(type), style = MaterialTheme.typography.titleMedium)
                    Text(
                        latest?.let {
                            "${it.centimeters.format()} см · ${Dates.shortWithYear(LocalDate.ofEpochDay(it.epochDay))}"
                        } ?: "Пока нет замеров",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                latest?.let {
                    TextButton(onClick = { onEdit(it) }) { Text("Изменить") }
                }
            }
        }
        BigButton(
            text = "Добавить замер",
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth(),
            tonal = true,
        ) { Icon(Icons.Filled.Add, contentDescription = null) }

        if (measurements.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            DividerLine()
            measurements.take(10).forEach { measurement ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${measurementTypeName(measurement.type)} · " +
                            Dates.shortWithYear(LocalDate.ofEpochDay(measurement.epochDay)),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "${measurement.centimeters.format()} см",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    TextButton(onClick = { onEdit(measurement) }) { Text("Изменить") }
                    IconButton(onClick = { onDelete(measurement) }, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Delete, contentDescription = "Удалить замер")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BodyMeasurementDialog(
    measurement: BodyMeasurementEntity?,
    onDismiss: () -> Unit,
    onConfirm: (String, LocalDate, Double) -> Unit,
) {
    var type by remember(measurement) { mutableStateOf(measurement?.type ?: BodyMeasurementType.CHEST.name) }
    var date by remember(measurement) {
        mutableStateOf(measurement?.let { LocalDate.ofEpochDay(it.epochDay) } ?: LocalDate.now())
    }
    var valueText by remember(measurement) {
        mutableStateOf(measurement?.centimeters?.format().orEmpty())
    }
    val centimeters = valueText.replace(',', '.').toDoubleOrNull()
    val valid = type in BodyMeasurementType.codes &&
        centimeters != null && centimeters.isFinite() && centimeters > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (measurement == null) "Добавить замер" else "Изменить замер") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Область измерения")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    BodyMeasurementType.entries.forEach { option ->
                        FilterChip(
                            selected = type == option.name,
                            onClick = { type = option.name },
                            label = { Text(option.label) },
                        )
                    }
                }
                DateField(label = "Дата", date = date, onChange = { date = it })
                OutlinedTextField(
                    value = valueText,
                    onValueChange = { valueText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(8) },
                    label = { Text("Обхват, см") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onConfirm(type, date, centimeters ?: return@TextButton) },
            ) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

private fun measurementTypeName(type: String): String =
    BodyMeasurementType.labelOf(type)

@Composable
private fun WeeklyVolumeCard(state: ProgressUiState) {
    AppCard {
        val values = remember(state.weeklyVolume) { state.weeklyVolume.map { it.volumeKg.toFloat() } }
        val labels = remember(state.weeklyVolume) { state.weeklyVolume.map { Dates.short(it.weekStart) } }
        BarChart(values = values, labels = labels)
        Spacer(Modifier.height(10.dp))
        val totalKg = remember(state.weeklyVolume) { state.weeklyVolume.sumOf { it.volumeKg } }
        val sessions = remember(state.weeklyVolume) { state.weeklyVolume.sumOf { it.sessions } }
        Text(
            text = "За 12 недель: ${volumeText(totalKg)} · ${sessions.plural(Plurals.sessions)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun TrainingLoadCard(load: TrainingLoad?) {
    AppCard {
        Text("ACWR · острая / хроническая нагрузка", style = MaterialTheme.typography.titleMedium)
        val ratio = load?.ratio
        if (ratio == null) {
            Spacer(Modifier.height(4.dp))
            Text(
                "Нужно минимум 3 недели регулярных тренировок (хотя бы 4), " +
                    "чтобы оценка нагрузки была осмысленной.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@AppCard
        }
        Spacer(Modifier.height(6.dp))
        val zone = load.zone
        Text(
            "${ratio.format()} · ${zone?.label.orEmpty()}",
            style = MaterialTheme.typography.headlineSmall,
            color = when (zone) {
                LoadZone.HIGH -> MaterialTheme.colorScheme.error
                LoadZone.ELEVATED -> MaterialTheme.colorScheme.tertiary
                LoadZone.OPTIMAL -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        Text(
            zone?.hint.orEmpty(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "За 7 дней: ${load.acuteKg.roundToInt()} кг · в среднем: " +
                "${load.chronicWeeklyKg.roundToInt()} кг/нед",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        load.monotony?.let { monotony ->
            Text(
                "Монотонность ${monotony.format()} · напряжение " +
                    "${load.strainKg?.roundToInt()} кг",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MuscleGroupVolumeCard(volumes: List<MuscleGroupVolume>) {
    AppCard {
        Text(
            text = "Текущая неделя",
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(4.dp))
        if (volumes.isEmpty()) {
            Text(
                text = "На этой неделе ещё нет рабочих подходов.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            volumes.forEach { entry ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = entry.group.label,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${entry.sets.plural(Plurals.sets)} · ${entry.volumeKg.roundToInt()} кг",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
private fun CardioCard(log: CardioLogEntity, onEdit: () -> Unit, onDelete: () -> Unit) {
    AppCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(
                Modifier
                    .weight(1f)
                    .clickable(onClick = onEdit),
            ) {
                Text(
                    text = "${cardioTypeName(log.type)} · " +
                        Dates.shortWithYear(LocalDate.ofEpochDay(log.epochDay)),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "${log.distanceKm.format()} км · ${Dates.seconds(log.durationSec)}",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                val details = buildList {
                    Metrics.paceMinPerKm(log.distanceKm, log.durationSec)?.let { pace ->
                        add("${Dates.elapsed((pace * 60.0).roundToLong())} мин/км")
                    }
                    log.avgPulse?.let { add("пульс $it") }
                }
                if (details.isNotEmpty()) {
                    Text(
                        text = details.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (log.note.isNotBlank()) {
                    Text(
                        text = log.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Удалить кардио",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CardioDialog(
    editing: CardioLogEntity?,
    onDismiss: () -> Unit,
    onConfirm: (
        type: String,
        date: LocalDate,
        distanceKm: Double,
        durationSec: Int,
        pulse: Int?,
        note: String,
    ) -> Unit,
) {
    var type by remember(editing) { mutableStateOf(editing?.type ?: "RUN") }
    var date by remember(editing) {
        mutableStateOf(editing?.let { LocalDate.ofEpochDay(it.epochDay) } ?: LocalDate.now())
    }
    var distance by remember(editing) { mutableStateOf(editing?.distanceKm?.format().orEmpty()) }
    var minutes by remember(editing) {
        mutableStateOf(editing?.let { (it.durationSec / 60).toString() }.orEmpty())
    }
    var seconds by remember(editing) {
        mutableStateOf(editing?.let { (it.durationSec % 60).toString().padStart(2, '0') }.orEmpty())
    }
    var pulse by remember(editing) { mutableStateOf(editing?.avgPulse?.toString().orEmpty()) }
    var note by remember(editing) { mutableStateOf(editing?.note.orEmpty()) }

    val distanceValue = distance.replace(',', '.').toDoubleOrNull()
    val minutesValue = minutes.toIntOrNull() ?: 0
    val secondsRaw = seconds.toIntOrNull() ?: 0
    val secondsValue = secondsRaw.coerceIn(0, 59)
    val durationSec = minutesValue * 60 + secondsValue
    val valid = distanceValue != null && distanceValue > 0.0 &&
        durationSec > 0 && secondsRaw in 0..59

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) "Добавить кардио" else "Изменить кардио") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CARDIO_TYPES.forEach { option ->
                        FilterChip(
                            selected = type == option,
                            onClick = { type = option },
                            label = { Text(cardioTypeName(option)) },
                        )
                    }
                }
                DateField(label = "Дата", date = date, onChange = { date = it })
                OutlinedTextField(
                    value = distance,
                    onValueChange = { value ->
                        distance = value.filter { it.isDigit() || it == ',' || it == '.' }.take(6)
                    },
                    label = { Text("Дистанция, км") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minutes,
                        onValueChange = { minutes = it.filter { ch -> ch.isDigit() }.take(3) },
                        label = { Text("Минуты") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = seconds,
                        onValueChange = { seconds = it.filter { ch -> ch.isDigit() }.take(2) },
                        label = { Text("Секунды") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = pulse,
                    onValueChange = { pulse = it.filter { ch -> ch.isDigit() }.take(3) },
                    label = { Text("Пульс (необязательно)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text("Заметка") },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    onConfirm(
                        type,
                        date,
                        distanceValue ?: return@TextButton,
                        durationSec,
                        pulse.toIntOrNull()?.takeIf { it > 0 },
                        note.trim(),
                    )
                },
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

/** Вес можно записать на любую дату и потом изменить. */
@Composable
private fun BodyWeightDialog(
    editing: BodyWeightEntity?,
    fallbackKg: Double?,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate, Double) -> Unit,
) {
    var date by remember(editing) {
        mutableStateOf(editing?.let { LocalDate.ofEpochDay(it.epochDay) } ?: LocalDate.now())
    }
    var value by remember(editing) {
        mutableStateOf((editing?.kg ?: fallbackKg)?.format().orEmpty())
    }
    val kg = value.replace(',', '.').toDoubleOrNull()
    val valid = kg != null && kg.isFinite() && kg > 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editing == null) "Записать вес" else "Изменить вес") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DateField(label = "Дата", date = date, onChange = { date = it })
                OutlinedTextField(
                    value = value,
                    onValueChange = {
                        value = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' }.take(6)
                    },
                    label = { Text("Вес, кг") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = { onConfirm(date, kg ?: return@TextButton) },
            ) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

private fun cardioTypeName(type: String): String = when (type) {
    "RUN" -> "Бег"
    "WALK" -> "Ходьба"
    "BIKE" -> "Вело"
    "ROW" -> "Гребля"
    else -> "Другое"
}

/** «+1,2 кг за 12 дней» или null, если менять нечего. */
private fun weightChangeText(state: ProgressUiState): String? =
    state.weightChange30d?.let { change ->
        listOfNotNull(signedKg(change), weightChangeCaption(state.weightChangeDays))
            .joinToString(" ")
    }

private fun signedKg(value: Double): String {
    val sign = when {
        value > 0.005 -> "+"
        value < -0.005 -> "−"
        else -> ""
    }
    return "$sign${abs(value).format()} кг"
}

private fun volumeText(kg: Double): String =
    if (kg >= 1000.0) "${(kg / 1000.0).format()} т" else "${kg.roundToInt()} кг"

