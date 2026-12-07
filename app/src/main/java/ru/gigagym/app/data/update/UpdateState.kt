package ru.gigagym.app.data.update

import java.io.File
import kotlinx.coroutines.flow.StateFlow

/** Состояние проверки и установки обновления, которое показывает экран настроек. */
sealed interface UpdateState {
    /** Проверка ещё не выполнялась и кэша нет. */
    data object Idle : UpdateState

    /** Идёт проверка последнего релиза. */
    data object Checking : UpdateState

    /** Установленная версия актуальна; [checkedAtMillis] — время проверки. */
    data class UpToDate(val checkedAtMillis: Long) : UpdateState

    /** Доступен более новый релиз. */
    data class Available(val release: ReleaseInfo) : UpdateState

    /** APK скачивается; [totalBytes] может быть неизвестен. */
    data class Downloading(
        val release: ReleaseInfo,
        val bytes: Long,
        val totalBytes: Long?,
    ) : UpdateState

    /** APK скачан и проверен, можно запускать установку. */
    data class ReadyToInstall(val release: ReleaseInfo, val file: File) : UpdateState

    /** Проверка или загрузка завершились ошибкой; [retry] — что повторить. */
    data class Error(val message: String, val retry: RetryAction) : UpdateState
}

/** Действие, которое нужно повторить после ошибки. */
enum class RetryAction {
    /** Повторить проверку обновлений. */
    CHECK,

    /** Повторить загрузку APK. */
    DOWNLOAD,
}

/** Публичный интерфейс экрана обновлений. */
interface UpdateController {
    val state: StateFlow<UpdateState>

    /** Запускает проверку вручную, минуя ограничение частоты. */
    fun checkNow()

    /** Скачивает APK доступного релиза. */
    fun downloadUpdate()

    /** Отменяет текущую загрузку и возвращает состояние [UpdateState.Available]. */
    fun cancelDownload()

    /** Повторяет действие из последней ошибки. */
    fun retry()

    /** Запускает установку скачанного APK. */
    fun installNow(): InstallLaunch

    /** Открывает страницу релиза в браузере. */
    fun openReleasePage(): Boolean
}
