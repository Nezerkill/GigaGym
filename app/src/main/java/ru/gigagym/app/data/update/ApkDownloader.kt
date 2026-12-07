package ru.gigagym.app.data.update

import java.io.File

/**
 * Загружает APK релиза в [destination] и сообщает прогресс через [onProgress].
 * Реализация — Task 5; здесь объявлен только контракт.
 */
interface ApkDownloader {
    suspend fun download(
        release: ReleaseInfo,
        destination: File,
        onProgress: (bytes: Long, totalBytes: Long?) -> Unit,
    )
}
