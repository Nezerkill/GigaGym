package ru.gigagym.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max
import kotlin.math.roundToInt

/** Сводка по точкам графика: границы, последнее значение и число точек. */
internal data class ChartSummary(
    val min: Float,
    val max: Float,
    val last: Float,
    val count: Int,
)

internal fun chartSummary(points: List<Float>): ChartSummary? {
    val finite = points.filter { it.isFinite() }
    if (finite.isEmpty()) return null
    return ChartSummary(
        min = finite.min(),
        max = finite.max(),
        last = finite.last(),
        count = finite.size,
    )
}

/** Текст для TalkBack: диапазон дат (если есть) и ключевые значения. */
internal fun describeChart(points: List<Float>, labels: List<String> = emptyList()): String? {
    val summary = chartSummary(points) ?: return null
    val range = when {
        labels.size >= 2 -> " с ${labels.first()} по ${labels.last()}"
        labels.size == 1 -> " ${labels.first()}"
        else -> ""
    }
    return "График$range: точек ${summary.count}, минимум ${formatShort(summary.min)}, " +
        "максимум ${formatShort(summary.max)}, последнее ${formatShort(summary.last)}"
}

/** Подписи по краям оси X: первая и последняя; для одной точки — только она. */
internal fun edgeLabels(labels: List<String>): Pair<String?, String?> = when {
    labels.isEmpty() -> null to null
    labels.size == 1 -> labels.first() to null
    else -> labels.first() to labels.last()
}

/**
 * Простой график по точкам без внешних библиотек: линия, точки, подписи минимума,
 * максимума и последнего значения, описание для TalkBack.
 */
