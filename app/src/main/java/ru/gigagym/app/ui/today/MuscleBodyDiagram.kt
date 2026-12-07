package ru.gigagym.app.ui.today

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import ru.gigagym.app.data.model.MuscleGroup

enum class BodySide { FRONT, BACK }

private enum class ZoneShape { OVAL, ROUNDED }

private data class BodyZone(
    val group: MuscleGroup,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val shape: ZoneShape,
    val label: String,
)

private val frontZones = listOf(
    BodyZone(MuscleGroup.SHOULDERS, 0.29f, 0.155f, 0.13f, 0.085f, ZoneShape.OVAL, "Плечи"),
    BodyZone(MuscleGroup.SHOULDERS, 0.58f, 0.155f, 0.13f, 0.085f, ZoneShape.OVAL, "Плечи"),
    BodyZone(MuscleGroup.CHEST, 0.36f, 0.215f, 0.28f, 0.125f, ZoneShape.ROUNDED, "Грудь"),
    BodyZone(MuscleGroup.ARMS, 0.225f, 0.255f, 0.125f, 0.165f, ZoneShape.ROUNDED, "Руки"),
    BodyZone(MuscleGroup.ARMS, 0.65f, 0.255f, 0.125f, 0.165f, ZoneShape.ROUNDED, "Руки"),
    BodyZone(MuscleGroup.CORE, 0.375f, 0.355f, 0.25f, 0.145f, ZoneShape.ROUNDED, "Кор"),
    BodyZone(MuscleGroup.LEGS, 0.365f, 0.52f, 0.13f, 0.22f, ZoneShape.OVAL, "Ноги и ягодицы"),
    BodyZone(MuscleGroup.LEGS, 0.505f, 0.52f, 0.13f, 0.22f, ZoneShape.OVAL, "Ноги и ягодицы"),
    BodyZone(MuscleGroup.CALVES, 0.38f, 0.755f, 0.105f, 0.135f, ZoneShape.OVAL, "Икры"),
    BodyZone(MuscleGroup.CALVES, 0.515f, 0.755f, 0.105f, 0.135f, ZoneShape.OVAL, "Икры"),
)

private val backZones = listOf(
    BodyZone(MuscleGroup.SHOULDERS, 0.29f, 0.155f, 0.13f, 0.085f, ZoneShape.OVAL, "Плечи"),
    BodyZone(MuscleGroup.SHOULDERS, 0.58f, 0.155f, 0.13f, 0.085f, ZoneShape.OVAL, "Плечи"),
    BodyZone(MuscleGroup.BACK, 0.36f, 0.215f, 0.28f, 0.175f, ZoneShape.ROUNDED, "Спина"),
    BodyZone(MuscleGroup.ARMS, 0.225f, 0.255f, 0.125f, 0.165f, ZoneShape.ROUNDED, "Руки"),
    BodyZone(MuscleGroup.ARMS, 0.65f, 0.255f, 0.125f, 0.165f, ZoneShape.ROUNDED, "Руки"),
    BodyZone(MuscleGroup.LEGS, 0.375f, 0.425f, 0.13f, 0.27f, ZoneShape.OVAL, "Ноги и ягодицы"),
    BodyZone(MuscleGroup.LEGS, 0.495f, 0.425f, 0.13f, 0.27f, ZoneShape.OVAL, "Ноги и ягодицы"),
    BodyZone(MuscleGroup.CALVES, 0.38f, 0.755f, 0.105f, 0.135f, ZoneShape.OVAL, "Икры"),
    BodyZone(MuscleGroup.CALVES, 0.515f, 0.755f, 0.105f, 0.135f, ZoneShape.OVAL, "Икры"),
)

/**
 * Стилизованная фигура человека: зоны мышц подсвечиваются и открывают
 * упражнения. Прозрачные clickable-зоны поверх рисунка дают крупную
 * тач-цель и подписи для TalkBack.
 */
