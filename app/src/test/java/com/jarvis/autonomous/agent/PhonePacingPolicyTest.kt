package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhonePacingPolicyTest {

    @Test fun `gap after a tap is 400ms`() {
        assertEquals(400L, PhonePacingPolicy.gapFor(PhonePacingPolicy.OutwardAction.TAP))
        assertEquals(900L, PhonePacingPolicy.gapFor(PhonePacingPolicy.OutwardAction.SUBMIT))
    }

    @Test fun `remainingMs counts down from the last outward action`() {
        val remaining = PhonePacingPolicy.remainingMs(
            PhonePacingPolicy.OutwardAction.TAP, lastActionMs = 1000L, nowMs = 1200L
        )
        assertEquals(200L, remaining)
        assertEquals(
            0L,
            PhonePacingPolicy.remainingMs(PhonePacingPolicy.OutwardAction.TAP, 1000L, 1500L)
        )
    }

    @Test fun `no last action means go`() {
        assertEquals(0L, PhonePacingPolicy.remainingMs(null, 0L, 1000L))
    }

    @Test fun `batch reread waits 150ms up to 3s total`() {
        assertTrue(PhonePacingPolicy.mayRereadTree(batchStartedMs = 0L, lastReadMs = 0L, nowMs = 150L))
        assertTrue(!PhonePacingPolicy.mayRereadTree(batchStartedMs = 0L, lastReadMs = 0L, nowMs = 100L))
        assertTrue(PhonePacingPolicy.mayRereadTree(batchStartedMs = 0L, lastReadMs = 2900L, nowMs = 3000L))
    }
}
