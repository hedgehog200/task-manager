// tasktrek phone — защищённое хранилище配对-секрета: Android Keystore + EncryptedSharedPreferences.
// Ключ AES256-GCM живёт в Keystore (не извлекается), в XML лежат только шифртексты.
package com.tasktrek.phone

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

object SecureStore {
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        if (prefs != null) return
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        val secure = EncryptedSharedPreferences.create(
            context,
            "tasktrek_secure",
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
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
