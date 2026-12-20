package com.jarvis.autonomous.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 2.3.9 R7 — BrowserScreen se host-state alag file me.
 * BrowserHostState + JarvisBrowserHost yahan; URL helpers
 * (normalizeBrowserUrl/browserTargetForInput) BrowserScreen
 * me hi hain, same package. Behaviour/caller bilkul wahi:
 * MainActivity remember { BrowserHostState() }, BrowserScreen
 * aur ProjectsScreen usi ko lete hain.
 */

// ---------------------------------------------------------------------------
// Foreground tab state — the coordinator-owned entry point
// ---------------------------------------------------------------------------

/**
 * State holder the coordinator hoists: `val browserHost = remember {
 * BrowserHostState() }` in MainActivity, passed to BrowserScreen, with
 * `browserHost.onShowBrowserTab = { selectedTab = <Browser tab index> }`.
 *
 * Entry points the coordinator / engine action may call:
 * - [loadUrl]: foreground load + switch to the Browser tab. Use when the
 *   user explicitly wants to SEE a page (or typed it in another tab).
 * - [showLoadedPage]: same tab switch, but for a page the background
 *   engine ALREADY loaded — the screen will NOT reload it, because its
 *   update block only loads when webView.url differs from the target.
 *
 * Neither method is ever called by background mode (a): background
 * browsing deliberately does NOT touch this holder or the tab state,
 * so the user never watches a load.
 */
class BrowserHostState {
    var foregroundUrl by mutableStateOf<String?>(null)
        private set

    /** Set by the coordinator to switch to the Browser tab. No-op until set. */
    var onShowBrowserTab: () -> Unit = {}

    /**
     * B-M3: the host is the record of what the Browser tab shows.
     * EVERY navigation reports here — manual typing, back/forward,
     * link clicks, engine loads — not just loadUrl/showLoadedPage.
     * This never switches tabs; it only records the displayed page,
     * so the engine's visibility check (W1's part) can read a true
     * tab state instead of a stale loadUrl value.
     */
    fun reportDisplayedUrl(url: String) {
        val normalized = normalizeBrowserUrl(url)
        if (normalized.isEmpty()) return
        if (foregroundUrl != normalized) {
            foregroundUrl = normalized
        }
    }

    /**
     * B-M3: set by BrowserScreen on compose/dispose. The engine reads
     * this (via JarvisBrowserHost.current) before starting a
     * background browse, so it never hijacks a page the user is
     * visibly reading. Volatile, not Compose state: it is read from
     * background engine code, not from composition.
     */
    @Volatile
    var isBrowserTabVisible: Boolean = false

    // 1.28.0 (finding 19): the load-watchdog clock lives HERE,
    // not in WebViewBrowserScreen's remember state, so it survives
    // the Browser tab being composed away (tab switch) and back —
    // the stall timers keep running across composition, and a
    // reload that never starts is still caught when the tab
    // returns. The screen touches it only through the methods
    // below (resetWatchdogClock / noteWatchdogActivity /
    // markWatchdogReloaded / markWatchdogStalled /
    // clearWatchdogRetry).
    /** Last load-activity instant (ms) — reset on every load event. */
    var watchdogLastActivityMs by mutableStateOf(System.currentTimeMillis())
        private set
    /** True once the active tab's load has actually begun. */
    var watchdogLoadStarted by mutableStateOf(false)
        private set
    /** True once the one auto-retry has fired for the current load. */
    var watchdogReloaded by mutableStateOf(false)
        private set
    /** True once the stall error has been shown for the current load. */
    var watchdogStalled by mutableStateOf(false)
        private set

    /** Restart the stall timers for a new load event. */
    fun resetWatchdogClock(started: Boolean) {
        watchdogLastActivityMs = System.currentTimeMillis()
        watchdogLoadStarted = started
        watchdogReloaded = false
        watchdogStalled = false
    }

    /** Record load activity (progress / navigation / URL change). */
    fun noteWatchdogActivity(started: Boolean = true) {
        watchdogLastActivityMs = System.currentTimeMillis()
        if (started) watchdogLoadStarted = true
    }

    /** Mark the one auto-retry as fired (and restart the clock). */
    fun markWatchdogReloaded() {
        watchdogReloaded = true
        watchdogLastActivityMs = System.currentTimeMillis()
        watchdogLoadStarted = true
    }

    /** Mark the stall error as shown. */
    fun markWatchdogStalled() {
        watchdogStalled = true
    }

    /** Re-arm the one auto-retry after a finished load. */
    fun clearWatchdogRetry() {
        watchdogReloaded = false
        watchdogStalled = false
    }

    // 1.4.20 (item 3): ONE search rule everywhere. loadUrl /
    // showLoadedPage (and openInBrowser via showLoadedPage) route
    // through browserTargetForInput, not normalizeBrowserUrl: spoken
    // or typed query text ("weather today") now maps to a Google
    // search instead of the invalid "https://weather today" the old
    // prefix produced. Real http(s) URLs pass through unchanged, so
    // localhost preview URLs are unaffected. normalizeBrowserUrl
    // stays for background-browse internals (browse()) where the
    // input is already a URL, and for the host's displayed-URL
    // record (reportDisplayedUrl), which only ever sees real URLs.
    fun loadUrl(url: String) {
        val normalized = browserTargetForInput(url)
        if (normalized.isEmpty()) return
        foregroundUrl = normalized
        onShowBrowserTab()
    }

    fun showLoadedPage(url: String) {
        val normalized = browserTargetForInput(url)
        if (normalized.isEmpty()) return
        foregroundUrl = normalized
        onShowBrowserTab()
    }

    /**
     * "Open in Browser" action (preview decision 2026-11-02 23:09 IST):
     * from a Projects preview, open the same URL full-screen in the
     * Browser tab. Same path as [showLoadedPage]: because the preview
     * already rendered through the shared WebView, the Browser tab
     * shows it without reloading where possible (webView.url already
     * equals the target — see the equality check in [JarvisWebView]).
     */
    fun openInBrowser(url: String) {
        showLoadedPage(url)
    }
}

/**
 * 1.4.0 service bridge: the Activity-owned [BrowserHostState]
 * registers itself here so the foreground service's engine can
 * show a loaded page in the Browser tab without depending on
 * the Activity. Null when the UI is not alive — foreground
 * show then falls back to a background answer in the engine.
 */
object JarvisBrowserHost {
    @Volatile
    var current: BrowserHostState? = null
}
