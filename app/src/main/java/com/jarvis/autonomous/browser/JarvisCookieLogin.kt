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

    /** 2.3.6 profile-jar sach: tab "login" jar par hain, isliye
     * default profile login hai. MULTI_PROFILE na ho to default
     * jar + sach flag [profileJarSach]. Value kabhi bahar nahi. */
    @Volatile var profileJarSach: String = ""
        private set

    fun cookieManagerFor(profile: String = EkStrip236.LOGIN_PROFILE): CookieManager =
        runCatching {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(
                    androidx.webkit.WebViewFeature.MULTI_PROFILE)) {
                profileJarSach = "profile=$profile jar"
                androidx.webkit.ProfileStore.getInstance()
                    .getOrCreateProfile(profile).cookieManager
            } else {
                profileJarSach = "multi-profile nahi — default jar (guest alag nahi rahega)"
                CookieManager.getInstance()
            }
        }.getOrDefault(CookieManager.getInstance())

    fun flush(profile: String = EkStrip236.LOGIN_PROFILE) {
        runCatching { cookieManagerFor(profile).flush() }
    }

    private fun rawCookies(url: String, profile: String = EkStrip236.LOGIN_PROFILE): String =
        runCatching { cookieManagerFor(profile).getCookie(url) ?: "" }.getOrDefault("")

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
        val cm = cookieManagerFor() // login jar — clear asal logout karega, confirm gate caller par
        for (name in names) {
            runCatching {
                cm.setCookie(url, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
            }
        }
        flush()
        return names.size
    }
}
