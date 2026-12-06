package com.jarvis.autonomous.browser

/**
 * 1.33.1: Google sign-in URL guard.
 *
 * Google blocks sign-in inside an embedded WebView
 * (disallowed_useragent — "This browser or app may not be
 * secure"). ONLY the Google sign-in host is intercepted;
 * google.com search, mail.google.com, drive.google.com and
 * everything else stay in the WebView.
 *
 * Pure Kotlin — ZERO Android imports — unit-tested in
 * GoogleSignInGuardTest.
 */
object GoogleSignInGuard {

    /**
     * True when [rawUrl] is a Google sign-in URL: host is
     * accounts.google.com or a subdomain of it,
     * case-insensitive. Malformed / empty / scheme-less URLs
     * are never sign-in URLs (callers normalize first via
     * browserTargetForInput, so a real URL always has a
     * scheme by the time it reaches here).
     */
    fun isGoogleSignInUrl(rawUrl: String): Boolean {
        val url = rawUrl.trim()
        if (url.isEmpty()) return false
        val host = runCatching { java.net.URI(url).host }.getOrNull()
            ?.lowercase() ?: return false
        return host == "accounts.google.com" || host.endsWith(".accounts.google.com")
    }
}
