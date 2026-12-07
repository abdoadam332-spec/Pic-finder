package com.smartgallery.finder.data

import android.content.Context
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class Prefs(private val ctx: Context) {
    private val sp = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    // The API key lives only in encrypted storage (Android Keystore-backed). It is never in the source code.
    private val secure by lazy {
        EncryptedSharedPreferences.create(
            ctx, "secure_prefs",
            MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    var selectedBuckets: Set<String>
        get() = sp.getStringSet("buckets", emptySet())!!.toSet()
        set(v) = sp.edit { putStringSet("buckets", v) }

    var onlineEnabled: Boolean
        get() = sp.getBoolean("online", false)
        set(v) = sp.edit { putBoolean("online", v) }

    var geminiModel: String
        get() = sp.getString("model", "gemini-2.5-flash") ?: "gemini-2.5-flash"
        set(v) = sp.edit { putString("model", v) }

    var apiKey: String
        get() = runCatching { secure.getString("gemini_key", "") }.getOrNull() ?: ""
        set(v) { runCatching { secure.edit().putString("gemini_key", v).apply() } }
}
