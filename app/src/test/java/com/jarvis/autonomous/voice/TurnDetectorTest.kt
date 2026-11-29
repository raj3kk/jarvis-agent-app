package com.jarvis.autonomous.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.27.0 — pure JVM tests for the repeat fixes: the R2
 * turn-level dedupe window ([TurnDetector.isRepeatOfCompletedTurn])
 * and the R3 fuzzy echo match ([BargeInDetector.isEchoTranscript]).
 * No Android, no I/O — both are pure functions of their inputs.
 */
class TurnDetectorTest {

    // ---- R2: isRepeatOfCompletedTurn ----

    @Test
    fun repeatWithinWindowMatches() {
        assertTrue(
            TurnDetector.isRepeatOfCompletedTurn(
                "website banao", "website banao", 1_000L, 3_000L
            )
        )
    }

    @Test
    fun repeatAtWindowEdgeMatches() {
        assertTrue(
            TurnDetector.isRepeatOfCompletedTurn(
                "website banao", "website banao", 1_000L, 5_000L
            )
        )
    }

    @Test
    fun repeatOutsideWindowIsNewTurn() {
        assertFalse(
            TurnDetector.isRepeatOfCompletedTurn(
                "website banao", "website banao", 1_000L, 5_001L
            )
        )
    }

    @Test
    fun differentTextIsNotRepeat() {
        assertFalse(
            TurnDetector.isRepeatOfCompletedTurn(
                "dukaan kholo", "website banao", 1_000L, 2_000L
            )
        )
    }

    @Test
    fun repeatMatchesDespiteCaseAndPunctuation() {
        assertTrue(
            TurnDetector.isRepeatOfCompletedTurn(
                "Website banao!", "website banao", 1_000L, 2_000L
            )
        )
    }

    @Test
    fun blankLastCompletedNeverMatches() {
        assertFalse(
            TurnDetector.isRepeatOfCompletedTurn(
                "website banao", null, 1_000L, 2_000L
            )
        )
        assertFalse(
            TurnDetector.isRepeatOfCompletedTurn(
                "website banao", "   ", 1_000L, 2_000L
            )
        )
    }

    // ---- R3: isEchoTranscript, one-token slack ----

    @Test
    fun exactEchoStillMatches() {
        assertTrue(
            BargeInDetector.isEchoTranscript(
                "ho raha hai", "Ho raha hai, main yahin hoon."
            )
        )
    }

    @Test
    fun echoMatchesWithOneDroppedToken() {
        // STT dropped "hai" from Jarvis's spoken ack.
        assertTrue(
            BargeInDetector.isEchoTranscript(
                "ho raha main yahin hoon", "Ho raha hai, main yahin hoon."
            )
        )
    }

    @Test
    fun echoMatchesWithOneSubstitutedToken() {
        // "bus" mistranscribed for spoken "bas" (3 tokens: the
        // one-token slack applies).
        assertTrue(
            BargeInDetector.isEchoTranscript(
                "bus karo abhi", "bas karo abhi"
            )
        )
    }

    @Test
    fun echoMatchesWithOneInsertedToken() {
        // STT added an extra word to Jarvis's spoken line.
        assertTrue(
            BargeInDetector.isEchoTranscript(
                "ho raha hai ji", "ho raha hai"
            )
        )
    }

    @Test
    fun twoTokenMismatchIsNotEcho() {
        // Two words differ — beyond the one-token slack, so this
        // is genuine speech, not Jarvis's tail.
        assertFalse(
            BargeInDetector.isEchoTranscript(
                "ho gaya kal yahin hoon", "Ho raha hai, main yahin hoon."
            )
        )
    }

    @Test
    fun genuineCommandIsNotEcho() {
        assertFalse(
            BargeInDetector.isEchoTranscript(
                "website banao", "Ho raha hai, main yahin hoon."
            )
        )
    }

    @Test
    fun shortTranscriptStaysStrict() {
        // A 2-token transcript gets NO one-token slack: a single
        // shared word ("ho") must not make "ho gaya" an echo of
        // "ho raha hai" — that would swallow a genuine question.
        assertFalse(
            BargeInDetector.isEchoTranscript(
                "ho gaya", "Ho raha hai, main yahin hoon."
            )
        )
    }
}
