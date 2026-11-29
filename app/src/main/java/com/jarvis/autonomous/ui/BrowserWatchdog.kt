package com.jarvis.autonomous.ui

/**
 * 1.27.0 (B1/B3) — pure load-watchdog decision for the Browser
 * tab (WebViewBrowserScreen). Pure Kotlin, no Android imports,
 * so it unit-tests on a plain JVM.
 *
 * The screen owns the clock ([lastLoadActivityMs] in
 * WebViewBrowserScreen, reset on every load event — progress
 * change, navigation, tab switch, new tab) and the one-retry
 * flag; this object only answers "reload now?". Two stall
 * shapes:
 * - a fresh tab that never started a load ([loadStarted] false)
 *   for [FRESH_TAB_TIMEOUT_MS] — the initial Google load was
 *   lost (the 1.24.0 re-key detach, or a factory miss);
 * - a mid-load (progress 1..99) with no progress event for
 *   [STALL_TIMEOUT_MS] — the load started and then died
 *   silently (no onPageFinished, no onReceivedError).
 * A finished load (progress 100) never reloads, a blank tab
 * (progress 0 with a started load) is not a stall, and
 * [alreadyReloaded] caps the auto-retry at one — after that
 * the screen shows the Hinglish error and the user retries
 * by hand (Retry / Reload).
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
            progress in 1..99 && nowMs - lastActivityMs >= STALL_TIMEOUT_MS
        }
    }
}
