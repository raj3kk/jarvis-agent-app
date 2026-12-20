package com.jarvis.autonomous.live

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** 2.3.6 L1: access token sirf encrypted store me. Value kabhi
 * log/show/bolna nahi; UI ko sirf has+email+expiry+scopes. */
object YouTubeTokenStore {
    private const val FILE_NAME = "jarvis_youtube_oauth"

    private fun prefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        return EncryptedSharedPreferences.create(
            context, FILE_NAME, masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    data class Meta(val has: Boolean, val email: String, val expiryMs: Long, val scopes: Set<String>, val metaPadhFail: Boolean = false)

    fun put(context: Context, token: String, expiryMs: Long, scopes: Set<String>, email: String) {
        if (token.isBlank()) return
        runCatching {
            prefs(context).edit()
                .putString("token", token)
                .putLong("expiry", expiryMs)
                .putString("scopes", scopes.joinToString(" "))
                .putString("email", email)
                .apply()
        }
    }

    /** Raw token sirf API call ke liye; expire ho to null. */
    fun getValid(context: Context, nowMs: Long = System.currentTimeMillis()): String? =
        runCatching {
            val p = prefs(context)
            val expiry = p.getLong("expiry", 0L)
            if (!YouTubeOAuthPolicy.isValid(expiry, nowMs)) null
            else p.getString("token", null)?.takeIf { it.isNotBlank() }
        }.getOrNull()

    fun meta(context: Context): Meta = runCatching {
        val p = prefs(context)
        Meta(
            has = !p.getString("token", null).isNullOrBlank(),
            email = p.getString("email", "") ?: "",
            expiryMs = p.getLong("expiry", 0L),
            scopes = (p.getString("scopes", "") ?: "").split(" ").filter { it.isNotBlank() }.toSet(),
        )
    }.getOrDefault(Meta(false, "", 0L, emptySet(), metaPadhFail = true))

    fun clear(context: Context) {
        runCatching { prefs(context).edit().clear().apply() }
    }
}
