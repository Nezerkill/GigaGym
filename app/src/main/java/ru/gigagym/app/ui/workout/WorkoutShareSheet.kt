package ru.gigagym.app.ui.workout

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.ui.components.BigButton
import ru.gigagym.app.ui.components.DividerLine
import ru.gigagym.app.ui.components.QuietButton

private data class PreviewSnapshot(
    val options: ShareCardOptions,
    val image: ImageBitmap,
)

/**
 * Студия карточки тренировки: живой предпросмотр, переключение формата (4:5 / 9:16),
 * стиля (Тёмная / Светлая / Прозрачный стикер), состава блоков и экспорт PNG / галерея / текст.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WorkoutShareSheet(
    summary: SummaryData,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var options by remember(summary.session.session.id) {
        mutableStateOf(
            ShareCardOptions(
                showMuscleMap = summary.muscleSets.isNotEmpty(),
                showExercises = summary.exercises.isNotEmpty(),
                showRecords = summary.prDetails.isNotEmpty(),
                showComparison = summary.comparison != null,
            ),
        )
    }
    var snapshot by remember { mutableStateOf<PreviewSnapshot?>(null) }
    var renderingPreview by remember { mutableStateOf(true) }
    var exporting by remember { mutableStateOf(false) }
    var inlineError by remember { mutableStateOf<String?>(null) }

    // Не вызываем Bitmap.recycle() вручную у превью для Compose Image: на API 26+ NativeAllocationRegistry
    // освобождает память безопасно после завершения RenderThread без риска use-after-recycle.
    LaunchedEffect(summary, options) {
        renderingPreview = true
        val targetOptions = options
        val image = withContext(Dispatchers.Default) {
            WorkoutShareCardRenderer.render(summary, targetOptions, scale = 0.5f).asImageBitmap()
        }
        snapshot = PreviewSnapshot(targetOptions, image)
        renderingPreview = false
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Карточка тренировки",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )

                // Фиксированная высота контейнера превью: переключение 4:5 ↔ 9:16 не дёргает шторку.
                val previewHeight = 252.dp
                val displayedOptions = snapshot?.options ?: options
                val aspectRatio = displayedOptions.format.widthPx.toFloat() / displayedOptions.format.heightPx.toFloat()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(previewHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .height(previewHeight)
                            .aspectRatio(aspectRatio)
                            .widthIn(max = 260.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(16.dp),
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (displayedOptions.theme == ShareCardTheme.TRANSPARENT) {
                            CheckerboardBackdrop(modifier = Modifier.fillMaxSize())
                        }
                        snapshot?.let { current ->
                            Image(
                                bitmap = current.image,
                                contentDescription = "Предпросмотр карточки тренировки",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        if (renderingPreview && snapshot == null) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                    }
                }

                if (options.theme == ShareCardTheme.TRANSPARENT) {
                    Text(
                        text = "Прозрачный PNG удобно накладывать поверх фото или видео в Stories и Telegram.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Формат",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SegmentedOptionRow(
                        items = ShareCardFormat.entries,
                        selected = options.format,
                        label = { it.label },
                        onSelect = {
                            inlineError = null
                            options = options.copy(format = it)
                        },
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Стиль",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    SegmentedOptionRow(
                        items = ShareCardTheme.entries,
                        selected = options.theme,
                        label = { it.label },
                        onSelect = {
                            inlineError = null
                            options = options.copy(theme = it)
                        },
                    )
                }

                val hasToggleableBlocks = summary.muscleSets.isNotEmpty() ||
                    summary.exercises.isNotEmpty() ||
                    summary.prDetails.isNotEmpty() ||
                    summary.comparison != null
                if (hasToggleableBlocks) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Показать на карточке",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (summary.muscleSets.isNotEmpty()) {
                                FilterChip(
                                    selected = options.showMuscleMap,
                                    onClick = { options = options.copy(showMuscleMap = !options.showMuscleMap) },
                                    label = { Text("Карта мышц") },
                                )
                            }
                            if (summary.exercises.isNotEmpty()) {
                                FilterChip(
                                    selected = options.showExercises,
                                    onClick = { options = options.copy(showExercises = !options.showExercises) },
                                    label = { Text("Упражнения") },
                                )
                            }
                            if (summary.prDetails.isNotEmpty()) {
                                FilterChip(
                                    selected = options.showRecords,
                                    onClick = { options = options.copy(showRecords = !options.showRecords) },
                                    label = { Text("Рекорды") },
                                )
                            }
                            if (summary.comparison != null) {
                                FilterChip(
                                    selected = options.showComparison,
                                    onClick = { options = options.copy(showComparison = !options.showComparison) },
                                    label = { Text("Сравнение") },
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
            }

            DividerLine()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                inlineError?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                BigButton(
                    text = if (exporting) "Готовим карточку…" else "Поделиться карточкой",
                    enabled = !exporting,
                    icon = { Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        if (exporting) return@BigButton
                        inlineError = null
                        exporting = true
                        val currentOptions = options
                        scope.launch {
                            var fullBitmap: Bitmap? = null
                            try {
                                fullBitmap = withContext(Dispatchers.Default) {
                                    WorkoutShareCardRenderer.render(summary, currentOptions, scale = 1f)
                                }
                                val chooserIntent = withContext(Dispatchers.IO) {
                                    WorkoutShareExporter.prepareShareImageIntent(
                                        context = context,
                                        bitmap = fullBitmap,
                                        summary = summary,
                                        options = currentOptions,
                                    )
                                }
                                // Запуск Activity строго на Main-потоке.
                                WorkoutShareExporter.launchChooser(context, chooserIntent).onFailure {
                                    inlineError = "Не нашлось приложения для отправки изображения"
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Throwable) {
                                inlineError = "Не удалось подготовить карточку к отправке"
                            } finally {
                                fullBitmap?.takeIf { !it.isRecycled }?.recycle()
                                exporting = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QuietButton(
                        text = "В галерею",
                        enabled = !exporting,
                        onClick = {
                            if (exporting) return@QuietButton
                            inlineError = null
                            exporting = true
                            val currentOptions = options
                            scope.launch {
                                var fullBitmap: Bitmap? = null
                                try {
                                    fullBitmap = withContext(Dispatchers.Default) {
                                        WorkoutShareCardRenderer.render(summary, currentOptions, scale = 1f)
                                    }
                                    val result = withContext(Dispatchers.IO) {
                                        WorkoutShareExporter.saveCardToGallery(
                                            context = context,
                                            bitmap = fullBitmap,
                                            sessionId = summary.session.session.id,
                                        )
                                    }
                                    result.fold(
                                        onSuccess = { msg ->
                                            onDismiss()
                                            onMessage(msg)
                                        },
                                        onFailure = {
                                            inlineError = "Не удалось сохранить карточку в галерею"
                                        },
                                    )
                                } catch (e: CancellationException) {
                                    throw e
                                } finally {
                                    fullBitmap?.takeIf { !it.isRecycled }?.recycle()
                                    exporting = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    QuietButton(
                        text = "Текстом",
                        enabled = !exporting,
                        onClick = {
                            inlineError = null
                            WorkoutShareExporter.shareText(context, summary).fold(
                                onSuccess = { onDismiss() },
                                onFailure = { inlineError = "Не нашлось приложения для отправки текста" },
                            )
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun <T> SegmentedOptionRow(
    items: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .selectableGroup()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEach { item ->
                val isSelected = item == selected
                Surface(
                    onClick = { onSelect(item) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        Color.Transparent
                    },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .semantics {
                            role = Role.RadioButton
                            this.selected = isSelected
                        },
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                        Text(
                            text = label(item),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** Шахматный фон для визуального показа прозрачности PNG-стикера. */
@Composable
private fun CheckerboardBackdrop(modifier: Modifier = Modifier) {
    val lightCell = Color(0xFF3A443F)
    val darkCell = Color(0xFF262E2A)
    Canvas(modifier = modifier) {
        val cell = 12.dp.toPx().coerceAtLeast(8f)
        var row = 0
        var y = 0f
        while (y < size.height) {
            var col = 0
            var x = 0f
            while (x < size.width) {
                val color = if ((row + col) % 2 == 0) lightCell else darkCell
                drawRect(
                    color = color,
                    topLeft = Offset(x, y),
                    size = Size(
                        width = (size.width - x).coerceAtMost(cell),
                        height = (size.height - y).coerceAtMost(cell),
                    ),
                )
                x += cell
                col++
            }
            y += cell
            row++
        }
    }
}
