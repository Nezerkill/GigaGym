package ru.gigagym.app.data.update

import java.io.File

/** Результат проверки скачанного APK. */
sealed interface ApkVerification {
    /** APK корректен и готов к установке. */
    data object Valid : ApkVerification

    /** APK не прошёл проверку; [message] уже готов к показу пользователю. */
    data class Invalid(val message: String) : ApkVerification
}

/**
 * Проверяет пакет, подпись и, если он есть, дайджест скачанного APK.
 * Реализация — Task 6; здесь объявлен только контракт.
 */
interface ApkVerifier {
    fun verify(file: File, release: ReleaseInfo): ApkVerification
}
