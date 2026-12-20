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
 *
 * 2.3.7 L3: har sawal profile ke saath — login jar aur guest jar
 * alag. Guest ka session-check login jar me padhna (purana
 * default) guest ko login dikha sakta tha; ab caller profile
 * deta hai, bina diye login (purane caller wahi). Profile fail
 * chup nahi — [sachLine] UI ko wahi bolegi.
 */
object JarvisCookieLogin {

    /** Profile-jar sach: aakhri jar haalat. Value kabhi bahar nahi. */
    @Volatile var profileJarSach: String = ""
        private set

    @Volatile private var multiProfileSupported: Boolean? = null

    /** Aakhri jar jaanch fail hui thi — sachLine wahi bolegi,
     * purani supported haalat se jhootha daava nahi. */
    @Volatile private var jarJaanchFail: Boolean = false

    /**
     * 2.4.3 L2 fail-closed: jar pakka na mile to null —
     * default jar par chupke kabhi nahi. Guest +
     * (exception | multi-na-ho | galat naam) = null;
     * login + exception (multi pakka nahi) = null;
     * login + multi sach me nahi = default jar (ek jar
     * sach, line kayam). Faisla Profile243.jarChale.
     */
    fun cookieManagerFor(
        profile: String = EkStrip236.LOGIN_PROFILE
    ): CookieManager? {
        if (!EkStrip236.validProfile(profile)) {
            jarJaanchFail = true
            profileJarSach = "galat profile naam '$profile' — " +
                "jar band (jaanch-fail, default jar nahi chhua)"
            return null
        }
        return try {
            val supported = androidx.webkit.WebViewFeature
                .isFeatureSupported(
                    androidx.webkit.WebViewFeature.MULTI_PROFILE)
            multiProfileSupported = supported
            if (!com.jarvis.autonomous.agent.Profile243
                    .jarChale(profile, supported)) {
                jarJaanchFail = true
                profileJarSach = "multi-profile nahi — guest jar " +
                    "band (jaanch-fail, default/login jar nahi " +
                    "chhua; guest alag nahi rahega)"
                null
            } else if (supported) {
                jarJaanchFail = false
                profileJarSach = "profile=$profile jar"
                androidx.webkit.ProfileStore.getInstance()
                    .getOrCreateProfile(profile).cookieManager
            } else {
                // Sirf login + multi sach me nahi: ek hi jar.
                jarJaanchFail = false
                profileJarSach =
                    "multi-profile nahi — default jar (guest alag nahi rahega)"
                CookieManager.getInstance()
            }
        } catch (e: Exception) {
            // Jaanch fail: multi pakka nahi, dono band.
            jarJaanchFail = true
            profileJarSach = "profile=$profile jar jaanch-fail " +
                "(${e.javaClass.simpleName}) — jar band, " +
                "default jar nahi chhua (partial sach)"
            null
        }
    }

    /**
     * UI sach line (profile-fail partial ka jawab): multi-
     * profile na ho to guest alag NAHI hai, line wahi bolegi.
     * Jar abhi chhua hi na ho to daava nahi — pehle jar lo.
     */
    fun sachLine(): String {
        if (jarJaanchFail) return profileJarSach
        val supported = multiProfileSupported
            ?: return "Profile jar abhi check nahi hua bhai."
        return EkStrip236.profileFailSachLine(
            EkStrip236.GUEST_PROFILE,
            if (supported) EkStrip236.GUEST_PROFILE else "default",
            supported)
    }

    fun flush(profile: String = EkStrip236.LOGIN_PROFILE) {
        // Jar band (null) = no-op, default jar flush nahi.
        runCatching { cookieManagerFor(profile)?.flush() }
    }

    /** Dono jar flush — guest cookie bhi disk par pakki,
     * sirf login flush se guest session kill par ud sakta tha. */
    fun flushAll() {
        flush(EkStrip236.LOGIN_PROFILE)
        flush(EkStrip236.GUEST_PROFILE)
    }

    private fun rawCookies(url: String, profile: String): String =
        // Jar band (null) = khaali, dusre jar se padhna nahi.
        runCatching { cookieManagerFor(profile)?.getCookie(url) ?: "" }
            .getOrDefault("")

    /**
     * True when the URL has session cookies IN [profile]'s jar.
     * With no [names], any non-empty cookie string counts; with
     * names, ALL of them must be present (`name=` boundary).
     * Guest jar me login cookie kabhi nahi padhi jayegi —
     * profile hi suraksha hai.
     */
    fun hasSessionCookiesFor(
        profile: String, url: String, vararg names: String
    ): Boolean {
        if (!EkStrip236.validProfile(profile)) return false
        val raw = rawCookies(url, profile)
        if (raw.isBlank()) return false
        if (names.isEmpty()) return true
        val lower = raw.lowercase()
        return names.all { lower.contains("${it.lowercase()}=") }
    }

    /** Login jar wala purana sawal (caller bina profile ke). */
    fun hasSessionCookies(url: String, vararg names: String): Boolean =
        hasSessionCookiesFor(EkStrip236.LOGIN_PROFILE, url, *names)

    /** Login-state boolean for a URL (same contract). */
    fun loginState(url: String, vararg names: String): Boolean =
        hasSessionCookies(url, *names)

    /**
     * 1.36.2 (F5e) — how many cookies [profile]'s jar holds for
     * [url]. COUNT only — names/values never returned/logged/shown.
     */
    fun cookieCountFor(profile: String, url: String): Int =
        if (!EkStrip236.validProfile(profile)) 0
        else BrowserSignInPolicy.cookieCount(rawCookies(url, profile))

    fun cookieCount(url: String): Int =
        cookieCountFor(EkStrip236.LOGIN_PROFILE, url)

    /**
     * 1.36.2 (F5e) — expire every cookie for [url]'s host IN
     * [profile]'s jar: "Clear site cookies" escape hatch.
     * Galat profile par kuch nahi (0) — dusre jar ka login
     * galti se logout nahi hoga. Names only read; values never
     * returned/logged/shown. Path-scoped cookies outside "/"
     * may survive — a limit, not a silent pass.
     */
    fun clearSiteCookiesFor(profile: String, url: String): Int {
        if (!EkStrip236.validProfile(profile)) return 0
        val names = BrowserSignInPolicy.cookieNames(
            rawCookies(url, profile))
        if (names.isEmpty()) return 0
        // Jar band (null) = 0, default jar ke cookie nahi mitege.
        val cm = cookieManagerFor(profile) ?: return 0
        for (name in names) {
            runCatching {
                cm.setCookie(url, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
            }
        }
        flush(profile)
        return names.size
    }

    fun clearSiteCookies(url: String): Int =
        clearSiteCookiesFor(EkStrip236.LOGIN_PROFILE, url)
}
