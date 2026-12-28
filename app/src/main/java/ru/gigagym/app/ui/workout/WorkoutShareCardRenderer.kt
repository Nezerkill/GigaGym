package ru.gigagym.app.ui.workout

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.graphics.createBitmap
import ru.gigagym.app.domain.format
import ru.gigagym.app.ui.today.BodySide
import ru.gigagym.app.ui.today.MuscleBodyPaths
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

enum class ShareCardFormat(
    val label: String,
    val widthPx: Int,
    val heightPx: Int,
) {
    POST_4_5("Пост 4:5", 1080, 1350),
    STORY_9_16("Сторис 9:16", 1080, 1920),
}

enum class ShareCardTheme(val label: String) {
    DARK("Тёмная"),
    LIGHT("Светлая"),
    TRANSPARENT("Стикер"),
}

data class ShareCardOptions(
    val format: ShareCardFormat = ShareCardFormat.POST_4_5,
    val theme: ShareCardTheme = ShareCardTheme.DARK,
    val showMuscleMap: Boolean = true,
    val showExercises: Boolean = true,
    val showRecords: Boolean = true,
    val showComparison: Boolean = true,
)

private data class CardPalette(
    val isTransparent: Boolean,
    val bgTop: Int,
    val bgBottom: Int,
    val ambientGlow: Int,
    val surface: Int,
    val surfaceBorder: Int,
    val chipBg: Int,
    val textPrimary: Int,
    val textSecondary: Int,
    val textMuted: Int,
    val accent: Int,
    val accentSoft: Int,
    val accentOnSoft: Int,
    val goldBg: Int,
    val goldBorder: Int,
    val goldText: Int,
    val bodyBase: Int,
    val bodyHair: Int,
    val bodyHeatLow: Int,
    val bodyHeatMid: Int,
    val bodyHeatHigh: Int,
    val bodyStroke: Int,
    val divider: Int,
    val stickerHeaderBg: Int,
)

/**
 * Рендерит высокодетальную карточку тренировки (4:5 или 9:16) в PNG Bitmap
 * полностью офлайн на Android Canvas с полной анатомической картой мышц, KPI и рекордами.
 */
object WorkoutShareCardRenderer {

    fun render(
        summary: SummaryData,
        options: ShareCardOptions = ShareCardOptions(),
        scale: Float = 1f,
    ): Bitmap {
        val clampedScale = scale.coerceIn(0.25f, 1f)
        val width = (options.format.widthPx * clampedScale).toInt().coerceAtLeast(270)
        val height = (options.format.heightPx * clampedScale).toInt().coerceAtLeast(338)
        val bitmap = createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(
            width.toFloat() / options.format.widthPx.toFloat(),
            height.toFloat() / options.format.heightPx.toFloat(),
        )
        drawCard(canvas, summary, options)
        return bitmap
    }

    private fun drawCard(
        canvas: Canvas,
        summary: SummaryData,
        options: ShareCardOptions,
    ) {
        val w = options.format.widthPx.toFloat()
        val h = options.format.heightPx.toFloat()
        val isStory = options.format == ShareCardFormat.STORY_9_16
        val palette = paletteFor(options.theme)

        drawBackground(canvas, w, h, palette)

        val padX = 64f
        val contentW = w - padX * 2f
        // В Сторис держим безопасные отступы под интерфейс Stories/TikTok/Telegram.
        val topSafe = if (isStory) 164f else 60f
        val bottomSafe = if (isStory) 172f else 56f
        val footerHeight = if (palette.isTransparent) 46f else 42f
        val contentBottomLimit = h - bottomSafe - footerHeight - 20f

        val showRecordsBlock = options.showRecords && summary.prDetails.isNotEmpty()
        val showMuscleBlock = options.showMuscleMap && summary.muscleSets.isNotEmpty()
        val showExercisesBlock = options.showExercises && summary.exercises.isNotEmpty()
        val hasMiddleContent = showRecordsBlock || showMuscleBlock || showExercisesBlock

        // Если все средние блоки выключены или тренировка пустая, центрируем верхний блок по вертикали.
        val titleText = summary.session.session.title
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "Тренировка" }
        val titleSize = when {
            titleText.length > 48 -> 44f
            titleText.length > 32 -> 48f
            else -> 54f
        }
        val titleLayout = buildTitleLayout(titleText, titleSize, contentW, palette)
        val titlePadY = if (palette.isTransparent) 10f else 0f
        val titleTotalH = titleLayout.height + titlePadY * 2f
        val comparisonBadge = if (options.showComparison) buildComparisonBadge(summary) else null
        val kpiH = (if (isStory) 140f else 124f) + if (comparisonBadge != null) 58f else 0f
        val headerH = 54f
        val gapAfterHeader = if (isStory) 34f else 22f
        val gapAfterTitle = if (isStory) 28f else 20f

