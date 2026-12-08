package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.4 — native Google Sign-In policy. Pure JVM tests: the policy
 * is pure string logic, no I/O of any kind.
 *
 * The client ID comes from the hub consent URL (`buildAuthUrl`,
 * google.ts) — `client_id` is a query param, URL-encoded. The scope
 * list must stay byte-identical to the hub's GOOGLE_SCOPES, and
 * every failure must map to a non-blank Hinglish line.
 */
class GoogleNativeSignInPolicyTest {

    private val consentUrl =
        "https://accounts.google.com/o/oauth2/v2/auth?client_id=123456789012-abcdefg1234567.apps.googleusercontent.com&redirect_uri=https%3A%2F%2Fomnijarvis-hub.rajraj3kk.workers.dev%2Foauth%2Fgoogle%2Fcallback&response_type=code&scope=https%3A%2F%2Fwww.googleapis.com%2Fauth%2Fgmail.readonly&access_type=offline&prompt=consent&state=deadbeef"

    @Test
    fun clientIdParsedFromConsentUrl() {
        assertEquals(
            "123456789012-abcdefg1234567.apps.googleusercontent.com",
            GoogleNativeSignInPolicy.webClientIdFromConsentUrl(consentUrl)
        )
    }

    @Test
    fun clientIdParamPositionDoesNotMatter() {
        assertEquals(
            "123456789012-abcdefg1234567.apps.googleusercontent.com",
            GoogleNativeSignInPolicy.webClientIdFromConsentUrl(
                "https://accounts.google.com/o/oauth2/v2/auth?scope=email&client_id=123456789012-abcdefg1234567.apps.googleusercontent.com&state=x"
            )
        )
    }

    @Test
    fun urlEncodedClientIdIsDecoded() {
        // %2D is "-": a client ID that arrives percent-encoded must
        // still parse (buildAuthUrl uses URLSearchParams).
        assertEquals(
            "123456789012-abcdefg1234567.apps.googleusercontent.com",
            GoogleNativeSignInPolicy.webClientIdFromConsentUrl(
                "https://accounts.google.com/o/oauth2/v2/auth?client_id=123456789012%2Dabcdefg1234567.apps.googleusercontent.com"
            )
        )
    }

    @Test
    fun missingClientIdIsNull() {
        assertNull(
            GoogleNativeSignInPolicy.webClientIdFromConsentUrl(
                "https://accounts.google.com/o/oauth2/v2/auth?scope=email&state=x"
            )
        )
    }

    @Test
    fun blankClientIdIsNull() {
        assertNull(
            GoogleNativeSignInPolicy.webClientIdFromConsentUrl(
                "https://accounts.google.com/o/oauth2/v2/auth?client_id=&state=x"
            )
        )
    }

    @Test
    fun nonGoogleClientIdIsNull() {
        assertNull(
            GoogleNativeSignInPolicy.webClientIdFromConsentUrl(
                "https://accounts.google.com/o/oauth2/v2/auth?client_id=not-a-google-client-id&state=x"
            )
        )
    }

    @Test
    fun nullAndBlankUrlsAreNull() {
        assertNull(GoogleNativeSignInPolicy.webClientIdFromConsentUrl(null))
        assertNull(GoogleNativeSignInPolicy.webClientIdFromConsentUrl(""))
        assertNull(GoogleNativeSignInPolicy.webClientIdFromConsentUrl("   "))
    }

    @Test
    fun urlWithoutQueryIsNull() {
        assertNull(
            GoogleNativeSignInPolicy.webClientIdFromConsentUrl(
                "https://accounts.google.com/o/oauth2/v2/auth"
            )
        )
    }

    @Test
    fun scopesMatchHubGoogleScopes() {
        // Byte-identical to GOOGLE_SCOPES (google.ts:51) — a drift
        // here means the native connect grants different access
        // than a web connect.
        assertEquals(
            listOf(
                "https://www.googleapis.com/auth/gmail.readonly",
                "https://www.googleapis.com/auth/gmail.send",
                "https://www.googleapis.com/auth/drive.readonly",
                "https://www.googleapis.com/auth/drive.file",
                "https://www.googleapis.com/auth/calendar.events",
                "email"
            ),
            GoogleNativeSignInPolicy.SCOPES
        )
    }

    @Test
    fun everyFailureHasANonBlankLine() {
        for (failure in GoogleNativeSignInPolicy.NativeSignInFailure.values()) {
            val line = GoogleNativeSignInPolicy.lineFor(failure)
            assertTrue("line for $failure must be non-blank", line.isNotBlank())
        }
    }

    @Test
    fun unknownFailureIncludesDetail() {
        val line = GoogleNativeSignInPolicy.lineFor(
            GoogleNativeSignInPolicy.NativeSignInFailure.UNKNOWN,
            "status 10"
        )
        assertTrue(line.contains("status 10"))
    }

    @Test
    fun hubErrorLinePrefersDetail() {
        assertEquals(
            "Google token exchange failed (HTTP 502)",
            GoogleNativeSignInPolicy.lineFor(
                GoogleNativeSignInPolicy.NativeSignInFailure.HUB_ERROR,
                "Google token exchange failed (HTTP 502)"
            )
        )
    }

    @Test
    fun hubPendingLineMentionsBrowserFallback() {
        val line = GoogleNativeSignInPolicy.lineFor(
            GoogleNativeSignInPolicy.NativeSignInFailure.HUB_PENDING
        )
        assertTrue(line.contains("Hub update baaki hai"))
        assertTrue(line.contains("Browser se connect karo"))
    }

    @Test
    fun notFoundMeansEndpointMissing() {
        assertTrue(GoogleNativeSignInPolicy.isNativeEndpointMissing("not_found"))
        assertFalse(GoogleNativeSignInPolicy.isNativeEndpointMissing("google_not_connected"))
        assertFalse(GoogleNativeSignInPolicy.isNativeEndpointMissing(null))
        assertFalse(GoogleNativeSignInPolicy.isNativeEndpointMissing(""))
    }
}
