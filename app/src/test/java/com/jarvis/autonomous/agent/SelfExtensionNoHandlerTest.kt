package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.31.0 (P5.4) — the repeat route's detection half: a T-NO-HANDLER
 * missing capability is recognised as such (and only as such), and
 * the same failure twice yields the same block signature — the key
 * the executor uses to spot the 2nd occurrence of the SAME kind
 * and route it to escalation E1. The executor-side routing itself
 * (extension loop + fix retries skipped, escalateToMain with the
 * kind named) needs the Android executor, so CI is its gate.
 * Pure JVM — no Android.
 */
class SelfExtensionNoHandlerTest {

    private fun failure(reason: String, stepKind: String = "FAKE_KIND_X", action: String = "FAKE_KIND_X") =
        ExecutorFailure(stepKind = stepKind, action = action, reason = reason)

    @Test
    fun `t-no-handler detection is recognised`() {
        val detection = SelfExtensionDetector.detect(
            failure("T-NO-HANDLER: no handler for step kind FAKE_KIND_X")
        )
        assertTrue(SelfExtensionDetector.isNoHandlerMissing(detection))
        val missing = detection as Detection.MissingCapability
        assertEquals("T-NO-HANDLER", missing.trigger)
    }

    @Test
    fun `unknown-step trigger is not a no-handler`() {
        val detection = SelfExtensionDetector.detect(
            failure("Unknown kaam kind: FAKE_KIND_X (T-NO-HANDLER)")
        )
        // Same marker text in the reason, but the structured
        // trigger is T-UNKNOWN-STEP (checked first) — the repeat
        // route keys on the trigger, not the substring.
        assertFalse(SelfExtensionDetector.isNoHandlerMissing(detection))
        assertEquals(
            "T-UNKNOWN-STEP",
            (detection as Detection.MissingCapability).trigger
        )
    }

    @Test
    fun `non-capability blocks are not no-handler`() {
        val detection = SelfExtensionDetector.detect(
            failure("Login required — sign in again to continue", stepKind = "BUILD", action = "BUILD")
        )
        assertFalse(SelfExtensionDetector.isNoHandlerMissing(detection))
    }

    @Test
    fun `same no-handler failure twice yields the same signature`() {
        val first = SelfExtensionDetector.detect(
            failure("T-NO-HANDLER: no handler for step kind FAKE_KIND_X")
        ) as Detection.MissingCapability
        val second = SelfExtensionDetector.detect(
            failure("T-NO-HANDLER: no handler for step kind FAKE_KIND_X")
        ) as Detection.MissingCapability
        assertEquals(first.signature, second.signature)
        assertEquals(first.capability, second.capability)
    }

    @Test
    fun `different kinds yield different signatures`() {
        val a = SelfExtensionDetector.detect(
            failure("T-NO-HANDLER: no handler", stepKind = "KIND_A", action = "KIND_A")
        ) as Detection.MissingCapability
        val b = SelfExtensionDetector.detect(
            failure("T-NO-HANDLER: no handler", stepKind = "KIND_B", action = "KIND_B")
        ) as Detection.MissingCapability
        assertTrue(a.signature != b.signature)
    }
}
