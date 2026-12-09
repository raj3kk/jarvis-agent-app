package com.jarvis.autonomous.browser

/**
 * 1.36.18 (bug catcher, user order 2026-12-09 ~19:08 + 19:11 IST)
 * — the browser workflow step trace, PURE Kotlin (zero Android
 * imports) so it unit-tests on a plain JVM.
 *
 * The user is phone-only and cannot pull logs. When something
 * fails in the browser (page load failure, sign-in failure,
 * blank page, error), Jarvis must show WHERE it failed — the
 * exact step of the workflow — plus the FULL WORKFLOW (every
 * step, so the whole flow is visible) and the EXACT REASON (the
 * specific cause at the failing step, not a generic error). The
 * user copies the trace and sends it to the parent for debugging.
 *
 * A session is one main-frame navigation on the ACTIVE tab
 * (see [BrowserFlowTracer]): it starts on onPageStarted and
 * collects one [FlowStep] per event — navigation decision, UA
 * mode, load start, each redirect hop, HTTP status, load/SSL/
 * renderer errors, load finish, the render (blank/form) check,
 * and console errors. The failure reason is synthesised from
 * the FIRST failing step plus the last console error (a JS
 * mount error is usually the exact reason a page renders
 * blank). A session with no failing step has no failure reason
 * and shows nothing — a console error alone never fails a
 * session (pages can log console errors and still render).
 *
 * Nothing here reads a cookie value, a password, or page
 * content: step details carry URLs, statuses, error codes and
 * console text only. The visible-text check records a LENGTH,
 * never the text.
 */
enum class FlowStepStatus {
    /** The step did what it should. */
    OK,
    /** The step failed — the session fails at the first FAIL step. */
    FAIL,
    /** Information, not a pass/fail (console error, redirect hop). */
    INFO
}

data class FlowStep(
    /** "Navigation", "UA mode", "Load started", "Redirect", "HTTP status", "Load error", "SSL error", "Renderer crash", "Load finished", "Render check", "Console error". */
    val name: String,
    /** URL / status code / error text / check result — never a cookie value, password, or page content. */
    val detail: String,
    val status: FlowStepStatus,
    val atMs: Long
)

data class FlowSession(
    /** Navigation id: start URL + start time. */
    val id: String,
    val startUrl: String,
    val startedAtMs: Long,
    val steps: List<FlowStep>,
    /** The app version the trace was captured on (e.g. "1.36.18-PRO (vc 100)"). */
    val appVersion: String,
    /** The User-Agent mode for this navigation ("WhopClip" / "Desktop"). */
    val uaMode: String,
    /** True once the load finished (or failed) — the next navigation starts a new session. */
    val complete: Boolean = false
) {
    /** Index of the first FAIL step, or null when nothing failed. */
    val failedStepIndex: Int? get() = steps.indexOfFirst { it.status == FlowStepStatus.FAIL }.takeIf { it >= 0 }

    /** True when any step failed. */
    val hasFailed: Boolean get() = failedStepIndex != null

    /** The last console-error step in the session, if any. */
    val lastConsoleError: FlowStep? get() = steps.lastOrNull { it.name == "Console error" }
}

object BrowserFlowTrace {

    /** Max steps kept per session (a redirect-heavy flow stays bounded). */
    const val MAX_STEPS_PER_SESSION = 60

    /**
     * The EXACT REASON a session failed, or null when nothing
     * failed. Built from the first FAIL step's detail, plus the
     * last console error when the failing step is the render
     * check (a blank page with a console error names the JS
     * error that killed the mount — that IS the exact reason).
     * Pure — the tracer and the tests share it.
     */
    fun failureReason(session: FlowSession): String? {
        val failedIdx = session.failedStepIndex ?: return null
        val failed = session.steps[failedIdx]
        val base = when (failed.name) {
            "Load error" -> "Load fail: ${failed.detail}"
            "HTTP status" -> "HTTP error: ${failed.detail}"
            "SSL error" -> "SSL error: ${failed.detail}"
            "Renderer crash" -> "Renderer crash: ${failed.detail}"
            "Render check" -> "Blank page: ${failed.detail}"
            else -> "${failed.name}: ${failed.detail}"
        }
        val console = session.lastConsoleError
        return if (failed.name == "Render check" && console != null) {
            "$base\nConsole error: ${console.detail}"
        } else {
            base
        }
    }

    /**
     * The full copy text: header (version, time, page, UA) +
     * every step numbered with ✓/✗/ℹ + the failed step + the
     * exact reason. This is what the COPY button puts on the
     * clipboard — self-contained, so the parent can debug from
     * the pasted text alone.
     */
    fun toCopyText(session: FlowSession, timeText: String): String {
        val lines = ArrayList<String>()
        lines += "Jarvis browser flow — ${session.appVersion}"
        lines += "Time: $timeText"
        lines += "Page: ${session.startUrl}"
        lines += "UA mode: ${session.uaMode}"
        lines += ""
        lines += "WORKFLOW:"
        session.steps.forEachIndexed { i, step ->
            val mark = when (step.status) {
                FlowStepStatus.OK -> "✓"
                FlowStepStatus.FAIL -> "✗"
                FlowStepStatus.INFO -> "ℹ"
            }
            lines += "${i + 1}. $mark ${step.name} — ${step.detail}"
        }
        val failedIdx = session.failedStepIndex
        if (failedIdx != null) {
            lines += ""
            lines += "FAILED AT STEP ${failedIdx + 1}: ${session.steps[failedIdx].name}"
            lines += "EXACT REASON: ${failureReason(session) ?: "unknown"}"
        } else {
            lines += ""
            lines += "Result: no failure — all steps passed."
        }
        return lines.joinToString("\n")
    }
}
