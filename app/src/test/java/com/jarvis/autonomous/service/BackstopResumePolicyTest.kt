package com.jarvis.autonomous.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.67.0-PRO (vc 132) — S3.1/S3.3: unit tests for the pure
 * backstop resume verification policy ([BackstopResumePolicy]).
 * Drives OK → MISS → OK with fake prefs values, plus the
 * deferred-resume rule (a deferred resume is never a MISS).
 */
class BackstopResumePolicyTest {

    private val now = 1_800_000_000_000L
    private val tick = 15 * 60_000L

    @Test
    fun noPendingMeansNoVerificationAndStreakUntouched() {
        val e = BackstopResumePolicy.evaluate(
            lastTickHadPending = false, lastTickMs = now - tick,
            resumeRanMs = 0L, deferredMs = 0L, streak = 2, nowMs = now
        )
        assertEquals(BackstopResumePolicy.Outcome.NoPending, e.outcome)
        assertEquals(2, e.newStreak)
    }

    @Test
    fun firstTickWithNoLastTickMeansNoVerification() {
        val e = BackstopResumePolicy.evaluate(
            lastTickHadPending = true, lastTickMs = 0L,
            resumeRanMs = 0L, deferredMs = 0L, streak = 0, nowMs = now
        )
        assertEquals(BackstopResumePolicy.Outcome.NoPending, e.outcome)
    }

    @Test
    fun resumeRanSinceLastTickIsOkAndResetsTheStreak() {
        val e = BackstopResumePolicy.evaluate(
            lastTickHadPending = true, lastTickMs = now - tick,
            resumeRanMs = now - 5 * 60_000L, deferredMs = 0L, streak = 2, nowMs = now
        )
        assertEquals(BackstopResumePolicy.Outcome.Ok, e.outcome)
        assertEquals(0, e.newStreak)
    }

    @Test
    fun noResumeSinceLastTickIsAMissAndGrowsTheStreak() {
        val e = BackstopResumePolicy.evaluate(
            lastTickHadPending = true, lastTickMs = now - tick,
            resumeRanMs = now - 2 * tick, deferredMs = 0L, streak = 1, nowMs = now
        )
        assertEquals(BackstopResumePolicy.Outcome.Miss(2), e.outcome)
        assertEquals(2, e.newStreak)
    }

    @Test
    fun okMissOkSequence() {
        // Tick 1: OK (streak 0). Tick 2: MISS (streak 1).
        // Tick 3: OK again (streak resets — no escalation).
        val ok = BackstopResumePolicy.evaluate(
            lastTickHadPending = true, lastTickMs = now - 3 * tick,
            resumeRanMs = now - 3 * tick + 60_000L, deferredMs = 0L, streak = 0, nowMs = now - 2 * tick
        )
        assertEquals(BackstopResumePolicy.Outcome.Ok, ok.outcome)
        val miss = BackstopResumePolicy.evaluate(
            lastTickHadPending = true, lastTickMs = now - 2 * tick,
            resumeRanMs = now - 3 * tick, deferredMs = 0L, streak = ok.newStreak, nowMs = now - tick
        )
        assertEquals(BackstopResumePolicy.Outcome.Miss(1), miss.outcome)
        val okAgain = BackstopResumePolicy.evaluate(
            lastTickHadPending = true, lastTickMs = now - tick,
            resumeRanMs = now - 5 * 60_000L, deferredMs = 0L, streak = miss.newStreak, nowMs = now
        )
        assertEquals(BackstopResumePolicy.Outcome.Ok, okAgain.outcome)
        assertEquals(0, okAgain.newStreak)
    }

    @Test
    fun thirdConsecutiveMissReachesTheEscalationStreak() {
        val third = BackstopResumePolicy.evaluate(
            lastTickHadPending = true, lastTickMs = now - tick,
            resumeRanMs = now - 4 * tick, deferredMs = 0L, streak = 2, nowMs = now
        )
        assertEquals(BackstopResumePolicy.Outcome.Miss(3), third.outcome)
        assertTrue(third.newStreak >= BackstopResumePolicy.MISS_ESCALATION_STREAK)
    }

    @Test
    fun deferredResumeIsNeitherOkNorMissAndResetsTheStreak() {
        val e = BackstopResumePolicy.evaluate(
            lastTickHadPending = true, lastTickMs = now - tick,
            resumeRanMs = now - 2 * tick, deferredMs = now - 5 * 60_000L,
            streak = 2, nowMs = now
        )
        assertEquals(BackstopResumePolicy.Outcome.Deferred, e.outcome)
        assertEquals(0, e.newStreak)
    }

    @Test
    fun staleDeferredMarkerDoesNotCountAsDeferred() {
        // The marker predates the last tick (an older interval) —
        // this interval is judged on the resume timestamp alone.
        val e = BackstopResumePolicy.evaluate(
            lastTickHadPending = true, lastTickMs = now - tick,
            resumeRanMs = now - 2 * tick, deferredMs = now - 2 * tick,
            streak = 0, nowMs = now
        )
        assertEquals(BackstopResumePolicy.Outcome.Miss(1), e.outcome)
    }

    @Test
    fun resumeExactlyAtTheLastTickIsNotAnOk() {
        // resumeRanMs == lastTickMs: the resume ran BEFORE the
        // last tick, not since it — a MISS, not an OK.
        val e = BackstopResumePolicy.evaluate(
            lastTickHadPending = true, lastTickMs = now - tick,
            resumeRanMs = now - tick, deferredMs = 0L, streak = 0, nowMs = now
        )
        assertEquals(BackstopResumePolicy.Outcome.Miss(1), e.outcome)
    }
}
