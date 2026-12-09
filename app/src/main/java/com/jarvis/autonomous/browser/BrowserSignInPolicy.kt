package com.jarvis.autonomous.browser

/**
 * 1.36.2 — pure browser sign-in policy (zero Android imports).
 *
 * The decision surface for the sign-in fixes, extracted into pure
 * functions so the local JVM harness can test them (the Android
 * paths — CookieManager, WebView, Custom Tabs — are proven by PR CI
 * + phone checks S1–S8 instead):
 *
 * - [isLoginPath] / [acceptLoginRedirect]: the F7 login-redirect
 *   acceptance for agent browse() + the F5c login-detection
 *   heuristic (report §6 F5/F7).
 * - [classifyNonHttpScheme] / [extractIntentFallbackUrl]: the F4
 *   scheme routing (intent://, jarvis://, other custom schemes).
 * - [cookieCount] / [cookieNames]: the F5e Cookies dialog (count
 *   only — values are never parsed out) + the clear-site-cookies
 *   name list.
 *
 * Cookie values NEVER pass through here: [cookieNames] returns
 * names only, [cookieCount] counts them. Nothing in this file
 * reads, logs, or returns a cookie value.
 */
object BrowserSignInPolicy {

    /** Path segments that mark a login page (lowercase, segment-exact). */
    private val LOGIN_SEGMENTS = setOf(
        "login", "signin", "sign-in", "auth", "signup", "sign-up", "register"
    )

    /**
     * True when [rawUrl]'s path has a login segment. Segment-exact
     * on purpose: "/login-success" is NOT a login page (it is the
     * landing AFTER a login), while "/login", "/accounts/login",
     * "/auth/callback" and "/oauth2/v2/auth" are.
     */
    fun isLoginPath(rawUrl: String): Boolean {
        val path = runCatching { java.net.URI(rawUrl.trim()).path }.getOrNull()
            ?: return false
        val segments = path.lowercase().split('/').filter { it.isNotBlank() }
        return segments.any { it in LOGIN_SEGMENTS }
    }

    /** True when both URLs have the same host (case-insensitive). */
    fun isSameHost(urlA: String, urlB: String): Boolean {
        val a = runCatching { java.net.URI(urlA.trim()).host }
            .getOrNull()?.lowercase().orEmpty()
        val b = runCatching { java.net.URI(urlB.trim()).host }
            .getOrNull()?.lowercase().orEmpty()
        return a.isNotBlank() && a == b
    }

    /**
     * F7 — accept a login redirect as the pending URL instead of
     * FAILED. True only when the final URL is same-host as the
     * request AND either side is a login path (the "same-site +
     * explicit login flag" variant from the report — the safer one).
     * A same-host redirect with no login flag is NOT accepted (the
     * old exact-URL gate still applies to it).
     */
    fun acceptLoginRedirect(requestUrl: String, finalUrl: String): Boolean {
        if (requestUrl.trim() == finalUrl.trim()) return false
        if (!isSameHost(requestUrl, finalUrl)) return false
        return isLoginPath(requestUrl) || isLoginPath(finalUrl)
    }

    /** Number of cookies in a CookieManager.getCookie() header string. */
    fun cookieCount(cookieHeader: String?): Int = cookieNames(cookieHeader).size

    /**
     * 1.36.17 — WhopClip sign-in UA (user order 2026-12-09):
     * WhopClip's browser strips the "; wv" token from the stock
     * WebView UA (LoginActivity.kt:79 / MainActivity.kt:188:
     * `userAgentString.replace("; wv", "")`) so the WebView looks
     * like stock mobile Chrome. Pure — the WebView call site in
     * [JarvisBrowserSetup.applyWhopClipMode] fetches the stock UA
     * via WebSettings.getDefaultUserAgent and applies this.
     * A UA with no "; wv" token is returned unchanged.
     */
    fun whopClipUserAgent(stockUa: String): String = stockUa.replace("; wv", "")

    /**
     * Cookie names from a getCookie() header ("a=1; b=2" -> ["a",
     * "b"]). Names only — values are never returned. A bare token
     * with no '=' is kept as-is (it still names a cookie to expire).
     */
    fun cookieNames(cookieHeader: String?): List<String> {
        if (cookieHeader.isNullOrBlank()) return emptyList()
        return cookieHeader.split(';')
            .map { it.trim().substringBefore('=').trim() }
            .filter { it.isNotBlank() }
    }

    /** Routing decision for a non-http(s) URL (F4). */
    sealed class NonHttpScheme {
        /** Keep blocked: tel:, mailto:, javascript:, data:, file:, … */
        object Blocked : NonHttpScheme()

        /** intent:// — launch via Intent.parseUri; fallbackUrl may be null. */
        data class IntentScheme(val fallbackUrl: String?) : NonHttpScheme()

        /** jarvis:// — our own deep link, route back into the app. */
        object AppDeepLink : NonHttpScheme()

        /** Any other custom scheme — try ACTION_VIEW (an installed app may own it). */
        object ExternalApp : NonHttpScheme()
    }

    /**
     * Classify a non-http(s) URL. Callers only pass non-http(s)
     * URLs here; http/https input returns [NonHttpScheme.Blocked]
     * defensively (never used).
     */
    fun classifyNonHttpScheme(rawUrl: String): NonHttpScheme {
        val scheme = runCatching { java.net.URI(rawUrl.trim()).scheme }
            .getOrNull()?.lowercase() ?: return NonHttpScheme.Blocked
        return when (scheme) {
            "http", "https" -> NonHttpScheme.Blocked
            "tel", "mailto", "javascript", "data", "file", "content",
            "about", "blob" -> NonHttpScheme.Blocked
            "intent" -> NonHttpScheme.IntentScheme(extractIntentFallbackUrl(rawUrl))
            "jarvis" -> NonHttpScheme.AppDeepLink
            else -> NonHttpScheme.ExternalApp
        }
    }

    /**
     * S.browser_fallback_url from an intent:// URI, URL-decoded;
     * null when absent, blank, or malformed. Pure string parsing —
     * no Intent involved.
     */
    fun extractIntentFallbackUrl(intentUri: String): String? {
        val marker = "S.browser_fallback_url="
        val start = intentUri.indexOf(marker)
        if (start < 0) return null
        val valueStart = start + marker.length
        val end = intentUri.indexOf(';', valueStart)
        val encoded = if (end < 0) intentUri.substring(valueStart)
        else intentUri.substring(valueStart, end)
        if (encoded.isBlank()) return null
        return runCatching {
            java.net.URLDecoder.decode(encoded, "UTF-8")
        }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
