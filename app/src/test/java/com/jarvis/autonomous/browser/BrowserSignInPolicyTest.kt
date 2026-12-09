package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.2 — BrowserSignInPolicy pure JVM tests (F8).
 *
 * Covers the testable decision surface: login-path detection,
 * login-redirect acceptance, cookie counting/names, and the
 * non-http(s) scheme routing. The Android paths (third-party
 * cookie setter, popup WebView, Custom Tabs, CookieManager flush)
 * are proven by PR CI + phone checks S1–S8 — the harness has no
 * working WebView/CookieManager (android.jar stubs throw).
 */
class BrowserSignInPolicyTest {

    // -- isLoginPath -------------------------------------------------

    @Test
    fun loginPathsDetected() {
        assertTrue(BrowserSignInPolicy.isLoginPath("https://example.com/login"))
        assertTrue(BrowserSignInPolicy.isLoginPath("https://example.com/accounts/login"))
        assertTrue(BrowserSignInPolicy.isLoginPath("https://example.com/signin"))
        assertTrue(BrowserSignInPolicy.isLoginPath("https://example.com/auth/callback?code=x"))
        assertTrue(BrowserSignInPolicy.isLoginPath("https://example.com/oauth2/v2/auth"))
        assertTrue(BrowserSignInPolicy.isLoginPath("https://example.com/en/login"))
        assertTrue(BrowserSignInPolicy.isLoginPath("HTTPS://EXAMPLE.COM/LOGIN"))
    }

    @Test
    fun loginSuccessIsNotALoginPath() {
        // "/login-success" is the landing AFTER a login — the
        // detection must fire on it, not treat it as a login page.
        assertFalse(BrowserSignInPolicy.isLoginPath("https://example.com/login-success"))
        assertFalse(BrowserSignInPolicy.isLoginPath("https://example.com/dashboard"))
        assertFalse(BrowserSignInPolicy.isLoginPath("https://example.com/"))
        assertFalse(BrowserSignInPolicy.isLoginPath("https://example.com/profile"))
        assertFalse(BrowserSignInPolicy.isLoginPath("not a url"))
        assertFalse(BrowserSignInPolicy.isLoginPath(""))
    }

    // -- isSameHost --------------------------------------------------

    @Test
    fun sameHostIsCaseInsensitive() {
        assertTrue(
            BrowserSignInPolicy.isSameHost(
                "https://Example.COM/login", "https://example.com/dashboard"
            )
        )
        assertFalse(
            BrowserSignInPolicy.isSameHost(
                "https://example.com/login", "https://idp.example.net/auth"
            )
        )
        assertFalse(
            BrowserSignInPolicy.isSameHost(
                "https://example.com/login", "https://sub.example.com/login"
            )
        )
        assertFalse(BrowserSignInPolicy.isSameHost("not a url", "https://example.com/"))
    }

    // -- acceptLoginRedirect (F7) ------------------------------------

    @Test
    fun loginRedirectSameHostAccepted() {
        // /login -> /dashboard on the same host: the agent login case.
        assertTrue(
            BrowserSignInPolicy.acceptLoginRedirect(
                "https://example.com/login", "https://example.com/dashboard"
            )
        )
        // /auth/callback landing counts too (final side is a login path).
        assertTrue(
            BrowserSignInPolicy.acceptLoginRedirect(
                "https://example.com/", "https://example.com/auth/callback?code=x"
            )
        )
    }

    @Test
    fun nonLoginSameHostRedirectNotAccepted() {
        // Same host but no login flag anywhere: the exact-URL gate
        // still applies (safer variant — general redirects stay FAILED).
        assertFalse(
            BrowserSignInPolicy.acceptLoginRedirect(
                "https://example.com/page", "https://example.com/page2"
            )
        )
    }

    @Test
    fun crossHostRedirectNeverAccepted() {
        // IdP hop: even a login path does not accept a cross-host final URL.
        assertFalse(
            BrowserSignInPolicy.acceptLoginRedirect(
                "https://example.com/login", "https://idp.example.net/auth"
            )
        )
        assertFalse(
            BrowserSignInPolicy.acceptLoginRedirect(
                "https://example.com/login", "https://example.com.evil.com/dashboard"
            )
        )
    }

    @Test
    fun identicalUrlIsNotARedirect() {
        assertFalse(
            BrowserSignInPolicy.acceptLoginRedirect(
                "https://example.com/login", "https://example.com/login"
            )
        )
    }

    // -- cookieCount / cookieNames (F5e) ------------------------------

    @Test
    fun cookieCountCountsEntries() {
        assertEquals(0, BrowserSignInPolicy.cookieCount(null))
        assertEquals(0, BrowserSignInPolicy.cookieCount(""))
        assertEquals(0, BrowserSignInPolicy.cookieCount("   "))
        assertEquals(1, BrowserSignInPolicy.cookieCount("sessionid=abc"))
        assertEquals(3, BrowserSignInPolicy.cookieCount("a=1; b=2; c=3"))
        assertEquals(1, BrowserSignInPolicy.cookieCount("a=1; "))
    }

    @Test
    fun cookieNamesReturnsNamesOnly() {
        assertEquals(
            listOf("sessionid", "csrftoken"),
            BrowserSignInPolicy.cookieNames("sessionid=abc123; csrftoken=xyz")
        )
        assertEquals(emptyList<String>(), BrowserSignInPolicy.cookieNames(null))
        assertEquals(emptyList<String>(), BrowserSignInPolicy.cookieNames(""))
        // Values are never returned — only the part before '='.
        assertEquals(
            listOf("a"),
            BrowserSignInPolicy.cookieNames("a=secret-value-here")
        )
    }

