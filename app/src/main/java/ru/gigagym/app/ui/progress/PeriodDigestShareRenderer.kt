package ru.gigagym.app.ui.progress

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.gigagym.app.domain.PeriodDigest
import ru.gigagym.app.domain.format
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.io.File
import java.io.FileOutputStream
import kotlin.math.roundToLong

/**
 * Офлайн-рендерер и экспорт PNG-карточки отчёта за неделю / месяц (1080×1350).
 */
object PeriodDigestShareRenderer {

    private const val WIDTH = 1080
    private const val HEIGHT = 1350

    fun render(digest: PeriodDigest, dark: Boolean = true): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val bgTop = if (dark) 0xFF0A110E.toInt() else 0xFFF3F8F5.toInt()
        val bgBot = if (dark) 0xFF14241D.toInt() else 0xFFE3EFE8.toInt()
        val cardBg = if (dark) 0xFF182620.toInt() else 0xFFFFFFFF.toInt()
        val cardStroke = if (dark) 0xFF2B3E35.toInt() else 0xFFCDE0D4.toInt()
        val textPrimary = if (dark) 0xFFE8F1EC.toInt() else 0xFF121A16.toInt()
        val textMuted = if (dark) 0xFF9CB0A5.toInt() else 0xFF4B5952.toInt()
        val accent = if (dark) 0xFF7AD3AE.toInt() else 0xFF146348.toInt()
        val accentSoft = if (dark) 0xFF1B3A2D.toInt() else 0xFFD5F0E3.toInt()

        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, HEIGHT.toFloat(), bgTop, bgBot, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        val bold = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        val normal = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)

        val pad = 72f
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 36f
            typeface = bold
        }
        canvas.drawText("GIGAGYM · ОТЧЁТ", pad, 118f, brandPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            textSize = 72f
            typeface = bold
        }
        val title = if (digest.period.days == 7) "Итоги недели" else "Итоги месяца"
        canvas.drawText(title, pad, 206f, titlePaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 34f
            typeface = normal
        }
        val rangeText = "${Dates.short(digest.startDate)} – ${Dates.short(digest.endDate)}"
        canvas.drawText(rangeText, pad, 260f, subPaint)

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = cardBg }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = cardStroke
            strokeWidth = 2.5f
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textPrimary
            textSize = 62f
            typeface = bold
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 28f
            typeface = normal
        }
        val deltaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accent
            textSize = 28f
            typeface = bold
        }

        fun drawTile(rect: RectF, label: String, value: String, delta: String?) {
            canvas.drawRoundRect(rect, 34f, 34f, cardPaint)
            canvas.drawRoundRect(rect, 34f, 34f, strokePaint)
            canvas.drawText(label, rect.left + 36f, rect.top + 64f, labelPaint)
            canvas.drawText(value, rect.left + 36f, rect.top + 144f, valPaint)
            if (!delta.isNullOrBlank()) {
                canvas.drawText(delta, rect.left + 36f, rect.bottom - 36f, deltaPaint)
            }
        }

        val gap = 28f
        val tileW = (WIDTH - pad * 2f - gap) / 2f
        val tileH = 228f
        val row1Y = 320f
        val row2Y = row1Y + tileH + gap

        val wDelta = formatSignedDelta(digest.workoutsDelta)
        val sDelta = formatSignedDelta(digest.setsDelta)
        val vDelta = digest.volumeDeltaPct?.let { pct ->
            val sign = if (pct > 0) "+" else ""
            "$sign$pct% к прошл."
        }
        val volText = if (digest.volumeKg >= 1000.0) {
            "${(digest.volumeKg / 1000.0).roundTo(1).format()} т"
        } else {
            "${digest.volumeKg.roundToLong()} кг"
        }

        drawTile(
            RectF(pad, row1Y, pad + tileW, row1Y + tileH),
            "Тренировок",
            digest.workouts.toString(),
            wDelta?.let { "$it к прошл." },
        )
        drawTile(
            RectF(pad + tileW + gap, row1Y, WIDTH - pad, row1Y + tileH),
            "Рабочих подходов",
            digest.workingSets.toString(),
            sDelta?.let { "$it к прошл." },
        )
        drawTile(
            RectF(pad, row2Y, pad + tileW, row2Y + tileH),
            "Тоннаж",
            volText,
            vDelta,
        )
        drawTile(
            RectF(pad + tileW + gap, row2Y, WIDTH - pad, row2Y + tileH),
            "Новых рекордов",
            digest.newRecords.toString(),
            if (digest.newRecords > 0) "Обновлены 1ПМ" else "Стабильный темп",
        )

        // Нижний блок: топ мышц + питание / шаги
        var curY = row2Y + tileH + 40f
        if (digest.topMuscles.isNotEmpty()) {
            val mRect = RectF(pad, curY, WIDTH - pad, curY + 210f)
            canvas.drawRoundRect(mRect, 34f, 34f, cardPaint)
            canvas.drawRoundRect(mRect, 34f, 34f, strokePaint)
            canvas.drawText("Главные группы мышц", mRect.left + 36f, mRect.top + 62f, labelPaint)

            val pillBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentSoft }
            val pillText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                textSize = 32f
                typeface = bold
            }
            var px = mRect.left + 36f
            val py = mRect.top + 100f
            digest.topMuscles.forEach { (group, sets) ->
                val text = "${group.label} · ${sets.plural(Plurals.sets)}"
                val tw = pillText.measureText(text)
                val pw = tw + 48f
                if (px + pw <= mRect.right - 28f) {
                    canvas.drawRoundRect(RectF(px, py, px + pw, py + 66f), 22f, 22f, pillBg)
                    canvas.drawText(text, px + 24f, py + 44f, pillText)
                    px += pw + 18f
                }
            }
            curY = mRect.bottom + 28f
        }

        if (digest.avgKcal != null || digest.todaySteps != null) {
            val extraRect = RectF(pad, curY, WIDTH - pad, curY + 170f)
            canvas.drawRoundRect(extraRect, 34f, 34f, cardPaint)
            canvas.drawRoundRect(extraRect, 34f, 34f, strokePaint)
            val lines = buildList {
                digest.avgKcal?.let { kcal ->
                    val prot = digest.avgProteinG?.let { " · белок $it г/день" }.orEmpty()
                    add("Питание в среднем: $kcal ккал$prot")
                }
                digest.todaySteps?.let { steps ->
                    add("Шаги сегодня: $steps / ${digest.stepsTarget}")
                }
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = textPrimary
                textSize = 32f
                typeface = normal
            }
            lines.forEachIndexed { idx, line ->
                canvas.drawText(line, extraRect.left + 36f, extraRect.top + 72f + idx * 54f, bodyPaint)
            }
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textMuted
            textSize = 26f
            typeface = normal
        }
        canvas.drawText("GigaGym · офлайн-дневник тренировок", pad, HEIGHT - 56f, footerPaint)
        return bitmap
    }

    suspend fun share(context: Context, digest: PeriodDigest, dark: Boolean): Boolean {
        val intent = withContext(Dispatchers.IO) {
            val bmp = render(digest, dark)
            try {
                val dir = File(context.cacheDir, "shares").apply { mkdirs() }
                val file = File(dir, "gigagym_digest_${digest.period.name.lowercase()}_${System.currentTimeMillis()}.png")
                FileOutputStream(file).use { out -> bmp.compress(Bitmap.CompressFormat.PNG, 100, out) }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri("GigaGym отчёт", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                Intent.createChooser(send, "Поделиться отчётом").apply {
                    clipData = ClipData.newRawUri("GigaGym отчёт", uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } finally {
                bmp.recycle()
            }
        }
        return withContext(Dispatchers.Main) {
            runCatching {
                context.startActivity(intent)
                true
            }.getOrDefault(false)
        }
    }

    private fun formatSignedDelta(delta: Int): String? = when {
        delta > 0 -> "+$delta"
        delta < 0 -> "−${kotlin.math.abs(delta)}"
        else -> null
    }

    private fun Double.roundTo(decimals: Int): Double {
        var factor = 1.0
        repeat(decimals) { factor *= 10.0 }
        return kotlin.math.round(this * factor) / factor
    }
}
