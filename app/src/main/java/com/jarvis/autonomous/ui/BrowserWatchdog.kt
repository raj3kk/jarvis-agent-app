package com.jarvis.autonomous.ui

/**
 * 1.27.0 (B1/B3) — pure load-watchdog decision for the Browser
 * tab (WebViewBrowserScreen). Pure Kotlin, no Android imports,
 * so it unit-tests on a plain JVM.
 *
 * The screen owns the clock ([BrowserHostState.watchdogLastActivityMs],
 * reset on every load event — progress change, navigation, tab
 * switch, new tab) and the one-retry flag; this object only
 * answers "reload now?" and "show the stall error?". Three stall
 * shapes:
 * - a fresh tab that never started a load ([loadStarted] false)
 *   for [FRESH_TAB_TIMEOUT_MS] — the initial Google load was
 *   lost (the 1.24.0 re-key detach, or a factory miss);
 * - a mid-load (progress 1..99) with no progress event for
 *   [STALL_TIMEOUT_MS] — the load started and then died
 *   silently (no onPageFinished, no onReceivedError);
 * - 1.28.1 (F1/G3): a navigation whose load never starts at all
 *   (progress pinned at 0 with [loadStarted] true and no progress
 *   event for [STALL_TIMEOUT_MS]) — the old progress-in-1..99
 *   check left this stuck silently forever: `navigateTo` set
 *   `loadStarted = true` on the *intent* to load, and neither
 *   branch could ever fire. A navigation with no progress event
 *   for 15 s IS a stall, whatever the flag says.
 * - 1.28.0 (finding 19): a load that never starts even AFTER
 *   the one auto-retry (progress stays 0 with [alreadyReloaded]
 *   true and no activity for [STALL_TIMEOUT_MS]) — the reload
 *   itself never started, so the screen must show the stall
 *   error instead of a white page with no message.
 * A finished load (progress 100) never reloads, and
 * [alreadyReloaded] caps the auto-retry at one — after that the
 * screen shows the Hinglish error and the user retries by hand
 * (Retry / Reload).
 */
object BrowserWatchdog {
    /** Mid-load silence before the one auto-retry. */
    const val STALL_TIMEOUT_MS: Long = 15_000L
    /** Fresh tab with no load at all before the one auto-retry. */
    const val FRESH_TAB_TIMEOUT_MS: Long = 5_000L

    fun shouldReload(
        progress: Int,
        nowMs: Long,
        lastActivityMs: Long,
        loadStarted: Boolean,
        alreadyReloaded: Boolean
    ): Boolean {
        if (alreadyReloaded) return false
        if (nowMs < lastActivityMs) return false
        return if (!loadStarted) {
            nowMs - lastActivityMs >= FRESH_TAB_TIMEOUT_MS
        } else {
            // 1.28.1 (F1/G3): progress 0 with a started load IS a
            // stall once 15 s pass with no progress event — a
            // navigation whose load never starts (loadUrl issued,
            // no onProgressChanged ever) used to sit here forever:
            // the old `progress in 1..99` check never fired for
            // progress 0, and the fresh-tab branch never fired
            // for loadStarted == true. There is no legitimate
            // "blank tab with a started load" state any more — a
            // fresh tab has loadStarted == false, and a real load
            // emits a progress event within seconds.
            progress in 0..99 && nowMs - lastActivityMs >= STALL_TIMEOUT_MS
        }
    }

    /**
     * 1.28.0 (finding 19): should the screen show the stall
     * error ("Load atak gaya — Reload dabao.")? True only after
     * the one auto-retry has already been spent ([alreadyReloaded])
     * and the load is still not finished (progress 0..99) with no
     * activity for [STALL_TIMEOUT_MS]. The progress == 0 case is
     * the point: a reload that itself never starts leaves progress
     * at 0 forever, and the old progress-in-1..99 check never
     * fired for it. A finished load (100) never shows the error,
     * and before the retry the watchdog reloads instead of
     * showing an error.
     */
    fun shouldShowStallError(
        progress: Int,
        nowMs: Long,
        lastActivityMs: Long,
        alreadyReloaded: Boolean
    ): Boolean {
        if (!alreadyReloaded) return false
        if (progress !in 0..99) return false
        if (nowMs < lastActivityMs) return false
        return nowMs - lastActivityMs >= STALL_TIMEOUT_MS
    }
}
