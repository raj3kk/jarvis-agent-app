package com.jarvis.autonomous.service

/**
 * 1.67.0-PRO (vc 132) — S3.1/S3.3: the pure backstop resume
 * verification policy.
 *
 * The worker ([JarvisBackstopWorker.verifyResumeRan]) compares
 * this tick with the last one: did a resume run since the last
 * tick's FGS start? The decision itself is pure (plain values
 * in, a verdict out) so the local kotlinc+JUnit harness can
 * drive it OK → MISS → OK with fake prefs — no Context, no
 * WorkManager.
 *
 * Outcomes:
 *  - [Outcome.NoPending]: the last tick saw no pending work —
 *    nothing to verify, the streak is untouched.
 *  - [Outcome.Ok]: a resume ran since the last tick — the FGS
 *    start worked; the miss streak resets.
 *  - [Outcome.Miss]: pending work existed but no resume ran —
 *    the FGS start or the resume itself did not happen; the
 *    streak grows by one.
 *  - [Outcome.Deferred]: the FGS wrote a "resume deferred, will
 *    retry" marker (S6d) since the last tick — the resume was
 *    legitimately deferred (a task was running), so the tick
 *    records neither OK nor MISS, and the streak resets: a
 *    deferred resume is evidence the FGS is alive and working,
 *    not evidence it is dead.
 *
 * The worker surfaces the 3rd consecutive MISS (see
 * [MISS_ESCALATION_STREAK]) once per day via
 * `ChainFailureSurfacer` (`KIND_RESUME_MISS`) — the escalation
 * lives in the worker, the counting lives here.
 */
object BackstopResumePolicy {

    /** Consecutive MISS ticks before the worker escalates to the user. */
    const val MISS_ESCALATION_STREAK = 3

    /** Verdict for one tick interval. */
    sealed interface Outcome {
        /** Last tick saw no pending work — nothing to verify. */
        data object NoPending : Outcome

        /** A resume ran since the last tick. */
        data object Ok : Outcome

        /** Pending work existed, no resume ran. [streak] is the new consecutive-MISS count. */
        data class Miss(val streak: Int) : Outcome

        /** The resume was legitimately deferred this interval — neither OK nor MISS. */
        data object Deferred : Outcome
    }

    /** Verdict + the streak the worker must persist. */
    data class Evaluation(val outcome: Outcome, val newStreak: Int)

    /**
     * One tick's verdict.
     *
     * [lastTickHadPending] / [lastTickMs] describe the previous
     * tick; [resumeRanMs] is the last FGS resume timestamp;
     * [deferredMs] is the S6d "resume deferred" marker (0 when
     * none was written); [streak] is the current consecutive-MISS
     * count. [nowMs] is unused for the verdict itself (the caller
     * persists the tick) and is kept for call-site symmetry.
     */
    fun evaluate(
        lastTickHadPending: Boolean,
        lastTickMs: Long,
        resumeRanMs: Long,
        deferredMs: Long,
        streak: Int,
        @Suppress("UNUSED_PARAMETER") nowMs: Long
    ): Evaluation {
        if (!lastTickHadPending || lastTickMs <= 0L) {
            return Evaluation(Outcome.NoPending, streak)
        }
        // A deferred resume this interval is not a MISS — and it
        // breaks the failure chain (the FGS was alive enough to
        // defer deliberately).
        if (deferredMs > lastTickMs) {
            return Evaluation(Outcome.Deferred, 0)
        }
        if (resumeRanMs > lastTickMs) {
            return Evaluation(Outcome.Ok, 0)
        }
        val newStreak = streak + 1
        return Evaluation(Outcome.Miss(newStreak), newStreak)
    }
}
