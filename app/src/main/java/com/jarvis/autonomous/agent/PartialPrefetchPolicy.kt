package com.jarvis.autonomous.agent

/**
 * 1.43.0 (F-2) — partial-transcript prefetch reuse rule (SPEED_PLAN
 * §4 Phase 2, P-1). Pure Kotlin — ZERO Android imports — so this
 * file unit-tests on a plain JVM.
 *
 * On an Incomplete mic turn (1.75 s of silence, fragment) the engine
 * runs the read-only prefix early — snapshot + ONE decideNextStep —
 * and step 1 of the real turn reuses that DECISION only when the
 * final words did not change it:
 * - the final text is IDENTICAL to the partial text, AND
 * - the final loop's workKind equals the prefetch workKind, AND
 * - the prefetch is at most 10 s old, AND
 * - the turn carries NO memory hint (step 1 prepends the memory
 *   context to the goal — a prefetch planned on the bare partial
 *   text must never stand in for a memory-carrying step 1).
 * Otherwise the decision is discarded and the final words correct
 * it; the prefetched SNAPSHOT is still reused through the F-3 cache
 * when the screen is unchanged. A prefetch older than 10 s is never
 * reused.
 */
object PartialPrefetchPolicy {

    /** A prefetched decision is reusable for this long. */
    const val MAX_AGE_MS = 10_000L

    fun shouldReuse(
        prefetchText: String,
        finalText: String,
        prefetchWorkKind: WorkKind,
        finalWorkKind: WorkKind,
        prefetchAtMs: Long,
        nowMs: Long,
        hasMemoryHint: Boolean
    ): Boolean {
        if (hasMemoryHint) return false
        if (prefetchText != finalText) return false
        if (prefetchWorkKind != finalWorkKind) return false
        if (nowMs - prefetchAtMs > MAX_AGE_MS) return false
        return true
    }
}
