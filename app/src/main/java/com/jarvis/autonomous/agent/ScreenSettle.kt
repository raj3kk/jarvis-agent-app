package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — OpenPhoneUse §3.4: settling (IdleWaiter).
 *
 * Before the model decides, the screen must be settled — but a
 * fixed sleep on every step is slow (SPEED order: no fixed
 * sleeps in the loop). OPU's IdleWaiter numbers, adopted
 * verbatim: the wait ends at no UI event within 600 ms, or
 * 150 ms quiet, or two identical samples 120 ms apart, or a
 * 1.5 s cap.
 *
 * Pure policy: the engine feeds it the last-UI-event time
 * (JarvisAccessibilityService.lastUiEventMs) and, on the hidden
 * display, the helper's frame-change signal. The policy answers
 * "settled yet?" and "how long may I still wait?" — the engine
 * owns the actual waiting.
 *
 * Pure Kotlin — no Android imports.
 */
object ScreenSettle {

    /** No UI event within this long = settled. */
    const val NO_EVENT_MS = 600L

    /** Quiet window that counts as settled once the screen looks still. */
    const val QUIET_MS = 150L

    /** Two identical samples this far apart = the screen stopped moving. */
    const val SAMPLE_GAP_MS = 120L

    /** Hard cap: never wait longer than this for a settle. */
    const val CAP_MS = 1500L

    /** Max speculation restarts per step (§3.6) before waiting for full settle. */
    const val MAX_SPECULATION_RESTARTS = 2

    /** Poll interval while the model thinks (§3.6). */
    const val SPECULATION_POLL_MS = 120L

    /**
     * True when the screen looks settled enough to START the
     * decide call (speculation, §3.6): no UI event for
     * [QUIET_MS], or the last two samples (120 ms apart) are
     * identical. A screen that is still animating returns
     * false — the caller waits for full settle instead.
     */
    fun looksSettled(
        lastUiEventMs: Long,
        nowMs: Long,
        lastSampleHash: String,
        previousSampleHash: String,
        sampleAgeMs: Long
    ): Boolean {
        if (nowMs - lastUiEventMs < QUIET_MS) return false
        if (sampleAgeMs >= SAMPLE_GAP_MS && lastSampleHash.isNotEmpty() &&
            lastSampleHash == previousSampleHash
        ) return true
        return nowMs - lastUiEventMs >= QUIET_MS
    }

    /**
     * True when the screen is fully settled: no UI event within
     * [NO_EVENT_MS]. The caller waits at most [CAP_MS] from
     * [waitStartedMs] and then proceeds regardless (a live feed
     * must never stall the loop forever).
     */
    fun isSettled(lastUiEventMs: Long, nowMs: Long): Boolean =
        nowMs - lastUiEventMs >= NO_EVENT_MS

    /** Milliseconds left to wait for a full settle (0 = proceed now). */
    fun remainingMs(lastUiEventMs: Long, nowMs: Long, waitStartedMs: Long): Long {
        if (isSettled(lastUiEventMs, nowMs)) return 0L
        val capLeft = CAP_MS - (nowMs - waitStartedMs)
        if (capLeft <= 0L) return 0L
        val eventLeft = NO_EVENT_MS - (nowMs - lastUiEventMs)
        return minOf(capLeft, eventLeft).coerceAtLeast(0L)
    }

    /** True when speculation may restart the decide call again this step. */
    fun mayRestartSpeculation(restartsUsed: Int): Boolean =
        restartsUsed < MAX_SPECULATION_RESTARTS
}
