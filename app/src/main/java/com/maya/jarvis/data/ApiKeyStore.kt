package com.maya.jarvis.data

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

data class StoredApiKey(val slot: Int, val label: String, val value: String)

class ApiKeyStore(context: Context) {
    private val preferences = EncryptedSharedPreferences.create(
        context,
        "gemini_keys",
        MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    @Synchronized
    fun keys(): List<StoredApiKey> = (0 until MAX_KEYS).mapNotNull { index ->
        val value = preferences.getString(keyName(index), null)?.takeIf(String::isNotBlank)
            ?: return@mapNotNull null
        StoredApiKey(
            index,
            preferences.getString(labelName(index), "Key ${index + 1}") ?: "Key ${index + 1}",
            value
        )
    }

    @Synchronized
    fun add(label: String, value: String): Boolean {
        val normalized = value.trim()
        if (normalized.isEmpty() || keys().size >= MAX_KEYS) return false
        val slot = (0 until MAX_KEYS).firstOrNull { preferences.getString(keyName(it), null).isNullOrBlank() }
            ?: return false
        preferences.edit().putString(keyName(slot), normalized)
            .putString(labelName(slot), label.trim().ifBlank { "Key ${slot + 1}" }).apply()
        return true
    }

    @Synchronized
    fun update(index: Int, label: String, value: String): Boolean {
        if (index !in 0 until MAX_KEYS || preferences.getString(keyName(index), null).isNullOrBlank()) return false
        val editor = preferences.edit()
        if (value.isNotBlank()) editor.putString(keyName(index), value.trim())
        editor
            .putString(labelName(index), label.trim().ifBlank { "Key ${index + 1}" }).apply()
        return true
    }

    @Synchronized
    fun delete(index: Int) {
        if (index !in 0 until MAX_KEYS) return
        preferences.edit().remove(keyName(index)).remove(labelName(index)).apply()
    }

    private fun keyName(index: Int) = "key_$index"
    private fun labelName(index: Int) = "label_$index"

    companion object {
        const val MAX_KEYS = 4
    }
}
