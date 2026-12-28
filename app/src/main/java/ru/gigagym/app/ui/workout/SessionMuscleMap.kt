package ru.gigagym.app.ui.workout

import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.gigagym.app.data.model.MuscleGroup
import ru.gigagym.app.ui.components.AppCard
import ru.gigagym.app.ui.components.DividerLine
import ru.gigagym.app.ui.today.BodyPathPart
import ru.gigagym.app.ui.today.BodySide
import ru.gigagym.app.ui.today.MuscleBodyPaths
import ru.gigagym.app.ui.today.bodyTransform
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural

/**
 * Уровень интенсивности группы мышц в рамках одной тренировки:
 * 0 — не работала, 1 — лёгкая нагрузка, 2 — средняя, 3 — главный акцент.
 */
internal fun sessionHeatTier(sets: Int, maxSets: Int): Int {
    if (sets <= 0) return 0
    if (maxSets <= 2) return if (sets >= maxSets) 2 else 1
    val ratio = sets.toFloat() / maxSets.toFloat()
    return when {
        sets >= 6 || ratio >= 0.78f -> 3
        sets >= 3 || ratio >= 0.42f -> 2
        else -> 1
    }
}

/** Склонение «группа / группы / групп» (вместо двусмысленного «гр.» = граммы). */
internal fun formatMuscleGroupCount(count: Int): String {
    val mod100 = count % 100
    val mod10 = count % 10
    val word = when {
        mod100 in 11..14 -> "групп"
        mod10 == 1 -> "группа"
        mod10 in 2..4 -> "группы"
        else -> "групп"
    }
    return "$count $word"
}

/**
 * Части конечностей и суставов, которые в MuscleMap привязаны к группам мышц для тапа,
 * но не должны подсвечиваться как целевые мышцы на тепловой карте тренировки.
 */
private val NON_MUSCLE_HEAT_SLUGS = setOf("hands", "feet", "ankles", "knees")

internal data class SharedParsedBodyPart(
    val slug: String,
    val group: MuscleGroup?,
    val composePaths: List<Path>,
    val androidPaths: List<AndroidPath>,
)

internal data class AnatomyCanvasPalette(
    val bodyFill: Int,
    val hairFill: Int,
    val heatLow: Int,
    val heatMid: Int,
    val heatHigh: Int,
    val strokeColor: Int,
    val strokeWidthPx: Float = 1.4f,
)

internal val sharedFrontBodyParts: List<SharedParsedBodyPart> by lazy {
    parseSharedParts(MuscleBodyPaths.front)
}

internal val sharedBackBodyParts: List<SharedParsedBodyPart> by lazy {
    parseSharedParts(MuscleBodyPaths.back)
}

private fun parseSharedParts(source: List<BodyPathPart>): List<SharedParsedBodyPart> = source.map { part ->
    val compose = part.paths.map { data ->
        // Compose PathParser корректно читает компактные SVG-дуги (например, "01-.19").
        PathParser().parsePathString(data).toPath()
    }
    val android = compose.map { AndroidPath(it.asAndroidPath()) }
    SharedParsedBodyPart(
        slug = part.slug,
        group = part.group,
        composePaths = compose,
        androidPaths = android,
    )
}

/**
 * Рисует анатомическую фигуру (спереди или сзади) на Android Canvas с тем же
 * viewBox-преобразованием, что и интерактивная карта на экране «Сегодня».
 * Возвращает фактическую нижнюю границу нарисованной фигуры (в координатах canvas).
 */
internal fun drawAnatomySideOnCanvas(
    canvas: AndroidCanvas,
    side: BodySide,
    bounds: RectF,
    muscleSets: Map<MuscleGroup, Int>,
    palette: AnatomyCanvasPalette,
): Float {
    if (bounds.width() <= 1f || bounds.height() <= 1f) return bounds.bottom
    val parts = if (side == BodySide.FRONT) sharedFrontBodyParts else sharedBackBodyParts
    val transform = bodyTransform(side, bounds.width(), bounds.height())
    if (transform.scale <= 0f) return bounds.bottom
    val maxSets = muscleSets.values.maxOrNull() ?: 0

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = palette.strokeColor
        strokeWidth = (palette.strokeWidthPx / transform.scale).coerceAtLeast(0.5f)
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }

    canvas.save()
    canvas.translate(bounds.left + transform.dx, bounds.top + transform.dy)
    canvas.scale(transform.scale, transform.scale)

    parts.forEach { part ->
        val tier = if (part.slug in NON_MUSCLE_HEAT_SLUGS) {
            0
        } else {
            part.group?.let { sessionHeatTier(muscleSets[it] ?: 0, maxSets) } ?: 0
        }
        fillPaint.color = when {
            part.slug == "hair" -> palette.hairFill
            tier == 3 -> palette.heatHigh
            tier == 2 -> palette.heatMid
            tier == 1 -> palette.heatLow
            else -> palette.bodyFill
        }
        part.androidPaths.forEach { path ->
            canvas.drawPath(path, fillPaint)
            if (palette.strokeColor != 0) {
                canvas.drawPath(path, strokePaint)
            }
        }
    }

    canvas.restore()
    val renderedHeight = MuscleBodyPaths.VIEW_HEIGHT * transform.scale
    return bounds.top + (bounds.height() - renderedHeight) / 2f + renderedHeight
}

/**
 * Компактная двухсторонняя анатомическая карта мышц тренировки («Спереди» и «Сзади»)
 * с монотонной шкалой интенсивности и честной процентной разбивкой по группам.
 */
