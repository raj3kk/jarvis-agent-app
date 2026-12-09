package com.jarvis.autonomous.agent

/**
 * 1.36.14 (F3): which unfinished browser tasks the FGS auto-resumes on
 * start, without waiting for the user to tap Resume or say
 * "resume karo". Pure Kotlin — zero Android imports — so it unit-tests
 * on a plain JVM.
 *
 * The gap (AUDIT §A4): resumePersistedPlanIfAny only posts a resume
 * CARD for unfinished browser tasks ("no auto-resume — the user
 * picks"), so a RUNNING browser-agent task that dies with the process
 * sits unfinished until the user acts — "kaam ko chalu nhi rakhta".
 * This policy decides the auto-resume set; the engine applies it and
 * keeps the card for everything it does NOT auto-resume.
 *
 * A task auto-resumes only when ALL of these hold:
 *  - status is RUNNING or QUEUED (it died mid-flight or never started;
 *    PARKED tasks wait for the user's answer by design, DONE/FAILED
 *    are terminal);
 *  - not discarded;
 *  - a goal is recorded (nothing to resume without one);
 *  - updatedAtMs is within [AUTO_RESUME_MAX_AGE_MS] of now (a stale
 *    task from days ago is not silently restarted — it stays on the
 *    resume card for the user to pick).
 */
object BrowserTaskAutoResumePolicy {

    /** A task older than this is never auto-resumed (24 h). */
    const val AUTO_RESUME_MAX_AGE_MS = 24L * 60L * 60L * 1000L

    /** 1.36.19 (L4/A2): a task with a continuation marker (it
     *  continued past a ceiling — a journal entry with chunkIndex
     *  > 0) gets a longer window (72 h). A long task that continued
     *  is not stale just because it is a day old. */
    const val AUTO_RESUME_MAX_AGE_WITH_CONTINUATION_MS = 72L * 60L * 60L * 1000L

    fun shouldAutoResume(
        status: String,
        discarded: Boolean,
        goal: String,
        updatedAtMs: Long,
        nowMs: Long,
        hasContinuation: Boolean = false
    ): Boolean {
        if (discarded) return false
        if (status != "RUNNING" && status != "QUEUED") return false
        if (goal.isBlank()) return false
        if (updatedAtMs <= 0L) return false
        if (nowMs < updatedAtMs) return false // clock moved backwards — don't guess
        val maxAgeMs = if (hasContinuation) AUTO_RESUME_MAX_AGE_WITH_CONTINUATION_MS else AUTO_RESUME_MAX_AGE_MS
        return nowMs - updatedAtMs <= maxAgeMs
    }
}
