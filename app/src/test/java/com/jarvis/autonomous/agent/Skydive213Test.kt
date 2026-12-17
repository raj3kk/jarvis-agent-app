package com.jarvis.autonomous.agent

import org.junit.Assert.*
import org.junit.Test

class Skydive213Test {
    @Test fun g6_voiceModesParse() {
        assertEquals(Skydive213Policy.SpeedMode.SAVDHAAN, Skydive213Policy.parseModeCommand("savdhaan mode karo"))
        assertEquals(Skydive213Policy.SpeedMode.TEZ, Skydive213Policy.parseModeCommand("tez mode"))
        assertEquals(Skydive213Policy.SpeedMode.AAM, Skydive213Policy.parseModeCommand("aam mode par wapas"))
        assertNull(Skydive213Policy.parseModeCommand("youtube kholo tez"))
    }
    @Test fun g6_sensitiveGateNeverOff() {
        for (m in Skydive213Policy.SpeedMode.entries)
            assertTrue(Skydive213Policy.needsConfirm(m, sensitive = true, outward = false, confirmPrefOn = false))
    }
    @Test fun g6_savdhaanEveryOutwardTezOnlySensitive() {
        assertTrue(Skydive213Policy.needsConfirm(Skydive213Policy.SpeedMode.SAVDHAAN, false, true, true))
        assertFalse(Skydive213Policy.needsConfirm(Skydive213Policy.SpeedMode.TEZ, false, true, true))
        assertFalse(Skydive213Policy.needsConfirm(Skydive213Policy.SpeedMode.AAM, false, true, true))
        assertFalse(Skydive213Policy.needsConfirm(Skydive213Policy.SpeedMode.SAVDHAAN, false, false, true))
    }
    @Test fun g1_gheraDurationAndSensitiveScreen() {
        assertEquals(300L, Skydive213Policy.gheraMs(Skydive213Policy.SpeedMode.AAM))
        assertTrue(Skydive213Policy.gheraMs(Skydive213Policy.SpeedMode.SAVDHAAN) > 300L)
        assertTrue(Skydive213Policy.isSensitiveScreen("Enter OTP 123456"))
        assertTrue(Skydive213Policy.isSensitiveScreen("UPI PIN daalo"))
        assertFalse(Skydive213Policy.isSensitiveScreen("YouTube home videos"))
        assertFalse(Skydive213Policy.showGhera(sensitiveScreen = true))
        assertTrue(Skydive213Policy.showGhera(sensitiveScreen = false))
    }
    @Test fun g2_annotationExpiry() {
        assertEquals(5000L, Skydive213Policy.ANNOTATION_MS)
        assertTrue(Skydive213Policy.annotationAlive(1000L, 5999L))
        assertFalse(Skydive213Policy.annotationAlive(1000L, 6000L))
        assertEquals("ye wala button", Skydive213Policy.cleanNote("  ye   wala button  "))
        assertTrue(Skydive213Policy.cleanNote("x".repeat(200)).length <= 80)
    }
    @Test fun g3_stopSummaryAndTakeover() {
        val s = Skydive213Policy.stopSummary(done = listOf("YouTube khola"), pending = "video tap")
        assertTrue(s.contains("roka")); assertTrue(s.contains("YouTube khola")); assertTrue(s.contains("video tap"))
        assertTrue(Skydive213Policy.isResumeCommand("wahi se aage karo"))
        assertTrue(Skydive213Policy.takeoverAsk("video chalao").contains("wahi se aage karun"))
        assertFalse(Skydive213Policy.isResumeCommand("naya kaam karo"))
    }
    @Test fun g3_stopSignal() {
        StopSignal.clear(); assertFalse(StopSignal.isStopped())
        StopSignal.requestStop(); assertTrue(StopSignal.isStopped())
        StopSignal.clear(); assertFalse(StopSignal.isStopped())
    }
    @Test fun g4_liveTruthLine() {
        val l = Skydive213Policy.liveTruthLine()
        for (w in listOf("torch", "volume", "media", "Gmail", "Drive", "Google", "9 minute", "free"))
            assertTrue("$w missing in: $l", l.contains(w, ignoreCase = true))
        assertFalse(l.contains("koi action nahi hoga"))
    }
    @Test fun g5_noStore() {
        assertTrue(Skydive213Policy.parseNoStoreCommand("no-store mode on karo") == true)
        assertTrue(Skydive213Policy.parseNoStoreCommand("no store band karo") == false)
        assertNull(Skydive213Policy.parseNoStoreCommand("youtube kholo"))
        assertFalse(Skydive213Policy.mayPersistChat(noStore = true))
        assertFalse(Skydive213Policy.maySendOcrToHub(noStore = true))
        assertTrue(Skydive213Policy.mayPersistChat(noStore = false))
        assertTrue(Skydive213Policy.noStoreOffLine(12).contains("kuch rakha nahi"))
    }
    @Test fun g6_pacingScale() {
        assertTrue(Skydive213Policy.pacingScale(Skydive213Policy.SpeedMode.TEZ) < 1.0)
        assertTrue(Skydive213Policy.pacingScale(Skydive213Policy.SpeedMode.SAVDHAAN) > 1.0)
        assertEquals(1.0, Skydive213Policy.pacingScale(Skydive213Policy.SpeedMode.AAM), 0.001)
        // tez me bhi gap 0 nahi (bot-risk)
        assertTrue(Skydive213Policy.scaledGapMs(400L, Skydive213Policy.SpeedMode.TEZ) >= 120L)
    }
}
