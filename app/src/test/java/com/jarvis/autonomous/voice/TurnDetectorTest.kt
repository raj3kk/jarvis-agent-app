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

    // ---- 1.28.0 (F6): fuzzy R2 dedupe, one-token slack ----

    @Test
    fun repeatMatchesWithOneDroppedToken() {
        // Late final dropped "hai" vs the partial-built turn.
        assertTrue(
            TurnDetector.isRepeatOfCompletedTurn(
                "ho raha main yahin hoon", "ho raha hai main yahin hoon",
                1_000L, 2_000L
            )
        )
    }

    @Test
    fun repeatMatchesWithOneSubstitutedToken() {
        // Late final swapped one word ("karo" for "banao").
        assertTrue(
            TurnDetector.isRepeatOfCompletedTurn(
                "website karo abhi", "website banao abhi",
                1_000L, 2_000L
            )
        )
    }

    @Test
    fun repeatMatchesWithOneInsertedToken() {
        // Late final added one word ("abhi") to the turn.
        assertTrue(
            TurnDetector.isRepeatOfCompletedTurn(
                "website banao abhi", "website banao",
                1_000L, 2_000L
            )
        )
    }

    @Test
    fun repeatMatchesWithOneTokenDroppedFromCompleted() {
        // The other direction: the completed turn is the longer
        // side (late final dropped "abhi").
        assertTrue(
            TurnDetector.isRepeatOfCompletedTurn(
                "website banao", "website banao abhi",
                1_000L, 2_000L
            )
        )
    }

    @Test
    fun shortCommandsStayStrictAfterFuzzyDedupe() {
        // 2-token commands get NO one-token slack: one shared
        // word must not make two different short commands the
        // same turn.
        assertFalse(
            TurnDetector.isRepeatOfCompletedTurn(
                "ho gaya", "ho raha hai", 1_000L, 2_000L
            )
        )
        assertFalse(
            TurnDetector.isRepeatOfCompletedTurn(
                "website kholo", "website banao", 1_000L, 2_000L
            )
        )
    }

    @Test
    fun twoTokenDifferenceIsNotRepeat() {
        // Two words differ — beyond the one-token slack, so this
        // is a genuine new turn, not a late final.
        assertFalse(
            TurnDetector.isRepeatOfCompletedTurn(
                "youtube band karo abhi", "website banao abhi",
                1_000L, 2_000L
            )
        )
    }

    // ---- 1.28.0 (F18): partial-keyword barge-in fast path ----

    @Test
    fun partialBargeInFiresOnLeadingKeyword() {
        // Partial "ruk ja" mid-speak, loud enough, no echo.
        assertTrue(
            BargeInDetector.isPartialBargeIn(
                "ruk ja", true, "ho raha hai main yahin hoon",
                -50.0f, -60.0f
            )
        )
    }

    @Test
    fun partialBargeInFiresOnBareKeyword() {
        assertTrue(
            BargeInDetector.isPartialBargeIn(
                "bas", true, "ho raha hai main yahin hoon",
                -50.0f, -60.0f
            )
        )
    }

    @Test
    fun partialBargeInIgnoresNonLeadingKeyword() {
        // Keyword mid-transcript is not an interruption.
        assertFalse(
            BargeInDetector.isPartialBargeIn(
                "youtube ruk ja", true, "ho raha hai main yahin hoon",
                -50.0f, -60.0f
            )
        )
    }

    @Test
    fun partialBargeInIgnoresEcho() {
        // Jarvis's own spoken line starts with the keyword —
        // echo, not the user.
        assertFalse(
            BargeInDetector.isPartialBargeIn(
                "ruk gaya", true, "ruk gaya, ab aage badhte hain",
                -50.0f, -60.0f
            )
        )
    }

    @Test
    fun partialBargeInNeedsKnownLoudRms() {
        // Unknown RMS never passes, same as the finals path.
        assertFalse(
            BargeInDetector.isPartialBargeIn(
                "ruk ja", true, "ho raha hai main yahin hoon",
                null, -60.0f
            )
        )
        // Quiet user (under the 3 dB margin) never passes.
        assertFalse(
            BargeInDetector.isPartialBargeIn(
                "ruk ja", true, "ho raha hai main yahin hoon",
                -58.0f, -60.0f
            )
        )
    }

    @Test
    fun partialBargeInNeedsSpeaking() {
        assertFalse(
            BargeInDetector.isPartialBargeIn(
                "ruk ja", false, "ho raha hai main yahin hoon",
                -50.0f, -60.0f
            )
        )
    }

    @Test
    fun finalsBargeInUnchangedAfterCoreSplit() {
        // The 1.28.0 core extraction must not change the finals
        // path: same gates, same outcome.
        assertTrue(
            BargeInDetector.isBargeIn(
                "ruk ja", true, "ho raha hai main yahin hoon",
                -50.0f, -60.0f
            )
        )
        assertFalse(
            BargeInDetector.isBargeIn(
                "youtube ruk ja", true, "ho raha hai main yahin hoon",
                -50.0f, -60.0f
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
    fun threeTokenMismatchIsNotEcho() {
        // 1.34.1 (E1): the echo gate now tolerates TWO mismatched
        // tokens, so this case moved to three — beyond the slack,
        // this is genuine speech, not Jarvis's tail.
        assertFalse(
            BargeInDetector.isEchoTranscript(
                "ho gaya kal parso aaj", "Ho raha hai, main yahin hoon."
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
