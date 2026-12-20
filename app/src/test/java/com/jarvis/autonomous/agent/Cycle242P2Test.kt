package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.4.2 P2 kinare behaviour test (2.4.1 checker kinare).
 * Token literal kabhi nahi — code se banao. Caller wiring
 * file:line report me; yahan pure faisla sabit. */
class Cycle242P2Test {

    @Test fun multiJaanchThrowFailClosed() {
        // Jaanch throw (multi=null): login bhi band, guest bhi.
        assertFalse(Profile241.chaleJaanch(null, "login", "default"))
        assertFalse(Profile241.chaleJaanch(null, "login", "login"))
        assertFalse(Profile241.chaleJaanch(null, "guest", "guest"))
        // Jaanch safal: purana 2.4.1 faisla wahi.
        assertTrue(Profile241.chaleJaanch(false, "login", "default"))
        assertFalse(Profile241.chaleJaanch(false, "guest", "default"))
        assertTrue(Profile241.chaleJaanch(true, "login", "login"))
        assertFalse(Profile241.chaleJaanch(true, "login", "default"))
        val line = Profile241.jaanchFailSachLine("login")
        assertTrue(line.contains("jaanch hi fail"))
        assertTrue(line.contains("partial"))
    }

    @Test fun captchaJaanchFailNoneNahi() {
        // Eval fail/null/khaali/ajnabee = jaanch-fail, none nahi.
        assertEquals("jaanch-fail", Captcha242.hitSach(null))
        assertEquals("jaanch-fail", Captcha242.hitSach(""))
        assertEquals("jaanch-fail", Captcha242.hitSach("  "))
        assertEquals("jaanch-fail", Captcha242.hitSach("garbage"))
        // Sirf saaf none hi none; asal hit wahi.
        assertEquals("none", Captcha242.hitSach("none"))
        assertEquals("none", Captcha242.hitSach(" NONE "))
        assertEquals("recaptcha", Captcha242.hitSach("recaptcha"))
        assertEquals("turnstile", Captcha242.hitSach("Turnstile"))
        assertTrue(Captcha242.recheckFailLine("jaanch eval fail")
            .contains("partial sach"))
        assertTrue(Captcha242.browseKhaaliLine()
            .contains("partial sach"))
    }

    @Test fun liveMetaFailEkSachLine() {
        // Meta fail: dusri (virodhi) line hi nahi.
        assertNull(LiveMeta242.dusriLine(true,
            "YouTube token nahi hai bhai"))
        // Meta theek: sachStatus wahi dikhegi.
        assertEquals("status-line",
            LiveMeta242.dusriLine(false, "status-line"))
        assertTrue(LiveMeta242.metaFailPartialNaam()
            .contains("partial"))
        // Ek line ka sach Token241 META_FAIL hi hai.
        assertTrue(Token241.sachLine(Token241.Wajah.META_FAIL)
            .contains("pakka nahi"))
    }

    @Test fun genericErrorAsalWajah() {
        val line = Generic242.wajahLine("Browse",
            IllegalStateException("webview band ho gaya"))
        assertTrue(line.contains("IllegalStateException"))
        assertTrue(line.contains("webview band ho gaya"))
        assertFalse(line.contains("Unknown error"))
        // Message nahi: class hi sach, partial naam se.
        val binaMsg = Generic242.wajahLine("Extraction",
            RuntimeException())
        assertTrue(binaMsg.contains("RuntimeException"))
        assertTrue(binaMsg.contains("partial"))
        // Exception hi nahi: wajah partial naam se.
        assertTrue(Generic242.wajahLine("WebView banana", null)
            .contains("partial"))
        // Wajah me token ho to mask (leak band).
        val leak = Generic242.wajahLine("Browse",
            RuntimeException("token " + "gho_" + "A".repeat(24)))
        assertFalse(leak.contains("gho_"))
    }

    @Test fun screenBandPaanchSecondLine() {
        assertFalse(ScreenBand242.shouldLine(false, 4_999L, false))
        assertTrue(ScreenBand242.shouldLine(false, 5_000L, false))
        // Ek baar hi; media par kabhi nahi.
        assertFalse(ScreenBand242.shouldLine(false, 9_000L, true))
        assertFalse(ScreenBand242.shouldLine(true, 9_000L, false))
        val line = ScreenBand242.line(5_000L)
        assertTrue(line.contains("screen band"))
        assertTrue(line.contains("partial sach"))
        assertTrue(line.contains("20 second"))
    }

    @Test fun ghoGhuTokenMaskAurRok() {
        for (prefix in listOf("gho_", "ghu_", "ghp_", "ghs_", "ghr_")) {
            val token = prefix + "A".repeat(24)
            val saaf = PlanHandler239.cardSaaf("token $token hai")
            assertFalse("$prefix leak", saaf.contains(prefix))
            assertTrue(TrainedSach239.personalDetailWajah(
                "mera $token hai") != null)
        }
        // Chhota token kinara: 6 akshar card par mask.
        assertFalse(PlanHandler239.cardSaaf(
            "x " + "gho_" + "A".repeat(6) + " y").contains("gho_"))
        // Partial kinara naam se: 5 akshar card par nahi
        // katta, 19 akshar par rok nahi (asal token 36+;
        // cardSaaf 6+ mask se dikhne wala leak band hai).
        assertTrue(PlanHandler239.cardSaaf(
            "x " + "gho_" + "A".repeat(5) + " y").contains("gho_"))
        assertNull(TrainedSach239.personalDetailWajah(
            "mera " + "ghu_" + "A".repeat(19) + " hai"))
    }
}
