package com.jarvis.autonomous.data

import android.content.Context

/**
 * 1.36.19-PRO (vc 101) — L3/B1 shared keys for the backstop
 * resume verification. The FGS writes the resume timestamp when
 * resumePersistedPlanIfAny runs; the backstop worker reads it on
 * each tick and records BACKSTOP_RESUME_OK (a resume ran since
 * the last tick) or BACKSTOP_RESUME_MISS (pending work exists
 * but no resume ran). SharedPreferences — not the diagnostics
 * log, which the worker cannot read reliably. Neutral location
 * (data package) so both the engine (agent) and the worker
 * (service) can import it without a package cycle.
 *
 * 1.67.0-PRO (vc 132):
 *  - [BACKSTOP_MISS_STREAK] (S3.2): consecutive
 *    BACKSTOP_RESUME_MISS ticks. On the 3rd consecutive MISS the
 *    worker escalates once per day (KIND_RESUME_MISS). Reset on
 *    any OK or DEFERRED tick.
 *  - [RESUME_DEFERRED_MS] (S6d/S3.3): the FGS writes the time
 *    when a plan resume was legitimately deferred (a task was
 *    running). The tick reads it so a deferred resume never
 *    counts as a MISS; the marker is consumed by the tick (or
 *    cleared on the next successful resume).
 */
object BackstopResumeMarkers {
    const val PREFS = "jarvis_backstop_resume"
    /** Last time the FGS ran resumePersistedPlanIfAny (epoch ms). */
    const val FGS_RESUME_RAN_MS = "fgs_resume_ran_ms"
    /** Last backstop tick time (epoch ms). */
    const val BACKSTOP_LAST_TICK_MS = "backstop_last_tick_ms"
    /** Whether the last backstop tick saw pending work. */
    const val BACKSTOP_LAST_TICK_HAD_PENDING = "backstop_last_tick_had_pending"
    /** Consecutive BACKSTOP_RESUME_MISS ticks (S3.2 escalation counter). */
    const val BACKSTOP_MISS_STREAK = "backstop_miss_streak"
    /** Time a plan resume was deferred because a task was running (S6d marker). */
    const val RESUME_DEFERRED_MS = "resume_deferred_ms"

    /** The engine writes the S6d marker when a resume defers (a task is running). */
    fun markDeferred(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(RESUME_DEFERRED_MS, System.currentTimeMillis()).apply()
    }

    /** A successful resume clears the S6d marker (the deferral is resolved). */
    fun clearDeferred(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().remove(RESUME_DEFERRED_MS).apply()
    }
}
