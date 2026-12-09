package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.18-PRO (vc 100) — BrowserFlowTrace unit tests (pure JVM).
 * The bug catcher: a failed browser navigation must name the
 * exact step + the exact reason, and the copy text must carry
 * the full workflow so the parent can debug from the paste
 * alone.
 */
class BrowserFlowTraceTest {

    private fun session(steps: List<FlowStep>): FlowSession = FlowSession(
        id = "https://accounts.google.com/v3/signin/identifier|1",
        startUrl = "https://accounts.google.com/v3/signin/identifier",
        startedAtMs = 1L,
        steps = steps,
        appVersion = "1.36.18-PRO (vc 100)",
        uaMode = "WhopClip (mobile, '; wv' stripped)"
    )

    private fun step(name: String, detail: String, status: FlowStepStatus): FlowStep =
        FlowStep(name, detail, status, 1L)

    @Test
    fun noFailure_noReason() {
        val s = session(
            listOf(
                step("Navigation", "https://accounts.google.com", FlowStepStatus.OK),
                step("Load finished", "Sign in — https://accounts.google.com", FlowStepStatus.OK),
                step("Render check", "Page render hua — visible text 120 chars", FlowStepStatus.OK)
            )
        )
        assertFalse(s.hasFailed)
        assertNull(s.failedStepIndex)
        assertNull(BrowserFlowTrace.failureReason(s))
        assertTrue(BrowserFlowTrace.toCopyText(s, "2026-12-09 19:40 IST").contains("no failure"))
    }

    @Test
    fun loadError_reasonCarriesCode() {
        val s = session(
            listOf(
                step("Navigation", "https://example.com", FlowStepStatus.OK),
                step("Load error", "net::ERR_NAME_NOT_RESOLVED (code -105) — https://example.com", FlowStepStatus.FAIL)
            )
        )
        assertTrue(s.hasFailed)
        assertEquals(1, s.failedStepIndex)
        assertEquals(
            "Load fail: net::ERR_NAME_NOT_RESOLVED (code -105) — https://example.com",
            BrowserFlowTrace.failureReason(s)
        )
    }

    @Test
    fun httpError_reasonCarriesStatus() {
        val s = session(
            listOf(
                step("HTTP status", "HTTP 404 — https://example.com/missing", FlowStepStatus.FAIL)
            )
        )
        assertEquals("HTTP error: HTTP 404 — https://example.com/missing", BrowserFlowTrace.failureReason(s))
    }

    @Test
    fun rendererCrash_reasonNamesCrash() {
        val s = session(
            listOf(
                step("Renderer crash", "Renderer crash ho gaya — https://example.com", FlowStepStatus.FAIL),
                step("Auto-reload", "Renderer crash ke baad tab dobara load ho raha hai — https://example.com", FlowStepStatus.INFO)
            )
        )
        assertEquals(
            "Renderer crash: Renderer crash ho gaya — https://example.com",
            BrowserFlowTrace.failureReason(s)
        )
        // The recovery step is part of the workflow — the copy text shows it.
        assertTrue(BrowserFlowTrace.toCopyText(s, "t").contains("Auto-reload"))
    }

    @Test
    fun blankPage_reasonAppendsConsoleError() {
        // The vc 99 sign-in case: blank page + the JS error that
        // killed the mount — the console error IS the exact reason.
        val s = session(
            listOf(
                step("Navigation", "https://accounts.google.com/v3/signin/identifier", FlowStepStatus.OK),
                step("Load finished", "Sign in – Google Accounts — https://accounts.google.com/v3/signin/identifier", FlowStepStatus.OK),
                step("Console error", "Uncaught TypeError: Cannot read properties of null (https://www.gstatic.com/_/mss/boq-identity/_/js/k=boq-identity.AccountsSignInUi.en_US.8_Rtob1MQ8A.es5.O/m=_b,_tp:123)", FlowStepStatus.INFO),
                step("Render check", "Blank page — visible text 0 chars, sign-in form DOM me nahi mila", FlowStepStatus.FAIL)
            )
        )
        assertEquals(3, s.failedStepIndex)
        val reason = BrowserFlowTrace.failureReason(s) ?: ""
        assertTrue(reason.startsWith("Blank page: Blank page — visible text 0 chars"))
        assertTrue(reason.contains("Console error: Uncaught TypeError"))
        // The last console error is the one named, not an earlier one.
        assertEquals(
            step("Console error", "Uncaught TypeError: Cannot read properties of null (https://www.gstatic.com/_/mss/boq-identity/_/js/k=boq-identity.AccountsSignInUi.en_US.8_Rtob1MQ8A.es5.O/m=_b,_tp:123)", FlowStepStatus.INFO).detail,
            s.lastConsoleError?.detail
        )
    }

    @Test
    fun copyText_hasFullWorkflowAndFailurePoint() {
        val s = session(
            listOf(
                step("Navigation", "https://accounts.google.com/v3/signin/identifier", FlowStepStatus.OK),
                step("UA mode", "WhopClip (mobile, '; wv' stripped)", FlowStepStatus.OK),
                step("Load started", "https://accounts.google.com/v3/signin/identifier", FlowStepStatus.OK),
                step("Render check", "Blank page — visible text 0 chars", FlowStepStatus.FAIL)
            )
        )
        val text = BrowserFlowTrace.toCopyText(s, "2026-12-09 19:40 IST")
        assertTrue(text.contains("Jarvis browser flow — 1.36.18-PRO (vc 100)"))
        assertTrue(text.contains("Time: 2026-12-09 19:40 IST"))
        assertTrue(text.contains("Page: https://accounts.google.com/v3/signin/identifier"))
        assertTrue(text.contains("UA mode: WhopClip (mobile, '; wv' stripped)"))
        assertTrue(text.contains("1. ✓ Navigation"))
        assertTrue(text.contains("2. ✓ UA mode"))
        assertTrue(text.contains("4. ✗ Render check"))
        assertTrue(text.contains("FAILED AT STEP 4: Render check"))
        assertTrue(text.contains("EXACT REASON: Blank page: Blank page — visible text 0 chars"))
    }

    @Test
    fun firstFailWins_laterFailIsNotTheReason() {
        val s = session(
            listOf(
                step("HTTP status", "HTTP 500 — https://example.com", FlowStepStatus.FAIL),
                step("Load error", "net::ERR_ABORTED (code -3) — https://example.com", FlowStepStatus.FAIL)
            )
        )
        assertEquals(0, s.failedStepIndex)
        assertTrue((BrowserFlowTrace.failureReason(s) ?: "").startsWith("HTTP error:"))
    }
}
