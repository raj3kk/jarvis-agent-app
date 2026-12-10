package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenSettleTest {

    @Test fun `settled after 600ms without a UI event`() {
        assertTrue(ScreenSettle.isSettled(lastUiEventMs = 1000L, nowMs = 1600L))
        assertFalse(ScreenSettle.isSettled(lastUiEventMs = 1000L, nowMs = 1599L))
    }

    @Test fun `looksSettled needs 150ms quiet`() {
        assertFalse(ScreenSettle.looksSettled(1000L, 1100L, "a", "a", 200L))
        assertTrue(ScreenSettle.looksSettled(1000L, 1200L, "a", "a", 200L))
    }

    @Test fun `remainingMs respects the 1500ms cap`() {
        // Waiting since 0, last event at 1400, now 1500: cap is hit, proceed.
        assertEquals(0L, ScreenSettle.remainingMs(lastUiEventMs = 1400L, nowMs = 1500L, waitStartedMs = 0L))
        // Last event 100ms ago, waited 100ms: 500ms left by the event rule.
        assertEquals(500L, ScreenSettle.remainingMs(lastUiEventMs = 1000L, nowMs = 1100L, waitStartedMs = 1000L))
    }

    @Test fun `speculation restarts cap at 2`() {
        assertTrue(ScreenSettle.mayRestartSpeculation(0))
        assertTrue(ScreenSettle.mayRestartSpeculation(1))
        assertFalse(ScreenSettle.mayRestartSpeculation(2))
    }
}
