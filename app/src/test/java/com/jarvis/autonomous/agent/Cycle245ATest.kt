package com.jarvis.autonomous.agent

import com.jarvis.autonomous.browser.JobCaptcha244
import com.jarvis.autonomous.service.Boot245
import com.jarvis.autonomous.service.Bounce245
import com.jarvis.autonomous.service.Stop245
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.4.5 Lane A pure faisla saboot. Caller wiring report me
 * file:line; yahan vyavhaar sakht assert se. */
class Cycle245ATest {

    // 1. A4+N3: canvas tap sirf game+empty+inBounds+
    // non-sensitive; normal mode void tap band kayam.
    @Test fun canvasTapGateSakht() {
        assertTrue(LiveHaathPolicy.canvasTapAllowed(
            gameMode = true, elementsEmpty = true,
            inBounds = true, sensitive = false))
        assertFalse(LiveHaathPolicy.canvasTapAllowed(
            gameMode = false, elementsEmpty = true,
            inBounds = true, sensitive = false))
        assertFalse(LiveHaathPolicy.canvasTapAllowed(
            gameMode = true, elementsEmpty = true,
            inBounds = false, sensitive = false))
        assertFalse(LiveHaathPolicy.canvasTapAllowed(
            gameMode = true, elementsEmpty = true,
            inBounds = true, sensitive = true))
        assertTrue(LiveHaathPolicy.canvasTapAllowed(
            gameMode = false, elementsEmpty = false,
            inBounds = true, sensitive = false))
    }

    // 1. Snapshot race: package badla / element-haalat badli /
    // fresh jaanch fail = purane snapshot par tap band.
    @Test fun snapshotRaceTapBand() {
        fun faisla(freshPkg: String?, freshEmpty: Boolean?) =
            LiveHaathPolicy.canvasTapFaisla246(
                gameMode = true, elementsEmpty = true,
                inBounds = true, freshSensitive = false,
                snapshotPackage = "com.game",
                freshPackage = freshPkg,
                freshElementsEmpty = freshEmpty)
        assertTrue(faisla("com.game", true))
        assertFalse(faisla("com.bank", true))
        assertFalse(faisla("com.game", false))
        assertFalse(faisla(null, true))
        assertFalse(faisla("com.game", null))
        assertTrue(LiveHaathPolicy.snapshotBadla245(
            "a", false, "a", true))
        assertFalse(LiveHaathPolicy.snapshotBadla245(
            "a", false, "a", false))
    }

    // 2. Battery240: idle+na-dekh = poll band; kaam ya dekh
    // me se ek bhi sach = chale.
    @Test fun batteryPollGate() {
        assertFalse(Battery240.pollChale(
            kaamChalRaha = false, userDekhRaha = false))
        assertTrue(Battery240.pollChale(
            kaamChalRaha = true, userDekhRaha = false))
        assertTrue(Battery240.pollChale(
            kaamChalRaha = false, userDekhRaha = true))
        assertTrue(Battery240.pollChale(
            kaamChalRaha = true, userDekhRaha = true))
    }

    // 3. markersThik: asal JS puri, kata hua JS fail.
    @Test fun captchaMarkersSakht() {
        assertTrue(JobCaptcha244.markersThik(JobCaptcha244.JS))
        assertFalse(JobCaptcha244.markersThik(
            JobCaptcha244.JS.replace("'slider'", "'slide'")))
        assertFalse(JobCaptcha244.markersThik(""))
        assertFalse(JobCaptcha244.markersThik(
            "return 'none'"))
    }

    // 4. Boot timeout broadcast khidki (10s) ke andar,
    // timeout line fail-closed (safal daava nahi).
    @Test fun bootTimeoutFailClosed() {
        // Checker B-N1: nested 8s timeout gaya, ghula
        // "timeout/fail (8000ms)" naam jhooth tha — ab
        // asal wajah ke saath sach line.
        val line = Boot245.restoreSachLine(
            null, "IllegalStateException: boom")
        assertFalse(line.contains("8000"))
        assertTrue(line.contains("IllegalStateException"))
        assertTrue(line.contains("fail-closed"))
        assertEquals("ok-result",
            Boot245.restoreSachLine("ok-result"))
    }

    // 5. STOP hadWork: live-tool ya fallback-bolna akela bhi
    // asal kaam; teeno band = false (jhootha tick nahi).
    @Test fun stopHadWorkPura() {
        assertFalse(Stop245.hadWork245(
            engineWork = false, liveToolActive = false,
            fallbackBolRaha = false))
        assertTrue(Stop245.hadWork245(
            engineWork = true, liveToolActive = false,
            fallbackBolRaha = false))
        assertTrue(Stop245.hadWork245(
            engineWork = false, liveToolActive = true,
            fallbackBolRaha = false))
        assertTrue(Stop245.hadWork245(
            engineWork = false, liveToolActive = false,
            fallbackBolRaha = true))
    }

    // 6. Bounce double-bol: wahi line 2s me duplicate, alag
    // line (hash takraav ho tab bhi) duplicate nahi, khidki
    // ke baad wahi line phir bol sakti hai.
    @Test fun bounceDedupePuraText() {
        assertTrue(Bounce245.isDuplicate245(
            "SPEAK", "rok diya", 1_000L,
            "SPEAK", "rok diya", 2_500L))
        // "Aa" aur "BB" ka hashCode ek hai (2112) — purana
        // hash-only dedupe dusri line drop kar deta tha.
        assertEquals("Aa".hashCode(), "BB".hashCode())
        assertFalse(Bounce245.isDuplicate245(
            "SPEAK", "Aa", 1_000L, "SPEAK", "BB", 1_500L))
        assertFalse(Bounce245.isDuplicate245(
            "SPEAK", "rok diya", 1_000L,
            "SPEAK", "rok diya", 3_001L))
        assertFalse(Bounce245.isDuplicate245(
            "SPEAK", "rok diya", 1_000L,
            "FCM", "rok diya", 1_500L))
        assertFalse(Bounce245.isDuplicate245(
            null, null, 0L, "SPEAK", "rok diya", 1_500L))
    }
}
