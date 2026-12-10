package com.jarvis.autonomous.live

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * 1.37.0 (YouTube Live v1) + 1.53.0 (multistream) — the stream
 * key vault (YouTube + Facebook + Instagram).
 *
 * The stream key is a secret: anyone holding it can go live on
 * the user's channel/page. It lives ONLY in
 * EncryptedSharedPreferences (MasterKey AES256_GCM) — the same
 * pattern as AgentSecrets (AgentPlanStore.kt). There is
 * deliberately NO fallback to plain SharedPreferences: if the
 * encrypted store cannot be created, the exception propagates
 * and the failure is loud, never a silent plain-text save.
 *
 * Rules (do not weaken):
 * - A key is entered ONCE by the user in the Live tab settings.
 * - A key is NEVER logged, printed, spoken, put in a chat
 *   message, a diagnostic, a file, or a repo.
 * - [get]/[getFor] return the raw key ONLY to
 *   [LiveStreamService], which holds it in memory for the stream
 *   only. Callers that only need to know whether a key exists
 *   must use [has]/[hasFor].
 * - A blank value CLEARS the stored key instead of saving an
 *   empty one.
 * - The Instagram key is PER-SESSION (SL-14): fetched fresh
 *   from Live Producer before each live and discarded after
 *   (Clear in the Live tab). YouTube/Facebook keys are
 *   persistent and stay until the user clears them.
 */
object LiveStreamKeyStore {
    private const val FILE_NAME = "jarvis_live_secrets"
    private const val KEY_YOUTUBE_STREAM_KEY = "youtube_stream_key"
    private const val KEY_FACEBOOK_STREAM_KEY = "facebook_stream_key"
    private const val KEY_INSTAGRAM_STREAM_KEY = "instagram_stream_key"

    private fun keyName(dest: LiveDestination): String = when (dest) {
        LiveDestination.YOUTUBE -> KEY_YOUTUBE_STREAM_KEY
        LiveDestination.FACEBOOK -> KEY_FACEBOOK_STREAM_KEY
        LiveDestination.INSTAGRAM -> KEY_INSTAGRAM_STREAM_KEY
    }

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

    fun hasFor(context: Context, dest: LiveDestination): Boolean =
        getFor(context, dest).isNotBlank()

    /** Raw key for the stream only. Never log or display the result. */
    fun get(context: Context): String {
        return runCatching { prefs(context).getString(KEY_YOUTUBE_STREAM_KEY, "") ?: "" }
            .getOrDefault("")
    }

    /** Raw key for [dest], for the stream only. Never log or
     *  display the result. */
    fun getFor(context: Context, dest: LiveDestination): String {
        return runCatching { prefs(context).getString(keyName(dest), "") ?: "" }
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

    /** Persists ONLY when called (Save button tap). A blank value
     *  clears the stored key instead of saving an empty one. */
    fun putFor(context: Context, dest: LiveDestination, value: String) {
        val p = prefs(context)
        if (value.isBlank()) {
            p.edit().remove(keyName(dest)).apply()
        } else {
            p.edit().putString(keyName(dest), value.trim()).apply()
        }
    }

    fun clear(context: Context) {
        runCatching { prefs(context).edit().remove(KEY_YOUTUBE_STREAM_KEY).apply() }
    }

    fun clearFor(context: Context, dest: LiveDestination) {
        runCatching { prefs(context).edit().remove(keyName(dest)).apply() }
    }
}
