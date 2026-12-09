package com.jarvis.autonomous.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.19-PRO (vc 101) — the browser-task auto-resume age (L4/A2).
 * Pure JVM: the 24h window from last progress, and the 72h window
 * for a task with a continuation marker — no Android.
 */
class BrowserTaskAutoResumePolicyTest {

    private val now = 1_000_000_000L

    @Test
    fun `RUNNING task within 24h of last progress auto-resumes`() {
        assertTrue(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "do the thing",
                updatedAtMs = now - 23L * 60 * 60 * 1000, nowMs = now
            )
        )
    }

    @Test
    fun `RUNNING task older than 24h does not auto-resume`() {
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "do the thing",
                updatedAtMs = now - 25L * 60 * 60 * 1000, nowMs = now
            )
        )
    }

    @Test
    fun `a task with a continuation marker gets 72h`() {
        // 25h old — past the 24h window, inside the 72h one.
        assertTrue(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "do the thing",
                updatedAtMs = now - 25L * 60 * 60 * 1000, nowMs = now,
                hasContinuation = true
            )
        )
        // 73h old — past even the 72h window.
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "do the thing",
                updatedAtMs = now - 73L * 60 * 60 * 1000, nowMs = now,
                hasContinuation = true
            )
        )
    }

    @Test
    fun `PARKED DONE FAILED and discarded tasks never auto-resume`() {
        for (status in listOf("PARKED", "DONE", "FAILED", "CANCELLED")) {
            assertFalse(
                BrowserTaskAutoResumePolicy.shouldAutoResume(
                    status = status, discarded = false, goal = "do the thing",
                    updatedAtMs = now - 1_000L, nowMs = now
                )
            )
        }
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = true, goal = "do the thing",
                updatedAtMs = now - 1_000L, nowMs = now
            )
        )
    }

    @Test
    fun `blank goal and missing timestamp never auto-resume`() {
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "",
                updatedAtMs = now - 1_000L, nowMs = now
            )
        )
        assertFalse(
            BrowserTaskAutoResumePolicy.shouldAutoResume(
                status = "RUNNING", discarded = false, goal = "do the thing",
                updatedAtMs = 0L, nowMs = now
            )
        )
    }
}
