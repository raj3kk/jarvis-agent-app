package com.jarvis.autonomous.automation

import android.content.Context
import android.webkit.WebView
import com.jarvis.autonomous.browser.AutoLoginDriver
import com.jarvis.autonomous.browser.AutoLoginRunner
import com.jarvis.autonomous.browser.JarvisCookieLogin

/**
 * 1.52.0 (Automation + Flow→post): the ONE place an
 * automation run asks "is the user logged in to this site?".
 *
 * The answer is the cookie truth ([JarvisCookieLogin]: session
 * cookies present = logged in). Full cookie values NEVER leave
 * the WebView store — this object returns booleans and outcome
 * names only (SL-7 / SL-8: never guess credentials, never log
 * in to a site the user did not name).
 *
 * Samajhdar P2 (D-Vault-1): the vault seam is connected.
 * [ensureSession] = sessionAlive → (no session) one vault
 * auto-login attempt for this exact site on the caller's tab
 * (per-site consent inside [AutoLoginRunner]) → re-check. A
 * missing session after that still fails honestly, and the
 * outcome name is recorded in the run record so "login nahi
 * hua" always says WHY (no credentials saved / auto-login off
 * / OTP / captcha / Google route).
 */
object AutomationSessionGate {

    /** True when the WebView cookie store holds a session for [url]. */
    fun sessionAlive(url: String): Boolean =
        runCatching { JarvisCookieLogin.hasSessionCookies(url) }.getOrDefault(false)

    /** [ensureSession] result: alive + why (safe to record). */
    data class EnsureResult(
        val alive: Boolean,
        /** "session" | AutoLoginDriver.Outcome name | "no-tab". */
        val outcome: String,
        val attemptedVaultLogin: Boolean
    )

    /**
     * Session check with the vault fallback. [webView] is the
     * automation's own (background) tab; when the caller truly
     * has no tab handle it passes null and the result says
     * "no-tab" — the seam is named, never faked as an attempt.
     * Credential values never pass through here.
     */
    suspend fun ensureSession(
        context: Context,
        webView: WebView?,
        url: String
    ): EnsureResult {
        if (sessionAlive(url)) {
            return EnsureResult(alive = true, outcome = "session", attemptedVaultLogin = false)
        }
        if (webView == null) {
            return EnsureResult(alive = false, outcome = "no-tab", attemptedVaultLogin = false)
        }
        val outcome = runCatching {
            AutoLoginRunner.attemptLogin(context, webView, url, loadFirst = true)
        }.getOrElse { AutoLoginDriver.Outcome.FAILED_FILL_ERROR }
        val alive = outcome == AutoLoginDriver.Outcome.SUCCESS ||
            outcome == AutoLoginDriver.Outcome.SKIPPED_HAS_SESSION ||
            sessionAlive(url)
        return EnsureResult(
            alive = alive,
            outcome = outcome.name,
            attemptedVaultLogin = true
        )
    }
}
