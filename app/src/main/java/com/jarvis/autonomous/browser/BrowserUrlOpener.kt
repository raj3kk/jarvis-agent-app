package com.jarvis.autonomous.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log

/**
 * 1.32.0 (BRW-2): the context-level URL opener.
 *
 * The exact ACTION_VIEW logic that used to live only in
 * [com.jarvis.autonomous.service.JarvisAccessibilityService.openUrlOrDeepLink]
 * (a pure intent — it never needed Accessibility, but every
 * caller reached it only through the service instance, so an
 * external open silently failed when the service was off).
 * The service method is now a wrapper over this. Callers that
 * need no Accessibility (OPEN_URL, browser-approval answers)
 * use this directly.
 */
object BrowserUrlOpener {
    private const val TAG = "BrowserUrlOpener"

    /**
     * Open [rawUrl] with a plain ACTION_VIEW intent (the user's
     * default browser / the app that handles the scheme).
     * Returns false for a non-http(s) scheme, a bad URL, or a
     * missing handler — never throws.
     */
    fun openUrl(context: Context, rawUrl: String): Boolean {
        val url = rawUrl.trim()
        if (url.isEmpty()) return false
        val uri = try {
            Uri.parse(url)
        } catch (e: Exception) {
            Log.w(TAG, "Bad URL: $url")
            return false
        }
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            Log.w(TAG, "Blocked non-http(s) scheme: $scheme")
            return false
        }
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed to open URL: $url", e)
            false
        }
    }
}