@Composable
internal fun SessionMuscleMapCard(
    muscleBreakdown: List<SessionMuscleStat>,
    muscleSets: Map<MuscleGroup, Int>,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val isDarkSurface = colors.surfaceContainerLow.luminance() < 0.5f || isSystemInDarkTheme() && colors.background.luminance() < 0.5f
    val bodyFill = colors.onSurfaceVariant.copy(alpha = 0.20f)
    val hairFill = colors.onSurfaceVariant.copy(alpha = 0.46f)
    // Монотонная шкала в одной акцентной семье: низкая → средняя → акцент (золото остаётся только за PR).
    val heatLow = colors.primary.copy(alpha = if (isDarkSurface) 0.34f else 0.30f)
    val heatMid = colors.primary.copy(alpha = if (isDarkSurface) 0.64f else 0.62f)
    val heatHigh = colors.primary
    val separation = colors.surfaceContainerLow
    val maxSets = muscleSets.values.maxOrNull() ?: 0

    val frontParts by produceState<List<SharedParsedBodyPart>>(initialValue = emptyList()) {
        value = withContext(Dispatchers.Default) { sharedFrontBodyParts }
    }
    val backParts by produceState<List<SharedParsedBodyPart>>(initialValue = emptyList()) {
        value = withContext(Dispatchers.Default) { sharedBackBodyParts }
    }

    val summaryDescription = muscleBreakdown.joinToString(", ") {
        "${it.muscleGroup.label}: ${it.workingSets.plural(Plurals.sets)}"
    }

    AppCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Задействованные мышцы",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = formatMuscleGroupCount(muscleBreakdown.size),
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .semantics {
                    role = Role.Image
                    contentDescription = "Карта задействованных мышц: $summaryDescription"
                },
            horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.Top,
        ) {
            BodySidePreview(
                side = BodySide.FRONT,
                label = "Спереди",
                parts = frontParts,
                muscleSets = muscleSets,
                maxSets = maxSets,
                bodyFill = bodyFill,
                hairFill = hairFill,
                heatLow = heatLow,
                heatMid = heatMid,
                heatHigh = heatHigh,
                separation = separation,
                modifier = Modifier.weight(1f),
            )
            BodySidePreview(
                side = BodySide.BACK,
                label = "Сзади",
                parts = backParts,
                muscleSets = muscleSets,
                maxSets = maxSets,
                bodyFill = bodyFill,
                hairFill = hairFill,
                heatLow = heatLow,
                heatMid = heatMid,
                heatHigh = heatHigh,
                separation = separation,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LegendDot(color = heatLow, label = "Лёгкая")
            LegendDot(color = heatMid, label = "Средняя")
            LegendDot(color = heatHigh, label = "Акцент")
        }

        if (muscleBreakdown.isNotEmpty()) {
            DividerLine(Modifier.padding(vertical = 12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                muscleBreakdown.forEach { stat ->
                    val tier = sessionHeatTier(stat.workingSets, maxSets)
                    val barColor = when (tier) {
                        3 -> heatHigh
                        2 -> heatMid
                        else -> heatLow
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stat.muscleGroup.label,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${stat.workingSets.plural(Plurals.sets)} · ${stat.sharePercent}%",
                                style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        LinearProgressIndicator(
                            progress = { (stat.sharePercent / 100f).coerceIn(0.05f, 1f) },
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                            color = barColor,
                            trackColor = colors.surfaceContainerHighest,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BodySidePreview(
    side: BodySide,
    label: String,
    parts: List<SharedParsedBodyPart>,
    muscleSets: Map<MuscleGroup, Int>,
    maxSets: Int,
    bodyFill: Color,
    hairFill: Color,
    heatLow: Color,
    heatMid: Color,
    heatHigh: Color,
    separation: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Canvas(
            modifier = Modifier
                .widthIn(max = 132.dp)
                .fillMaxWidth()
                .aspectRatio(MuscleBodyPaths.VIEW_WIDTH / MuscleBodyPaths.VIEW_HEIGHT),
        ) {
            drawComposeBodySide(
                side = side,
                parts = parts,
                muscleSets = muscleSets,
                maxSets = maxSets,
                bodyFill = bodyFill,
                hairFill = hairFill,
                heatLow = heatLow,
                heatMid = heatMid,
                heatHigh = heatHigh,
                separation = separation,
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun DrawScope.drawComposeBodySide(
    side: BodySide,
    parts: List<SharedParsedBodyPart>,
    muscleSets: Map<MuscleGroup, Int>,
    maxSets: Int,
    bodyFill: Color,
    hairFill: Color,
    heatLow: Color,
    heatMid: Color,
    heatHigh: Color,
    separation: Color,
) {
    val transform = bodyTransform(side, size.width, size.height)
    if (transform.scale <= 0f) return
    val strokeWidth = 0.9.dp.toPx() / transform.scale
    drawIntoCanvas { canvas ->
        canvas.save()
        canvas.translate(transform.dx, transform.dy)
        canvas.scale(transform.scale, transform.scale)
        parts.forEach { part ->
            val tier = if (part.slug in NON_MUSCLE_HEAT_SLUGS) {
                0
            } else {
                part.group?.let { sessionHeatTier(muscleSets[it] ?: 0, maxSets) } ?: 0
            }
            val fill = when {
                part.slug == "hair" -> hairFill
                tier == 3 -> heatHigh
                tier == 2 -> heatMid
                tier == 1 -> heatLow
                else -> bodyFill
            }
            part.composePaths.forEach { path ->
                drawPath(path, fill)
                drawPath(path, separation, style = Stroke(width = strokeWidth))
            }
        }
        canvas.restore()
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
