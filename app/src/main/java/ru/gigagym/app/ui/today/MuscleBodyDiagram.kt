package ru.gigagym.app.ui.today

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.gigagym.app.data.model.MuscleGroup
import kotlin.math.min
import kotlin.math.roundToInt

enum class BodySide { FRONT, BACK }

internal data class ParsedPart(
    val slug: String,
    val group: MuscleGroup?,
    val paths: List<Path>,
)

/**
 * Части, которые рисуются базовым цветом. Нейтральные части (голова, волосы,
 * шея) не принадлежат группе и должны быть видны всегда, в том числе когда
 * ничего не выбрано; части выбранной группы рисуются поверх подсветкой.
 */
internal fun baseParts(parts: List<ParsedPart>, selected: MuscleGroup?): List<ParsedPart> =
    parts.filter { it.group == null || it.group != selected }

/** Части выбранной группы для подсветки; пусто, если выбор отсутствует. */
internal fun highlightedParts(parts: List<ParsedPart>, selected: MuscleGroup?): List<ParsedPart> =
    if (selected == null) emptyList() else parts.filter { it.group == selected }

private val frontParts: List<ParsedPart> by lazy { parseParts(MuscleBodyPaths.front) }
private val backParts: List<ParsedPart> by lazy { parseParts(MuscleBodyPaths.back) }

private fun parseParts(source: List<BodyPathPart>): List<ParsedPart> = source.map { part ->
    ParsedPart(
        slug = part.slug,
        group = part.group,
        paths = part.paths.map { PathParser().parsePathString(it).toPath() },
    )
}

/**
 * Анатомическая фигура человека из готовых SVG-путей MuscleMap (MIT):
 * спереди и сзади, с подсветкой выбранной группы мышц. Тап по фигуре
 * определяет группу по цветовой маске, поэтому попадание точное даже
 * в узкие мышцы; ряд чипов ниже даёт доступный способ выбора.
 */
@Composable
fun MuscleBodyDiagram(
    selected: MuscleGroup?,
    side: BodySide,
    onSelect: (MuscleGroup) -> Unit,
    modifier: Modifier = Modifier,
    /** Если задано — режим тепловой карты (число рабочих подходов за 7 дней по группам). */
    heatmapSets: Map<MuscleGroup, Int>? = null,
) {
    val colors = MaterialTheme.colorScheme
    val bodyFill = colors.onSurfaceVariant.copy(alpha = 0.24f)
    val hairFill = colors.onSurfaceVariant.copy(alpha = 0.58f)
    val highlightFill = colors.primary
    val heatLow = colors.tertiary.copy(alpha = 0.42f)
    val heatMid = colors.primary.copy(alpha = 0.62f)
    val heatHigh = colors.primary
    val separation = colors.surfaceContainerLow
    val currentOnSelect by rememberUpdatedState(onSelect)
    val parts by produceState<List<ParsedPart>>(initialValue = emptyList(), key1 = side) {
        value = withContext(Dispatchers.Default) {
            if (side == BodySide.FRONT) frontParts else backParts
        }
    }
    val groups = remember(side) { MuscleBodyPaths.groups(side) }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val mask by produceState<Bitmap?>(initialValue = null, key1 = side, key2 = canvasSize) {
        value = if (canvasSize.width <= 0 || canvasSize.height <= 0) {
            null
        } else {
            withContext(Dispatchers.Default) { buildHitMask(side, canvasSize) }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val figureWidth = minOf(maxWidth * 0.66f, 220.dp)
            Canvas(
                Modifier
                    .align(Alignment.Center)
                    .width(figureWidth)
                    .aspectRatio(MuscleBodyPaths.VIEW_WIDTH / MuscleBodyPaths.VIEW_HEIGHT)
                    .onSizeChanged { canvasSize = it }
                    .pointerInput(mask, canvasSize) {
                        detectTapGestures { tap ->
                            val current = mask?.takeIf { !it.isRecycled } ?: return@detectTapGestures
                            if (canvasSize.width <= 0 || canvasSize.height <= 0) {
                                return@detectTapGestures
                            }
                            val x = (tap.x * current.width / canvasSize.width).roundToInt()
                            val y = (tap.y * current.height / canvasSize.height).roundToInt()
                            groupAt(current, x, y)?.let(currentOnSelect)
                        }
                    }
                    .semantics {
                        role = Role.Image
                        contentDescription = if (side == BodySide.FRONT) {
                            "Карта мышц, вид спереди. Группу можно выбрать кнопками ниже."
                        } else {
                            "Карта мышц, вид сзади. Группу можно выбрать кнопками ниже."
                        }
                    },
            ) {
                drawFigure(
                    side = side,
                    parts = parts,
                    selected = selected,
                    bodyFill = bodyFill,
                    hairFill = hairFill,
                    highlightFill = highlightFill,
                    heatLow = heatLow,
                    heatMid = heatMid,
                    heatHigh = heatHigh,
                    heatmapSets = heatmapSets,
                    separation = separation,
                )
            }
        }

        if (heatmapSets != null) {
            HeatmapLegend(
                bodyFill = bodyFill,
                heatLow = heatLow,
                heatMid = heatMid,
                heatHigh = heatHigh,
                modifier = Modifier.padding(top = 6.dp),
            )
        }

        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(groups, key = { it.name }) { group ->
                val count = if (heatmapSets != null) (heatmapSets[group] ?: 0) else null
                val chipText = if (count != null) "${group.shortLabel} · $count" else group.shortLabel
                val heatDotColor = count?.let {
                    heatColorForSets(it, bodyFill, heatLow, heatMid, heatHigh)
                }
                FilterChip(
                    selected = selected == group,
                    onClick = { onSelect(group) },
                    leadingIcon = heatDotColor?.let { dotColor ->
                        {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(dotColor, CircleShape),
                            )
                        }
                    },
                    label = { Text(chipText) },
                )
            }
        }
    }
}

