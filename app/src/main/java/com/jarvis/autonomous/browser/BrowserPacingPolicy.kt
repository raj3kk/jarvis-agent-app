package com.jarvis.autonomous.browser

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (d, half 1): human pacing
 * (captcha minimisation, part 1 of 3 — SL-4 stands).
 *
 * Captchas should not APPEAR: the honest way to get there is to
 * stop browsing like a bot. A bot fires requests back-to-back;
 * a human pauses — longer before a navigation or a submit, a beat
 * before a click, nothing at all before a read. This policy is the
 * pause table. It runs INSIDE JobEngine.run between steps (where
 * steps otherwise fire with zero gap — the one place a batch or a
 * BROWSER_JOB can look like a bot), never before the first step
 * (the LLM call + the sense round already spaced the rounds
 * seconds apart) and never on reads (extract / waits have their
 * own timing; delaying them only slows the task).
 *
 * The delay is a range per action with a caller-supplied jitter
 * ([randomMs] — tests pass a fixed value, production passes a
 * real random): the same gap every time is itself a bot tell.
 * The agent loop's 500 ms inter-round settle delay is UNCHANGED
 * (the page needs to settle before the next sense round reads
 * it) — pacing and settling are different delays for different
 * reasons, and this file owns only the pacing half.
 *
 * The other two minimisation parts live elsewhere: persistent
 * sessions (cookies are never cleared before a task and a
 * challenged URL is never re-loaded — the browse() short-circuit
 * that already exists) and HUD surfacing (CaptchaHudSurfacePolicy).
 * The capped permission-gated grid/text auto-solve and its caps
 * (2/task, 10/day, ≥0.80) are UNTOUCHED — minimisation means
 * fewer captchas appear, never silent auto-solve (SL-4).
 */
object BrowserPacingPolicy {

    /** A pacing range in ms (min..max, inclusive). */
    data class PacingRange(val minMs: Long, val maxMs: Long)

    /** Default jitter: one Random draw per call (production path). */
    fun defaultRandom(minMs: Long, maxMs: Long): Long {
        if (maxMs <= minMs) return minMs
        return minMs + (kotlin.random.Random.nextLong(maxMs - minMs + 1))
    }

    /**
     * The pacing range for one JobEngine action. Navigations and
     * submits wait longest (they are the requests a bot detector
     * counts); clicks and gestures wait a beat; reads wait nothing.
     * Unknown actions wait a beat (fail-safe, never zero-gap).
     */
    fun rangeFor(action: String, submit: Boolean = false): PacingRange = when (action) {
        "goto" -> PacingRange(1200L, 2000L)
        "fill_form" -> if (submit) PacingRange(1500L, 2500L) else PacingRange(800L, 1500L)
        "click_link", "click_text", "click_selector" -> PacingRange(600L, 1000L)
        "type" -> PacingRange(300L, 600L)
        "tap_xy", "swipe", "pinch", "long_press" -> PacingRange(300L, 600L)
        "select", "check" -> PacingRange(400L, 700L)
        "copy", "paste" -> PacingRange(200L, 400L)
        "scroll" -> PacingRange(300L, 500L)
        // Reads / waits / captures / session ops: no pacing (their
        // own timing owns them; a delay here only slows the task).
        "extract", "wait", "wait_text", "assert_text", "screenshot",
        "list_links", "cookies_count", "cookies_clear", "download", "upload", "js" -> PacingRange(0L, 0L)
        else -> PacingRange(300L, 600L)
    }

    /**
     * The pacing delay for one action: a value inside its range.
     * [randomMs] maps a range to one value (tests pass a fixed
     * lambda, e.g. `{ min, _ -> min }` for the floor or
     * `{ _, max -> max }` for the ceiling). Pure.
     */
    fun delayForMs(
        action: String,
        submit: Boolean = false,
        randomMs: (Long, Long) -> Long = ::defaultRandom
    ): Long {
        val range = rangeFor(action, submit)
        if (range.maxMs <= 0L) return 0L
        return randomMs(range.minMs, range.maxMs).coerceIn(range.minMs, range.maxMs)
    }

    /** True when this action paces at all (a read never does). */
    fun paces(action: String, submit: Boolean = false): Boolean =
        rangeFor(action, submit).maxMs > 0L

    /**
     * The one-line minimisation checklist the driver logs once per
     * task (diagnostics): persistent session, no challenged-URL
     * reload, human pacing — the three legs, all true by
     * construction in this release. A leg that ever stops being
     * true must flip its value here, never silently stay "true".
     */
    fun minimiseChecklist(): String =
        "captcha-minimise: session=persistent cookies (never cleared pre-task); " +
            "challenged-url=no reload (browse short-circuit); pacing=human gaps between steps"
}
