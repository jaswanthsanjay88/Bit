package com.bit.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys

object ProxyPasswordStore {
    private const val PREF_FILE = "bit_proxy_secrets"
    private const val KEY_PASSWORD = "proxy_password"

    private fun getPrefs(context: Context): SharedPreferences {
        return try {
            val masterKeyAlias = MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC)
            EncryptedSharedPreferences.create(
                masterKeyAlias,
                PREF_FILE,
                context.applicationContext,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            Log.e("ProxyPasswordStore", "EncryptedSharedPreferences fallback", e)
            context.applicationContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)
        }
    }

    fun getPassword(context: Context): String =
        getPrefs(context).getString(KEY_PASSWORD, "") ?: ""

    fun savePassword(context: Context, password: String) {
        getPrefs(context).edit().apply {
            if (password.isBlank()) remove(KEY_PASSWORD) else putString(KEY_PASSWORD, password)
        }.apply()
    }

    fun clearPassword(context: Context) {
        getPrefs(context).edit().remove(KEY_PASSWORD).apply()
    }
}
