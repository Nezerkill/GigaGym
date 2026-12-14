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

    fun saveFromUri(uri: Uri): String? {
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        return runCatching {
            val stream = context.contentResolver.openInputStream(uri) ?: return null
            stream.use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target.absolutePath
        }.onFailure { runCatching { target.delete() } }.getOrNull()
    }

    fun saveFromFile(file: File): String? {
        val target = File(dir, "${UUID.randomUUID()}.jpg")
        return runCatching {
            file.inputStream().use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
            target.absolutePath
        }.onFailure { runCatching { target.delete() } }.getOrNull()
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