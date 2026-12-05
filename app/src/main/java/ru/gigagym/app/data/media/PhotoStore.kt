package ru.gigagym.app.data.media

import android.content.Context
import android.net.Uri
import java.io.File
import java.util.UUID

/**
 * Фотографии лежат файлами в приватной папке приложения, в базе — только пути.
 */
class PhotoStore(private val context: Context) {

    private val dir: File
        get() = File(context.filesDir, "photos").apply { if (!exists()) mkdirs() }

    fun saveFromUri(uri: Uri): String? = runCatching {
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        target.absolutePath
    }.getOrNull()

    fun saveFromFile(file: File): String? = runCatching {
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        file.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
        target.absolutePath
    }.getOrNull()

    /** Восстанавливает фото из бэкапа (JSON хранит его в base64). */
    fun saveBytes(bytes: ByteArray): String? = runCatching {
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        target.writeBytes(bytes)
        target.absolutePath
    }.getOrNull()

    fun file(path: String?): File? {
        if (path.isNullOrBlank()) return null
        val file = File(path)
        return if (file.exists()) file else null
    }

    fun delete(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching { File(path).delete() }
    }

    fun newCameraFile(): File = File(dir, "camera_${System.currentTimeMillis()}.jpg")
}