@Composable
fun LineChart(
    points: List<Float>,
    modifier: Modifier = Modifier,
    height: Dp = 140.dp,
    lineColor: Color = MaterialTheme.colorScheme.primary,
    fillColor: Color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
    markers: List<Boolean> = emptyList(),
    chartDescription: String? = null,
    /** Подписи точек по времени, старые → новые: показываются первая и последняя. */
    xLabels: List<String> = emptyList(),
) {
    if (points.size < 2) {
        ChartEmptyPlaceholder("Нужно хотя бы две записи для графика", modifier)
        return
    }
    val summary = remember(points) { chartSummary(points) }
    if (summary == null) {
        ChartEmptyPlaceholder("Нет числовых значений для графика", modifier)
        return
    }
    val finitePairs = remember(points, markers, xLabels) {
        points.mapIndexedNotNull { index, value ->
            if (!value.isFinite()) return@mapIndexedNotNull null
            val marked = markers.size == points.size && markers[index]
            val label = xLabels.getOrNull(index).orEmpty()
            Triple(value, marked, label)
        }
    }
    if (finitePairs.size < 2) {
        ChartEmptyPlaceholder("Нет числовых значений для графика", modifier)
        return
    }
    val finitePoints = finitePairs.map { it.first }
    val finiteMarkers = finitePairs.map { it.second }
    val finiteLabels = finitePairs.map { it.third }
    var selectedIndex by remember(points) { mutableStateOf<Int?>(null) }
    val minValue = summary.min
    val maxValue = summary.max
    val lastValue = summary.last
    val range = max(0.5f, maxValue - minValue)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val markerColor = MaterialTheme.colorScheme.error
    val selectedLineColor = MaterialTheme.colorScheme.tertiary
    val hasMarkers = finiteMarkers.any { it }
    val description = remember(points, xLabels, chartDescription) {
        chartDescription?.takeIf { it.isNotBlank() } ?: describeChart(points, xLabels).orEmpty()
    }
    val edges = remember(xLabels) { edgeLabels(xLabels) }
    val (firstLabel, lastLabel) = edges
    selectedIndex?.takeIf { it in finitePoints.indices }?.let { idx ->
        val labelPrefix = finiteLabels.getOrNull(idx)?.takeIf { it.isNotBlank() }?.let { "$it: " }.orEmpty()
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.padding(bottom = 6.dp),
        ) {
            Text(
                "$labelPrefix${formatShort(finitePoints[idx])}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
    val surfaceBg = MaterialTheme.colorScheme.surfaceContainerLow
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(finitePoints) {
                detectTapGestures { offset ->
                    val stepX = size.width / (finitePoints.size - 1).toFloat()
                    if (stepX > 0f) {
                        val idx = (offset.x / stepX).roundToInt().coerceIn(0, finitePoints.lastIndex)
                        selectedIndex = if (selectedIndex == idx) null else idx
                    }
                }
            }
            .pointerInput(finitePoints) {
                detectHorizontalDragGestures { change, _ ->
                    val stepX = size.width / (finitePoints.size - 1).toFloat()
                    if (stepX > 0f) {
                        selectedIndex = (change.position.x / stepX).roundToInt().coerceIn(0, finitePoints.lastIndex)
                    }
                }
            }
            .semantics {
                contentDescription = description
            },
    ) {
        val stepX = size.width / (finitePoints.size - 1).toFloat()
        val baselineY = size.height * 0.91f
        fun y(value: Float): Float {
            val normalized = (value - minValue) / range
            return size.height - (normalized * (size.height * 0.80f) + size.height * 0.10f)
        }
        // сетка
        listOf(0.10f, 0.5f, 0.91f).forEach { fraction ->
            drawLine(
                color = gridColor.copy(alpha = 0.65f),
                start = Offset(0f, size.height * fraction),
                end = Offset(size.width, size.height * fraction),
                strokeWidth = 1f,
            )
        }
        val path = Path()
        val fillPath = Path()
        finitePoints.forEachIndexed { index, value ->
            val x = index * stepX
            val point = Offset(x, y(value))
            if (index == 0) {
                path.moveTo(point.x, point.y)
                fillPath.moveTo(point.x, baselineY)
                fillPath.lineTo(point.x, point.y)
            } else {
                path.lineTo(point.x, point.y)
                fillPath.lineTo(point.x, point.y)
            }
        }
        fillPath.lineTo(size.width, baselineY)
        fillPath.close()
        drawPath(
            path = fillPath,
            brush = Brush.verticalGradient(
                colors = listOf(fillColor.copy(alpha = 0.24f), Color.Transparent),
                startY = 0f,
                endY = baselineY,
            ),
        )
        selectedIndex?.takeIf { it in finitePoints.indices }?.let { idx ->
            val x = idx * stepX
            drawLine(
                color = selectedLineColor.copy(alpha = 0.65f),
                start = Offset(x, 0f),
                end = Offset(x, baselineY),
                strokeWidth = 2f,
            )
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        finitePoints.forEachIndexed { index, value ->
            val isSelected = selectedIndex == index
            val center = Offset(index * stepX, y(value))
            drawCircle(
                color = surfaceBg,
                radius = if (isSelected) 11f else 7f,
                center = center,
            )
            drawCircle(
                color = if (isSelected) selectedLineColor else lineColor,
                radius = if (isSelected) 8f else 4.5f,
                center = center,
            )
        }
        // Метки боли рисуются поверх линии, чтобы их было видно на любой точке.
        if (hasMarkers) {
            finitePoints.forEachIndexed { index, value ->
                if (finiteMarkers[index]) {
                    drawCircle(color = markerColor, radius = 7f, center = Offset(index * stepX, y(value)))
                }
            }
        }
    }
    Text(
        "мин ${formatShort(minValue)} · макс ${formatShort(maxValue)} · последнее ${formatShort(lastValue)}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
    if (firstLabel != null) {
        Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
            Text(
                firstLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            lastLabel?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    if (hasMarkers) {
        Text(
            "красная точка — боль",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
fun BarChart(
    values: List<Float>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    height: Dp = 140.dp,
    barColor: Color = MaterialTheme.colorScheme.primary,
    chartDescription: String? = null,
) {
    if (values.isEmpty() || values.all { it <= 0f }) {
        ChartEmptyPlaceholder("Пока нет данных для графика", modifier)
        return
    }
    val maxValue = remember(values) { values.max().coerceAtLeast(1f) }
    var selectedIndex by remember(values) { mutableStateOf<Int?>(null) }
    val selectedColor = MaterialTheme.colorScheme.tertiary
    val description = remember(values, labels, chartDescription) {
        chartDescription?.takeIf { it.isNotBlank() } ?: buildString {
            append("Столбчатый график: столбцов ${values.size}, максимум ${formatShort(maxValue)}")
            if (labels.size == values.size && labels.isNotEmpty()) {
                append(", с ${labels.first()} по ${labels.last()}")
            }
        }
    }
    selectedIndex?.takeIf { it in values.indices }?.let { idx ->
        val labelPrefix = labels.getOrNull(idx)?.takeIf { it.isNotBlank() }?.let { "$it: " }.orEmpty()
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.padding(bottom = 6.dp),
        ) {
            Text(
                "$labelPrefix${formatShort(values[idx])}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .pointerInput(values) {
                detectTapGestures { offset ->
                    val slot = size.width / values.size.toFloat()
                    if (slot > 0f) {
                        val idx = (offset.x / slot).toInt().coerceIn(0, values.lastIndex)
                        selectedIndex = if (selectedIndex == idx) null else idx
                    }
                }
            }
            .pointerInput(values) {
                detectHorizontalDragGestures { change, _ ->
                    val slot = size.width / values.size.toFloat()
                    if (slot > 0f) {
                        selectedIndex = (change.position.x / slot).toInt().coerceIn(0, values.lastIndex)
                    }
                }
            }
            .semantics {
                contentDescription = description
            },
    ) {
        val slot = size.width / values.size
        val barWidth = slot * 0.6f
        values.forEachIndexed { index, value ->
            val barHeight = (value / maxValue) * (size.height * 0.9f)
            val left = index * slot + (slot - barWidth) / 2
            val isSelected = selectedIndex == index
            drawRoundRect(
                color = when {
                    isSelected -> selectedColor
                    value <= 0f -> barColor.copy(alpha = 0.2f)
                    else -> barColor
                },
                topLeft = Offset(left, size.height - barHeight),
                size = androidx.compose.ui.geometry.Size(barWidth, barHeight.coerceAtLeast(2f)),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(6f, 6f),
            )
        }
    }
    if (labels.isNotEmpty()) {
        val step = if (labels.size <= 6) 1 else (labels.size + 4) / 5
        val shown = labels.filterIndexed { index, _ -> index % step == 0 || index == labels.lastIndex }
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
        ) {
            shown.forEach { label ->
                Text(
                    label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun ChartEmptyPlaceholder(message: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .height(68.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(
                message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private fun formatShort(value: Float): String {
    val rounded = kotlin.math.round(value * 10f) / 10f
    return if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString().replace('.', ',')
}
