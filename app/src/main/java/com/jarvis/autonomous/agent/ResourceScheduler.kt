package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — Mika §8: ResourceScheduler (lite).
 *
 * One app per task (the same package cannot be driven by two
 * runs); opening a held app returns `app_in_use_by_other_task`
 * with the holder named; the clipboard is locked per run. The
 * timed `wait` (1–180 s) + deadlock detection defer to 1.57.0
 * (with multi-seat). A run waiting for an app stays `Running`
 * with the honest progress line, never `Paused`.
 *
 * Pure Kotlin — no Android imports.
 */
object ResourceScheduler {

    data class SchedulerState(
        /** package -> run id holding it. */
        val appHolders: Map<String, String> = emptyMap(),
        /** Run id holding the clipboard, or "" when free. */
        val clipboardHolder: String = ""
    )

    sealed interface AppTake {
        /** The run may drive the app now. */
        data object Granted : AppTake
        /** The app is held by [holderRunId] — wait (Running, not Paused). */
        data class HeldByOther(val holderRunId: String) : AppTake
    }

    /** Take the app lock for [runId]. Idempotent (re-take by the holder grants). */
    fun takeApp(state: SchedulerState, pkg: String, runId: String): Pair<SchedulerState, AppTake> {
        val holder = state.appHolders[pkg]
        if (holder == null || holder == runId) {
            return state.copy(appHolders = state.appHolders + (pkg to runId)) to AppTake.Granted
        }
        return state to AppTake.HeldByOther(holder)
    }

    /** Release every app lock held by [runId] (run end / cancel / pause). */
    fun releaseRun(state: SchedulerState, runId: String): SchedulerState {
        val apps = state.appHolders.filterValues { it != runId }
        val clip = if (state.clipboardHolder == runId) "" else state.clipboardHolder
        return state.copy(appHolders = apps, clipboardHolder = clip)
    }

    /** The `app_in_use_by_other_task` line (holder named, never anonymous). */
    fun heldMessage(pkg: String, holderRunId: String): String =
        "app_in_use_by_other_task: $pkg is held by run $holderRunId — waiting (Running, not Paused)"

    /** Take the clipboard lock for [runId]. False when another run holds it. */
    fun takeClipboard(state: SchedulerState, runId: String): Pair<SchedulerState, Boolean> {
        if (state.clipboardHolder.isBlank() || state.clipboardHolder == runId) {
            return state.copy(clipboardHolder = runId) to true
        }
        return state to false
    }

    /** Release the clipboard lock (only the holder can release it). */
    fun releaseClipboard(state: SchedulerState, runId: String): SchedulerState =
        if (state.clipboardHolder == runId) state.copy(clipboardHolder = "") else state
}
