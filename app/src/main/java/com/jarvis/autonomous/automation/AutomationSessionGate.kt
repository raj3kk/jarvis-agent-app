package com.jarvis.autonomous.automation

import com.jarvis.autonomous.browser.JarvisCookieLogin

/**
 * 1.52.0 (Automation + Flow→post): the ONE place an
 * automation run asks "is the user logged in to this site?".
 *
 * Today the answer is the cookie truth ([JarvisCookieLogin]:
 * session cookies present = logged in). Full cookie values
 * NEVER leave the WebView store — this object returns booleans
 * only, the same privacy boundary as the browser job engine's
 * session pre-check (SL-7 / SL-8: never guess credentials,
 * never log in to a site the user did not name).
 *
 * 1.51.0 VAULT SEAM (do not build a second vault here): the
 * credential vault + auto-login driver (1.51.0, vc 116,
 * parallel release, unmerged at this base) hooks up HERE —
 * when it lands, this gate gains the fallback "no session →
 * vault auto-login for this exact site (user's one-time
 * per-site consent) → re-check", in this one function, and
 * the engine branches below do not change. Until then a
 * missing session fails honestly ("Browser tab me login karo"),
 * exactly like the JobEngine pre-check.
 */
object AutomationSessionGate {

    /** True when the WebView cookie store holds a session for [url]. */
    fun sessionAlive(url: String): Boolean =
        runCatching { JarvisCookieLogin.hasSessionCookies(url) }.getOrDefault(false)
}
