package com.jarvis.autonomous.agent

/**
 * 1.34.0-PRO (vc 79) — Next-step inference on resume (design §3.3).
 *
 * Resume does not re-plan from scratch. The next step is decided
 * from, in order:
 * 1. The persisted step list — if `steps[stepIndex + 1]` exists, it
 *    runs (a BROWSER_JOB plan or a loop plan step). No AI call.
 * 2. The plan version (G15, last 3 per goal) — if the step list is
 *    stale, the latest version's `planNext` supplies the next step.
 * 3. Learned patterns (`LearnedPatternStore.findBestPattern`) — a
 *    repeat browser task matches a saved pattern and replays its
 *    steps with ZERO AI call. A pattern that fails twice is disabled
 *    and the task falls through to (4).
 * 4. The model (one call, §4) — only when (1)–(3) give nothing. If
 *    the model cannot decide, the task PARKS with one honest chat
 *    line + a NeedInfo question — it never guesses a destructive
 *    step (no form submit, no payment, no delete on a guess).
 *
 * Resume also re-checks the tab's live state first (BRW-4 DOM read):
 * if the page already shows the step's expected result, the step is
 * marked SKIPPED with a reason instead of re-executed — see
 * [shouldSkipStep]. Idempotency is checked, not assumed.
 *
 * Pure Kotlin — zero Android imports.
 */
enum class NextStepDecision {
    /** Run steps[stepIndex + 1] — the persisted step list (§3.3 rule 1). */
    RUN_PERSISTED_STEP,
    /** Run the plan version's planNext (§3.3 rule 2). */
    RUN_PLAN_VERSION_STEP,
    /** Replay the matched learned pattern — zero AI call (§3.3 rule 3). */
    REPLAY_PATTERN,
    /** One model call (§3.3 rule 4). */
    MODEL_CALL,
    /** Park with NeedInfo — never guess a destructive step (§3.3 rule 4). */
    PARK_NEED_INFO,
    /** BRW-4 DOM read already shows the expected result — skip with reason. */
    SKIP_ALREADY_DONE
}

object NextStepInference {
    /**
     * Resume point (§3.2): a task resumes from `stepIndex + 1`,
     * NEVER from step 0. Extracts and lastResult are kept, so a
     * resumed task does not re-extract what it already has.
     */
    fun resumeStepIndex(stepIndex: Int): Int = stepIndex + 1

    /**
     * Decide the next step in the §3.3 order. [persistedStepCount]
     * is steps.size, [resumeIndex] is resumeStepIndex(stepIndex).
     * [planVersionNext] is the latest plan version's planNext
     * (null when none / stale). [patternMatch] is true when
     * findBestPattern matched a pattern for this task.
     * [modelAvailable] is false when the model cannot be called
     * (no key, no network, budget exhausted) — then the task parks
     * instead of guessing.
     */
    fun infer(
        persistedStepCount: Int,
        resumeIndex: Int,
        planVersionNext: String?,
        patternMatch: Boolean,
        modelAvailable: Boolean
    ): NextStepDecision {
        if (resumeIndex < persistedStepCount) return NextStepDecision.RUN_PERSISTED_STEP
        if (!planVersionNext.isNullOrBlank()) return NextStepDecision.RUN_PLAN_VERSION_STEP
        if (patternMatch) return NextStepDecision.REPLAY_PATTERN
        if (modelAvailable) return NextStepDecision.MODEL_CALL
        return NextStepDecision.PARK_NEED_INFO
    }

    /**
     * BRW-4 idempotency check (§3.3): the resume re-checks the
     * tab's live DOM first. When the step's expected result text
     * is already present in the page text, the step is SKIPPED
     * with a reason instead of re-executed. Blank expectation =
     * cannot verify → do not skip (execute normally). The match
     * is a plain substring on normalised text — never a guess.
     */
    fun shouldSkipStep(expectedText: String?, domText: String?): Boolean {
        if (expectedText.isNullOrBlank()) return false
        if (domText.isNullOrBlank()) return false
        val needle = expectedText.trim().lowercase()
        val haystack = domText.lowercase()
        return haystack.contains(needle)
    }
}
