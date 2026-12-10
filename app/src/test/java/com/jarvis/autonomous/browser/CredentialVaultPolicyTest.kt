package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.51.0 — CredentialVaultPolicy tests (pure JVM, no Android).
 * Covers host normalisation, route table, sensitive paths, the
 * offer gate, JS escaping + fill-script shape, fill/probe
 * parsing, and record serialisation round-trips (including
 * hostile passwords). No test ever asserts on a real credential
 * value beyond round-trip equality — and nothing here logs one.
 */
class CredentialVaultPolicyTest {

    // -- normalizeHost -------------------------------------------------

    @Test
    fun normalizeHost_fullUrl() {
        assertEquals("example.com", CredentialVaultPolicy.normalizeHost("https://Example.COM/login?x=1"))
        assertEquals("example.com", CredentialVaultPolicy.normalizeHost("https://www.example.com:8443/a/b"))
        assertEquals("sub.example.com", CredentialVaultPolicy.normalizeHost("sub.example.com"))
        assertEquals("example.com", CredentialVaultPolicy.normalizeHost("WWW.EXAMPLE.COM."))
        assertEquals("192.168.1.10", CredentialVaultPolicy.normalizeHost("http://192.168.1.10:8080/login"))
        assertEquals("localhost", CredentialVaultPolicy.normalizeHost("http://localhost:3000/"))
    }

    @Test
    fun normalizeHost_rejectsGarbage() {
        assertNull(CredentialVaultPolicy.normalizeHost(null))
        assertNull(CredentialVaultPolicy.normalizeHost(""))
        assertNull(CredentialVaultPolicy.normalizeHost("   "))
        assertNull(CredentialVaultPolicy.normalizeHost("not a host"))
        assertNull(CredentialVaultPolicy.normalizeHost("https://"))
    }

    @Test
    fun siteKey_prefixesHost() {
        assertEquals("site:example.com", CredentialVaultPolicy.siteKey("example.com"))
    }

    // -- routes ----------------------------------------------------------

    @Test
    fun routeForHost_googleServices() {
        assertEquals(
            CredentialVaultPolicy.LoginRoute.HUB_OAUTH,
            CredentialVaultPolicy.routeForHost("mail.google.com")
        )
        assertEquals(
            CredentialVaultPolicy.LoginRoute.HUB_OAUTH,
            CredentialVaultPolicy.routeForHost("https://drive.google.com/drive")
        )
        assertEquals(
            CredentialVaultPolicy.LoginRoute.HUB_OAUTH,
            CredentialVaultPolicy.routeForHost("calendar.google.com")
        )
        assertEquals(
            CredentialVaultPolicy.LoginRoute.GOOGLE_BLOCKED,
            CredentialVaultPolicy.routeForHost("accounts.google.com")
        )
        assertEquals(
            CredentialVaultPolicy.LoginRoute.GOOGLE_BLOCKED,
            CredentialVaultPolicy.routeForHost("https://www.google.com/")
        )
        assertEquals(
            CredentialVaultPolicy.LoginRoute.GOOGLE_BLOCKED,
            CredentialVaultPolicy.routeForHost("youtube.com")
        )
        assertEquals(
            CredentialVaultPolicy.LoginRoute.WEBVIEW,
            CredentialVaultPolicy.routeForHost("example.com")
        )
        assertEquals(
            CredentialVaultPolicy.LoginRoute.WEBVIEW,
            CredentialVaultPolicy.routeForHost("app.notion.so")
        )
    }

    @Test
    fun isGoogleHost_matrix() {
        assertTrue(CredentialVaultPolicy.isGoogleHost("google.com"))
        assertTrue(CredentialVaultPolicy.isGoogleHost("accounts.google.com"))
        assertTrue(CredentialVaultPolicy.isGoogleHost("mail.google.com"))
        assertTrue(CredentialVaultPolicy.isGoogleHost("google.co.in"))
        assertTrue(CredentialVaultPolicy.isGoogleHost("youtube.com"))
        assertFalse(CredentialVaultPolicy.isGoogleHost("example.com"))
        assertFalse(CredentialVaultPolicy.isGoogleHost("notgoogle.com"))
        assertFalse(CredentialVaultPolicy.isGoogleHost(null))
    }

