package ru.gigagym.app.ui.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import androidx.annotation.ColorInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.gigagym.app.GigaGymApp
import ru.gigagym.app.MainActivity
import ru.gigagym.app.R
import ru.gigagym.app.data.model.ThemeMode
import java.time.LocalDate
import kotlin.math.roundToInt

internal data class StepsNutritionWidgetSnapshot(
    val steps: Int?,
    val stepsTarget: Int,
    val kcal: Int,
    val kcalTarget: Int,
    val proteinG: Int,
    val proteinTargetG: Int,
    val waterEnabled: Boolean,
    val waterMl: Int,
    val themeMode: ThemeMode,
    val dynamicColor: Boolean,
) {
    val stepsFraction: Float
        get() = if (steps == null || stepsTarget <= 0) 0f else (steps.toFloat() / stepsTarget).coerceIn(0f, 1f)

    val stepsPercentText: String
        get() = if (steps == null || stepsTarget <= 0) "—" else "${(steps * 100f / stepsTarget).roundToInt().coerceAtLeast(0)}%"

    val kcalFraction: Float
        get() = if (kcalTarget <= 0) 0f else (kcal.toFloat() / kcalTarget).coerceIn(0f, 1f)

    val kcalPercentText: String
        get() = if (kcalTarget <= 0) {
            if (kcal > 0) "✓" else "—"
        } else {
            "${(kcal * 100f / kcalTarget).roundToInt().coerceAtLeast(0)}%"
        }
}

/**
 * Отдельный домашний виджет «Шаги и питание»: два кольца прогресса
 * (дневная цель шагов из Health Connect + калории и белок за сегодня).
 */
class StepsNutritionWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pending = goAsync()
        refreshAsync(context.applicationContext, appWidgetIds) { pending.finish() }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        val pending = goAsync()
        refreshAsync(context.applicationContext, intArrayOf(appWidgetId)) { pending.finish() }
    }

    companion object {
        private val updateScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val updateLock = Any()
        private var pendingUpdate: Job? = null
        private const val DEBOUNCE_MS = 350L

        fun requestUpdate(context: Context) {
            val appContext = context.applicationContext
            synchronized(updateLock) {
                pendingUpdate?.cancel()
                pendingUpdate = updateScope.launch {
                    delay(DEBOUNCE_MS)
                    val manager = AppWidgetManager.getInstance(appContext)
                    val ids = manager.getAppWidgetIds(
                        ComponentName(appContext, StepsNutritionWidgetProvider::class.java),
                    )
                    if (ids.isEmpty()) return@launch
                    val snapshot = loadSnapshot(appContext)
                    withContext(Dispatchers.Main) {
                        ids.forEach { applySnapshot(appContext, manager, it, snapshot) }
                    }
                }
            }
        }

        private fun refreshAsync(
            appContext: Context,
            widgetIds: IntArray,
            onDone: () -> Unit,
        ) {
            if (widgetIds.isEmpty()) {
                onDone()
                return
            }
            updateScope.launch {
                try {
                    val manager = AppWidgetManager.getInstance(appContext)
                    val snapshot = loadSnapshot(appContext)
                    withContext(Dispatchers.Main) {
                        widgetIds.forEach { applySnapshot(appContext, manager, it, snapshot) }
                    }
                } finally {
                    onDone()
                }
            }
        }

        private suspend fun loadSnapshot(appContext: Context): StepsNutritionWidgetSnapshot {
            val container = (appContext as GigaGymApp).container
            val prefs = container.settings.current
            val today = LocalDate.now().toEpochDay()
            val entries = runCatching { container.repository.nutritionEntriesOnce(today) }.getOrDefault(emptyList())
            val waterMl = if (prefs.waterTrackerEnabled) {
                runCatching { container.repository.waterMlOnce(today) }.getOrDefault(0)
            } else {
                0
            }
            val steps = runCatching { container.health.snapshot().steps }.getOrNull()
            return StepsNutritionWidgetSnapshot(
                steps = steps,
                stepsTarget = prefs.dailyStepsTarget.coerceAtLeast(1_000),
                kcal = entries.sumOf { it.kcal },
                kcalTarget = prefs.nutritionKcalTarget,
                proteinG = entries.sumOf { it.proteinG }.roundToInt(),
                proteinTargetG = prefs.nutritionProteinTarget,
                waterEnabled = prefs.waterTrackerEnabled,
                waterMl = waterMl,
                themeMode = prefs.themeMode,
                dynamicColor = prefs.dynamicColor,
            )
        }

        private fun applySnapshot(
            context: Context,
            manager: AppWidgetManager,
            widgetId: Int,
            snapshot: StepsNutritionWidgetSnapshot,
        ) {
            val palette = resolveWidgetPalette(context, snapshot.themeMode, snapshot.dynamicColor)
            val views = RemoteViews(context.packageName, R.layout.widget_steps_nutrition)

            val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
            val ringSizePx = (54f * density).roundToInt().coerceIn(72, 220)

            val stepsBitmap = renderWidgetRingBitmap(
                fraction = snapshot.stepsFraction,
                centerLabel = snapshot.stepsPercentText,
                trackColor = palette.track,
                accentColor = palette.accent,
                textColor = palette.text,
                sizePx = ringSizePx,
            )
            val nutritionBitmap = renderWidgetRingBitmap(
                fraction = snapshot.kcalFraction,
                centerLabel = snapshot.kcalPercentText,
                trackColor = palette.track,
                accentColor = palette.accent,
                textColor = palette.text,
                sizePx = ringSizePx,
            )

            views.setImageViewBitmap(R.id.widget_sn_steps_ring, stepsBitmap)
            views.setImageViewBitmap(R.id.widget_sn_nutrition_ring, nutritionBitmap)

            val stepsValueText = snapshot.steps?.let(::formatIntSpaced) ?: "—"
            val stepsSubText = if (snapshot.steps == null) {
                "Health Connect"
            } else {
                "цель ${formatIntSpaced(snapshot.stepsTarget)}"
            }
            views.setTextViewText(R.id.widget_sn_steps_value, stepsValueText)
            views.setTextViewText(R.id.widget_sn_steps_sub, stepsSubText)

            val kcalValueText = "${formatIntSpaced(snapshot.kcal)} ккал"
            val nutritionSubText = buildNutritionSubtitle(snapshot)
            views.setTextViewText(R.id.widget_sn_nutrition_value, kcalValueText)
            views.setTextViewText(R.id.widget_sn_nutrition_sub, nutritionSubText)

            views.setTextColor(R.id.widget_sn_steps_title, palette.muted)
            views.setTextColor(R.id.widget_sn_steps_value, palette.text)
            views.setTextColor(R.id.widget_sn_steps_sub, palette.muted)
            views.setTextColor(R.id.widget_sn_nutrition_title, palette.muted)
            views.setTextColor(R.id.widget_sn_nutrition_value, palette.text)
            views.setTextColor(R.id.widget_sn_nutrition_sub, palette.muted)
            views.setInt(R.id.widget_sn_divider, "setBackgroundColor", palette.divider)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                views.setColorStateList(
                    R.id.widget_sn_root,
                    "setBackgroundTintList",
                    ColorStateList.valueOf(palette.background),
                )
            }

            views.setOnClickPendingIntent(R.id.widget_sn_steps_col, openTodayIntent(context))
            views.setOnClickPendingIntent(R.id.widget_sn_nutrition_col, openNutritionIntent(context))
            views.setOnClickPendingIntent(R.id.widget_sn_root, openTodayIntent(context))

            manager.updateAppWidget(widgetId, views)
        }

        private fun openTodayIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            return PendingIntent.getActivity(
                context,
                10,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun openNutritionIntent(context: Context): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(MainActivity.EXTRA_OPEN_NUTRITION, true)
            }
            return PendingIntent.getActivity(
                context,
                11,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}

