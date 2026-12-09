package com.jarvis.autonomous.browser

import com.jarvis.autonomous.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 1.36.18 (bug catcher, user order 2026-12-09 ~19:08 + 19:11 IST)
 * — the browser workflow step recorder.
 *
 * One session = one main-frame navigation on the ACTIVE tab
 * (background tabs are not recorded — the user watches the
 * foreground tab). The WebViewClient feeds it: navigation
 * decisions, UA mode, load starts, redirect hops, HTTP/load/
 * SSL/renderer errors, load finish, the render (blank/form)
 * check, and console errors. The Browser tab collects
 * [currentSession] and shows the trace card when the session
 * fails (plus COPY / DISMISS / RETRY).
 *
 * Session boundaries: a new session starts when there is no
 * session, when the current one is complete (load finished or
 * failed), or when it is older than [SESSION_MAX_AGE_MS]. A
 * load that starts while a session is still open is a redirect
 * hop (or the UA reload) — the caller records a "Redirect" /
 * "Load started" step instead of starting over, so one flow
 * keeps one trace. Steps are capped ([BrowserFlowTrace.
 * MAX_STEPS_PER_SESSION]) by dropping the oldest INFO steps
 * first — a FAIL step is never dropped for the cap.
 *
 * Threading: all calls come from the main thread (WebView
 * callbacks); the StateFlow update is a plain value set. Never
 * throws.
 */
object BrowserFlowTracer {

    /** A session older than this is stale — the next navigation starts a new one. */
    const val SESSION_MAX_AGE_MS = 120_000L

    private val _currentSession = MutableStateFlow<FlowSession?>(null)
    val currentSession: StateFlow<FlowSession?> = _currentSession.asStateFlow()

    /** "1.36.18-PRO (vc 100)" — stamped on every session. */
    fun appVersionText(): String =
        "${BuildConfig.VERSION_NAME} (vc ${BuildConfig.VERSION_CODE})"

    /**
     * Make sure a session exists for a load starting at [url]:
     * starts a new one when there is none, when the current one
     * is complete, or when it is stale; otherwise returns false
     * (the caller records a Redirect / re-load step instead).
     */
    fun ensureSession(
        startUrl: String,
        uaMode: String,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        val current = _currentSession.value
        if (current != null && !current.complete &&
            nowMs - current.startedAtMs < SESSION_MAX_AGE_MS
        ) {
            return false
        }
        _currentSession.value = FlowSession(
            id = "$startUrl|$nowMs",
            startUrl = startUrl,
            startedAtMs = nowMs,
            steps = emptyList(),
            appVersion = appVersionText(),
            uaMode = uaMode
        )
        return true
    }

    /** Append one step to the current session (no-op when none). */
    fun addStep(
        name: String,
        detail: String,
        status: FlowStepStatus,
        nowMs: Long = System.currentTimeMillis()
    ) {
        val current = _currentSession.value ?: return
        val step = FlowStep(name, detail, status, nowMs)
        var steps = current.steps + step
        if (steps.size > BrowserFlowTrace.MAX_STEPS_PER_SESSION) {
            // Drop the oldest INFO step first — a FAIL step is
            // evidence and is never dropped for the cap.
            val dropIdx = steps.indexOfFirst { it.status == FlowStepStatus.INFO }
            steps = if (dropIdx >= 0) {
                steps.filterIndexed { i, _ -> i != dropIdx }
            } else {
                steps.drop(steps.size - BrowserFlowTrace.MAX_STEPS_PER_SESSION)
            }
        }
        _currentSession.value = current.copy(steps = steps)
    }

    /** Mark the current session complete (load finished or failed). */
    fun finishSession() {
        val current = _currentSession.value ?: return
        if (!current.complete) _currentSession.value = current.copy(complete = true)
    }

    /** Dismiss the trace card. */
    fun clear() {
        _currentSession.value = null
    }
}