    // -- sensitive paths -------------------------------------------------

    @Test
    fun isSensitivePath_matrix() {
        assertTrue(CredentialVaultPolicy.isSensitivePath("https://example.com/login/otp"))
        assertTrue(CredentialVaultPolicy.isSensitivePath("https://example.com/verify"))
        assertTrue(CredentialVaultPolicy.isSensitivePath("https://example.com/auth/2fa"))
        assertTrue(CredentialVaultPolicy.isSensitivePath("https://example.com/reset-password"))
        assertTrue(CredentialVaultPolicy.isSensitivePath("https://example.com/forgot-password"))
        assertTrue(CredentialVaultPolicy.isSensitivePath("https://example.com/challenge"))
        assertFalse(CredentialVaultPolicy.isSensitivePath("https://example.com/login"))
        assertFalse(CredentialVaultPolicy.isSensitivePath("https://example.com/dashboard"))
        assertFalse(CredentialVaultPolicy.isSensitivePath(null))
        assertFalse(CredentialVaultPolicy.isSensitivePath("not a url"))
    }

    // -- offer gate ------------------------------------------------------

    @Test
    fun shouldOfferSave_happyPath() {
        assertTrue(
            CredentialVaultPolicy.shouldOfferSave(
                loginUrl = "https://example.com/login",
                landedUrl = "https://example.com/dashboard",
                hasSession = true,
                alreadySaved = false,
                offeredThisSession = false
            )
        )
    }

    @Test
    fun shouldOfferSave_suppressions() {
        val base = { login: String, landed: String, session: Boolean, saved: Boolean, offered: Boolean ->
            CredentialVaultPolicy.shouldOfferSave(login, landed, session, saved, offered)
        }
        // No session -> no offer.
        assertFalse(base("https://example.com/login", "https://example.com/home", false, false, false))
        // Already saved -> no offer.
        assertFalse(base("https://example.com/login", "https://example.com/home", true, true, false))
        // Already offered this session -> no offer.
        assertFalse(base("https://example.com/login", "https://example.com/home", true, false, true))
        // Still on a login page -> no offer.
        assertFalse(base("https://example.com/login", "https://example.com/login", true, false, false))
        // Never left a login page -> no offer.
        assertFalse(base("https://example.com/home", "https://example.com/dashboard", true, false, false))
        // Google host -> no offer (vault cannot log into Google).
        assertFalse(base("https://accounts.google.com/signin", "https://mail.google.com/mail", true, false, false))
        // OTP landing -> no offer.
        assertFalse(base("https://example.com/login", "https://example.com/verify", true, false, false))
        // Reset page as the login page -> no offer.
        assertFalse(base("https://example.com/reset-password", "https://example.com/home", true, false, false))
    }

    // -- JS escaping + fill script ---------------------------------------

    @Test
    fun escapeJsString_hostileValues() {
        assertEquals("plain", CredentialVaultPolicy.escapeJsString("plain"))
        assertEquals("a\\\"b", CredentialVaultPolicy.escapeJsString("a\"b"))
        assertEquals("a\\\\b", CredentialVaultPolicy.escapeJsString("a\\b"))
        assertEquals("a\\nb", CredentialVaultPolicy.escapeJsString("a\nb"))
        assertEquals("a\\rb", CredentialVaultPolicy.escapeJsString("a\rb"))
        assertEquals("a\\tb", CredentialVaultPolicy.escapeJsString("a\tb"))
        assertEquals("a\\u0001b", CredentialVaultPolicy.escapeJsString("a\u0001b"))
        // The escaped form never contains a raw quote or backslash
        // outside an escape sequence.
        val escaped = CredentialVaultPolicy.escapeJsString("p\"ass\\word\nline2")
        assertFalse(escaped.contains("\"") && !escaped.contains("\\\""))
        assertTrue(escaped.contains("\\\""))
        assertTrue(escaped.contains("\\\\"))
        assertTrue(escaped.contains("\\n"))
    }