        var y = if (hasMiddleContent) {
            topSafe
        } else {
            val compactStackH = headerH + gapAfterHeader + titleTotalH + gapAfterTitle + kpiH
            val availableSpan = (contentBottomLimit - topSafe).coerceAtLeast(compactStackH)
            topSafe + ((availableSpan - compactStackH) * 0.36f).coerceAtLeast(0f)
        }

        // 1. Шапка: знак GigaGym + дата и время.
        y = drawHeader(canvas, summary, padX, y, contentW, palette)
        y += gapAfterHeader

        // 2. Название тренировки (до 2 строк, для стикера — компактная плашка по ширине текста).
        y = drawTitle(canvas, titleLayout, titlePadY, padX, y, contentW, palette)
        y += gapAfterTitle

        // 3. Полоса ключевых метрик с единым выровненным кеглем + сравнение с прошлой.
        y = drawKpiRow(canvas, summary, comparisonBadge, padX, y, contentW, isStory, palette)

        val blockGap = if (isStory) 24f else 18f

        // 4. Блок рекордов: при нехватке места сначала сжимаем до 1 строки, а не прячем блок молча.
        if (showRecordsBlock) {
            val minReserveBelow = when {
                showMuscleBlock && showExercisesBlock -> blockGap + 240f + blockGap + 172f
                showMuscleBlock -> blockGap + 260f
                showExercisesBlock -> blockGap + 172f
                else -> 0f
            }
            val desiredMaxPr = when {
                isStory -> 3
                !showExercisesBlock && !showMuscleBlock -> 5
                else -> 2
            }
            val chosenPrCount = (desiredMaxPr downTo 1).firstOrNull { count ->
                val prH = estimatePrCardHeight(
                    shownCount = summary.prDetails.size.coerceAtMost(count),
                    hasOverflow = summary.prDetails.size > count,
                )
                y + blockGap + prH + minReserveBelow <= contentBottomLimit
            }
            if (chosenPrCount != null) {
                y += blockGap
                y = drawPrCard(canvas, summary.prDetails, chosenPrCount, padX, y, contentW, palette)
            }
        }

        // 5. Центральная область: строгое соблюдение contentBottomLimit (без налезания на футер).
        if (showMuscleBlock && showExercisesBlock) {
            val usable = (contentBottomLimit - y - blockGap * 2f).coerceAtLeast(240f)
            val minExerciseH = 172f.coerceAtMost(usable * 0.44f)
            val maxAnatomyH = (usable - minExerciseH).coerceAtLeast(180f)
            val targetAnatomyH = if (isStory) {
                (usable * 0.44f).coerceIn(300f, 450f)
            } else {
                (usable * 0.50f).coerceIn(220f, 304f)
            }
            val anatomyHeight = targetAnatomyH.coerceAtMost(maxAnatomyH)
            y += blockGap
            y = drawMuscleSection(
                canvas = canvas,
                summary = summary,
                left = padX,
                top = y,
                contentW = contentW,
                height = anatomyHeight,
                largeAnatomy = isStory,
                palette = palette,
            )
            val exerciseBudget = (contentBottomLimit - (y + blockGap)).coerceAtLeast(0f)
            if (exerciseBudget >= 120f) {
                y += blockGap
                drawExercisesSection(
                    canvas = canvas,
                    summary = summary,
                    left = padX,
                    top = y,
                    contentW = contentW,
                    maxHeight = exerciseBudget,
                    compact = !isStory && exerciseBudget < 310f,
                    palette = palette,
                )
            }
        } else if (showMuscleBlock) {
            val maxBudget = (contentBottomLimit - (y + blockGap)).coerceAtLeast(240f)
            val anatomyBudget = maxBudget.coerceAtMost(if (isStory) 880f else 640f)
            y += blockGap
            drawMuscleSection(
                canvas = canvas,
                summary = summary,
                left = padX,
                top = y,
                contentW = contentW,
                height = anatomyBudget,
                largeAnatomy = true,
                palette = palette,
            )
        } else if (showExercisesBlock) {
            val exerciseBudget = (contentBottomLimit - (y + blockGap)).coerceAtLeast(160f)
            y += blockGap
            drawExercisesSection(
                canvas = canvas,
                summary = summary,
                left = padX,
                top = y,
                contentW = contentW,
                maxHeight = exerciseBudget,
                compact = false,
                palette = palette,
            )
        }