@Composable
fun MuscleBodyDiagram(
    selected: MuscleGroup?,
    side: BodySide,
    onSelect: (MuscleGroup) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val zones = remember(side) { if (side == BodySide.FRONT) frontZones else backZones }
    val bodyColor = colors.surfaceContainerHigh
    val bodyOutline = colors.outlineVariant
    val zoneIdle = colors.surfaceContainerHighest
    val zoneSelected = colors.primary
    val zoneStroke = colors.outline

    BoxWithConstraints(
        modifier = modifier
            .aspectRatio(0.62f)
            .semantics { contentDescription = "Карта мышц" },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawBody(bodyColor, bodyOutline)
            zones.forEach { zone ->
                val fill = if (selected == zone.group) zoneSelected else zoneIdle
                drawZone(zone, fill, zoneStroke, selected == zone.group)
            }
        }

        zones.forEach { zone ->
            val boxWidth = (maxWidth * zone.width).coerceAtLeast(44.dp)
            val boxHeight = (maxHeight * zone.height).coerceAtLeast(44.dp)
            val centerX = maxWidth * (zone.x + zone.width / 2f)
            val centerY = maxHeight * (zone.y + zone.height / 2f)
            Box(
                Modifier
                    .offset(x = centerX - boxWidth / 2f, y = centerY - boxHeight / 2f)
                    .size(boxWidth, boxHeight)
                    .semantics { contentDescription = zone.label }
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "Показать упражнения",
                    ) { onSelect(zone.group) },
            )
        }
    }
}

private fun DrawScope.drawBody(fill: Color, outline: Color) {
    val w = size.width
    val h = size.height
    val torso = Path().apply {
        moveTo(w * 0.36f, h * 0.135f)
        lineTo(w * 0.64f, h * 0.135f)
        lineTo(w * 0.61f, h * 0.44f)
        lineTo(w * 0.585f, h * 0.525f)
        lineTo(w * 0.415f, h * 0.525f)
        lineTo(w * 0.39f, h * 0.44f)
        close()
    }
    drawPath(torso, fill)
    drawPath(torso, outline, style = Stroke(width = w * 0.006f))

    drawCircle(fill, radius = w * 0.062f, center = Offset(w * 0.5f, h * 0.072f))
    drawCircle(
        outline,
        radius = w * 0.062f,
        center = Offset(w * 0.5f, h * 0.072f),
        style = Stroke(width = w * 0.006f),
    )

    val limbWidth = w * 0.085f
    drawLine(fill, Offset(w * 0.35f, h * 0.17f), Offset(w * 0.265f, h * 0.395f), limbWidth, StrokeCap.Round)
    drawLine(fill, Offset(w * 0.65f, h * 0.17f), Offset(w * 0.735f, h * 0.395f), limbWidth, StrokeCap.Round)
    drawLine(fill, Offset(w * 0.455f, h * 0.51f), Offset(w * 0.435f, h * 0.9f), limbWidth, StrokeCap.Round)
    drawLine(fill, Offset(w * 0.545f, h * 0.51f), Offset(w * 0.565f, h * 0.9f), limbWidth, StrokeCap.Round)

    val footWidth = w * 0.05f
    drawLine(fill, Offset(w * 0.435f, h * 0.9f), Offset(w * 0.405f, h * 0.94f), footWidth, StrokeCap.Round)
    drawLine(fill, Offset(w * 0.565f, h * 0.9f), Offset(w * 0.595f, h * 0.94f), footWidth, StrokeCap.Round)
}

private fun DrawScope.drawZone(
    zone: BodyZone,
    fill: Color,
    stroke: Color,
    selected: Boolean,
) {
    val topLeft = Offset(size.width * zone.x, size.height * zone.y)
    val zoneSize = Size(size.width * zone.width, size.height * zone.height)
    val corner = if (zone.shape == ZoneShape.OVAL) {
        CornerRadius(minOf(zoneSize.width, zoneSize.height) / 2f)
    } else {
        CornerRadius(minOf(zoneSize.width, zoneSize.height) * 0.28f)
    }
    drawRoundRect(fill, topLeft, zoneSize, corner)
    drawRoundRect(
        color = stroke,
        topLeft = topLeft,
        size = zoneSize,
        cornerRadius = corner,
        style = Stroke(width = if (selected) size.width * 0.008f else size.width * 0.004f),
    )
}