    @Test
    fun buildFillScript_containsEscapedValuesAndStatusCodes() {
        val script = CredentialVaultPolicy.buildFillScript("user\"name", "p\\ass\nword")
        // The raw hostile values must NOT appear unescaped.
        assertFalse(script.contains("user\"name"))
        assertFalse(script.contains("p\\ass"))
        // Their escaped forms must appear.
        assertTrue(script.contains("user\\\"name"))
        assertTrue(script.contains("p\\\\ass\\nword"))
        // The script returns status codes only.
        assertTrue(script.contains("'SUBMITTED'"))
        assertTrue(script.contains("'NOFORM'"))
        assertTrue(script.contains("'ERR'"))
        // React-safe native setter + input/change events.
        assertTrue(script.contains("HTMLInputElement.prototype"))
        assertTrue(script.contains("requestSubmit"))
        // Password selector present.
        assertTrue(script.contains("input[type=\"password\"]"))
    }

    @Test
    fun parseFillResult_matrix() {
        assertEquals(
            CredentialVaultPolicy.FillResult.SUBMITTED,
            CredentialVaultPolicy.parseFillResult("\"SUBMITTED\"")
        )
        assertEquals(
            CredentialVaultPolicy.FillResult.CLICKED,
            CredentialVaultPolicy.parseFillResult("CLICKED")
        )
        assertEquals(
            CredentialVaultPolicy.FillResult.NOFORM,
            CredentialVaultPolicy.parseFillResult("\"NOFORM\"")
        )
        assertEquals(
            CredentialVaultPolicy.FillResult.NOFILL,
            CredentialVaultPolicy.parseFillResult("NOFILL")
        )
        assertEquals(
            CredentialVaultPolicy.FillResult.ERROR,
            CredentialVaultPolicy.parseFillResult("\"ERR\"")
        )
        assertEquals(
            CredentialVaultPolicy.FillResult.UNKNOWN,
            CredentialVaultPolicy.parseFillResult(null)
        )
        assertEquals(
            CredentialVaultPolicy.FillResult.UNKNOWN,
            CredentialVaultPolicy.parseFillResult("\"something else\"")
        )
    }

    // -- probe -----------------------------------------------------------

    @Test
    fun parseProbeResult_matrix() {
        val flags = CredentialVaultPolicy.parseProbeResult("\"OTP|NONE|TEXT\"")
        assertTrue(flags.otp)
        assertFalse(flags.captcha)
        assertTrue(flags.hasText)
        assertFalse(flags.error)
        val cap = CredentialVaultPolicy.parseProbeResult("NONE|CAPTCHA|TEXT")
        assertFalse(cap.otp)
        assertTrue(cap.captcha)
        val none = CredentialVaultPolicy.parseProbeResult("\"NONE|NONE|NOTEXT\"")
        assertFalse(none.otp)
        assertFalse(none.captcha)
        assertFalse(none.hasText)
        assertFalse(none.error)
        val err = CredentialVaultPolicy.parseProbeResult("\"ERR\"")
        assertTrue(err.error)
        val bad = CredentialVaultPolicy.parseProbeResult("garbage")
        assertTrue(bad.error)
    }

    @Test
    fun blockerOf_otpWinsOverCaptcha() {
        val both = CredentialVaultPolicy.ProbeFlags(
            otp = true, captcha = true, hasText = true, error = false
        )
        assertEquals(CredentialVaultPolicy.LoginBlocker.OTP, CredentialVaultPolicy.blockerOf(both))
        val cap = CredentialVaultPolicy.ProbeFlags(
            otp = false, captcha = true, hasText = true, error = false
        )
        assertEquals(CredentialVaultPolicy.LoginBlocker.CAPTCHA, CredentialVaultPolicy.blockerOf(cap))
        val none = CredentialVaultPolicy.ProbeFlags(
            otp = false, captcha = false, hasText = true, error = false
        )
        assertEquals(CredentialVaultPolicy.LoginBlocker.NONE, CredentialVaultPolicy.blockerOf(none))
        val err = CredentialVaultPolicy.ProbeFlags(
            otp = true, captcha = true, hasText = false, error = true
        )
        assertEquals(CredentialVaultPolicy.LoginBlocker.NONE, CredentialVaultPolicy.blockerOf(err))
    }

    @Test
    fun probeJs_returnsFlagsOnly() {
        val js = CredentialVaultPolicy.PROBE_JS
        assertTrue(js.contains("'OTP'"))
        assertTrue(js.contains("'CAPTCHA'"))
        assertTrue(js.contains("innerText"))
        // Length only — the probe returns a TEXT/NOTEXT flag from
        // the length, never the page content itself.
        assertTrue(js.contains(".length>0"))
        assertFalse(js.contains("return (d.documentElement.innerText"))
    }

