package ru.gigagym.app.data.nutrition

import android.content.Context

/**
 * Ключ Gemini API хранится отдельно от настроек и JSON-бэкапа: это секрет,
 * он не должен попадать в экспорт. Данные остаются на устройстве.
 */
class GeminiKeyStore(context: Context) {

    private val prefs = context.getSharedPreferences("gigagym_secrets", Context.MODE_PRIVATE)

    val key: String get() = prefs.getString(KEY, "").orEmpty()

    val hasKey: Boolean get() = key.isNotBlank()

    fun set(value: String) {
        prefs.edit().putString(KEY, value.trim()).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private companion object {
        const val KEY = "gemini_api_key"
    }
}