private fun heatColorForSets(
    sets: Int,
    bodyFill: Color,
    heatLow: Color,
    heatMid: Color,
    heatHigh: Color,
): Color = when {
    sets >= 12 -> heatHigh
    sets >= 6 -> heatMid
    sets >= 1 -> heatLow
    else -> bodyFill
}

@Composable
private fun HeatmapLegend(
    bodyFill: Color,
    heatLow: Color,
    heatMid: Color,
    heatHigh: Color,
    modifier: Modifier = Modifier,
) {
    val entries = listOf(
        bodyFill to "0",
        heatLow to "1–5",
        heatMid to "6–11",
        heatHigh to "12+ подх.",
    )
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        entries.forEach { (color, label) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .background(color, CircleShape),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Перевод координат исходного viewBox в пиксели холста. Учитывает origin
 * (x = 0/718, y = 95): без него фигура рисуется ниже на 95 единиц и ступни
 * вылезают за пределы холста.
 */
internal data class BodyTransform(val scale: Float, val dx: Float, val dy: Float)

internal fun bodyTransform(side: BodySide, width: Float, height: Float): BodyTransform {
    val scale = min(width / MuscleBodyPaths.VIEW_WIDTH, height / MuscleBodyPaths.VIEW_HEIGHT)
    return BodyTransform(
        scale = scale,
        dx = (width - MuscleBodyPaths.VIEW_WIDTH * scale) / 2f -
            MuscleBodyPaths.originX(side) * scale,
        dy = (height - MuscleBodyPaths.VIEW_HEIGHT * scale) / 2f -
            MuscleBodyPaths.ORIGIN_Y * scale,
    )
}

private fun DrawScope.drawFigure(
    side: BodySide,
    parts: List<ParsedPart>,
    selected: MuscleGroup?,
    bodyFill: Color,
    hairFill: Color,
    highlightFill: Color,
    heatLow: Color,
    heatMid: Color,
    heatHigh: Color,
    heatmapSets: Map<MuscleGroup, Int>?,
    separation: Color,
) {
    val transform = bodyTransform(side, size.width, size.height)
    if (transform.scale <= 0f) return
    val strokeWidth = 1.dp.toPx() / transform.scale
    drawIntoCanvas { canvas ->
        canvas.save()
        canvas.translate(transform.dx, transform.dy)
        canvas.scale(transform.scale, transform.scale)
        baseParts(parts, selected).forEach { part ->
            val fill = when {
                part.slug == "hair" -> hairFill
                heatmapSets != null && part.group != null -> {
                    val sets = heatmapSets[part.group] ?: 0
                    heatColorForSets(sets, bodyFill, heatLow, heatMid, heatHigh)
                }
                else -> bodyFill
            }
            drawPart(part, fill, separation, strokeWidth)
        }
        highlightedParts(parts, selected).forEach { part ->
            drawPart(part, highlightFill, separation, strokeWidth)
        }
        canvas.restore()
    }
}

private fun DrawScope.drawPart(part: ParsedPart, fill: Color, stroke: Color, strokeWidth: Float) {
    part.paths.forEach { path ->
        drawPath(path, fill)
        drawPath(path, stroke, style = androidx.compose.ui.graphics.drawscope.Stroke(width = strokeWidth))
    }
}

internal fun buildHitMask(side: BodySide, size: IntSize): Bitmap =
    renderHitMask(if (side == BodySide.FRONT) frontParts else backParts, side, size)

private fun renderHitMask(parts: List<ParsedPart>, side: BodySide, size: IntSize): Bitmap {
    val width = (size.width / 2).coerceAtLeast(1)
    val height = (size.height / 2).coerceAtLeast(1)
    val bitmap = createBitmap(width, height)
    val canvas = AndroidCanvas(bitmap)
    val transform = bodyTransform(side, width.toFloat(), height.toFloat())
    canvas.translate(transform.dx, transform.dy)
    canvas.scale(transform.scale, transform.scale)
    val paint = Paint().apply {
        style = Paint.Style.FILL
        isAntiAlias = false
    }
    parts.forEach { part ->
        val group = part.group ?: return@forEach
        paint.color = 0xFF000000.toInt() or (group.ordinal + 1)
        part.paths.forEach { canvas.drawPath(it.asAndroidPath(), paint) }
    }
    return bitmap
}

/** Ищет группу по цвету маски с небольшим допуском на зазоры между мышцами. */
internal fun groupAt(mask: Bitmap, x: Int, y: Int, radius: Int = 4): MuscleGroup? {
    val groups = MuscleGroup.entries
    var best: MuscleGroup? = null
    var bestDistance = radius * radius + 1
    for (dy in -radius..radius) {
        for (dx in -radius..radius) {
            val distance = dx * dx + dy * dy
            if (distance >= bestDistance) continue
            val px = x + dx
            val py = y + dy
            if (px !in 0 until mask.width || py !in 0 until mask.height) continue
            val code = mask[px, py] and 0xFF
            if (code in 1..groups.size) {
                best = groups[code - 1]
                bestDistance = distance
                if (distance == 0) return best
            }
        }
    }
    return best
}
