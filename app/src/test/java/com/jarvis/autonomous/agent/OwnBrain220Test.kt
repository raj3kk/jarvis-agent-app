package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.2.0-PRO vc179 — SDK hatao, Jarvis ka khud ka system.
 * User order 2026-12-17 13:51 IST: SDK pura nikalo, Gemini +
 * AI Mode + ChatGPT + Flow khud ke lane se, ek signin se sab
 * Sign in with Google, login baad API key khud create+set,
 * tab tak AI Mode guest.
 */
class OwnBrain220Test {

    @Test fun laneKeysApni() {
        assertEquals("Gemini|login", OwnBrainPolicy.laneKey("gemini", "login"))
        assertEquals("Flow|login", OwnBrainPolicy.laneKey("flow", "login"))
        assertEquals("ChatGPT|login", OwnBrainPolicy.laneKey("chatgpt", "login"))
        assertEquals("AIMode|guest", OwnBrainPolicy.laneKey("aimode", "guest"))
        assertEquals("Gemini|guest", OwnBrainPolicy.laneKey("gemini", "guest"))
    }

    @Test fun modeResolveSach() {
        // AI Mode hamesha guest (tab tak guest use hoga).
        assertEquals("guest", OwnBrainPolicy.resolveMode("aimode", "login", true))
        // Flow login hi; login na ho to human_required, guest koshish nahi.
        assertEquals("login", OwnBrainPolicy.resolveMode("flow", "auto", true))
        assertEquals("login", OwnBrainPolicy.resolveMode("flow", "auto", false))
        // Auto: login hai to login, nahi to guest.
        assertEquals("login", OwnBrainPolicy.resolveMode("gemini", "auto", true))
        assertEquals("guest", OwnBrainPolicy.resolveMode("gemini", "auto", false))
        assertEquals("guest", OwnBrainPolicy.resolveMode("chatgpt", "guest", true))
    }

    @Test fun providerUrls() {
        assertTrue(OwnBrainPolicy.providerUrl("gemini").contains("gemini.google.com"))
        assertTrue(OwnBrainPolicy.providerUrl("chatgpt").contains("chatgpt.com"))
        assertTrue(OwnBrainPolicy.providerUrl("flow").contains("labs.google"))
        assertTrue(OwnBrainPolicy.providerUrl("aimode").contains("google.com/search"))
        assertTrue(OwnBrainPolicy.providerUrl("aimode").contains("udm=50"))
    }

    @Test fun signinKramEkBaarSab() {
        assertEquals(listOf("Gemini", "Flow", "ChatGPT"),
            OwnBrainPolicy.signinOrder())
        // 2.3.5: loggedIn = Gemini pakka (Audit A Jad 5),
        // teeno daava alag; google pakka bina mark nahi.
        assertTrue(OwnBrainPolicy.shouldMarkLoggedIn(true, listOf("Gemini")))
        assertFalse(OwnBrainPolicy.shouldMarkLoggedIn(true, listOf("Flow")))
        assertTrue(OwnBrainPolicy.shouldMarkLoggedIn(true,
            listOf("Gemini", "Flow", "ChatGPT")))
        assertFalse(OwnBrainPolicy.shouldMarkLoggedIn(false, listOf("Gemini")))
        assertFalse(OwnBrainPolicy.shouldMarkLoggedIn(true, emptyList()))
    }

    @Test fun apiKeyGate() {
        // Key khud create sirf login ke baad; guest me sach mana.
        assertTrue(OwnBrainPolicy.keyCreateAllowed(loggedIn = true))
        assertFalse(OwnBrainPolicy.keyCreateAllowed(loggedIn = false))
        assertTrue(OwnBrainPolicy.guestSachLine().contains("AI Mode guest"))
    }

    @Test fun replySthirPehchan() {
        // Jawab sthir: wahi text lagatar + generating band.
        assertTrue(OwnBrainPolicy.replyStable("jawab", "jawab", generating = false))
        assertFalse(OwnBrainPolicy.replyStable("jawab", "jawab aur", generating = false))
        assertFalse(OwnBrainPolicy.replyStable("jawab", "jawab", generating = true))
        assertFalse(OwnBrainPolicy.replyStable("", "", generating = false))
        // Prompt ki goonj jawab nahi.
        assertTrue(OwnBrainPolicy.isEcho("video banao", "video banao"))
        assertFalse(OwnBrainPolicy.isEcho("video ban gaya bhai", "video banao"))
    }

    @Test fun mediaPehchan() {
        assertEquals("image", OwnBrainPolicy.mediaKind("https://x/y.png"))
        assertEquals("video", OwnBrainPolicy.mediaKind("https://x/y.mp4?tok=1"))
        assertEquals("", OwnBrainPolicy.mediaKind("https://x/page"))
    }

    @Test fun versionApnaSdkNahi() {
        val v = OwnBrainPolicy.versionLine()
        assertTrue(v.contains("Jarvis"))
        assertFalse(v.contains("SDK"))
    }
}
