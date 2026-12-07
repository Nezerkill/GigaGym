package ru.gigagym.app.data.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

/** Результат проверки скачанного APK. */
sealed interface ApkVerification {
    /** APK корректен и готов к установке. */
    data object Valid : ApkVerification

    /** APK не прошёл проверку; [message] уже готов к показу пользователю. */
    data class Invalid(val message: String) : ApkVerification
}

/**
 * Проверяет пакет, подпись и, если он есть, дайджест скачанного APK.
 * Установка разрешается только для того же приложения, более новой версии
 * и с той же подписью, что у установленного экземпляра.
 */
interface ApkVerifier {
    fun verify(file: File, release: ReleaseInfo): ApkVerification
}

/** Проверка APK через [PackageManager]: package name, versionCode, digest и подпись. */
class AndroidApkVerifier(private val context: Context) : ApkVerifier {

    override fun verify(file: File, release: ReleaseInfo): ApkVerification {
        if (!file.isFile) return invalid(APK_UNREADABLE_MESSAGE)
        return try {
            val packageManager = context.packageManager
            val flags = packageInfoFlags()
            val installed = packageManager.getPackageInfo(context.packageName, flags)
            val archive = packageManager.getPackageArchiveInfo(file.absolutePath, flags)
                ?: return invalid(APK_UNREADABLE_MESSAGE)

            if (archive.packageName != context.packageName) return invalid(FOREIGN_PACKAGE_MESSAGE)
            if (archive.versionCodeLong() <= installed.versionCodeLong()) {
                return invalid(NOT_NEWER_MESSAGE)
            }
            val expectedDigest = release.apkDigest
            if (expectedDigest != null && !isDigestMatch(expectedDigest, sha256Hex(file))) {
                return invalid(DIGEST_MISMATCH_MESSAGE)
            }
            val archiveSigners = signatures(archive)
            if (archiveSigners.isEmpty() || archiveSigners != signatures(installed)) {
                return invalid(SIGNATURE_MISMATCH_MESSAGE)
            }
            ApkVerification.Valid
        } catch (error: PackageManager.NameNotFoundException) {
            invalid(APK_UNREADABLE_MESSAGE)
        } catch (error: Exception) {
            invalid(APK_UNREADABLE_MESSAGE)
        }
    }

    private fun invalid(message: String) = ApkVerification.Invalid(message)

    private fun packageInfoFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    private fun PackageInfo.versionCodeLong(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()

    private fun signatures(info: PackageInfo): Set<String> {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners.orEmpty()
        } else {
            @Suppress("DEPRECATION")
            info.signatures.orEmpty()
        }
        return raw.map { signature -> sha256Hex(signature.toByteArray()) }.toSet()
    }

    private companion object {
        const val APK_UNREADABLE_MESSAGE = "Не удалось проверить APK"
        const val FOREIGN_PACKAGE_MESSAGE = "APK относится к другому приложению"
        const val NOT_NEWER_MESSAGE = "В APK версия не новее установленной"
        const val DIGEST_MISMATCH_MESSAGE = "Контрольная сумма APK не совпадает"
        const val SIGNATURE_MISMATCH_MESSAGE = "Подпись APK не совпадает с установленным приложением"
    }
}

/** Считает SHA-256 файла потоково, не загружая его целиком в память. */
internal fun sha256Hex(file: File): String = file.inputStream().use { input ->
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(8 * 1024)
    while (true) {
        val read = input.read(buffer)
        if (read < 0) break
        digest.update(buffer, 0, read)
    }
    digest.digest().toHex()
}

internal fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

/**
 * Сравнивает дайджест GitHub (`sha256:<hex>`) с фактическим. Пустой ожидаемый
 * дайджест пропускается; строка без префикса тоже принимается как hex.
 */
internal fun isDigestMatch(expected: String?, actual: String): Boolean {
    val raw = expected?.trim().orEmpty()
    if (raw.isEmpty()) return true
    val hex = if (raw.startsWith("sha256:", ignoreCase = true)) raw.substringAfter(':') else raw
    if (hex.isEmpty() || hex.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) return false
    return hex.equals(actual, ignoreCase = true)
}

private fun ByteArray.toHex(): String = buildString(size * 2) {
    for (byte in this@toHex) {
        val value = byte.toInt() and 0xff
        append(HEX_DIGITS[value ushr 4])
        append(HEX_DIGITS[value and 0x0f])
    }
}

private const val HEX_DIGITS = "0123456789abcdef"