    // -- classifyNonHttpScheme (F4) ------------------------------------

    @Test
    fun blockedSchemesStayBlocked() {
        assertTrue(
            BrowserSignInPolicy.classifyNonHttpScheme("tel:+911234567890")
                is BrowserSignInPolicy.NonHttpScheme.Blocked
        )
        assertTrue(
            BrowserSignInPolicy.classifyNonHttpScheme("mailto:foo@example.com")
                is BrowserSignInPolicy.NonHttpScheme.Blocked
        )
        assertTrue(
            BrowserSignInPolicy.classifyNonHttpScheme("javascript:alert(1)")
                is BrowserSignInPolicy.NonHttpScheme.Blocked
        )
        assertTrue(
            BrowserSignInPolicy.classifyNonHttpScheme("data:text/html,hi")
                is BrowserSignInPolicy.NonHttpScheme.Blocked
        )
        assertTrue(
            BrowserSignInPolicy.classifyNonHttpScheme("file:///sdcard/x.html")
                is BrowserSignInPolicy.NonHttpScheme.Blocked
        )
        // http/https are never passed here — defensive Blocked.
        assertTrue(
            BrowserSignInPolicy.classifyNonHttpScheme("https://example.com/")
                is BrowserSignInPolicy.NonHttpScheme.Blocked
        )
    }

    @Test
    fun intentSchemeWithFallback() {
        val route = BrowserSignInPolicy.classifyNonHttpScheme(
            "intent://example.com/callback#Intent;scheme=https;package=com.example;" +
                "S.browser_fallback_url=https%3A%2F%2Fexample.com%2Ffallback;end"
        )
        assertTrue(route is BrowserSignInPolicy.NonHttpScheme.IntentScheme)
        assertEquals(
            "https://example.com/fallback",
            (route as BrowserSignInPolicy.NonHttpScheme.IntentScheme).fallbackUrl
        )
    }

    @Test
    fun intentSchemeWithoutFallback() {
        val route = BrowserSignInPolicy.classifyNonHttpScheme(
            "intent://scan/#Intent;scheme=zxing;package=com.google.zxing.client.android;end"
        )
        assertTrue(route is BrowserSignInPolicy.NonHttpScheme.IntentScheme)
        assertNull(
            (route as BrowserSignInPolicy.NonHttpScheme.IntentScheme).fallbackUrl
        )
    }

    @Test
    fun jarvisDeepLinkRoutesToApp() {
        assertTrue(
            BrowserSignInPolicy.classifyNonHttpScheme("jarvis://admin")
                is BrowserSignInPolicy.NonHttpScheme.AppDeepLink
        )
    }

    @Test
    fun otherCustomSchemesGoToExternalApp() {
        assertTrue(
            BrowserSignInPolicy.classifyNonHttpScheme("myapp://oauth/callback?code=x")
                is BrowserSignInPolicy.NonHttpScheme.ExternalApp
        )
    }

    // -- extractIntentFallbackUrl ---------------------------------------

    @Test
    fun fallbackUrlDecoded() {
        assertEquals(
            "https://example.com/fallback?x=1",
            BrowserSignInPolicy.extractIntentFallbackUrl(
                "intent://x/#Intent;S.browser_fallback_url=" +
                    "https%3A%2F%2Fexample.com%2Ffallback%3Fx%3D1;end"
            )
        )
    }

    @Test
    fun fallbackUrlAbsentIsNull() {
        assertNull(
            BrowserSignInPolicy.extractIntentFallbackUrl(
                "intent://x/#Intent;scheme=https;end"
            )
        )
        assertNull(BrowserSignInPolicy.extractIntentFallbackUrl("intent://x/#Intent;end"))
        assertNull(BrowserSignInPolicy.extractIntentFallbackUrl("not an intent uri"))
    }

    // -- whopClipUserAgent (1.36.17) -----------------------------------

    @Test
    fun whopClipUaStripsWvToken() {
        // The exact WhopClip mechanism (LoginActivity.kt:79 /
        // MainActivity.kt:188): stock WebView UA minus "; wv".
        // In a real WebView UA the token sits inside the
        // parentheses, after the device model.
        assertEquals(
            "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/126.0.0.0 Mobile Safari/537.36",
            BrowserSignInPolicy.whopClipUserAgent(
                "Mozilla/5.0 (Linux; Android 15; Pixel 8; wv) AppleWebKit/537.36 " +
                    "(KHTML, like Gecko) Version/4.0 Chrome/126.0.0.0 Mobile Safari/537.36"
            )
        )
    }

    @Test
    fun whopClipUaLeavesCleanUaUnchanged() {
        val clean =
            "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
        assertEquals(clean, BrowserSignInPolicy.whopClipUserAgent(clean))
        assertEquals("", BrowserSignInPolicy.whopClipUserAgent(""))
    }

    @Test
    fun whopClipUaHasNoWvTokenLeft() {
        val stripped = BrowserSignInPolicy.whopClipUserAgent(
            "Mozilla/5.0 (Linux; Android 15; Pixel 8; wv) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Version/4.0 Chrome/126.0.0.0 Mobile Safari/537.36"
        )
        assertFalse(stripped.contains("; wv"))
    }
}
