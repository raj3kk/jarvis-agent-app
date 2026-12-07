package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.34.0-PRO — NextStepInference tests (design §3.3).
 * M8/M12 pin the resume + pattern-replay order here (the phone
 * checks prove the live behaviour; these tests pin the decision math).
 */
class NextStepInferenceTest {

    @Test
    fun `resume is always stepIndex plus one, never step zero`() {
        // M8: a 6-step job killed at step 3 resumes at step 4 — steps 1-3 are not re-run.
        assertEquals(4, NextStepInference.resumeStepIndex(3))
        assertEquals(1, NextStepInference.resumeStepIndex(0))
        assertEquals(0, NextStepInference.resumeStepIndex(-1))
        assertEquals(6, NextStepInference.resumeStepIndex(5))
    }

    @Test
    fun `persisted steps win over everything else`() {
        val decision = NextStepInference.infer(
            persistedStepCount = 6, resumeIndex = 4,
            planVersionNext = "do something else", patternMatch = true, modelAvailable = true
        )
        assertEquals(NextStepDecision.RUN_PERSISTED_STEP, decision)
    }

    @Test
    fun `plan version supplies the next step when the persisted list is exhausted`() {
        val decision = NextStepInference.infer(
            persistedStepCount = 6, resumeIndex = 6,
            planVersionNext = "open the results page", patternMatch = true, modelAvailable = true
        )
        assertEquals(NextStepDecision.RUN_PLAN_VERSION_STEP, decision)
    }

    @Test
    fun `learned pattern replays with zero AI call before any model call`() {
        // M12: a repeated browser task replays its pattern — the model is never consulted.
        val decision = NextStepInference.infer(
            persistedStepCount = 0, resumeIndex = 0,
            planVersionNext = null, patternMatch = true, modelAvailable = true
        )
        assertEquals(NextStepDecision.REPLAY_PATTERN, decision)
    }

    @Test
    fun `model call is the last resort before parking`() {
        val decision = NextStepInference.infer(
            persistedStepCount = 0, resumeIndex = 0,
            planVersionNext = null, patternMatch = false, modelAvailable = true
        )
        assertEquals(NextStepDecision.MODEL_CALL, decision)
    }

    @Test
    fun `no pattern and no model means park with NeedInfo, never guess a destructive step`() {
        val decision = NextStepInference.infer(
            persistedStepCount = 0, resumeIndex = 0,
            planVersionNext = null, patternMatch = false, modelAvailable = false
        )
        assertEquals(NextStepDecision.PARK_NEED_INFO, decision)
    }

    @Test
    fun `BRW-4 skip when the DOM already shows the expected result`() {
        assertTrue(
            NextStepInference.shouldSkipStep(
                "Order placed",
                "Your order is confirmed. Order placed successfully."
            )
        )
        // Case-insensitive substring.
        assertTrue(NextStepInference.shouldSkipStep("DOWNLOAD COMPLETE", "download complete"))
    }

    @Test
    fun `BRW-4 never skips without an expected result or without DOM text`() {
        assertFalse(NextStepInference.shouldSkipStep(null, "some page text"))
        assertFalse(NextStepInference.shouldSkipStep("", "some page text"))
        assertFalse(NextStepInference.shouldSkipStep("Order placed", null))
        assertFalse(NextStepInference.shouldSkipStep("Order placed", ""))
        // Expected text absent from the page — execute the step.
        assertFalse(NextStepInference.shouldSkipStep("Order placed", "Your cart is empty."))
    }
}
