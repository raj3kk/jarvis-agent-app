package com.jarvis.autonomous.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.3-PRO: JVM tests for the pure TTS listen gate. Deterministic
 * (explicit nowMs) — no clock, no Android, no device.
 */
class TtsListenGateTest {

    @Test
    fun `fresh gate is not suspended`() {
        val gate = TtsListenGate()
        assertFalse(gate.isSuspended(1_000_000L))
        assertEquals(0L, gate.delayUntilResumeMs(1_000_000L))
    }

    @Test
    fun `suspended while speaking`() {
        val gate = TtsListenGate()
        gate.onSpeakStart()
        assertTrue(gate.isSuspended(1_000_000L))
        assertEquals(-1L, gate.delayUntilResumeMs(1_000_000L))
    }

    @Test
    fun `still suspended inside the tail gate after speak end`() {
        val gate = TtsListenGate()
        gate.onSpeakStart()
        gate.onSpeakEnd(10_000L)
        // 1 ms into the gate.
        assertTrue(gate.isSuspended(10_001L))
        assertEquals(499L, gate.delayUntilResumeMs(10_001L))
        // Last ms of the gate.
        assertTrue(gate.isSuspended(10_499L))
        assertEquals(1L, gate.delayUntilResumeMs(10_499L))
    }

    @Test
    fun `listening resumes exactly at the end of the tail gate`() {
        val gate = TtsListenGate()
        gate.onSpeakStart()
        gate.onSpeakEnd(10_000L)
        assertFalse(gate.isSuspended(10_500L))
        assertEquals(0L, gate.delayUntilResumeMs(10_500L))
        assertFalse(gate.isSuspended(11_000L))
    }

    @Test
    fun `a second speak inside the gate restarts the tail`() {
        val gate = TtsListenGate()
        gate.onSpeakStart()
        gate.onSpeakEnd(10_000L)
        // Second speak starts 200 ms into the first gate.
        gate.onSpeakStart()
        assertTrue(gate.isSuspended(10_200L))
        assertEquals(-1L, gate.delayUntilResumeMs(10_200L))
        // It ends at 12_000 — the gate restarts from there, not
        // from the first speak's end.
        gate.onSpeakEnd(12_000L)
        assertTrue(gate.isSuspended(12_499L))
        assertFalse(gate.isSuspended(12_500L))
    }

    @Test
    fun `speak end without a start still gates the tail`() {
        // Defensive: a stray onSpeakEnd (e.g. a finally after a
        // dropped speak) must still hold the gate — never listen
        // into a just-ended utterance.
        val gate = TtsListenGate()
        gate.onSpeakEnd(10_000L)
        assertTrue(gate.isSuspended(10_250L))
        assertFalse(gate.isSuspended(10_500L))
    }

    @Test
    fun `default gate is 500ms`() {
        assertEquals(500L, TtsListenGate.TTS_TAIL_GATE_MS)
    }
}
