// tasktrek phone — защищённое хранилище токена сопряжения: Android Keystore + EncryptedSharedPreferences.
// Ключ AES256-GCM живёт в Keystore (не извлекается), в XML лежат только шифртексты.
package com.tasktrek.phone

import android.content.Context
import android.content.SharedPreferences
import java.security.KeyStore
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

object SecureStore {
    private var prefs: SharedPreferences? = null

    private const val PREF_NAME = "tasktrek_secure"

    /**
     * На некоторых устройствах (например TECNO/HiOS) связка «мастер-ключ в Keystore +
     * зашифрованный keyset в XML» портится: при чтении падает AEADBadTagException
     * (Signature/MAC verification failed). Это Shim: при любой ошибке удаляем
     * повреждённое хранилище и ключ, создаём заново; если и это не помогло —
     * фолбэк на обычные SharedPreferences, чтобы приложение не падало на старте.
     */
    private fun resetCorrupted(context: Context) {
        runCatching { context.deleteSharedPreferences(PREF_NAME) }
        runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            ks.aliases().toList().forEach { alias ->
                if (alias.contains("androidx_security", ignoreCase = true) ||
                    alias.contains("tasktrek", ignoreCase = true)
                ) ks.deleteEntry(alias)
            }
        }
    }

    fun init(context: Context) {
        if (prefs != null) return
        val name = PREF_NAME

        var secure: SharedPreferences? = null
        var lastError: Exception? = null
        for (attempt in 0 until 2) {
            try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                secure = EncryptedSharedPreferences.create(
                    context,
                    name,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
                break
            } catch (e: Exception) {
                lastError = e
                Log.w("SecureStore", "init attempt $attempt failed: ${e::class.simpleName}: ${e.message}")
                resetCorrupted(context)
            }
        }
        if (secure == null) {
            Log.e("SecureStore", "encrypted storage unavailable, using plain fallback", lastError)
            secure = context.getSharedPreferences("${name}_plain", Context.MODE_PRIVATE)
        }
        prefs = secure

        // Миграция со старого открытого хранилища: переносим секрет и удаляем его оттуда.
        val old = context.getSharedPreferences("tasktrek", Context.MODE_PRIVATE)
        val migrated = old.getString("token", null)?.takeIf { it.isNotBlank() }
        if (!migrated.isNullOrBlank() && secure.getString("token", null).isNullOrBlank()) {
            secure.edit().putString("token", migrated).commit()
        }
        val oldUrl = old.getString("pc_url", null)?.takeIf { it.isNotBlank() }
        if (!oldUrl.isNullOrBlank() && secure.getString("pc_url", null).isNullOrBlank()) {
            secure.edit().putString("pc_url", oldUrl).commit()
        }
        old.edit().remove("token").commit()
    }

    fun url(): String? = prefs?.getString("pc_url", null)
    fun token(): String? = prefs?.getString("token", null)
    fun session(): String? = prefs?.getString("session", null)

    fun save(url: String? = null, token: String? = null, session: String? = null) {
        val editor = prefs?.edit() ?: return
        url?.let { editor.putString("pc_url", it) }
        token?.let { editor.putString("token", it) }
        session?.let { editor.putString("session", it) }
        editor.apply()
    }
}
