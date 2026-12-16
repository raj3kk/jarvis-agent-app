package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 2.1.1-PRO vc176 — signin/fetch/queue root fix.
 * User report 2026-12-16 22:27 IST: signin teeno me nahi hota,
 * lagta hai signin wala browser alag hai; fetch bina matlab;
 * queue bina matlab.
 */
class Brain2110Test {

    // Signin asal SDK login lanes me hi — alag browser kabhi nahi.
    @Test fun signinLaneKeysAsalLoginLane() {
        assertEquals("Gemini|login", Brain211Policy.signinLaneKey("Gemini"))
        assertEquals("Flow|login", Brain211Policy.signinLaneKey("Flow"))
        assertEquals("ChatGPT|login", Brain211Policy.signinLaneKey("ChatGPT"))
        assertEquals(listOf("Gemini", "Flow", "ChatGPT"),
            Brain211Policy.signinProviders())
        // Har provider apni lane — ek WebView me teeno ghumana band.
        assertEquals(3, Brain211Policy.signinProviders()
            .map { Brain211Policy.signinLaneKey(it) }.distinct().size)
    }

    // Idle me fetch zero: tick sirf kaam/signin chalte hue.
    @Test fun idleFetchZero() {
        assertFalse(Brain211Policy.shouldTick(busy = false, signinBusy = false))
        assertTrue(Brain211Policy.shouldTick(busy = true, signinBusy = false))
        assertTrue(Brain211Policy.shouldTick(busy = false, signinBusy = true))
        assertFalse(Brain211Policy.warmLaneOnOpen())
    }

    // Queue sirf bhaari user kaam; chat/decide queue bahar.
    @Test fun queueSirfBhaariKaam() {
        assertTrue(Brain211Policy.queueYogya(BrainWork.IMAGE))
        assertTrue(Brain211Policy.queueYogya(BrainWork.VIDEO))
        assertTrue(Brain211Policy.queueYogya(BrainWork.FILE))
        assertTrue(Brain211Policy.queueYogya(BrainWork.WEBSITE))
        assertFalse(Brain211Policy.queueYogya(BrainWork.CHAT))
        assertFalse(Brain211Policy.queueYogya(BrainWork.DECIDE))
        assertFalse(Brain211Policy.queueYogya(BrainWork.LIVE_INFO))
        assertFalse(Brain211Policy.queueYogya(BrainWork.EXECUTOR))
    }

    // Position line saaf: chal raha + aage kitne, shor nahi.
    @Test fun queuePositionSaaf() {
        assertEquals("", Brain211Policy.positionLine(running = 0, waitingBefore = 0))
        assertTrue(Brain211Policy.positionLine(1, 0).contains("agla"))
        assertTrue(Brain211Policy.positionLine(1, 2).contains("2"))
    }

    // Purana pending kaam login par bina bole nahi chalega.
    @Test fun pendingFreshness() {
        val now = 10_000_000L
        assertTrue(Brain211Policy.pendingFresh(now - 5 * 60_000L, now))
        assertFalse(Brain211Policy.pendingFresh(now - 2 * 60 * 60_000L, now))
        assertFalse(Brain211Policy.pendingFresh(0L, now))
    }

    // Preview front: login lane guest se pehle.
    @Test fun previewLoginLanePehle() {
        val keys = listOf("Gemini|guest", "Gemini|login", "ChatGPT|guest")
        assertEquals("Gemini|login",
            BrainTestPolicy.activeLaneKey("", "", keys))
        assertEquals("ChatGPT|guest",
            BrainTestPolicy.activeLaneKey("chatgpt", "guest", keys))
    }
}
