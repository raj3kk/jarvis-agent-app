package com.jarvis.autonomous.browser

import android.webkit.CookieManager

/**
 * 1.15.0-PRO (redesign R0) — cookie-based login truth, adapted from
 * WhopClip `LoginActivity` + `SessionManager` (login = known session
 * cookies present) and AutoClip's privacy boundary.
 *
 * Privacy boundary (AutoClip rule, kept): this object answers ONLY in
 * booleans — "is the session alive for this URL". Full cookie values
 * NEVER leave the WebView store and are never sent to the hub/server;
 * the server only ever learns a login-state boolean. Cookie names come
 * from the job (per-site, caller-supplied) — NO service-specific
 * cookie-name lists are hardcoded here (Whop/IG lists were NOT copied).
 */
object JarvisCookieLogin {

    /** Persist the WebView cookie store to disk now (not on next flush). */
    fun flush() {
        runCatching { CookieManager.getInstance().flush() }
    }

    private fun rawCookies(url: String): String =
        runCatching { CookieManager.getInstance().getCookie(url) ?: "" }.getOrDefault("")

    /**
     * True when the URL has session cookies. With no [names], any
     * non-empty cookie string counts; with names, ALL of them must be
     * present (matched as `name=` so `session` does not match
     * `session_id`'s prefix — the `=` pins the name boundary).
     */
    fun hasSessionCookies(url: String, vararg names: String): Boolean {
        val raw = rawCookies(url)
        if (raw.isBlank()) return false
        if (names.isEmpty()) return true
        val lower = raw.lowercase()
        return names.all { lower.contains("${it.lowercase()}=") }
    }

    /** Login-state boolean for a URL (same contract as [hasSessionCookies]). */
    fun loginState(url: String, vararg names: String): Boolean =
        hasSessionCookies(url, *names)

    /**
     * 1.36.2 (F5e) — how many cookies the store holds for [url].
     * COUNT only — names and values are never returned, logged, or
     * shown. Used by the Cookies dialog's read-only count line.
     */
    fun cookieCount(url: String): Int =
        BrowserSignInPolicy.cookieCount(rawCookies(url))

    /**
     * 1.36.2 (F5e) — expire every cookie for [url]'s host: the
     * "Clear site cookies" escape hatch when a login is stuck on a
     * stale cookie. Names only are read (via [BrowserSignInPolicy]);
     * values are never returned, logged, or shown. Returns how many
     * names were expired. Path-scoped cookies outside "/" may
     * survive — a limit, not a silent pass.
     */
    fun clearSiteCookies(url: String): Int {
        val names = BrowserSignInPolicy.cookieNames(rawCookies(url))
        if (names.isEmpty()) return 0
        val cm = CookieManager.getInstance()
        for (name in names) {
            runCatching {
                cm.setCookie(url, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
            }
        }
        flush()
        return names.size
    }
}
