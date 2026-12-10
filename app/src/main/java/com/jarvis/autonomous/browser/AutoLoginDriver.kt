package com.jarvis.autonomous.browser

import com.jarvis.autonomous.browser.CredentialVaultPolicy.FillResult
import com.jarvis.autonomous.browser.CredentialVaultPolicy.LoginRoute
import com.jarvis.autonomous.browser.CredentialVaultPolicy.ProbeFlags

/**
 * 1.51.0 (P1-3) — auto-login driver state machine. Pure Kotlin,
 * zero Android imports — unit-tested in the local JVM harness
 * (AutoLoginDriverTest). The Android half is [AutoLoginRunner],
 * which executes these decisions against a real WebView; this
 * file decides, never drives.
 *
 * Safety shape (SL-3 / SL-4 / SL-7 / SL-8):
 * - One fill attempt per page load, ever — a failed attempt never
 *   retries itself into a loop (the runner marks the host
 *   attempted for the session; the foreground path never re-fills
 *   the same host twice per session).
 * - OTP or captcha on the landing page stops the driver with a
 *   named outcome; the user finishes those steps (never read,
 *   never auto-filled, never solved).
 * - The driver only ever fills the ONE site the user named, with
 *   the ONE record the user saved for it, and only when that
 *   site's auto-login consent is ON. Google hosts never reach the
 *   fill step (see [CredentialVaultPolicy.routeForHost]).
 */
object AutoLoginDriver {

    /** Terminal outcomes. The runner reports these, never a reason string with values. */
    enum class Outcome {
        /** Landed off the login page with a live session. */
        SUCCESS,
        /** The landing page shows an OTP field — human-only (SL-3). */
        NEEDS_OTP,
        /** The landing page shows a captcha marker — never solved (SL-4). */
        NEEDS_CAPTCHA,
        /** No username/password field on the login page. */
        FAILED_NO_FORM,
        /** The fill script itself threw. */
        FAILED_FILL_ERROR,
        /** Submitted, but no session came back (wrong password is the usual cause). */
        FAILED_NO_SESSION,
        /** No landing verdict inside the wait window. */
        FAILED_TIMEOUT,
        /** Google service the hub covers (Gmail/Drive/Calendar) — use hub OAuth, not the WebView. */
        GOOGLE_OAUTH_PATH,
        /** Any other Google host — no auto-login in v1 (K4 / G1). */
        GOOGLE_BLOCKED_PATH,
        /** No saved record for this host. */
        NO_CREDENTIALS,
        /** Session already alive — nothing to do. */
        SKIPPED_HAS_SESSION,
        /** OTP / verification / reset page — never filled. */
        SKIPPED_SENSITIVE,
        /** This host was already attempted this session. */
        SKIPPED_ALREADY_ATTEMPTED,
        /** The site's auto-login consent is OFF. */
        SKIPPED_AUTO_LOGIN_OFF,
        /** The login URL has no usable host. */
        SKIPPED_INVALID_URL
    }

    /** [decide] either attempts the WebView driver or skips with a named outcome. */
    sealed class Decision {
        object AttemptWebView : Decision()
        data class Skip(val outcome: Outcome) : Decision()
    }

    /**
     * The single gate for every auto-login attempt (foreground tab
     * and agent job alike). Order matters: session first (cheapest),
     * then the human-only and consent gates, then the route.
     */
    fun decide(
        host: String?,
        route: LoginRoute,
        hasCredentials: Boolean,
        autoLoginEnabled: Boolean,
        hasSession: Boolean,
        isSensitiveUrl: Boolean,
        alreadyAttempted: Boolean
    ): Decision {
        if (host.isNullOrBlank()) return Decision.Skip(Outcome.SKIPPED_INVALID_URL)
        if (hasSession) return Decision.Skip(Outcome.SKIPPED_HAS_SESSION)
        if (isSensitiveUrl) return Decision.Skip(Outcome.SKIPPED_SENSITIVE)
        if (alreadyAttempted) return Decision.Skip(Outcome.SKIPPED_ALREADY_ATTEMPTED)
        if (!hasCredentials) return Decision.Skip(Outcome.NO_CREDENTIALS)
        if (!autoLoginEnabled) return Decision.Skip(Outcome.SKIPPED_AUTO_LOGIN_OFF)
        return when (route) {
            LoginRoute.WEBVIEW -> Decision.AttemptWebView
            LoginRoute.HUB_OAUTH -> Decision.Skip(Outcome.GOOGLE_OAUTH_PATH)
            LoginRoute.GOOGLE_BLOCKED -> Decision.Skip(Outcome.GOOGLE_BLOCKED_PATH)
        }
    }