        // 6. Фирменный футер (уважает options.showRecords).
        drawFooter(
            canvas = canvas,
            summary = summary,
            showRecordsInFooter = options.showRecords,
            left = padX,
            top = h - bottomSafe - footerHeight,
            contentW = contentW,
            height = footerHeight,
            palette = palette,
        )
    }

    private fun drawBackground(canvas: Canvas, w: Float, h: Float, palette: CardPalette) {
        if (palette.isTransparent) {
            canvas.drawColor(Color.TRANSPARENT)
            return
        }
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, w * 0.25f, h,
                palette.bgTop,
                palette.bgBottom,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        // Полный rect по высоте гарантирует плавное затухание градиента без швов.
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                w * 0.84f, h * 0.06f, w * 0.78f,
                palette.ambientGlow,
                Color.TRANSPARENT,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, w, h, glowPaint)
    }

    private fun drawHeader(
        canvas: Canvas,
        summary: SummaryData,
        left: Float,
        top: Float,
        contentW: Float,
        palette: CardPalette,
    ): Float {
        val badgeSize = 44f
        val pillH = 54f
        val cy = top + pillH / 2f

        val brandPaint = textPaint(26f, palette.textPrimary, bold = true).apply {
            letterSpacing = 0.06f
        }
        val brandText = "GIGAGYM"
        val brandW = brandPaint.measureText(brandText)

        if (palette.isTransparent) {
            val brandPill = RectF(left, top, left + 8f + badgeSize + 14f + brandW + 20f, top + pillH)
            drawRoundedSurface(canvas, brandPill, 18f, palette.stickerHeaderBg, palette.surfaceBorder)
        }

        val markLeft = if (palette.isTransparent) left + 8f else left
        val markTop = cy - badgeSize / 2f
        val markRect = RectF(markLeft, markTop, markLeft + badgeSize, markTop + badgeSize)
        val markBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.accentSoft }
        canvas.drawRoundRect(markRect, 14f, 14f, markBg)

        // Векторная гантель в знаке бренда.
        val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.accentOnSoft
            style = Paint.Style.FILL
        }
        val cx = markRect.centerX()
        canvas.drawRoundRect(RectF(cx - 10f, cy - 2.2f, cx + 10f, cy + 2.2f), 2f, 2f, iconPaint)
        canvas.drawRoundRect(RectF(cx - 13.5f, cy - 8.5f, cx - 8.8f, cy + 8.5f), 2.5f, 2.5f, iconPaint)
        canvas.drawRoundRect(RectF(cx + 8.8f, cy - 8.5f, cx + 13.5f, cy + 8.5f), 2.5f, 2.5f, iconPaint)
        canvas.drawRoundRect(RectF(cx - 17f, cy - 5.8f, cx - 14.3f, cy + 5.8f), 1.8f, 1.8f, iconPaint)
        canvas.drawRoundRect(RectF(cx + 14.3f, cy - 5.8f, cx + 17f, cy + 5.8f), 1.8f, 1.8f, iconPaint)

        val brandBaseline = cy - (brandPaint.descent() + brandPaint.ascent()) / 2f
        canvas.drawText(brandText, markRect.right + 14f, brandBaseline, brandPaint)

        val date = Instant.ofEpochMilli(summary.session.session.startedAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        val dateText = "${Dates.shortWithYear(date)} · ${Dates.clockFromMillis(summary.session.session.startedAt)}"
        val datePaint = textPaint(23f, palette.textSecondary, bold = false).apply {
            fontFeatureSettings = "tnum"
        }
        val dateW = datePaint.measureText(dateText)
        val datePillH = 46f
        val pillW = dateW + 32f
        val pillRect = RectF(left + contentW - pillW, cy - datePillH / 2f, left + contentW, cy + datePillH / 2f)
        drawRoundedSurface(canvas, pillRect, 23f, palette.chipBg, palette.surfaceBorder)
        val dateBaseline = pillRect.centerY() - (datePaint.descent() + datePaint.ascent()) / 2f
        canvas.drawText(dateText, pillRect.left + 16f, dateBaseline, datePaint)

        return top + pillH
    }

    private fun buildTitleLayout(
        title: String,
        sizePx: Float,
        contentW: Float,
        palette: CardPalette,
    ): StaticLayout {
        val paint = textPaint(sizePx, palette.textPrimary, bold = true).apply {
            letterSpacing = -0.02f
        }
        val innerPadX = if (palette.isTransparent) 20f else 0f
        val textWidth = (contentW - innerPadX * 2f).toInt().coerceAtLeast(200)
        return StaticLayout.Builder.obtain(title, 0, title.length, paint, textWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(2)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setLineSpacing(2f, 1.04f)
            .build()
    }

    private fun drawTitle(
        canvas: Canvas,
        layout: StaticLayout,
        innerPadY: Float,
        left: Float,
        top: Float,
        contentW: Float,
        palette: CardPalette,
    ): Float {
        val innerPadX = if (palette.isTransparent) 20f else 0f
        if (palette.isTransparent) {
            var maxLineW = 0f
            for (i in 0 until layout.lineCount) {
                maxLineW = maxOf(maxLineW, layout.getLineWidth(i))
            }
            val pillW = (maxLineW + innerPadX * 2f).coerceAtMost(contentW)
            val pillRect = RectF(left, top, left + pillW, top + layout.height + innerPadY * 2f)
            drawRoundedSurface(canvas, pillRect, 20f, palette.stickerHeaderBg, palette.surfaceBorder)
        }

        canvas.save()
        canvas.translate(left + innerPadX, top + innerPadY)
        layout.draw(canvas)
        canvas.restore()
        return top + layout.height + innerPadY * 2f
    }

    private fun drawKpiRow(
        canvas: Canvas,
        summary: SummaryData,
        comparisonBadge: Pair<String, Boolean>?,
        left: Float,
        top: Float,
        contentW: Float,
        isStory: Boolean,
        palette: CardPalette,
    ): Float {
        val gap = 16f
        val tileW = (contentW - gap * 2f) / 3f
        val tileH = if (isStory) 140f else 124f
        val metrics = listOf(
            if (summary.hasVolume) {
                Triple("ОБЪЁМ", formatTonnageKg(summary.volumeKg), true)
            } else {
                Triple("УПРАЖНЕНИЯ", summary.exercises.size.toString(), true)
            },
            Triple("ВРЕМЯ", formatSummaryDuration(summary.durationMinutes), false),
            Triple("ПОДХОДЫ", summary.workingSets.toString(), false),
        )

        // Единый размер шрифта для всех 3 карточек KPI, подобранный под самое длинное значение.
        val maxTextW = tileW - 44f
        val sharedValueSize = chooseUniformTextSize(
            texts = metrics.map { it.second },
            maxWidthPx = maxTextW,
            preferredSizePx = 40f,
            minSizePx = 28f,
        )

        metrics.forEachIndexed { index, (label, value, highlight) ->
            val x = left + index * (tileW + gap)
            val rect = RectF(x, top, x + tileW, top + tileH)
            drawRoundedSurface(canvas, rect, 22f, palette.surface, palette.surfaceBorder)

            val labelPaint = textPaint(19f, palette.textMuted, bold = true).apply {
                letterSpacing = 0.08f
            }
            canvas.drawText(label, rect.left + 22f, rect.top + 40f, labelPaint)

            val valuePaint = textPaint(
                sharedValueSize,
                if (highlight) palette.accent else palette.textPrimary,
                bold = true,
            ).apply {
                fontFeatureSettings = "tnum"
            }
            val ellipsized = TextUtils.ellipsize(value, valuePaint, maxTextW, TextUtils.TruncateAt.END).toString()
            canvas.drawText(ellipsized, rect.left + 22f, rect.bottom - 26f, valuePaint)
        }
        var bottom = top + tileH
        if (comparisonBadge != null) {
            bottom += 14f
            bottom = drawComparisonPill(
                canvas = canvas,
                text = comparisonBadge.first,
                positive = comparisonBadge.second,
                left = left,
                top = bottom,
                contentW = contentW,
                palette = palette,
            )
        }
        return bottom
    }

    private fun chooseUniformTextSize(
        texts: List<String>,
        maxWidthPx: Float,
        preferredSizePx: Float,
        minSizePx: Float,
    ): Float {
        var size = preferredSizePx
        val probe = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            fontFeatureSettings = "tnum"
        }
        while (size > minSizePx) {
            probe.textSize = size
            if (texts.all { probe.measureText(it) <= maxWidthPx }) return size
            size -= 2f
        }
        return minSizePx
    }

    private fun buildComparisonBadge(summary: SummaryData): Pair<String, Boolean>? {
        val comp = summary.comparison ?: return null
        return if (summary.hasVolume && comp.previousVolumeKg > 0.0) {
            if (abs(comp.deltaVolumeKg) < 0.5) {
                "Объём как ${Dates.short(comp.date)}" to false
            } else {
                val pct = formatDeltaPercentPart(comp.deltaPercent)
                "${formatSignedDeltaKg(comp.deltaVolumeKg)}$pct к прошлой от ${Dates.short(comp.date)}" to (comp.deltaVolumeKg > 0.0)
            }
        } else if (comp.deltaWorkingSets != 0) {
            val sign = if (comp.deltaWorkingSets > 0) "+" else "−"
            "$sign${abs(comp.deltaWorkingSets).plural(Plurals.sets)} к прошлой от ${Dates.short(comp.date)}" to (comp.deltaWorkingSets > 0)
        } else {
            null
        }
    }

    private fun drawComparisonPill(
        canvas: Canvas,
        text: String,
        positive: Boolean,
        left: Float,
        top: Float,
        contentW: Float,
        palette: CardPalette,
    ): Float {
        val textColor = if (positive) palette.accentOnSoft else palette.textSecondary
        val bgColor = if (positive) palette.accentSoft else palette.chipBg
        val borderColor = if (positive) 0 else palette.surfaceBorder
        val paint = textPaint(22f, textColor, bold = positive).apply {
            fontFeatureSettings = "tnum"
        }
        val ellipsized = TextUtils.ellipsize(text, paint, contentW - 40f, TextUtils.TruncateAt.END).toString()
        val textW = paint.measureText(ellipsized)
        val pillH = 44f
        val pillW = (textW + 36f).coerceAtMost(contentW)
        val rect = RectF(left, top, left + pillW, top + pillH)
        drawRoundedSurface(canvas, rect, 14f, bgColor, borderColor)
        val baseline = rect.centerY() - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(ellipsized, rect.left + 18f, baseline, paint)
        return top + pillH
    }

    private fun estimatePrCardHeight(shownCount: Int, hasOverflow: Boolean): Float =
        46f + shownCount * 42f + (if (hasOverflow) 28f else 0f) + 18f

    private fun drawPrCard(
        canvas: Canvas,
        records: List<ExercisePrDetail>,
        maxVisible: Int,
        left: Float,
        top: Float,
        contentW: Float,
        palette: CardPalette,
    ): Float {
        val shown = records.take(maxVisible)
        val overflow = records.size - shown.size
        val cardH = estimatePrCardHeight(shown.size, overflow > 0)
        val rect = RectF(left, top, left + contentW, top + cardH)
        drawRoundedSurface(canvas, rect, 22f, palette.goldBg, palette.goldBorder)

        val headerPaint = textPaint(20f, palette.goldText, bold = true).apply {
            letterSpacing = 0.06f
        }
        val title = if (records.size == 1) {
            "ЛИЧНЫЙ РЕКОРД"
        } else {
            "ЛИЧНЫЕ РЕКОРДЫ · ${records.size}"
        }
        canvas.drawText(title, rect.left + 24f, rect.top + 36f, headerPaint)

        var rowY = rect.top + 74f
        val innerW = contentW - 48f
        val maxRightW = innerW * 0.48f
        val namePaint = textPaint(24f, palette.textPrimary, bold = true)
        val detailPaint = textPaint(21f, palette.goldText, bold = true).apply {
            fontFeatureSettings = "tnum"
        }
        shown.forEach { pr ->
            val rawRight = "${pr.bestSetLabel} · +${pr.deltaKg.format()} кг e1RM"
            val rightText = TextUtils.ellipsize(rawRight, detailPaint, maxRightW, TextUtils.TruncateAt.END).toString()
            val rightW = detailPaint.measureText(rightText)
            val maxNameW = (innerW - rightW - 18f).coerceAtLeast(160f)
            val name = TextUtils.ellipsize(pr.exerciseName, namePaint, maxNameW, TextUtils.TruncateAt.END).toString()
            canvas.drawText(name, rect.left + 24f, rowY, namePaint)
            canvas.drawText(rightText, rect.right - 24f - rightW, rowY, detailPaint)
            rowY += 42f
        }
        if (overflow > 0) {
            val morePaint = textPaint(20f, palette.goldText, bold = false)
            canvas.drawText("+ ещё ${overflow.plural(Plurals.records)}", rect.left + 24f, rowY - 6f, morePaint)
        }
        return top + cardH
    }

    private fun drawMuscleSection(
        canvas: Canvas,
        summary: SummaryData,
        left: Float,
        top: Float,
        contentW: Float,
        height: Float,
        largeAnatomy: Boolean,
        palette: CardPalette,
    ): Float {
        val rect = RectF(left, top, left + contentW, top + height)
        drawRoundedSurface(canvas, rect, 26f, palette.surface, palette.surfaceBorder)

        val pad = 24f
        val headerPaint = textPaint(20f, palette.textMuted, bold = true).apply {
            letterSpacing = 0.07f
        }
        canvas.drawText("МЫШЦЫ ТРЕНИРОВКИ", rect.left + pad, rect.top + pad + 18f, headerPaint)

        // Слева — полные фигуры «Спереди» и «Сзади» с подписями прямо под стопами, справа — честные полосы долей.
        val bodyTop = rect.top + pad + 34f
        val captionH = 26f
        val bodyBottom = rect.bottom - pad - captionH
        val bodyAreaH = (bodyBottom - bodyTop).coerceAtLeast(110f)
        val maxBodyFraction = if (largeAnatomy) 0.27f else 0.21f
        val singleBodyW = (bodyAreaH * (MuscleBodyPaths.VIEW_WIDTH / MuscleBodyPaths.VIEW_HEIGHT))
            .coerceAtMost(contentW * maxBodyFraction)
        val bodyGap = if (largeAnatomy) 22f else 16f
        val frontRect = RectF(
            rect.left + pad,
            bodyTop,
            rect.left + pad + singleBodyW,
            bodyBottom,
        )
        val backRect = RectF(
            frontRect.right + bodyGap,
            bodyTop,
            frontRect.right + bodyGap + singleBodyW,
            bodyBottom,
        )

        val anatomyPalette = AnatomyCanvasPalette(
            bodyFill = palette.bodyBase,
            hairFill = palette.bodyHair,
            heatLow = palette.bodyHeatLow,
            heatMid = palette.bodyHeatMid,
            heatHigh = palette.bodyHeatHigh,
            strokeColor = palette.bodyStroke,
            strokeWidthPx = 1.3f,
        )
        val frontFeetY = drawAnatomySideOnCanvas(canvas, BodySide.FRONT, frontRect, summary.muscleSets, anatomyPalette)
        val backFeetY = drawAnatomySideOnCanvas(canvas, BodySide.BACK, backRect, summary.muscleSets, anatomyPalette)

        val captionPaint = textPaint(17f, palette.textMuted, bold = false)
        val frontCap = "Спереди"
        val backCap = "Сзади"
        val captionY = (maxOf(frontFeetY, backFeetY) + 22f).coerceAtMost(rect.bottom - pad + 2f)
        canvas.drawText(frontCap, frontRect.centerX() - captionPaint.measureText(frontCap) / 2f, captionY, captionPaint)
        canvas.drawText(backCap, backRect.centerX() - captionPaint.measureText(backCap) / 2f, captionY, captionPaint)

        val listLeft = backRect.right + 30f
        val listRight = rect.right - pad
        val listW = (listRight - listLeft).coerceAtLeast(180f)
        val listAreaH = (rect.bottom - pad) - bodyTop
        val maxSets = summary.muscleSets.values.maxOrNull()?.coerceAtLeast(1) ?: 1

        val minRowPitch = 44f
        val overflowReserve = 28f
        var maxGroups = (listAreaH / minRowPitch).toInt().coerceIn(3, 6)
        if (summary.muscleBreakdown.size > maxGroups) {
            maxGroups = ((listAreaH - overflowReserve) / minRowPitch).toInt().coerceIn(2, 5)
        }
        val shownGroups = summary.muscleBreakdown.take(maxGroups)
        val overflowGroups = summary.muscleBreakdown.size - shownGroups.size
        val effectiveAreaH = (listAreaH - if (overflowGroups > 0) overflowReserve else 0f).coerceAtLeast(minRowPitch)
        val stepY = if (shownGroups.size > 1) {
            (effectiveAreaH / shownGroups.size).coerceIn(42f, 64f)
        } else {
            54f
        }

        val groupNamePaint = textPaint(23f, palette.textPrimary, bold = true)
        val groupMetaPaint = textPaint(20f, palette.textSecondary, bold = false).apply {
            fontFeatureSettings = "tnum"
        }
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.chipBg }
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        val totalListHeight = shownGroups.size * stepY + if (overflowGroups > 0) overflowReserve else 0f
        var rowY = bodyTop + ((listAreaH - totalListHeight) / 2f).coerceAtLeast(0f)

        shownGroups.forEach { stat ->
            val meta = "${stat.workingSets} подх. · ${stat.sharePercent}%"
            val metaW = groupMetaPaint.measureText(meta)
            val maxNameW = (listW - metaW - 12f).coerceAtLeast(80f)
            val label = TextUtils.ellipsize(stat.muscleGroup.shortLabel, groupNamePaint, maxNameW, TextUtils.TruncateAt.END).toString()
            canvas.drawText(label, listLeft, rowY + 21f, groupNamePaint)
            canvas.drawText(meta, listRight - metaW, rowY + 21f, groupMetaPaint)

            val barTop = rowY + 30f
            val barH = 9f
            canvas.drawRoundRect(RectF(listLeft, barTop, listRight, barTop + barH), 4.5f, 4.5f, trackPaint)

            val tier = sessionHeatTier(stat.workingSets, maxSets)
            barPaint.color = when (tier) {
                3 -> palette.bodyHeatHigh
                2 -> palette.bodyHeatMid
                else -> palette.bodyHeatLow
            }
            // Полоса честно соответствует указанной процентной доле группы мышц.
            val fillRatio = (stat.sharePercent / 100f).coerceIn(0.06f, 1f)
            canvas.drawRoundRect(RectF(listLeft, barTop, listLeft + listW * fillRatio, barTop + barH), 4.5f, 4.5f, barPaint)

            rowY += stepY
        }

        if (overflowGroups > 0) {
            val morePaint = textPaint(19f, palette.textMuted, bold = false)
            canvas.drawText(
                "+ ещё ${formatMuscleGroupCount(overflowGroups)}",
                listLeft,
                (rowY + 14f).coerceAtMost(rect.bottom - pad - 2f),
                morePaint,
            )
        }

        return top + height
    }

    private fun drawExercisesSection(
        canvas: Canvas,
        summary: SummaryData,
        left: Float,
        top: Float,
        contentW: Float,
        maxHeight: Float,
        compact: Boolean,
        palette: CardPalette,
    ): Float {
        val pad = if (compact) 22f else 26f
        val headerH = if (compact) 36f else 42f
        val rowH = if (compact) 46f else 54f
        val footerReserve = 30f
        val availableRowsH = (maxHeight - pad * 2f - headerH).coerceAtLeast(rowH)
        var maxRows = (availableRowsH / rowH).toInt().coerceAtLeast(1)
        if (summary.exercises.size > maxRows) {
            maxRows = ((availableRowsH - footerReserve) / rowH).toInt().coerceAtLeast(1)
        }
        val shown = summary.exercises.take(maxRows)
        val overflow = summary.exercises.size - shown.size
        val cardH = (pad * 2f + headerH + shown.size * rowH + if (overflow > 0) footerReserve else 0f)
            .coerceAtMost(maxHeight)
        val rect = RectF(left, top, left + contentW, top + cardH)
        drawRoundedSurface(canvas, rect, 26f, palette.surface, palette.surfaceBorder)

        val headerPaint = textPaint(20f, palette.textMuted, bold = true).apply {
            letterSpacing = 0.07f
        }
        canvas.drawText(
            "УПРАЖНЕНИЯ · ${summary.exercises.size}",
            rect.left + pad,
            rect.top + pad + 18f,
            headerPaint,
        )

        val innerW = contentW - pad * 2f
        val namePaint = textPaint(if (compact) 24f else 26f, palette.textPrimary, bold = true)
        val valuePaint = textPaint(if (compact) 22f else 24f, palette.textSecondary, bold = false).apply {
            fontFeatureSettings = "tnum"
        }
        val prTagPaint = textPaint(18f, palette.goldText, bold = true)
        val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.divider
            strokeWidth = 1.1f
        }

        var y = rect.top + pad + headerH
        shown.forEachIndexed { index, ex ->
            if (index > 0) {
                canvas.drawLine(rect.left + pad, y, rect.right - pad, y, dividerPaint)
            }
            val rowCenterY = y + rowH / 2f
            val prWidth = if (ex.record) 64f else 0f
            val maxRightW = (innerW - prWidth) * 0.40f
            val rawRight = ex.bestSetLabel ?: ex.summary
            val rightText = TextUtils.ellipsize(rawRight, valuePaint, maxRightW, TextUtils.TruncateAt.END).toString()
            val rightW = valuePaint.measureText(rightText)
            val maxNameW = (innerW - rightW - prWidth - 18f).coerceAtLeast(160f)
            val name = TextUtils.ellipsize(ex.name, namePaint, maxNameW, TextUtils.TruncateAt.END).toString()

            val nameBaseline = rowCenterY - (namePaint.descent() + namePaint.ascent()) / 2f
            canvas.drawText(name, rect.left + pad, nameBaseline, namePaint)

            if (ex.record) {
                val badgeW = 50f
                val badgeH = 28f
                val badgeRight = rect.right - pad - rightW - 12f
                val badgeRect = RectF(
                    badgeRight - badgeW,
                    rowCenterY - badgeH / 2f,
                    badgeRight,
                    rowCenterY + badgeH / 2f,
                )
                drawRoundedSurface(canvas, badgeRect, 8f, palette.goldBg, palette.goldBorder)
                val prW = prTagPaint.measureText("PR")
                val prBase = badgeRect.centerY() - (prTagPaint.descent() + prTagPaint.ascent()) / 2f
                canvas.drawText("PR", badgeRect.centerX() - prW / 2f, prBase, prTagPaint)
            }

            val valueBaseline = rowCenterY - (valuePaint.descent() + valuePaint.ascent()) / 2f
            canvas.drawText(rightText, rect.right - pad - rightW, valueBaseline, valuePaint)
            y += rowH
        }

        if (overflow > 0) {
            val morePaint = textPaint(21f, palette.textMuted, bold = false)
            canvas.drawText(
                "+ ещё ${overflow.plural(Plurals.exercises)}",
                rect.left + pad,
                (y + 22f).coerceAtMost(rect.bottom - pad),
                morePaint,
            )
        }
        return top + cardH
    }

    private fun drawFooter(
        canvas: Canvas,
        summary: SummaryData,
        showRecordsInFooter: Boolean,
        left: Float,
        top: Float,
        contentW: Float,
        height: Float,
        palette: CardPalette,
    ) {
        val textPadX = if (palette.isTransparent) 20f else 0f
        if (palette.isTransparent) {
            drawRoundedSurface(
                canvas,
                RectF(left, top, left + contentW, top + height),
                16f,
                palette.stickerHeaderBg,
                palette.surfaceBorder,
            )
        }
        val textColor = if (palette.isTransparent) palette.textSecondary else palette.textMuted
        val leftPaint = textPaint(21f, textColor, bold = false)
        val rightPaint = textPaint(21f, textColor, bold = false).apply {
            fontFeatureSettings = "tnum"
        }
        val baseline = top + height / 2f - (leftPaint.descent() + leftPaint.ascent()) / 2f
        canvas.drawText("GigaGym · офлайн-дневник тренировок", left + textPadX, baseline, leftPaint)

        val rightText = if (showRecordsInFooter && summary.records > 0) {
            "${summary.records.plural(Plurals.records)} за тренировку"
        } else {
            "${summary.exercises.size.plural(Plurals.exercises)} · ${summary.workingSets.plural(Plurals.sets)}"
        }
        val rightW = rightPaint.measureText(rightText)
        canvas.drawText(rightText, left + contentW - textPadX - rightW, baseline, rightPaint)
    }

    private fun drawRoundedSurface(
        canvas: Canvas,
        rect: RectF,
        radius: Float,
        fillColor: Int,
        borderColor: Int,
    ) {
        if (fillColor != 0) {
            val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = fillColor
            }
            canvas.drawRoundRect(rect, radius, radius, fill)
        }
        if (borderColor != 0) {
            val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = borderColor
                strokeWidth = 1.5f
            }
            canvas.drawRoundRect(rect, radius, radius, stroke)
        }
    }

    private fun textPaint(
        sizePx: Float,
        color: Int,
        bold: Boolean,
    ): TextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = sizePx
        this.color = color
        typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun paletteFor(theme: ShareCardTheme): CardPalette = when (theme) {
        ShareCardTheme.DARK -> CardPalette(
            isTransparent = false,
            bgTop = 0xFF0E1612.toInt(),
            bgBottom = 0xFF090D0B.toInt(),
            ambientGlow = 0x421B5E45.toInt(),
            surface = 0xFF151E1A.toInt(),
            surfaceBorder = 0xFF26362E.toInt(),
            chipBg = 0xFF1D2823.toInt(),
            textPrimary = 0xFFEAF2ED.toInt(),
            textSecondary = 0xFFB0C0B7.toInt(),
            textMuted = 0xFF83968B.toInt(),
            accent = 0xFF7AD3AE.toInt(),
            accentSoft = 0xFF153D2E.toInt(),
            accentOnSoft = 0xFFCCF4E2.toInt(),
            goldBg = 0xFF2D230B.toInt(),
            goldBorder = 0xFF5A4514.toInt(),
            goldText = 0xFFF2CC73.toInt(),
            bodyBase = 0xFF27352E.toInt(),
            bodyHair = 0xFF45594F.toInt(),
            // Монотонная хвойно-мятная шкала (низкая → средняя → акцент), золото остаётся только у PR.
            bodyHeatLow = 0xFF2C6652.toInt(),
            bodyHeatMid = 0xFF47A17E.toInt(),
            bodyHeatHigh = 0xFF7AD3AE.toInt(),
            bodyStroke = 0xFF151E1A.toInt(),
            divider = 0xFF23302A.toInt(),
            stickerHeaderBg = 0,
        )
        ShareCardTheme.LIGHT -> CardPalette(
            isTransparent = false,
            bgTop = 0xFFF3F7F4.toInt(),
            bgBottom = 0xFFE6EFE9.toInt(),
            ambientGlow = 0x24146348.toInt(),
            surface = 0xFFFFFFFF.toInt(),
            surfaceBorder = 0xFFD0DBD3.toInt(),
            chipBg = 0xFFE8F0EB.toInt(),
            textPrimary = 0xFF121915.toInt(),
            textSecondary = 0xFF48544D.toInt(),
            textMuted = 0xFF66746C.toInt(),
            accent = 0xFF146348.toInt(),
            accentSoft = 0xFFD3F0E3.toInt(),
            accentOnSoft = 0xFF082B1E.toInt(),
            goldBg = 0xFFFFF2D6.toInt(),
            goldBorder = 0xFFE6C885.toInt(),
            goldText = 0xFF7D5200.toInt(),
            bodyBase = 0xFFD3DFD7.toInt(),
            bodyHair = 0xFF93A49A.toInt(),
            bodyHeatLow = 0xFF90CCB3.toInt(),
            bodyHeatMid = 0xFF3F9474.toInt(),
            bodyHeatHigh = 0xFF146348.toInt(),
            bodyStroke = 0xFFFFFFFF.toInt(),
            divider = 0xFFE3EBE6.toInt(),
            stickerHeaderBg = 0,
        )
        ShareCardTheme.TRANSPARENT -> CardPalette(
            isTransparent = true,
            bgTop = Color.TRANSPARENT,
            bgBottom = Color.TRANSPARENT,
            ambientGlow = Color.TRANSPARENT,
            surface = 0xAD0B110E.toInt(),
            surfaceBorder = 0x3DFFFFFF.toInt(),
            chipBg = 0xB3111A15.toInt(),
            textPrimary = 0xFFFFFFFF.toInt(),
            textSecondary = 0xFFE4EFE8.toInt(),
            textMuted = 0xFFC2D5CA.toInt(),
            accent = 0xFF8BE5BE.toInt(),
            accentSoft = 0xD9133D2E.toInt(),
            accentOnSoft = 0xFFE6FFF4.toInt(),
            goldBg = 0xC93A2A08.toInt(),
            goldBorder = 0x8AF2CC73.toInt(),
            goldText = 0xFFFFDF8E.toInt(),
            bodyBase = 0x52FFFFFF.toInt(),
            bodyHair = 0x80FFFFFF.toInt(),
            bodyHeatLow = 0xFF3E876C.toInt(),
            bodyHeatMid = 0xFF5DC49B.toInt(),
            bodyHeatHigh = 0xFF8BE5BE.toInt(),
            bodyStroke = 0xB8090D0B.toInt(),
            divider = 0x33FFFFFF.toInt(),
            stickerHeaderBg = 0xAD0B110E.toInt(),
        )
    }
}
