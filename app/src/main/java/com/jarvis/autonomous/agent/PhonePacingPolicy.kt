package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — OpenPhoneUse §3.5: human pace for the
 * PHONE path.
 *
 * The web path already paces (BrowserPacingPolicy). The phone
 * path tapped as fast as the loop could decide — fast enough
 * to trip risk controls and to look like a bot. The gap is
 * computed from the last outward-action timestamp, never a
 * fixed sleep: an interrupt/steer does NOT shorten the
 * remaining gap (Mika's rule).
 *
 * Values start from the browser policy's ranges; phone check
 * 65-16 tunes them (pace that avoids Meta risk controls
 * without feeling slow).
 *
 * Pure Kotlin — no Android imports.
 */
object PhonePacingPolicy {

    /** Gap after a tap before the next outward action. */
    const val GAP_AFTER_TAP_MS = 400L

    /** Gap after typing before the next outward action. */
    const val GAP_AFTER_TYPE_MS = 350L

    /** Gap after a submit / send / navigation before the next outward action. */
    const val GAP_AFTER_SUBMIT_MS = 900L

    /** Gap after a scroll before the next outward action. */
    const val GAP_AFTER_SCROLL_MS = 500L

    /** Batch tree-read wait between steps, up to this total. */
    const val BATCH_TREE_READ_WAIT_MS = 150L

    /** Max total batch tree-read wait. */
    const val BATCH_TREE_READ_MAX_MS = 3000L

    enum class OutwardAction { TAP, TYPE, SUBMIT, SCROLL, OTHER }

    /** The gap that follows [action]. */
    fun gapFor(action: OutwardAction): Long = when (action) {
        OutwardAction.TAP -> GAP_AFTER_TAP_MS
        OutwardAction.TYPE -> GAP_AFTER_TYPE_MS
        OutwardAction.SUBMIT -> GAP_AFTER_SUBMIT_MS
        OutwardAction.SCROLL -> GAP_AFTER_SCROLL_MS
        OutwardAction.OTHER -> GAP_AFTER_TAP_MS
    }

    /**
     * Milliseconds still to wait before the next outward action,
     * given the last outward action ([lastAction], at
     * [lastActionMs]) and now. 0 = go. An interrupt never
     * shortens the remaining gap — the caller passes the true
     * last-action time, not the steer time.
     */
    fun remainingMs(lastAction: OutwardAction?, lastActionMs: Long, nowMs: Long): Long {
        if (lastAction == null || lastActionMs <= 0L) return 0L
        val elapsed = nowMs - lastActionMs
        return (gapFor(lastAction) - elapsed).coerceAtLeast(0L)
    }

    /** True when the batch may read the tree again (150 ms since the last read, up to 3 s total). */
    fun mayRereadTree(batchStartedMs: Long, lastReadMs: Long, nowMs: Long): Boolean {
        if (nowMs - batchStartedMs >= BATCH_TREE_READ_MAX_MS) return true
        return nowMs - lastReadMs >= BATCH_TREE_READ_WAIT_MS
    }
}
