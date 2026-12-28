package ru.gigagym.app.ui.workout

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import ru.gigagym.app.domain.format
import ru.gigagym.app.util.Dates
import ru.gigagym.app.util.Plurals
import ru.gigagym.app.util.plural
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs

/**
 * Экспорт карточки тренировки: подготовка временного PNG и Intent на IO-потоке,
 * запуск системного Share-диалога на Main-потоке, сохранение в галерею и текстовая сводка.
 */
object WorkoutShareExporter {

    private const val SHARE_DIR = "shares"
    private const val MAX_CACHED_FILES = 6

    internal fun writeSharePng(
        context: Context,
        bitmap: Bitmap,
        sessionId: Long,
        suffix: String = "",
    ): File {
        val dir = File(context.cacheDir, SHARE_DIR).apply { mkdirs() }
        pruneOldFiles(dir)
        val cleanSuffix = suffix.filter { it.isLetterOrDigit() || it == '_' }
        val fileName = buildString {
            append("gigagym_workout_")
            append(sessionId)
            if (cleanSuffix.isNotEmpty()) {
                append('_')
                append(cleanSuffix)
            }
            append('_')
            append(System.currentTimeMillis())
            append(".png")
        }
        val file = File(dir, fileName)
        FileOutputStream(file).use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                "Не удалось закодировать PNG карточки"
            }
        }
        return file
    }

    /**
     * Записывает PNG в кэш и собирает системный chooser Intent (безопасно вызывать на Dispatchers.IO).
     * Проставляет ClipData и FLAG_GRANT_READ_URI_PERMISSION как на внутреннем Intent, так и на chooser
     * для совместимости с Android 8–9 (API 26–28) и предпросмотра миниатюры на Android 10+.
     */
    internal fun prepareShareImageIntent(
        context: Context,
        bitmap: Bitmap,
        summary: SummaryData,
        options: ShareCardOptions,
    ): Intent {
        val file = writeSharePng(
            context = context,
            bitmap = bitmap,
            sessionId = summary.session.session.id,
            suffix = "${options.format.name.lowercase()}_${options.theme.name.lowercase()}",
        )
        val authority = "${context.packageName}.fileprovider"
        val uri = FileProvider.getUriForFile(context, authority, file)
        val clip = ClipData.newRawUri("GigaGym workout card", uri)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, buildShareText(summary))
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(intent, "Поделиться карточкой тренировки").apply {
            clipData = clip
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    /** Запускает подготовленный Intent строго на Main-потоке с перехватом ActivityNotFoundException. */
    fun launchChooser(context: Context, chooser: Intent): Result<Unit> = try {
        context.startActivity(chooser)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

    fun saveCardToGallery(
        context: Context,
        bitmap: Bitmap,
        sessionId: Long,
    ): Result<String> = try {
        val displayName = "GigaGym_${sessionId}_${System.currentTimeMillis()}.png"
        val message = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/GigaGym")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Не удалось создать файл в галерее")
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                        "Не удалось записать PNG в галерею"
                    }
                } ?: error("Не удалось открыть поток записи")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } catch (e: Throwable) {
                resolver.delete(uri, null, null)
                throw e
            }
            "Сохранено в галерею (Pictures/GigaGym)"
        } else {
            val picturesDir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "GigaGym")
                .apply { mkdirs() }
            val file = File(picturesDir, displayName)
            FileOutputStream(file).use { out ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    "Не удалось сохранить PNG"
                }
            }
            MediaScannerConnection.scanFile(
                context.applicationContext,
                arrayOf(file.absolutePath),
                arrayOf("image/png"),
                null,
            )
            "Сохранено в файлы приложения (Pictures/GigaGym)"
        }
        Result.success(message)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

    fun shareText(context: Context, summary: SummaryData): Result<Unit> = try {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, buildShareText(summary))
        }
        val chooser = Intent.createChooser(send, "Поделиться тренировкой").apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
        Result.success(Unit)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

    internal fun buildShareText(summary: SummaryData): String {
        val date = Instant.ofEpochMilli(summary.session.session.startedAt)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        val title = summary.session.session.title
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifBlank { "Тренировка" }
        return buildString {
            appendLine("GigaGym · ${Dates.full(date)}")
            appendLine(title)
            val headlineParts = buildList {
                add(summary.workingSets.plural(Plurals.sets))
                add(formatSummaryDuration(summary.durationMinutes))
                if (summary.hasVolume) add(formatTonnageKg(summary.volumeKg))
            }
            appendLine(headlineParts.joinToString(" · "))
            summary.comparison?.let { comp ->
                if (summary.hasVolume && comp.previousVolumeKg > 0.0) {
                    if (abs(comp.deltaVolumeKg) < 0.5) {
                        appendLine("К прошлой (${Dates.short(comp.date)}): объём без изменений")
                    } else {
                        val pct = formatDeltaPercentPart(comp.deltaPercent)
                        appendLine("К прошлой (${Dates.short(comp.date)}): ${formatSignedDeltaKg(comp.deltaVolumeKg)}$pct")
                    }
                } else if (comp.deltaWorkingSets != 0) {
                    val sign = if (comp.deltaWorkingSets > 0) "+" else "−"
                    appendLine("К прошлой (${Dates.short(comp.date)}): $sign${abs(comp.deltaWorkingSets).plural(Plurals.sets)}")
                }
            }
            if (summary.prDetails.isNotEmpty()) {
                appendLine()
                appendLine("Рекорды (${summary.prDetails.size}):")
                summary.prDetails.forEach { pr ->
                    appendLine("• ${pr.exerciseName}: ${pr.bestSetLabel} (+${pr.deltaKg.format()} кг e1RM)")
                }
            }
            if (summary.exercises.isNotEmpty()) {
                appendLine()
                summary.exercises.forEach { ex ->
                    appendLine("${ex.name}: ${ex.summary}")
                }
            }
        }.trimEnd()
    }

    private fun pruneOldFiles(dir: File) {
        val files = dir.listFiles()
            ?.sortedWith(compareByDescending<File> { it.lastModified() }.thenByDescending { it.name })
            .orEmpty()
        files.drop(MAX_CACHED_FILES - 1).forEach { runCatching { it.delete() } }
    }
}
