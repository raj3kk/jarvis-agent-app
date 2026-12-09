package com.jarvis.autonomous.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.18-PRO (vc 100) — SwaraTtsClient.isPreAudioFailure
 * unit tests (pure JVM). The S-C first-failure gate: a failed
 * speak is safe to retry + fall back on only when nothing was
 * heard yet. Connect / timeout / no-audio are pre-audio by
 * construction; a synthesize failure is ambiguous from its
 * code alone (it fires both before first audio and
 * mid-stream), so the gate reads whether any audio played.
 * The 2026-12-09 20:21 report (cause=synthesize, SPK_END
 * ok=false, nothing heard) must retry + fall back, not stay
 * silent; a synthesize failure after audio played must not
 * replay the whole text.
 */
class SwaraPreAudioFailureTest {

    @Test
    fun connectTimeoutNoAudioArePreAudio() {
        assertTrue(SwaraTtsClient.isPreAudioFailure(SwaraTtsClient.FAIL_CONNECT, false))
        assertTrue(SwaraTtsClient.isPreAudioFailure(SwaraTtsClient.FAIL_CONNECT, true))
        assertTrue(SwaraTtsClient.isPreAudioFailure(SwaraTtsClient.FAIL_TIMEOUT, false))
        assertTrue(SwaraTtsClient.isPreAudioFailure(SwaraTtsClient.FAIL_NO_AUDIO, false))
        assertTrue(SwaraTtsClient.isPreAudioFailure(SwaraTtsClient.FAIL_NO_AUDIO, null))
    }

    @Test
    fun synthesizePreAudioRetries() {
        // The reported failure: synthesize, nothing heard.
        assertTrue(SwaraTtsClient.isPreAudioFailure(SwaraTtsClient.FAIL_SYNTHESIZE, false))
        assertTrue(SwaraTtsClient.isPreAudioFailure(SwaraTtsClient.FAIL_SYNTHESIZE, null))
    }

    @Test
    fun synthesizeMidStreamDoesNotRetry() {
        // Partial audio already played — a retry would replay
        // the whole text from the start.
        assertFalse(SwaraTtsClient.isPreAudioFailure(SwaraTtsClient.FAIL_SYNTHESIZE, true))
    }

    @Test
    fun cancelledAndUnknownNeverRetry() {
        assertFalse(SwaraTtsClient.isPreAudioFailure(SwaraTtsClient.FAIL_CANCELLED, false))
        assertFalse(SwaraTtsClient.isPreAudioFailure(SwaraTtsClient.FAIL_CANCELLED, null))
        assertFalse(SwaraTtsClient.isPreAudioFailure(null, false))
        assertFalse(SwaraTtsClient.isPreAudioFailure("SOMETHING_ELSE", false))
    }
}
