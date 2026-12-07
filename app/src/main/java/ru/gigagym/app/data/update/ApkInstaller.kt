package ru.gigagym.app.data.update

import java.io.File

/** Результат запуска системного установщика APK. */
sealed interface InstallLaunch {
    /** Установщик запущен. */
    data object Started : InstallLaunch

    /** Пользователю нужно разрешить установку из этого источника. */
    data object PermissionRequired : InstallLaunch

    /** Установку не удалось запустить; [message] готов к показу пользователю. */
    data class Failed(val message: String) : InstallLaunch
}

/**
 * Запускает системную установку APK и открывает страницу релиза.
 * Реализация — Task 6; здесь объявлен только контракт.
 */
interface ApkInstaller {
    fun install(file: File): InstallLaunch

    fun openReleasePage(url: String): Boolean
}
