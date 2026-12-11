package com.jarvis.autonomous.ui

import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.PlaybackState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.68.0 (§1.2) — pure JVM tests for the 3D clip resolver.
 * No Android, no Filament: the resolver is the ONLY place that
 * maps live machine state onto the five GLB clips.
 */
class Jarvis3dClipsTest {

    @Test
    fun speakingIsTruePlaybackOnly() {
        // SPEAKING is true playback, never AgentRunState.SPEAKING
        // (WAVE-2 rule) — the mouth opens only while audio really
        // plays.
        assertEquals(
            Jarvis3dClip.SPEAK,
            Jarvis3dClipResolver.baseClip(AgentRunState.IDLE, PlaybackState.SPEAKING)
        )
        assertEquals(
            Jarvis3dClip.IDLE,
            Jarvis3dClipResolver.baseClip(AgentRunState.SPEAKING, PlaybackState.IDLE)
        )
    }

    @Test
    fun allSteadyStatesResolveToIdle() {
        for (state in AgentRunState.entries) {
            assertEquals(
                "state $state must be Idle (not speaking)",
                Jarvis3dClip.IDLE,
                Jarvis3dClipResolver.baseClip(state, PlaybackState.IDLE)
            )
        }
        assertEquals(
            Jarvis3dClip.IDLE,
            Jarvis3dClipResolver.baseClip(AgentRunState.THINKING, PlaybackState.PREPARING)
        )
    }

    @Test
    fun baseClipNeverReturnsOverlayOrGesture() {
        for (state in AgentRunState.entries) {
            val clip = Jarvis3dClipResolver.baseClip(state, PlaybackState.IDLE)
            assertTrue(clip == Jarvis3dClip.IDLE || clip == Jarvis3dClip.SPEAK)
        }
        assertEquals(
            Jarvis3dClip.SPEAK,
            Jarvis3dClipResolver.baseClip(AgentRunState.EXECUTING_STEP, PlaybackState.SPEAKING)
        )
    }

    @Test
    fun waveOnlyOnFirstIdleToListening() {
        assertTrue(
            Jarvis3dClipResolver.shouldWave(
                AgentRunState.IDLE, AgentRunState.LISTENING, alreadyWaved = false
            )
        )
        assertFalse(
            Jarvis3dClipResolver.shouldWave(
                AgentRunState.IDLE, AgentRunState.LISTENING, alreadyWaved = true
            )
        )
        assertFalse(
            Jarvis3dClipResolver.shouldWave(
                AgentRunState.THINKING, AgentRunState.LISTENING, alreadyWaved = false
            )
        )
        assertFalse(
            Jarvis3dClipResolver.shouldWave(
                AgentRunState.IDLE, AgentRunState.THINKING, alreadyWaved = false
            )
        )
    }

    @Test
    fun bowOnlyOnTaskCompletion() {
        assertTrue(
            Jarvis3dClipResolver.shouldBow(
                AgentRunState.EXECUTING_STEP, AgentRunState.IDLE
            )
        )
        // A plain reply never bows.
        assertFalse(
            Jarvis3dClipResolver.shouldBow(AgentRunState.THINKING, AgentRunState.IDLE)
        )
        assertFalse(
            Jarvis3dClipResolver.shouldBow(AgentRunState.SPEAKING, AgentRunState.IDLE)
        )
        assertFalse(
            Jarvis3dClipResolver.shouldBow(
                AgentRunState.EXECUTING_STEP, AgentRunState.LISTENING
            )
        )
    }

    @Test
    fun blinkDelayIsFourToSixSeconds() {
        assertEquals(4_000L, Jarvis3dClipResolver.nextBlinkDelayMs(0.0))
        assertEquals(6_000L, Jarvis3dClipResolver.nextBlinkDelayMs(1.0))
        assertEquals(5_000L, Jarvis3dClipResolver.nextBlinkDelayMs(0.5))
        assertEquals(4_000L, Jarvis3dClipResolver.nextBlinkDelayMs(-1.0))
        assertEquals(6_000L, Jarvis3dClipResolver.nextBlinkDelayMs(2.0))
    }

    @Test
    fun crossFadeIs300Ms() {
        assertEquals(300L, Jarvis3dClipResolver.CROSS_FADE_MS)
    }

    @Test
    fun byGlbNameFindsAllFiveClips() {
        assertEquals(Jarvis3dClip.IDLE, Jarvis3dClip.byGlbName("Idle"))
        assertEquals(Jarvis3dClip.SPEAK, Jarvis3dClip.byGlbName("Speak"))
        assertEquals(Jarvis3dClip.BLINK, Jarvis3dClip.byGlbName("Blink"))
        assertEquals(Jarvis3dClip.WAVE, Jarvis3dClip.byGlbName("Wave"))
        assertEquals(Jarvis3dClip.BOW, Jarvis3dClip.byGlbName("Bow"))
        assertEquals(Jarvis3dClip.IDLE, Jarvis3dClip.byGlbName("idle"))
        assertNull(Jarvis3dClip.byGlbName("Listening"))
        assertNull(Jarvis3dClip.byGlbName(""))
    }

    @Test
    fun clipLoopFlagsMatchGlb() {
        assertTrue(Jarvis3dClip.IDLE.loop)
        assertTrue(Jarvis3dClip.SPEAK.loop)
        assertFalse(Jarvis3dClip.BLINK.loop)
        assertFalse(Jarvis3dClip.WAVE.loop)
        assertFalse(Jarvis3dClip.BOW.loop)
    }
}
