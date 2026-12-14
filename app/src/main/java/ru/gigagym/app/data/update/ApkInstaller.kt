package ru.gigagym.app.data.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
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

/** Запускает системную установку APK и открывает страницу релиза. */
interface ApkInstaller {
    fun install(file: File): InstallLaunch

    fun openReleasePage(url: String): Boolean
}

/**
 * Установка через системный установщик: приложение не ставит APK само.
 * Если установка из неизвестных источников запрещена, открываются настройки.
 */
class AndroidApkInstaller(private val context: Context) : ApkInstaller {

    override fun install(file: File): InstallLaunch {
        if (!file.isFile) return InstallLaunch.Failed("Файл обновления не найден")
        if (!context.packageManager.canRequestPackageInstalls()) {
            return requestInstallPermission()
        }
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrElse {
            return InstallLaunch.Failed("Не удалось подготовить файл к установке")
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            InstallLaunch.Started
        } catch (_: ActivityNotFoundException) {
            InstallLaunch.Failed("Не удалось запустить установщик")
        } catch (_: SecurityException) {
            InstallLaunch.Failed("Нет прав для запуска установщика")
        }
    }

    /** Открывает страницу релиза только для HTTPS-адресов GitHub. */
    override fun openReleasePage(url: String): Boolean {
        if (!isAllowedGitHubUrl(url)) return false
        val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    private fun requestInstallPermission(): InstallLaunch {
        val intent = Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            "package:${context.packageName}".toUri(),
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            InstallLaunch.PermissionRequired
        } catch (_: ActivityNotFoundException) {
            InstallLaunch.Failed("Не удалось открыть настройки установки")
        } catch (_: SecurityException) {
            InstallLaunch.Failed("Не удалось открыть настройки установки")
        }
    }

    private companion object {
        const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}
