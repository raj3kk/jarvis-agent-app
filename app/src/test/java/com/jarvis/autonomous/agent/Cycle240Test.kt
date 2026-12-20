package com.jarvis.autonomous.agent

import com.jarvis.autonomous.ui.browserTargetForInput
import com.jarvis.autonomous.ui.hostOfUrl
import com.jarvis.autonomous.ui.isLoopbackHost
import com.jarvis.autonomous.ui.normalizeBrowserUrl
import com.jarvis.autonomous.ui.shouldWarnNonHttps
import com.jarvis.autonomous.ui.stripPreviewNonce
import com.jarvis.autonomous.ui.urlsEqualIgnoringPreviewNonce
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.4.0: R7 behaviour + A3/A4/14:04/14:06/14:08 policy test.
 * Caller probe alag. Token literal kabhi nahi — code se banao. */
class Cycle240Test {

    // R7: BrowserUrl240 behaviour (kaatna ke baad wahi vyavhaar)
    @Test fun urlNormalizeBehaviour() {
        assertEquals("", normalizeBrowserUrl("  "))
        assertEquals("https://example.com",
            normalizeBrowserUrl("example.com"))
        assertEquals("https://example.com/x",
            normalizeBrowserUrl("https://example.com/x"))
        assertEquals("", normalizeBrowserUrl("javascript://alert(1)"))
        assertEquals("", normalizeBrowserUrl("file:///etc/passwd"))
        assertEquals("http://localhost:8080",
            normalizeBrowserUrl("localhost:8080"))
        assertEquals("http://127.0.0.1:3000",
            normalizeBrowserUrl("127.0.0.1:3000"))
        // Suffix wala nakli loopback https hi jayega.
        assertEquals("https://127.0.0.1.evil.com",
            normalizeBrowserUrl("127.0.0.1.evil.com"))
    }

    @Test fun urlTargetAurHostBehaviour() {
        assertTrue(browserTargetForInput("mausam aaj")
            .startsWith("https://www.google.com/search?q="))
        assertEquals("https://example.com",
            browserTargetForInput("example.com"))
        assertEquals("", browserTargetForInput("intent://x"))
        assertEquals("example.com", hostOfUrl("example.com:8080/x"))
        assertEquals("example.com", hostOfUrl("user@example.com/x"))
        assertTrue(isLoopbackHost("localhost"))
        assertTrue(isLoopbackHost("127.5.0.1"))
        assertFalse(isLoopbackHost("127.0.0.1.evil.com"))
        assertFalse(isLoopbackHost("localhost.evil.com"))
        assertTrue(shouldWarnNonHttps("http://example.com"))
        // http://localhost warn-na wala hissa Uri.parse par hai
        // (unit stub) — phone proof naam se baki.
        assertFalse(shouldWarnNonHttps("https://example.com"))
    }

    @Test fun previewNonceBehaviour() {
        assertEquals("https://x.test/p?a=1",
            stripPreviewNonce("https://x.test/p?v=9&a=1"))
        assertEquals("https://x.test/p",
            stripPreviewNonce("https://x.test/p?v=9"))
        assertTrue(urlsEqualIgnoringPreviewNonce(
            "https://x.test/p?v=1", "https://x.test/p?v=2"))
        assertFalse(urlsEqualIgnoringPreviewNonce(
            "https://x.test/p?v=1", "https://x.test/q?v=1"))
        assertFalse(urlsEqualIgnoringPreviewNonce(null, "https://x.test"))
    }

    // A3: liveChatId retry seema
    @Test fun youtubeRetrySeema() {
        assertEquals(YouTube240.Kadam.POLL_SHURU,
            YouTube240.aglaKadam(1, YouTube240.Natija.MILA))
        assertEquals(YouTube240.Kadam.DOBARA_KOSHISH,
            YouTube240.aglaKadam(1, YouTube240.Natija.KHAALI))
        assertEquals(YouTube240.Kadam.DOBARA_KOSHISH,
            YouTube240.aglaKadam(2, YouTube240.Natija.NETWORK_GALTI))
        assertEquals(YouTube240.Kadam.SACH_RUKO,
            YouTube240.aglaKadam(1, YouTube240.Natija.HTTP_GALTI))
        assertEquals(YouTube240.Kadam.SACH_RUKO,
            YouTube240.aglaKadam(
                YouTube240.MAX_RESOLVE_KOSHISH,
                YouTube240.Natija.KHAALI))
        assertTrue(YouTube240.retrySachLine(2)
            .contains("token kabhi dikhaya nahi"))
        assertTrue(YouTube240.networkRetrySachLine(2)
            .contains("Network atka"))
        assertTrue(Privacy240.consentBandLine()
            .contains("consent band"))
    }

