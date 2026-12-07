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

/** Скачивает APK релиза через [HttpDownloadTransport]; политика HTTPS — на стороне транспорта. */
class HttpApkDownloader(private val transport: HttpDownloadTransport) : ApkDownloader {

    override suspend fun download(
        release: ReleaseInfo,
        destination: File,
        onProgress: (bytes: Long, totalBytes: Long?) -> Unit,
    ) {
        transport.download(
            url = release.apkUrl,
            destination = destination,
            maxBytes = MAX_APK_BYTES,
            onProgress = onProgress,
        )
    }

    private companion object {
        const val MAX_APK_BYTES = 200L * 1024 * 1024
    }
}
