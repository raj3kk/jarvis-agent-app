package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — Mika §2 ("暂停 Mika"): global PauseControl.
 *
 * Pausing stops new starts, halts running work at the next
 * step, stops the helper, turns wireless debugging back off,
 * and (with the watchdog grant) turns the Accessibility service
 * off via `disableSelf` semantics; resume re-enables wireless
 * debugging from the existing pairing, restarts the helper,
 * re-arms automations, and repairs Accessibility (watchdog
 * path) before listing any manual step. Skipped schedules
 * during a pause are NOT back-filled (Mika's rule).
 *
 * Pure state machine — the Android side (stopping the helper,
 * toggling the setting, the Phone Control tab control) reads
 * these decisions. Pure Kotlin — no Android imports.
 */
object PauseControl {

    data class PauseState(
        val paused: Boolean = false,
        val pausedAtMs: Long = 0L,
        /** Schedules skipped while paused (count only — never back-filled). */
        val skippedScheduleCount: Int = 0
    )

    sealed interface PauseDecision {
        /** Nothing to do. */
        data object NoAction : PauseDecision
        /** Halt running work at the next step + stop the helper + wireless debugging off. */
        data object PauseNow : PauseDecision
        /** Resume: re-enable wireless debugging, restart helper, re-arm automations, repair Accessibility. */
        data object ResumeNow : PauseDecision
    }

    /** Request a pause. Idempotent — pausing twice is one pause. */
    fun requestPause(state: PauseState, nowMs: Long): Pair<PauseState, PauseDecision> {
        if (state.paused) return state to PauseDecision.NoAction
        return state.copy(paused = true, pausedAtMs = nowMs) to PauseDecision.PauseNow
    }

    /** Request a resume. Idempotent. */
    fun requestResume(state: PauseState): Pair<PauseState, PauseDecision> {
        if (!state.paused) return state to PauseDecision.NoAction
        return state.copy(paused = false, pausedAtMs = 0L) to PauseDecision.ResumeNow
    }

    /** A schedule firing while paused: count it, never run it, never back-fill it. */
    fun skipSchedule(state: PauseState): PauseState =
        if (state.paused) state.copy(skippedScheduleCount = state.skippedScheduleCount + 1) else state

    /** True when a new run may start. */
    fun mayStart(state: PauseState): Boolean = !state.paused

    /** True when running work must halt at the next step. */
    fun mustHalt(state: PauseState): Boolean = state.paused

    /** The resume line (what the user sees after resuming). */
    fun resumeLine(state: PauseState): String =
        if (state.skippedScheduleCount > 0) {
            "Pause khatam — ${state.skippedScheduleCount} schedule${if (state.skippedScheduleCount == 1) "" else "s"} " +
                "pause ke dauraan skip hue (back-fill nahi hote)."
        } else {
            "Pause khatam — helper aur Accessibility dobara ON ho rahe hain."
        }
}