    // A4: capture se pehle gate + canvas aankh behaviour
    @Test fun privacyCapturePehleGate() {
        assertEquals(Privacy240.Kadam.CAPTURE_HI_NAHI,
            Privacy240.captureKadam(consentHai = false,
                sensitiveScreen = false))
        assertEquals(Privacy240.Kadam.CAPTURE_HI_NAHI,
            Privacy240.captureKadam(consentHai = true,
                sensitiveScreen = true))
        assertEquals(Privacy240.Kadam.CAPTURE_KARO,
            Privacy240.captureKadam(consentHai = true,
                sensitiveScreen = false))
        assertTrue(Privacy240.sachLine(
            Privacy240.Kadam.CAPTURE_HI_NAHI)
            .contains("capture hi nahi"))
    }

    @Test fun gameLoopWahiFrameParRuktaHai() = runBlocking {
        val frame = IntArray(16) { 100 }
        var decideCalls = 0
        val loop = GameLoop(
            captureGray = { frame.copyOf() },
            decide = { decideCalls++; "tap" },
            act = { true },
            isStopped = { false },
        )
        val r = loop.run()
        // Frame lagatar wahi: seema ke baad model gate band,
        // andha tap band — loop sach rukta hai, ghumta nahi.
        assertTrue(r.sach.contains("wahi"))
        assertTrue(decideCalls in 1..4)
    }

    @Test fun gameLoopFrameNaMileToActBand() = runBlocking {
        var actCalls = 0
        val loop = GameLoop(
            captureGray = { null },
            decide = { "tap" },
            act = { actCalls++; true },
            isStopped = { false },
        )
        val r = loop.run()
        assertEquals(0, actCalls)
        assertTrue(r.sach.contains("Bina dekhe tap nahi"))
    }

    // 14:04 battery asal gate
    @Test fun batteryIdleZero() {
        assertFalse(Battery240.pollChale(false, false))
        assertTrue(Battery240.pollChale(true, false))
        assertTrue(Battery240.pollChale(false, true))
    }

    // 14:06 support rok — token code se, literal kabhi nahi
    @Test fun supportSecretRok() {
        val nakliKey = "sk-" + "a".repeat(20)
        assertTrue(Support240.rokWajah("meri key $nakliKey hai")
            ?.contains("save/share nahi") == true)
        assertTrue(Support240.rokWajah("otp hai 123456") != null)
        assertEquals(null,
            Support240.rokWajah("browser khul nahi raha bhai"))
        assertTrue(Support240.sachLine()
            .contains("48 ghante ka vaada nahi"))
    }

    // 14:08 park sach har haal me
    @Test fun parkSachHarHaal() {
        assertTrue(Park240.parkSachLine(
            Park238.Kadam.PARK_SACH, humanChahiye = true,
            bacheRaste = 0)?.contains("park hai") == true)
        assertTrue(Park240.parkSachLine(
            Park238.Kadam.PARK_SACH, humanChahiye = false,
            bacheRaste = 0)?.contains("sach blocker") == true)
        assertEquals(null, Park240.parkSachLine(
            Park238.Kadam.RETRY, humanChahiye = false,
            bacheRaste = 0))
        assertEquals(null, Park240.parkSachLine(
            Park238.Kadam.PARK_SACH, humanChahiye = true,
            bacheRaste = 2))
        // Captcha par signin salah galat thi — sahi salah.
        assertTrue(Park240.parkSachLine(
            Park238.Kadam.PARK_SACH, humanChahiye = true,
            bacheRaste = 0, captchaHai = true)
            ?.contains("khud solve karo") == true)
    }
}
