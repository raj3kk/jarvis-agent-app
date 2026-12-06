package com.jarvis.autonomous.browser

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent

/**
 * 1.33.1: open a Google sign-in URL in the SYSTEM browser.
 *
 * Google blocks sign-in inside an embedded WebView
 * (disallowed_useragent), so a sign-in URL must never be
 * loaded in the DWebView. Chrome Custom Tabs first (the
 * user stays in a browser sheet with a way back), plain
 * ACTION_VIEW via [BrowserUrlOpener] as fallback. No WebView
 * User-Agent spoofing anywhere — Google detects and blocks
 * it, and it violates Google policy.
 *
 * Never throws; false when nothing could open the URL (or
 * when the URL is not a Google sign-in URL at all — callers
 * check [GoogleSignInGuard] first, this is the defensive
 * second check).
 */
object GoogleSignInOpener {
    private const val TAG = "GoogleSignInOpener"

    /** Which system-browser path an open takes. */
    enum class OpenMode { CUSTOM_TABS, ACTION_VIEW }

    /**
     * Pure routing decision (unit-tested): Custom Tabs when a
     * provider package exists, ACTION_VIEW otherwise. The
     * actual Custom Tabs launch is Android-only and covered
     * by PR CI + phone checks.
     */
    fun resolveMode(customTabsPackage: String?): OpenMode =
        if (customTabsPackage.isNullOrBlank()) OpenMode.ACTION_VIEW else OpenMode.CUSTOM_TABS

    fun openGoogleSignIn(context: Context, rawUrl: String): Boolean {
        val url = rawUrl.trim()
        if (url.isEmpty()) return false
        if (!GoogleSignInGuard.isGoogleSignInUrl(url)) {
            Log.w(TAG, "Not a Google sign-in URL, not opening: $url")
            return false
        }
        val customTabsPackage = runCatching {
            CustomTabsClient.getPackageName(context, null)
        }.getOrNull()
        if (resolveMode(customTabsPackage) == OpenMode.CUSTOM_TABS) {
            val opened = runCatching {
                val customTabsIntent = CustomTabsIntent.Builder().build()
                customTabsIntent.intent.setPackage(customTabsPackage)
                customTabsIntent.intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                customTabsIntent.launchUrl(context, Uri.parse(url))
                true
            }.getOrElse { e ->
                Log.w(TAG, "Custom Tabs failed, falling back to ACTION_VIEW: $url", e)
                false
            }
            if (opened) return true
        }
        return BrowserUrlOpener.openUrl(context, url)
    }
}
