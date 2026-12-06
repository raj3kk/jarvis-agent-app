package com.jarvis.autonomous.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.33.1 — Google sign-in URL guard. Pure JVM tests: the guard
 * is pure functions, no I/O of any kind.
 *
 * ONLY accounts.google.com (and its subdomains) is a sign-in
 * URL. google.com search, mail, drive and lookalike hosts stay
 * in the WebView.
 */
class GoogleSignInGuardTest {

    @Test
    fun accountsGoogleComIsSignIn() {
        assertTrue(
            GoogleSignInGuard.isGoogleSignInUrl(
                "https://accounts.google.com/o/oauth2/v2/auth?client_id=x&redirect_uri=y"
            )
        )
    }

    @Test
    fun accountsGoogleSubdomainIsSignIn() {
        assertTrue(GoogleSignInGuard.isGoogleSignInUrl("https://foo.accounts.google.com/signin"))
    }

    @Test
    fun hostMatchIsCaseInsensitive() {
        assertTrue(GoogleSignInGuard.isGoogleSignInUrl("HTTPS://ACCOUNTS.GOOGLE.COM/SignIn"))
        assertTrue(GoogleSignInGuard.isGoogleSignInUrl("https://Accounts.Google.Com/"))
    }

    @Test
    fun httpSchemeCounts() {
        assertTrue(GoogleSignInGuard.isGoogleSignInUrl("http://accounts.google.com/"))
    }

    @Test
    fun googleComSearchIsNotSignIn() {
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl("https://www.google.com/search?q=flow99"))
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl("https://google.com/"))
    }

    @Test
    fun mailAndDriveAreNotSignIn() {
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl("https://mail.google.com/mail/u/0/"))
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl("https://drive.google.com/drive/my-drive"))
    }

    @Test
    fun lookalikeHostsAreNotSignIn() {
        // Suffix trick: the sign-in host as a subdomain label.
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl("https://accounts.google.com.evil.com/"))
        // Prefix trick: no dot before "accounts".
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl("https://evilaccounts.google.com/"))
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl("https://notaccounts.google.com.evil.com/"))
    }

    @Test
    fun emptyAndMalformedAreSafe() {
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl(""))
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl("   "))
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl("not a url"))
        // No scheme: callers normalize first, so this never
        // reaches the guard as a real URL — and it must not match.
        assertFalse(GoogleSignInGuard.isGoogleSignInUrl("accounts.google.com"))
    }
}
