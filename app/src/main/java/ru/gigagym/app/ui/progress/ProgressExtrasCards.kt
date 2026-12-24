package ru.gigagym.app.ui.progress

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import ru.gigagym.app.data.db.entity.ProgressPhotoEntity
import ru.gigagym.app.data.model.Equipment
import ru.gigagym.app.data.model.ProgressPhotoPose
import ru.gigagym.app.domain.DailyNutritionSummary
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.BarChart
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.ExercisePhoto
import ru.gigagym.app.ui.components.LineChart
import ru.gigagym.app.ui.components.QuietButton
import ru.gigagym.app.ui.util.DateField
import ru.gigagym.app.util.Dates
import java.time.LocalDate
import kotlin.math.roundToInt

/** График калорий и белка за 7 / 30 дней в «Прогрессе». */
@Composable
internal fun NutritionHistoryCard(history: List<DailyNutritionSummary>) {
    var rangeDays by remember { mutableIntStateOf(14) }
    var showProtein by remember { mutableStateOf(false) }

    AppCard {
        if (history.isEmpty()) {
            Text(
                "Добавляй блюда во вкладке «Питание» — здесь появятся графики калорий и белка.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@AppCard
        }

        val today = LocalDate.now().toEpochDay()
        val filtered = remember(history, rangeDays, today) {
            val cutoff = today - (rangeDays - 1)
            history.filter { it.epochDay >= cutoff }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = rangeDays == 7,
                onClick = { rangeDays = 7 },
                label = { Text("7 дн.") },
            )
            FilterChip(
                selected = rangeDays == 14,
                onClick = { rangeDays = 14 },
                label = { Text("14 дн.") },
            )
            FilterChip(
                selected = rangeDays == 30,
                onClick = { rangeDays = 30 },
                label = { Text("30 дн.") },
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = !showProtein,
                onClick = { showProtein = false },
                label = { Text("Калории") },
            )
            FilterChip(
                selected = showProtein,
                onClick = { showProtein = true },
                label = { Text("Белок, г") },
            )
        }
        Spacer(Modifier.height(8.dp))
        if (filtered.isEmpty()) {
            Text(
                "За выбранный период записей питания нет",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            val avgKcal = filtered.map { it.kcal }.average().roundToInt()
            val avgProtein = filtered.map { it.proteinG }.average()
            val labels = remember(filtered) {
                filtered.map { Dates.short(LocalDate.ofEpochDay(it.epochDay)) }
            }
            if (showProtein) {
                val points = remember(filtered) { filtered.map { it.proteinG.toFloat() } }
                if (points.size >= 2) {
                    LineChart(points = points, xLabels = labels)
                } else {
                    BarChart(values = points, labels = labels)
                }
            } else {
                val values = remember(filtered) { filtered.map { it.kcal.toFloat() } }
                BarChart(values = values, labels = labels)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Среднее (${filtered.size} дн.): $avgKcal ккал · Б ${avgProtein.format()} г",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Галерея фото прогресса с добавлением и сравнением «До / После». */
@Composable
internal fun ProgressPhotosCard(
    photos: List<ProgressPhotoEntity>,
    onAddPhoto: (Uri, LocalDate, ProgressPhotoPose, String) -> Unit,
    onDeletePhoto: (ProgressPhotoEntity) -> Unit,
) {
    var pendingUri by remember { mutableStateOf<Uri?>(null) }
    var showCompare by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) pendingUri = uri
    }

    AppCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BigButton(
                text = "Добавить фото",
                onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.weight(1f),
                tonal = true,
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
            }
            if (photos.size >= 2) {
                QuietButton(
                    text = "До / После",
                    onClick = { showCompare = true },
                )
            }
        }

        if (photos.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Фото хранятся только локально на устройстве (и в твоём JSON-бэкапе). " +
                    "Добавь два снимка, чтобы открыть сравнение «До / После».",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Spacer(Modifier.height(10.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(photos, key = { it.id }) { photo ->
                    Column(
                        modifier = Modifier
                            .width(126.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(6.dp),
                    ) {
                        Box {
                            ExercisePhoto(
                                path = photo.photoPath,
                                equipment = Equipment.BODYWEIGHT,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(0.75f)
                                    .clip(RoundedCornerShape(8.dp)),
                                caption = ProgressPhotoPose.labelOf(photo.pose),
                                maxPhotoDimensionPx = 512,
                            )
                            IconButton(
                                onClick = { onDeletePhoto(photo) },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(36.dp)
                                    .background(Color.Black.copy(alpha = 0.55f), CircleShape),
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Удалить фото прогресса",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            Dates.shortWithYear(LocalDate.ofEpochDay(photo.epochDay)),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        Text(
                            buildString {
                                append(ProgressPhotoPose.labelOf(photo.pose))
                                if (photo.note.isNotBlank()) append(" · ${photo.note}")
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    pendingUri?.let { uri ->
        AddProgressPhotoDialog(
            onDismiss = { pendingUri = null },
            onConfirm = { date, pose, note ->
                pendingUri = null
                onAddPhoto(uri, date, pose, note)
            },
        )
    }

    if (showCompare && photos.size >= 2) {
        CompareProgressPhotosDialog(
            photos = photos,
            onDismiss = { showCompare = false },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddProgressPhotoDialog(
    onDismiss: () -> Unit,
    onConfirm: (LocalDate, ProgressPhotoPose, String) -> Unit,
) {
    var date by remember { mutableStateOf(LocalDate.now()) }
    var pose by remember { mutableStateOf(ProgressPhotoPose.FRONT) }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Фото прогресса") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DateField(label = "Дата", date = date, onChange = { date = it })
                Text("Ракурс", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProgressPhotoPose.entries.forEach { option ->
                        FilterChip(
                            selected = pose == option,
                            onClick = { pose = option },
                            label = { Text(option.label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(120) },
                    label = { Text("Заметка (необязательно)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(date, pose, note) }) { Text("Сохранить") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        },
    )
}

@Composable
private fun CompareProgressPhotosDialog(
    photos: List<ProgressPhotoEntity>,
    onDismiss: () -> Unit,
) {
    val chronological = remember(photos) { photos.sortedBy { it.epochDay } }
    var leftIndex by remember(chronological) { mutableIntStateOf(0) }
    var rightIndex by remember(chronological) { mutableIntStateOf(chronological.lastIndex) }

    val left = chronological[leftIndex.coerceIn(chronological.indices)]
    val right = chronological[rightIndex.coerceIn(chronological.indices)]
    val daysBetween = (right.epochDay - left.epochDay).coerceAtLeast(0L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Сравнение: До / После") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Между снимками: $daysBetween дн.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ComparePhotoColumn(
                        title = "До",
                        photo = left,
                        onPrev = { if (leftIndex > 0) leftIndex-- },
                        onNext = { if (leftIndex < chronological.lastIndex) leftIndex++ },
                        canPrev = leftIndex > 0,
                        canNext = leftIndex < chronological.lastIndex,
                        modifier = Modifier.weight(1f),
                    )
                    ComparePhotoColumn(
                        title = "После",
                        photo = right,
                        onPrev = { if (rightIndex > 0) rightIndex-- },
                        onNext = { if (rightIndex < chronological.lastIndex) rightIndex++ },
                        canPrev = rightIndex > 0,
                        canNext = rightIndex < chronological.lastIndex,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        },
    )
}

@Composable
private fun ComparePhotoColumn(
    title: String,
    photo: ProgressPhotoEntity,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    canPrev: Boolean,
    canNext: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            "$title · ${Dates.shortWithYear(LocalDate.ofEpochDay(photo.epochDay))}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        ExercisePhoto(
            path = photo.photoPath,
            equipment = Equipment.BODYWEIGHT,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.75f)
                .clip(RoundedCornerShape(10.dp)),
            caption = ProgressPhotoPose.labelOf(photo.pose),
            maxPhotoDimensionPx = 640,
        )
        Text(
            ProgressPhotoPose.labelOf(photo.pose),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            IconButton(onClick = onPrev, enabled = canPrev, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = "Предыдущее фото",
                )
            }
            IconButton(onClick = onNext, enabled = canNext, modifier = Modifier.size(40.dp)) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Следующее фото",
                )
            }
        }
    }
}
