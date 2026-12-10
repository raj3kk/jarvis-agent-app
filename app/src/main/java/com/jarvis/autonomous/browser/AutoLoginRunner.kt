package com.jarvis.autonomous.browser

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebView
import com.jarvis.autonomous.browser.AutoLoginDriver.Decision
import com.jarvis.autonomous.browser.CredentialVaultPolicy.LoginRoute
import com.jarvis.autonomous.data.CredentialVault
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 1.51.0 (P1-3) — the auto-login WebView driver (Android half).
 * Executes [AutoLoginDriver]'s decisions against a real WebView:
 * load the login page (agent path only — the foreground tab's page
 * is already loaded), fill + submit via
 * [CredentialVaultPolicy.buildFillScript], then poll the landing
 * until [AutoLoginDriver.afterLanding] returns a verdict.
 *
 * Hard rules (SL-3 / SL-4 / SL-7 / SL-15):
 * - The fill script (which contains the password) is NEVER
 *   logged, never put in a diagnostic, never passed to any
 *   tracer. Log lines here carry the host + outcome ONLY.
 * - The driver only ever fills the ONE site the user named, with
 *   the ONE record saved for it, and only when that site's
 *   auto-login consent is ON (see [AutoLoginDriver.decide]).
 * - OTP / captcha on the landing page stops the driver — the
 *   user finishes those steps.
 * - One attempt per page load; the foreground path attempts a
 *   host at most once per app session ([attemptedThisSession]).
 * - All WebView calls run on the main thread (via [mainHandler]);
 *   the caller may be on any dispatcher (the JobEngine runs on
 *   Dispatchers.IO).
 */
object AutoLoginRunner {
    private const val TAG = "AutoLoginRunner"

    /** The login page has this long to report readyState=complete. */
    private const val LOAD_WAIT_MS = 20_000L

    /** The landing has this long to produce a verdict. */
    private const val LANDING_WAIT_MS = 30_000L

    private const val POLL_MS = 1_000L

    private val mainHandler = Handler(Looper.getMainLooper())

    /** Foreground hosts already auto-login-attempted this session. */
    private val attemptedThisSession = mutableSetOf<String>()

    /** Re-arms a host (called after its record is saved / deleted). */
    fun clearAttempted(rawHostOrUrl: String) {
        val host = CredentialVaultPolicy.normalizeHost(rawHostOrUrl) ?: return
        synchronized(attemptedThisSession) { attemptedThisSession.remove(host) }
    }

