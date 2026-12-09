package com.jarvis.autonomous.data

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
 */
object BackstopResumeMarkers {
    const val PREFS = "jarvis_backstop_resume"
    /** Last time the FGS ran resumePersistedPlanIfAny (epoch ms). */
    const val FGS_RESUME_RAN_MS = "fgs_resume_ran_ms"
    /** Last backstop tick time (epoch ms). */
    const val BACKSTOP_LAST_TICK_MS = "backstop_last_tick_ms"
    /** Whether the last backstop tick saw pending work. */
    const val BACKSTOP_LAST_TICK_HAD_PENDING = "backstop_last_tick_had_pending"
}