    // -- record serialisation --------------------------------------------

    @Test
    fun recordRoundTrip_hostileValues() {
        val record = CredentialVaultPolicy.VaultRecord(
            host = "example.com",
            username = "user\"name\\with\ttabs",
            password = "p\"ass\\word\nline2\u2028unicode",
            savedAtMs = 1796800000000L,
            lastUsedAtMs = 1796800001000L,
            autoLogin = true
        )
        val json = CredentialVaultPolicy.serializeRecord(record)
        val back = CredentialVaultPolicy.parseRecord("example.com", json)
        assertEquals(record, back)
    }

    @Test
    fun recordRoundTrip_autoLoginOff() {
        val record = CredentialVaultPolicy.VaultRecord(
            host = "example.com",
            username = "u",
            password = "p",
            savedAtMs = 1000L,
            lastUsedAtMs = 0L,
            autoLogin = false
        )
        val back = CredentialVaultPolicy.parseRecord(
            "example.com",
            CredentialVaultPolicy.serializeRecord(record)
        )
        assertEquals(record, back)
        assertFalse(back!!.autoLogin)
    }

    @Test
    fun parseRecord_rejectsCorrupt() {
        assertNull(CredentialVaultPolicy.parseRecord("example.com", null))
        assertNull(CredentialVaultPolicy.parseRecord("example.com", ""))
        assertNull(CredentialVaultPolicy.parseRecord("example.com", "not json"))
        assertNull(CredentialVaultPolicy.parseRecord("example.com", "{\"u\":\"only-user\"}"))
        assertNull(
            CredentialVaultPolicy.parseRecord(
                "example.com",
                "{\"u\":\"\",\"p\":\"p\",\"s\":1,\"l\":0,\"a\":1}"
            )
        )
        assertNull(
            CredentialVaultPolicy.parseRecord(
                "example.com",
                "{\"u\":\"u\",\"p\":\"\",\"s\":1,\"l\":0,\"a\":1}"
            )
        )
    }

    @Test
    fun vaultRecordToString_neverLeaksValues() {
        val record = CredentialVaultPolicy.VaultRecord(
            host = "example.com",
            username = "secret-user",
            password = "secret-pass",
            savedAtMs = 1L,
            lastUsedAtMs = 0L,
            autoLogin = true
        )
        val text = record.toString()
        assertFalse(text.contains("secret-user"))
        assertFalse(text.contains("secret-pass"))
        assertTrue(text.contains("example.com"))
    }

    @Test
    fun describeSite_showsHostAndDateOnly() {
        val info = CredentialVaultPolicy.SavedSiteInfo(
            host = "example.com",
            savedAtMs = 1796800000000L,
            lastUsedAtMs = 0L,
            autoLogin = true
        )
        val line = CredentialVaultPolicy.describeSite(info)
        assertTrue(line.contains("example.com"))
        assertFalse(line.contains("secret"))
    }

    @Test
    fun extractJsonString_handlesEscapes() {
        val json = "{\"u\":\"a\\\"b\\\\c\\nd\",\"p\":\"x\"}"
        assertEquals("a\"b\\c\nd", CredentialVaultPolicy.extractJsonString(json, "u"))
        assertEquals("x", CredentialVaultPolicy.extractJsonString(json, "p"))
        assertNull(CredentialVaultPolicy.extractJsonString(json, "missing"))
    }

    @Test
    fun extractJsonLong_matrix() {
        val json = "{\"s\":1796800000000,\"l\":0,\"a\":1,\"n\":-5}"
        assertEquals(1796800000000L, CredentialVaultPolicy.extractJsonLong(json, "s"))
        assertEquals(0L, CredentialVaultPolicy.extractJsonLong(json, "l"))
        assertEquals(1L, CredentialVaultPolicy.extractJsonLong(json, "a"))
        assertEquals(-5L, CredentialVaultPolicy.extractJsonLong(json, "n"))
        assertNull(CredentialVaultPolicy.extractJsonLong(json, "missing"))
    }
}