    private suspend fun <T> onMain(block: () -> T): T =
        suspendCancellableCoroutine { cont ->
            mainHandler.post {
                try {
                    val value = block()
                    if (cont.isActive) cont.resume(value)
                } catch (e: Exception) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        }

    /** One evaluateJavascript round-trip (ValueCallback path). Null on timeout / error. */
    private suspend fun evalJs(webView: WebView, code: String, timeoutMs: Long = 10_000L): String? =
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<String?> { cont ->
                mainHandler.post {
                    runCatching {
                        webView.evaluateJavascript(code) { result ->
                            if (cont.isActive) cont.resume(result)
                        }
                    }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }

    private suspend fun currentUrl(webView: WebView): String =
        runCatching { onMain { webView.url ?: "" } }.getOrDefault("")

    /** Waits for the login page to load (readyState=complete). Returns a Google-route outcome when the load redirects to Google, FAILED_TIMEOUT on timeout, null when loaded. */
    private suspend fun waitForLoad(webView: WebView): AutoLoginDriver.Outcome? {
        val deadline = System.currentTimeMillis() + LOAD_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            val url = currentUrl(webView)
            if (url.isNotBlank()) {
                when (CredentialVaultPolicy.routeForHost(CredentialVaultPolicy.normalizeHost(url))) {
                    LoginRoute.HUB_OAUTH -> return AutoLoginDriver.Outcome.GOOGLE_OAUTH_PATH
                    LoginRoute.GOOGLE_BLOCKED -> return AutoLoginDriver.Outcome.GOOGLE_BLOCKED_PATH
                    LoginRoute.WEBVIEW -> { /* still the driver path */ }
                }
            }
            val ready = evalJs(webView, "document.readyState", timeoutMs = 5_000L)
                ?.trim()?.removeSurrounding("\"")?.trim()
            if (ready == "complete" && url.isNotBlank()) return null
            delay(POLL_MS / 2)
        }
        return AutoLoginDriver.Outcome.FAILED_TIMEOUT
    }

    /**
     * Full attempt: session check → vault record → [AutoLoginDriver.decide]
     * → optional load → fill → landing poll. Returns the terminal
     * [AutoLoginDriver.Outcome]. [loadFirst] is true for the agent
     * path (the job's WebView has not loaded the login page yet)
     * and false for the foreground tab (the page just finished).
     */
    suspend fun attemptLogin(
        context: Context,
        webView: WebView,
        loginUrl: String,
        loadFirst: Boolean
    ): AutoLoginDriver.Outcome {
        val host = CredentialVaultPolicy.normalizeHost(loginUrl)
            ?: return AutoLoginDriver.Outcome.SKIPPED_INVALID_URL
        val record = CredentialVault.get(context, host)
            ?: return AutoLoginDriver.Outcome.NO_CREDENTIALS
        val decision = AutoLoginDriver.decide(
            host = host,
            route = CredentialVaultPolicy.routeForHost(host),
            hasCredentials = true,
            autoLoginEnabled = record.autoLogin,
            hasSession = JarvisCookieLogin.hasSessionCookies(loginUrl),
            isSensitiveUrl = CredentialVaultPolicy.isSensitivePath(loginUrl),
            alreadyAttempted = false
        )
        if (decision is Decision.Skip) return decision.outcome

        if (loadFirst) {
            runCatching { onMain { webView.loadUrl(loginUrl) } }
            val loadOutcome = waitForLoad(webView)
            if (loadOutcome != null) {
                Log.i(TAG, "auto-login $host -> $loadOutcome (load)")
                return loadOutcome
            }
        }

        // Fill + submit. The script contains the password — it is
        // built, evaluated, and dropped here; never logged anywhere.
        val fillRaw = evalJs(
            webView,
            CredentialVaultPolicy.buildFillScript(record.username, record.password)
        )
        val fillResult = CredentialVaultPolicy.parseFillResult(fillRaw)
        val afterFill = AutoLoginDriver.afterFill(fillResult)
        if (afterFill != null) {
            Log.i(TAG, "auto-login $host -> $afterFill (fill=$fillResult)")
            return afterFill
        }

        val deadline = System.currentTimeMillis() + LANDING_WAIT_MS
        while (System.currentTimeMillis() < deadline) {
            delay(POLL_MS)
            val url = currentUrl(webView)
            if (url.isBlank()) continue
            // A redirect mid-flow onto a Google host ends the
            // WebView attempt with the honest route outcome.
            when (CredentialVaultPolicy.routeForHost(CredentialVaultPolicy.normalizeHost(url))) {
                LoginRoute.HUB_OAUTH -> {
                    Log.i(TAG, "auto-login $host -> GOOGLE_OAUTH_PATH (redirect)")
                    return AutoLoginDriver.Outcome.GOOGLE_OAUTH_PATH
                }
                LoginRoute.GOOGLE_BLOCKED -> {
                    Log.i(TAG, "auto-login $host -> GOOGLE_BLOCKED_PATH (redirect)")
                    return AutoLoginDriver.Outcome.GOOGLE_BLOCKED_PATH
                }
                LoginRoute.WEBVIEW -> { /* keep polling */ }
            }
            val hasSession = JarvisCookieLogin.hasSessionCookies(url)
            val probe = CredentialVaultPolicy.parseProbeResult(
                evalJs(webView, CredentialVaultPolicy.PROBE_JS, timeoutMs = 5_000L)
            )
            val verdict = AutoLoginDriver.afterLanding(url, hasSession, probe)
            if (verdict != null) {
                if (verdict == AutoLoginDriver.Outcome.SUCCESS) {
                    CredentialVault.markUsed(context, host)
                }
                Log.i(TAG, "auto-login $host -> $verdict")
                return verdict
            }
        }
        Log.i(TAG, "auto-login $host -> FAILED_TIMEOUT")
        return AutoLoginDriver.Outcome.FAILED_TIMEOUT
    }

    /**
     * Foreground-tab hook (called from BrowserScreen's
     * onPageFinished when a login page finishes): attempts an
     * auto-login ONLY when the gate passes, at most once per host
     * per session, and reports the outcome on the status line.
     * Silent when the gate says skip — a login page must not nag.
     */
    suspend fun maybeAutoLoginForeground(
        webView: WebView,
        finishedUrl: String,
        onStatus: ((String) -> Unit)?
    ) {
        val host = CredentialVaultPolicy.normalizeHost(finishedUrl) ?: return
        val alreadyAttempted = synchronized(attemptedThisSession) { host in attemptedThisSession }
        if (alreadyAttempted) return
        val context = runCatching { webView.context }.getOrNull() ?: return
        val record = CredentialVault.get(context, host)
        val decision = AutoLoginDriver.decide(
            host = host,
            route = CredentialVaultPolicy.routeForHost(host),
            hasCredentials = record != null,
            autoLoginEnabled = record?.autoLogin == true,
            hasSession = JarvisCookieLogin.hasSessionCookies(finishedUrl),
            isSensitiveUrl = CredentialVaultPolicy.isSensitivePath(finishedUrl),
            alreadyAttempted = false
        )
        if (decision is Decision.Skip) return
        synchronized(attemptedThisSession) { attemptedThisSession.add(host) }
        val outcome = attemptLogin(context, webView, finishedUrl, loadFirst = false)
        onStatus?.invoke(AutoLoginDriver.hintLine(outcome))
    }
}
