package com.jarvis.autonomous.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.34.1 (E7) — ported from the 2026-12-07 self-talk probe
 * (SelfTalkProbe.kt): realistic STT mishearings of Jarvis's own
 * TTS output must be caught by the echo gate, and genuine user
 * speech must still pass. Plus the E2 tail-final hold rule
 * (pure helpers in TurnDetector.kt).
 */
class SelfTalkEchoTest {

    // ---- E1: two-token echo tolerance (P2, P5, P6) ----

    @Test
    fun twoMisheardWordsInGreetingAreEcho() {
        // P2: hi/hii + seen/scene — two mishearings.
        assertTrue(
            BargeInDetector.isEchoTranscript(
                "Hi bhai batao kya seen hai aaj",
                "Hii bhai! Batao, kya scene hai aaj"
            )
        )
    }

    @Test
    fun jsonFragmentWithTwoMishearingsIsEcho() {
        // P5: a streamed raw-JSON fragment read aloud, heard back
        // with two mishearings.
        val jsonFrag = "{\"reply\": \"Hii bhai! Batao, kya scene hai aaj, koi app kholna hai ya website banani hai?\", \"thought\": \"Casual greeting...\"}"
        assertTrue(
            BargeInDetector.isEchoTranscript(
                "reply hi bhai batao kya seen hai aaj koi app kholna hai ya website banani hai thought casual greeting",
                jsonFrag
            )
        )
    }

    @Test
    fun repeatDedupeWithTwoMishearingsIsRepeat() {
        // P6: the R2 just-completed-turn dedupe with the same
        // two-mishearing shape.
        val now = System.currentTimeMillis()
        assertTrue(
            TurnDetector.isRepeatOfCompletedTurn(
                "Hi bhai batao kya seen hai aaj",
                "Hii bhai! Batao, kya scene hai aaj",
                now - 1_000L, now
            )
        )
    }

    @Test
    fun threeMisheardWordsAreNotEcho() {
        // The boundary: three mismatches still fail, so genuine
        // speech stays safe.
        assertFalse(
            BargeInDetector.isEchoTranscript(
                "Hi bhai batao kya seen hai kal",
                "Hii bhai! Batao, kya scene hai aaj"
            )
        )
    }

    // ---- E1: short-transcript near-miss slack (P1, P4) ----

    @Test
    fun shortNearMissSubstitutionIsEcho() {
        // P1: "bus karo" for spoken "bas karo" — one letter off.
        assertTrue(BargeInDetector.isEchoTranscript("bus karo", "bas karo"))
    }

    @Test
    fun shortNearMissTransliterationIsEcho() {
        // P4: "thik hai" for spoken "Theek hai".
        assertTrue(BargeInDetector.isEchoTranscript("thik hai", "Theek hai"))
    }

    @Test
    fun shortGenuineCommandIsNotEcho() {
        // The short slack must NOT swallow genuine speech:
        // "ho gaya" is not an echo of "ho raha hai".
        assertFalse(BargeInDetector.isEchoTranscript("ho gaya", "ho raha hai"))
    }

    // ---- E4: cross-fragment matching (P3) ----

    @Test
    fun spanningTranscriptMatchesJoinedFragments() {
        // P3: the recognizer merges the tail of fragment 1 with
        // the head of fragment 2 — the transcript matches neither
        // entry singly, but matches their concatenation in order.
        val frag1 = "Hii bhai! Batao, kya karna hai?"
        val frag2 = "Flow99 WhatsApp automation ke baare mein bata raha hoon."
        val spanning = "kya karna hai Flow99 WhatsApp automation"
        assertFalse(BargeInDetector.isEchoTranscript(spanning, frag1))
        assertFalse(BargeInDetector.isEchoTranscript(spanning, frag2))
        assertTrue(BargeInDetector.isEchoTranscript(spanning, "$frag1 $frag2"))
    }

    // ---- E5: wake self-trigger (P7) ----

    @Test
    fun wakeSelfTriggerIsCaughtByEchoCheck() {
        // P7: Jarvis's own "main Jarvis hoon..." heard with two
        // mishearings — the echo gate must catch it, so the wake
        // echo check (E5) drops it instead of opening a loop turn.
        val wakeHeard = "jarvis hun batao kya karna h"
        val wakeSpoken = "main Jarvis hoon, batao kya karna hai"
        assertTrue(BargeInDetector.isEchoTranscript(wakeHeard, wakeSpoken))
        // The wake matcher itself still fires on the leading
        // "jarvis" — that is why the E5 echo check must run first.
        assertNotNull(TurnDetector.matchWakeTrigger(wakeHeard))
    }

    // ---- Controls (C1, C2) ----

    @Test
    fun exactGreetingIsEcho() {
        assertTrue(
            BargeInDetector.isEchoTranscript(
                "Hii bhai batao kya scene hai aaj",
                "Hii bhai! Batao, kya scene hai aaj"
            )
        )
    }

    @Test
    fun oneSubstitutionGreetingIsEcho() {
        assertTrue(
            BargeInDetector.isEchoTranscript(
                "Hii bhai batao kya seen hai aaj",
                "Hii bhai! Batao, kya scene hai aaj"
            )
        )
    }

    @Test
    fun genuineCommandIsNotEcho() {
        assertFalse(
            BargeInDetector.isEchoTranscript(
                "website banao",
                "Ho raha hai, main yahin hoon."
            )
        )
    }

    // ---- E2: tail-final hold rule (pure helpers) ----

    @Test
    fun firstTailFinalIsHeld() {
        assertTrue(isFirstTailFinal(true, false, 0, 1_500L, 2_000L))
    }

    @Test
    fun secondTailFinalIsNotHeld() {
        // The second consecutive non-echo final feeds (and retires).
        assertFalse(isFirstTailFinal(true, false, 1, 1_500L, 2_000L))
    }

    @Test
    fun boundaryPendingFinalIsNotHeld() {
        assertFalse(isFirstTailFinal(true, true, 0, 1_500L, 2_000L))
    }

    @Test
    fun interimIsNotHeld() {
        assertFalse(isFirstTailFinal(false, false, 0, 1_500L, 2_000L))
    }

    @Test
    fun finalOutsideTailWindowIsNotHeld() {
        assertFalse(isFirstTailFinal(true, false, 0, 2_500L, 2_000L))
    }

    @Test
    fun tailFinalHoldReleasesAndClears() {
        val hold = TailFinalHold()
        assertFalse(hold.hasHeld())
        hold.hold("kuch aur bolo", 1_000L)
        assertTrue(hold.hasHeld())
        val released = hold.release()
        assertNotNull(released)
        assertEquals("kuch aur bolo", released!!.first)
        assertEquals(1_000L, released.second)
        assertFalse(hold.hasHeld())
        // A second release returns nothing.
        assertNull(hold.release())
    }

    @Test
    fun tailFinalHoldClearDrops() {
        val hold = TailFinalHold()
        hold.hold("kuch aur bolo", 1_000L)
        hold.clear()
        assertFalse(hold.hasHeld())
        assertNull(hold.release())
    }
}
