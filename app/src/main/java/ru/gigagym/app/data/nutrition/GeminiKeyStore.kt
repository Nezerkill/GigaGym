package ru.gigagym.app.data.nutrition

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Ключ Gemini API хранится отдельно от настроек и JSON-бэкапа: это секрет,
 * он не должен попадать в экспорт. На Android значение шифруется ключом из
 * Android Keystore (AES/GCM); если Keystore недоступен (например, в JVM-тестах),
 * используется обычное хранение в приватных prefs.
 */
class GeminiKeyStore(context: Context) {

    private val prefs = context.getSharedPreferences("gigagym_secrets", Context.MODE_PRIVATE)

    val key: String
        get() {
            val encrypted = prefs.getString(KEY_ENC, null)
            if (encrypted != null) {
                val decrypted = decrypt(encrypted)
                if (decrypted != null) return decrypted
            }
            val legacy = prefs.getString(KEY, "").orEmpty()
            if (legacy.isNotBlank()) {
                // Мигрируем ранее сохранённый открытый ключ в зашифрованный вид.
                encrypt(legacy)?.let { encoded ->
                    prefs.edit {
                        putString(KEY_ENC, encoded)
                        remove(KEY)
                    }
                }
            }
            return legacy
        }

    /** Лёгкая проверка наличия ключа без синхронного Keystore IPC на Main-потоке. */
    val hasKey: Boolean
        get() = !prefs.getString(KEY_ENC, null).isNullOrBlank() ||
            !prefs.getString(KEY, null).isNullOrBlank()

    fun set(value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            clear()
            return
        }
        val encoded = encrypt(trimmed)
        prefs.edit {
            if (encoded != null) {
                putString(KEY_ENC, encoded)
                remove(KEY)
            } else {
                putString(KEY, trimmed)
                remove(KEY_ENC)
            }
        }
    }

    fun clear() {
        prefs.edit {
            remove(KEY)
            remove(KEY_ENC)
        }
    }

    private fun getOrCreateKey(): SecretKey? = runCatching {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey) ?: run {
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            generator.generateKey()
        }
    }.getOrNull()

    private fun encrypt(plain: String): String? = runCatching {
        val secretKey = getOrCreateKey() ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        Base64.encodeToString(combined, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(encoded: String): String? = runCatching {
        val secretKey = getOrCreateKey() ?: return null
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        if (combined.size < 2) return null
        val ivLen = combined[0].toInt() and 0xFF
        if (ivLen <= 0 || combined.size <= 1 + ivLen) return null
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }.getOrNull()

    private companion object {
        const val KEY = "gemini_api_key"
        const val KEY_ENC = "gemini_api_key_enc"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "gigagym_gemini_api_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
