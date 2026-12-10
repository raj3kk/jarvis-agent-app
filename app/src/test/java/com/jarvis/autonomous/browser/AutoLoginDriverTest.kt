package com.jarvis.autonomous.browser

import com.jarvis.autonomous.browser.AutoLoginDriver.Decision
import com.jarvis.autonomous.browser.AutoLoginDriver.Outcome
import com.jarvis.autonomous.browser.CredentialVaultPolicy.FillResult
import com.jarvis.autonomous.browser.CredentialVaultPolicy.LoginRoute
import com.jarvis.autonomous.browser.CredentialVaultPolicy.ProbeFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.51.0 — AutoLoginDriver state-machine tests (pure JVM, no
 * Android). Covers the decide() gate order, the afterFill() /
 * afterLanding() transitions, and the hint lines (no values in
 * any of them).
 */
class AutoLoginDriverTest {

    private fun decide(
        host: String? = "example.com",
        route: LoginRoute = LoginRoute.WEBVIEW,
        hasCredentials: Boolean = true,
        autoLoginEnabled: Boolean = true,
        hasSession: Boolean = false,
        isSensitiveUrl: Boolean = false,
        alreadyAttempted: Boolean = false
    ): Decision = AutoLoginDriver.decide(
        host = host,
        route = route,
        hasCredentials = hasCredentials,
        autoLoginEnabled = autoLoginEnabled,
        hasSession = hasSession,
        isSensitiveUrl = isSensitiveUrl,
        alreadyAttempted = alreadyAttempted
    )

    // -- decide() ---------------------------------------------------------

    @Test
    fun decide_attemptsWebViewWhenEverythingPasses() {
        assertEquals(Decision.AttemptWebView, decide())
    }

    @Test
    fun decide_sessionFirst() {
        assertEquals(
            Decision.Skip(Outcome.SKIPPED_HAS_SESSION),
            decide(hasSession = true)
        )
        // Session wins even over a Google route and a missing record.
        assertEquals(
            Decision.Skip(Outcome.SKIPPED_HAS_SESSION),
            decide(hasSession = true, route = LoginRoute.GOOGLE_BLOCKED, hasCredentials = false)
        )
    }

    @Test
    fun decide_sensitiveBeforeCredentials() {
        assertEquals(
            Decision.Skip(Outcome.SKIPPED_SENSITIVE),
            decide(isSensitiveUrl = true, hasCredentials = false)
        )
    }

    @Test
    fun decide_alreadyAttemptedBeforeCredentials() {
        assertEquals(
            Decision.Skip(Outcome.SKIPPED_ALREADY_ATTEMPTED),
            decide(alreadyAttempted = true, hasCredentials = false)
        )
    }

    @Test
    fun decide_noCredentials() {
        assertEquals(
            Decision.Skip(Outcome.NO_CREDENTIALS),
            decide(hasCredentials = false)
        )
    }

    @Test
    fun decide_autoLoginOff() {
        assertEquals(
            Decision.Skip(Outcome.SKIPPED_AUTO_LOGIN_OFF),
            decide(autoLoginEnabled = false)
        )
    }

    @Test
    fun decide_googleRoutes() {
        assertEquals(
            Decision.Skip(Outcome.GOOGLE_OAUTH_PATH),
            decide(route = LoginRoute.HUB_OAUTH)
        )
        assertEquals(
            Decision.Skip(Outcome.GOOGLE_BLOCKED_PATH),
            decide(route = LoginRoute.GOOGLE_BLOCKED)
        )
    }

    @Test
    fun decide_invalidHost() {
        assertEquals(
            Decision.Skip(Outcome.SKIPPED_INVALID_URL),
            decide(host = null)
        )
        assertEquals(
            Decision.Skip(Outcome.SKIPPED_INVALID_URL),
            decide(host = "")
        )
    }

    // -- afterFill() ------------------------------------------------------

    @Test
    fun afterFill_submittedOrClickedKeepsWaiting() {
        assertNull(AutoLoginDriver.afterFill(FillResult.SUBMITTED))
        assertNull(AutoLoginDriver.afterFill(FillResult.CLICKED))
    }

    @Test
    fun afterFill_terminalOutcomes() {
        assertEquals(Outcome.FAILED_NO_FORM, AutoLoginDriver.afterFill(FillResult.NOFORM))
        assertEquals(Outcome.FAILED_NO_FORM, AutoLoginDriver.afterFill(FillResult.NOFILL))
        assertEquals(Outcome.FAILED_FILL_ERROR, AutoLoginDriver.afterFill(FillResult.ERROR))
        assertEquals(Outcome.FAILED_FILL_ERROR, AutoLoginDriver.afterFill(FillResult.UNKNOWN))
    }

    // -- afterLanding() ---------------------------------------------------

    private val noFlags = ProbeFlags(otp = false, captcha = false, hasText = true, error = false)
    private val otpFlags = ProbeFlags(otp = true, captcha = false, hasText = true, error = false)
    private val captchaFlags = ProbeFlags(otp = false, captcha = true, hasText = true, error = false)
    private val errorFlags = ProbeFlags(otp = false, captcha = false, hasText = false, error = true)

    @Test
    fun afterLanding_successNeedsSessionOffLoginPage() {
        assertEquals(
            Outcome.SUCCESS,
            AutoLoginDriver.afterLanding("https://example.com/dashboard", true, noFlags)
        )
        // Session but still on the login page -> keep waiting.
        assertNull(
            AutoLoginDriver.afterLanding("https://example.com/login", true, noFlags)
        )
        // Off the login page but no session -> keep waiting.
        assertNull(
            AutoLoginDriver.afterLanding("https://example.com/dashboard", false, noFlags)
        )
    }

    @Test
    fun afterLanding_otpAndCaptchaStopEarly() {
        // Even with a session, an OTP field stops the driver.
        assertEquals(
            Outcome.NEEDS_OTP,
            AutoLoginDriver.afterLanding("https://example.com/dashboard", true, otpFlags)
        )
        assertEquals(
            Outcome.NEEDS_OTP,
            AutoLoginDriver.afterLanding("https://example.com/login", false, otpFlags)
        )
        assertEquals(
            Outcome.NEEDS_CAPTCHA,
            AutoLoginDriver.afterLanding("https://example.com/dashboard", false, captchaFlags)
        )
        // OTP wins over captcha.
        val both = ProbeFlags(otp = true, captcha = true, hasText = true, error = false)
        assertEquals(
            Outcome.NEEDS_OTP,
            AutoLoginDriver.afterLanding("https://example.com/dashboard", false, both)
        )
    }

    @Test
    fun afterLanding_probeErrorKeepsWaiting() {
        assertNull(
            AutoLoginDriver.afterLanding("https://example.com/dashboard", true, errorFlags)
        )
    }

    // -- hint lines ---------------------------------------------------------

    @Test
    fun hintLines_coverEveryOutcomeWithoutValues() {
        for (outcome in Outcome.values()) {
            val line = AutoLoginDriver.hintLine(outcome)
            assertTrue("empty hint for $outcome", line.isNotBlank())
        }
        // Spot checks: the OTP/captcha lines name the human-only rule.
        assertTrue(AutoLoginDriver.hintLine(Outcome.NEEDS_OTP).contains("OTP"))
        assertTrue(AutoLoginDriver.hintLine(Outcome.NEEDS_CAPTCHA).contains("captcha"))
        assertTrue(AutoLoginDriver.hintLine(Outcome.GOOGLE_BLOCKED_PATH).contains("Google"))
        assertTrue(AutoLoginDriver.hintLine(Outcome.SUCCESS).contains("Login ho gaya"))
    }
}
