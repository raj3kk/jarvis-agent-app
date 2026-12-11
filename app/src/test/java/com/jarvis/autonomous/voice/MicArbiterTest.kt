package com.jarvis.autonomous.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.68.0 (§7.3) — pure JVM tests for MicArbiter handover rules.
 * No Android, no recognizer: the fake control records every
 * stop/restore, so the tests pin the state machine, not the
 * hardware.
 */
class MicArbiterTest {

    private class FakeControl(
        var restoreLoopOk: Boolean = true,
        var stopOk: Boolean = true
    ) : MicControl {
        val stops = ArrayList<MicOwner>()
        val restores = ArrayList<MicOwner>()
        override fun stopOwner(owner: MicOwner): Boolean {
            stops.add(owner)
            return stopOk
        }
        override fun restoreOwner(owner: MicOwner): Boolean {
            restores.add(owner)
            // Mirrors the real FGS control: only LOOP is
            // restorable (a one-shot is transient, a Live session
            // resumes from its own snapshot, a call is never
            // interrupted).
            return restoreLoopOk && owner == MicOwner.LOOP
        }
    }

    private val diagnostics = ArrayList<Triple<String, String, String>>()

    private fun arbiter(control: FakeControl) =
        MicArbiter(control) { tag, code, detail ->
            diagnostics.add(Triple(tag, code, detail))
        }

    @Test
    fun acquireFromFreeTakesOwnership() {
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertEquals(MicOwner.LOOP, arb.currentOwner())
        assertTrue(control.stops.isEmpty())
        assertNull(arb.previousOwner())
    }

    @Test
    fun secondAcquireOfSameOwnerIsRestartOk() {
        // 1.75.0 (VOICE_FIX V2): same-owner acquire is
        // restart-ok (desync self-heal), never a silent
        // refusal that wedges the mic after recreation.
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertEquals(MicOwner.LOOP, arb.currentOwner())
        assertTrue(control.stops.isEmpty())
        assertTrue(diagnostics.any { it.second == "ARBITER_ALREADY_HELD" })
    }

    @Test
    fun holdPreemptsLoopAndReleaseRestoresIt() {
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertTrue(arb.acquire(MicOwner.CHAT_HOLD))
        assertEquals(listOf(MicOwner.LOOP), control.stops)
        assertEquals(MicOwner.LOOP, arb.previousOwner())
        assertEquals(MicOwner.CHAT_HOLD, arb.currentOwner())
        assertTrue(arb.release(MicOwner.CHAT_HOLD))
        assertEquals(listOf(MicOwner.LOOP, MicOwner.CHAT_HOLD), control.stops)
        assertEquals(listOf(MicOwner.LOOP), control.restores)
        assertEquals(MicOwner.LOOP, arb.currentOwner())
        assertNull(arb.previousOwner())
    }

    @Test
    fun ownerStackRestoresLoopThroughChain() {
        // 1.75.0 (VOICE_FIX V2): LOOP -> CHAT_HOLD -> ONE_SHOT
        // must restore LOOP at the end (stack, not one slot).
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertTrue(arb.acquire(MicOwner.CHAT_HOLD))
        assertTrue(arb.acquire(MicOwner.ONE_SHOT))
        assertTrue(arb.release(MicOwner.ONE_SHOT))
        assertEquals(MicOwner.LOOP, arb.currentOwner())
    }

    @Test
    fun releaseOfNonOwnerIsNoop() {
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertFalse(arb.release(MicOwner.CHAT_HOLD))
        assertEquals(MicOwner.LOOP, arb.currentOwner())
        assertTrue(control.stops.isEmpty())
    }

    @Test
    fun callIsNeverPreempted() {
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.CALL))
        assertFalse(arb.acquire(MicOwner.CHAT_HOLD))
        assertFalse(arb.acquire(MicOwner.LOOP))
        assertFalse(arb.acquire(MicOwner.ONE_SHOT))
        assertEquals(MicOwner.CALL, arb.currentOwner())
        assertTrue(control.stops.isEmpty())
        assertTrue(diagnostics.any { it.second == "ARBITER_REFUSED" })
    }

    @Test
    fun liveSessionIsNeverPreempted() {
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.GEMINI_LIVE))
        assertFalse(arb.acquire(MicOwner.CHAT_HOLD))
        assertEquals(MicOwner.GEMINI_LIVE, arb.currentOwner())
    }

    @Test
    fun liveCaptureIsNeverPreempted() {
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LIVE_CAPTURE))
        assertFalse(arb.acquire(MicOwner.LOOP))
        assertEquals(MicOwner.LIVE_CAPTURE, arb.currentOwner())
    }

    @Test
    fun geminiLiveOverLoopSuspendsWithoutStopping() {
        // The loop is suspended by the Live session's own snapshot
        // (pauseForLive), not stopped — the control must NOT see a
        // stopOwner(LOOP) for this handover.
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertTrue(arb.acquire(MicOwner.GEMINI_LIVE))
        assertTrue(control.stops.isEmpty())
        assertEquals(MicOwner.LOOP, arb.previousOwner())
        // Release records the loop back without a control restore
        // (the session already resumed it from its snapshot).
        assertTrue(arb.release(MicOwner.GEMINI_LIVE))
        assertEquals(MicOwner.LOOP, arb.currentOwner())
        assertTrue(control.restores.isEmpty())
    }

    @Test
    fun failedRestoreLeavesMicFree() {
        val control = FakeControl(restoreLoopOk = false)
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertTrue(arb.acquire(MicOwner.CHAT_HOLD))
        assertTrue(arb.release(MicOwner.CHAT_HOLD))
        assertNull(arb.currentOwner())
        assertTrue(diagnostics.any { it.second == "ARBITER_RESTORE_FAILED" })
    }

    @Test
    fun stopFailureRefusesAcquire() {
        val control = FakeControl(stopOk = false)
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertFalse(arb.acquire(MicOwner.CHAT_HOLD))
        assertEquals(MicOwner.LOOP, arb.currentOwner())
        assertTrue(diagnostics.any { it.second == "ARBITER_STOP_FAILED" })
    }

    @Test
    fun releaseAllStopsWithoutRestoring() {
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertTrue(arb.acquire(MicOwner.CHAT_HOLD))
        assertTrue(arb.releaseAll())
        assertNull(arb.currentOwner())
        assertNull(arb.previousOwner())
        assertTrue(control.restores.isEmpty())
        assertFalse(arb.releaseAll())
    }

    @Test
    fun abandonForgetsWithoutStoppingOrRestoring() {
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertTrue(arb.acquire(MicOwner.GEMINI_LIVE))
        arb.abandon(MicOwner.GEMINI_LIVE)
        assertNull(arb.currentOwner())
        assertNull(arb.previousOwner())
        assertTrue(control.stops.isEmpty())
        assertTrue(control.restores.isEmpty())
    }

    @Test
    fun oneShotPreemptsHoldAndRestoresLoopBeneath() {
        // 1.75.0 (VOICE_FIX V2): a one-shot cannot restore a
        // hold (its session is gone), but the owner STACK
        // walks down to the LOOP beneath — mic never wedges
        // free while the loop was on.
        val control = FakeControl()
        val arb = arbiter(control)
        assertTrue(arb.acquire(MicOwner.LOOP))
        assertTrue(arb.acquire(MicOwner.CHAT_HOLD))
        assertTrue(arb.acquire(MicOwner.ONE_SHOT))
        assertEquals(MicOwner.CHAT_HOLD, arb.previousOwner())
        assertTrue(arb.release(MicOwner.ONE_SHOT))
        assertEquals(MicOwner.LOOP, arb.currentOwner())
    }
}