    /**
     * After the fill script ran. Returns a terminal [Outcome], or
     * null when the driver must wait for the landing (SUBMITTED /
     * CLICKED — the verdict comes from [afterLanding]).
     */
    fun afterFill(result: FillResult): Outcome? = when (result) {
        FillResult.SUBMITTED, FillResult.CLICKED -> null
        FillResult.NOFORM, FillResult.NOFILL -> Outcome.FAILED_NO_FORM
        FillResult.ERROR -> Outcome.FAILED_FILL_ERROR
        FillResult.UNKNOWN -> Outcome.FAILED_FILL_ERROR
    }

    /**
     * One landing-poll verdict. Returns a terminal [Outcome], or
     * null to keep waiting until the runner's timeout. OTP/captcha
     * stop the wait early with the right reason; SUCCESS needs
     * BOTH the landing off the login page AND a live session.
     */
    fun afterLanding(
        landedUrl: String,
        hasSession: Boolean,
        probe: ProbeFlags
    ): Outcome? {
        // A failed probe means the page state could not be verified
        // (an OTP/captcha field may be present but unobserved) —
        // keep waiting instead of declaring SUCCESS on a half-seen
        // page. The runner's timeout bounds the wait.
        if (probe.error) return null
        when (CredentialVaultPolicy.blockerOf(probe)) {
            CredentialVaultPolicy.LoginBlocker.OTP -> return Outcome.NEEDS_OTP
            CredentialVaultPolicy.LoginBlocker.CAPTCHA -> return Outcome.NEEDS_CAPTCHA
            CredentialVaultPolicy.LoginBlocker.NONE -> { /* fall through */ }
        }
        if (hasSession && !BrowserSignInPolicy.isLoginPath(landedUrl)) {
            return Outcome.SUCCESS
        }
        return null
    }

    /**
     * The user-facing line for an outcome (Hinglish, no values,
     * no host credentials — the host is named by the caller, never
     * here). The runner and the JobEngine surface exactly this.
     */
    fun hintLine(outcome: Outcome): String = when (outcome) {
        Outcome.SUCCESS -> "Login ho gaya — session ban gaya."
        Outcome.NEEDS_OTP -> "Login par OTP aaya — OTP sirf aap bhar sakte hain, Jarvis ruk gaya."
        Outcome.NEEDS_CAPTCHA -> "Login par captcha aaya — captcha Jarvis solve nahi karta, aap karo."
        Outcome.FAILED_NO_FORM -> "Is page par login form nahi mila — auto-login nahi hua."
        Outcome.FAILED_FILL_ERROR -> "Login bharte waqt page ne error diya — auto-login nahi hua."
        Outcome.FAILED_NO_SESSION -> "Login submit hua, par session nahi bana — password galat ho sakta hai, Browser tab me check karo."
        Outcome.FAILED_TIMEOUT -> "Login ka jawab time par nahi aaya — Browser tab me check karo."
        Outcome.GOOGLE_OAUTH_PATH -> "Google login — Browser se nahi, Google Connect se hota hai."
        Outcome.GOOGLE_BLOCKED_PATH -> "Google login WebView me block hai (Google ki policy) — is site ka auto-login abhi nahi ho sakta."
        Outcome.NO_CREDENTIALS -> "Is site ka login vault me save nahi hai."
        Outcome.SKIPPED_HAS_SESSION -> "Session pehle se hai — login ki zaroorat nahi."
        Outcome.SKIPPED_SENSITIVE -> "Ye OTP/reset page hai — yahan auto-login nahi hota."
        Outcome.SKIPPED_ALREADY_ATTEMPTED -> "Is baar try ho chuka — dobara try nahi kiya."
        Outcome.SKIPPED_AUTO_LOGIN_OFF -> "Is site ka auto-login band hai (Saved logins me on karo)."
        Outcome.SKIPPED_INVALID_URL -> "URL samajh nahi aaya — auto-login nahi hua."
    }
}
