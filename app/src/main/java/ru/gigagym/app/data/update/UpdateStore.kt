package ru.gigagym.app.data.update

import android.content.Context
import androidx.core.content.edit
import kotlinx.serialization.json.Json

/**
 * Хранилище состояния обновлений: время последней проверки и последний
 * известный [ReleaseInfo]. Позволяет пережить смерть процесса приложения.
 */
interface UpdateStore {
    /** Время последней проверки в миллисекундах эпохи или 0, если проверок не было. */
    fun lastCheckMillis(): Long

    /** Сохраняет время последней проверки. */
    fun saveLastCheck(millis: Long)

    /** Последний известный релиз или null, если его нет. */
    fun cachedRelease(): ReleaseInfo?

    /** Сохраняет последний известный релиз. */
    fun saveRelease(release: ReleaseInfo)

    /** Удаляет закэшированный релиз, не трогая время проверки. */
    fun clearRelease()
}

/**
 * Хранилище на SharedPreferences: время проверки и JSON последнего релиза.
 * Битый JSON не роняет приложение — [cachedRelease] возвращает null.
 */
class SharedPreferencesUpdateStore(context: Context) : UpdateStore {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    override fun lastCheckMillis(): Long = prefs.getLong(KEY_LAST_CHECK, 0L)

    override fun saveLastCheck(millis: Long) {
        prefs.edit { putLong(KEY_LAST_CHECK, millis) }
    }

    override fun cachedRelease(): ReleaseInfo? {
        val raw = prefs.getString(KEY_RELEASE, null) ?: return null
        return runCatching { json.decodeFromString<ReleaseInfo>(raw) }.getOrNull()
    }

    override fun saveRelease(release: ReleaseInfo) {
        val encoded = json.encodeToString(ReleaseInfo.serializer(), release)
        prefs.edit { putString(KEY_RELEASE, encoded) }
    }

    override fun clearRelease() {
        prefs.edit { remove(KEY_RELEASE) }
    }

    companion object {
        private const val PREFS_NAME = "gigagym_update"
        private const val KEY_LAST_CHECK = "last_check_millis"
        private const val KEY_RELEASE = "cached_release"
    }
}
