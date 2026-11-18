package com.bit.data

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Hardware-backed encrypted API key storage using Android KeyStore + AES-256-GCM.
 *
 * Guarantees:
 * - Keys are never written as plaintext JSON in database configs.
 * - Keys are excluded from auto-backups.
 * - Keys are never exposed in logcat, crash traces, or tool output.
 * - Displayed keys are masked (e.g. "sk-…abcd").
 */
object ProviderKeyStore {
    private const val PREFS_FILE = "provider_secure_keys"

    @Volatile
    private var prefs: SharedPreferences? = null

    @VisibleForTesting
    var testMemoryStore: MutableMap<String, String>? = null

    fun getPrefs(context: Context): SharedPreferences {
        return prefs ?: synchronized(this) {
            prefs ?: try {
                buildEncryptedPrefs(context)
            } catch (e: Exception) {
                Log.e("ProviderKeyStore", "EncryptedSharedPreferences init failed, recreating", e)
                runCatching { context.deleteSharedPreferences(PREFS_FILE) }
                buildEncryptedPrefs(context)
            }.also { prefs = it }
        }
    }

    private fun buildEncryptedPrefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            PREFS_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun saveKey(context: Context, providerId: String, apiKey: String) {
        val testMap = testMemoryStore
        if (testMap != null) {
            val clean = apiKey.trim()
            if (clean.isBlank()) testMap.remove(providerId) else testMap[providerId] = clean
            return
        }
        val cleanKey = apiKey.trim()
        try {
            if (cleanKey.isBlank()) {
                removeKey(context, providerId)
            } else {
                getPrefs(context).edit().putString(providerId, cleanKey).apply()
            }
        } catch (e: Exception) {
            Log.e("ProviderKeyStore", "Failed to save secure key for $providerId", e)
        }
    }

    fun getKey(context: Context, providerId: String): String? {
        val testMap = testMemoryStore
        if (testMap != null) {
            return testMap[providerId]?.takeIf { it.isNotBlank() }
        }
        return try {
            getPrefs(context).getString(providerId, null)?.takeIf { it.isNotBlank() }
        } catch (e: Exception) {
            Log.e("ProviderKeyStore", "Failed to retrieve secure key for $providerId", e)
            null
        }
    }

    fun removeKey(context: Context, providerId: String) {
        val testMap = testMemoryStore
        if (testMap != null) {
            testMap.remove(providerId)
            return
        }
        try {
            getPrefs(context).edit().remove(providerId).apply()
        } catch (e: Exception) {
            Log.e("ProviderKeyStore", "Failed to remove secure key for $providerId", e)
        }
    }

    /**
     * Masks an API key for safe display in UI.
     * e.g., "sk-proj-1234567890abcdef" -> "sk-…cdef"
     * "abcd1234efgh" -> "abc…efgh"
     * "short" -> "••••••••"
     */
    fun maskKey(key: String?): String {
        if (key.isNullOrBlank()) return ""
        val trimmed = key.trim()
        if (trimmed.length <= 8) return "••••••••"
        val prefix = if (trimmed.startsWith("sk-", ignoreCase = true)) {
            trimmed.substring(0, 3)
        } else {
            trimmed.take(3)
        }
        val suffix = trimmed.takeLast(4)
        return "$prefix…$suffix"
    }
}