internal fun buildNutritionSubtitle(snapshot: StepsNutritionWidgetSnapshot): String {
    val proteinPart = if (snapshot.proteinTargetG > 0) {
        "Б ${snapshot.proteinG}/${snapshot.proteinTargetG} г"
    } else {
        "Б ${snapshot.proteinG} г"
    }
    return if (snapshot.waterEnabled && snapshot.waterMl > 0) {
        val liters = String.format(java.util.Locale.forLanguageTag("ru-RU"), "%.1f", snapshot.waterMl / 1000.0)
        "$proteinPart · $liters л"
    } else {
        proteinPart
    }
}

internal fun formatIntSpaced(value: Int): String {
    val s = value.coerceAtLeast(0).toString()
    if (s.length <= 3) return s
    return buildString {
        s.forEachIndexed { idx, ch ->
            if (idx > 0 && (s.length - idx) % 3 == 0) append(' ')
            append(ch)
        }
    }
}

/** Рисует круглое кольцо прогресса с подписью процентов в центре для RemoteViews. */
internal fun renderWidgetRingBitmap(
    fraction: Float,
    centerLabel: String,
    @ColorInt trackColor: Int,
    @ColorInt accentColor: Int,
    @ColorInt textColor: Int,
    sizePx: Int = 144,
): Bitmap {
    val clampedSize = sizePx.coerceIn(48, 320)
    val bitmap = Bitmap.createBitmap(clampedSize, clampedSize, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val stroke = clampedSize * 0.115f
    val pad = stroke / 2f + 2f
    val rect = RectF(pad, pad, clampedSize - pad, clampedSize - pad)

    val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        color = trackColor
    }
    canvas.drawArc(rect, 0f, 360f, false, trackPaint)

    val sweep = fraction.coerceIn(0f, 1f) * 360f
    if (sweep > 0.5f) {
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            strokeCap = Paint.Cap.ROUND
            color = accentColor
        }
        canvas.drawArc(rect, -90f, sweep, false, accentPaint)
    }

    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = textColor
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = when {
            centerLabel.length >= 4 -> clampedSize * 0.22f
            else -> clampedSize * 0.26f
        }
    }
    val fm = textPaint.fontMetrics
    val baseline = clampedSize / 2f - (fm.ascent + fm.descent) / 2f
    canvas.drawText(centerLabel, clampedSize / 2f, baseline, textPaint)
    return bitmap
}
