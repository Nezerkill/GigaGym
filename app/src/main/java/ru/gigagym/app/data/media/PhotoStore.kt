package ru.gigagym.app.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.core.graphics.scale
import java.io.File
import java.io.InputStream
import java.util.UUID

/**
 * Фотографии лежат файлами в приватной папке приложения, в базе — только пути.
 * При сохранении крупные изображения сжимаются до 2048 px (JPEG 85%), чтобы
 * не раздувать локальное хранилище и JSON-бэкапы.
 */
class PhotoStore(private val context: Context) {

    private val dir: File
        get() = File(context.filesDir, "photos").apply { if (!exists()) mkdirs() }

    fun saveFromUri(uri: Uri): String? {
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        return runCatching {
            val stream = context.contentResolver.openInputStream(uri) ?: return null
            stream.use { input -> copyWithLimit(input, target) }
            recompressIfLarge(target)
            target.absolutePath
        }.onFailure { runCatching { target.delete() } }.getOrNull()
    }

    fun saveFromFile(file: File): String? {
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        return runCatching {
            file.inputStream().use { input -> copyWithLimit(input, target) }
            recompressIfLarge(target)
            target.absolutePath
        }.onFailure { runCatching { target.delete() } }.getOrNull()
    }

    private fun copyWithLimit(input: InputStream, target: File) {
        val buf = ByteArray(16 * 1024)
        var total = 0L
        target.outputStream().use { output ->
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > MAX_RAW_PHOTO_BYTES) {
                    throw IllegalArgumentException("Фото превышает лимит 32 МБ")
                }
                output.write(buf, 0, read)
            }
        }
    }

    private fun recompressIfLarge(target: File) {
        if (target.length() <= RECOMPRESS_THRESHOLD_BYTES) return
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(target.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return
        var sample = 1
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        while (largest / (sample * 2) >= MAX_PHOTO_SIDE_PX) {
            sample *= 2
        }
        val decoded = BitmapFactory.decodeFile(
            target.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return
        val bitmap = try {
            val scale = minOf(1f, MAX_PHOTO_SIDE_PX.toFloat() / maxOf(decoded.width, decoded.height))
            if (scale < 1f) {
                val scaled = decoded.scale(
                    width = (decoded.width * scale).toInt().coerceAtLeast(1),
                    height = (decoded.height * scale).toInt().coerceAtLeast(1),
                )
                if (scaled !== decoded) decoded.recycle()
                scaled
            } else {
                decoded
            }
        } catch (t: Throwable) {
            decoded.recycle()
            throw t
        }
        try {
            val tmp = File(dir, "${target.name}.tmp")
            tmp.outputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            if (tmp.length() in 1..target.length()) {
                tmp.renameTo(target)
            } else {
                tmp.delete()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private companion object {
        const val MAX_RAW_PHOTO_BYTES = 32L * 1024 * 1024
        const val RECOMPRESS_THRESHOLD_BYTES = 1_500_000L
        const val MAX_PHOTO_SIDE_PX = 2048
    }

    /** Восстанавливает фото из бэкапа (JSON хранит его в base64). */
    fun saveBytes(bytes: ByteArray): String? {
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        return runCatching {
            target.writeBytes(bytes)
            target.absolutePath
        }.onFailure { runCatching { target.delete() } }.getOrNull()
    }

    /**
     * Возвращает файл, только если он лежит внутри приватной папки фото.
     * Пути из импортированного бэкапа или базы не должны читать и удалять
     * произвольные файлы приложения.
     */
    fun safeFile(path: String?): File? {
        if (path.isNullOrBlank()) return null
        val root = runCatching { dir.canonicalFile }.getOrNull() ?: return null
        val file = runCatching { File(path).canonicalFile }.getOrNull() ?: return null
        return file.takeIf { it != root && it.startsWith(root) }
    }

    fun file(path: String?): File? = safeFile(path)?.takeIf { it.isFile }

    fun delete(path: String?) {
        val file = safeFile(path) ?: return
        runCatching { file.delete() }
    }

    /** Удаляет все сохранённые фото: вызывать только после сброса ссылающихся данных. */
    fun clearAll() {
        dir.listFiles()?.forEach { file -> runCatching { file.delete() } }
    }
}