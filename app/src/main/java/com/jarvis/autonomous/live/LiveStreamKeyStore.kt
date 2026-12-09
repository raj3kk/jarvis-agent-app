package com.jarvis.autonomous.live

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * 1.37.0 (YouTube Live v1) — the YouTube stream key vault.
 *
 * The stream key is a secret: anyone holding it can go live on
 * the user's channel. It lives ONLY in EncryptedSharedPreferences
 * (MasterKey AES256_GCM) — the same pattern as AgentSecrets
 * (AgentPlanStore.kt). There is deliberately NO fallback to plain
 * SharedPreferences: if the encrypted store cannot be created,
 * the exception propagates and the failure is loud, never a
 * silent plain-text save.
 *
 * Rules (do not weaken):
 * - The key is entered ONCE by the user in the Live tab settings.
 * - The key is NEVER logged, printed, spoken, put in a chat
 *   message, a diagnostic, a file, or a repo.
 * - [get] returns the raw key ONLY to [LiveStreamService], which
 *   holds it in memory for the stream only. Callers that only
 *   need to know whether a key exists must use [has].
 * - A blank value CLEARS the stored key instead of saving an
 *   empty one.
 */
object LiveStreamKeyStore {
    private const val FILE_NAME = "jarvis_live_secrets"
    private const val KEY_YOUTUBE_STREAM_KEY = "youtube_stream_key"

    private fun prefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun has(context: Context): Boolean = get(context).isNotBlank()

    /** Raw key for the stream only. Never log or display the result. */
    fun get(context: Context): String {
        return runCatching { prefs(context).getString(KEY_YOUTUBE_STREAM_KEY, "") ?: "" }
            .getOrDefault("")
    }

    /** Persists ONLY when called (Save button tap). A blank value
     *  clears the stored key instead of saving an empty one. */
    fun put(context: Context, value: String) {
        val p = prefs(context)
        if (value.isBlank()) {
            p.edit().remove(KEY_YOUTUBE_STREAM_KEY).apply()
        } else {
            p.edit().putString(KEY_YOUTUBE_STREAM_KEY, value.trim()).apply()
        }
    }

    fun clear(context: Context) {
        runCatching { prefs(context).edit().remove(KEY_YOUTUBE_STREAM_KEY).apply() }
    }
}
