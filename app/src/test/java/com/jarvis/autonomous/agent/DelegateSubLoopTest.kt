package com.jarvis.autonomous.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DelegateSubLoopTest {

    private fun run(
        modelReturns: List<String?> = listOf("REPORT: done"),
        maxCalls: Int = 10
    ): DelegateSubLoop.SubResult = runBlocking {
        val decisions = ArrayList(modelReturns)
        DelegateSubLoop().run(
            job = "check the price",
            parentCallsLeft = maxCalls,
            decide = DelegateSubLoop.DecideFn { _, _ ->
                decisions.removeFirstOrNull()
            },
            act = DelegateSubLoop.ActFn { _ -> "ok" },
            sense = DelegateSubLoop.SenseFn { "screen" },
            isCancelled = { false }
        )
    }

    @Test fun `report stops the loop with the report`() {
        val result = run()
        assertEquals("REPORTED", result.endReason)
        assertEquals("done", result.report)
        assertEquals(1, result.callsUsed)
        assertFalse(result.delegateDisabledForRun)
    }

    @Test fun `step limit stops the loop`() {
        // The call budget (10) is below the step limit (12), so a
        // step-limit stop needs a bigger budget on both sides.
        val result = runBlocking {
            val decisions = ArrayList(List(20) { "tap 1" })
            DelegateSubLoop(maxCalls = 20).run(
                job = "check the price",
                parentCallsLeft = 20,
                decide = DelegateSubLoop.DecideFn { _, _ -> decisions.removeFirstOrNull() },
                act = DelegateSubLoop.ActFn { _ -> "ok" },
                sense = DelegateSubLoop.SenseFn { "screen" },
                isCancelled = { false }
            )
        }
        assertEquals("STEP_LIMIT", result.endReason)
        assertTrue(result.callsUsed <= DelegateSubLoop.MAX_STEPS)
        assertFalse(result.delegateDisabledForRun)
    }

    @Test fun `three consecutive failures disable the delegate`() {
        val result = runBlocking {
            DelegateSubLoop().run(
                job = "scroll",
                parentCallsLeft = 10,
                decide = DelegateSubLoop.DecideFn { _, _ -> "tap 1" },
                act = DelegateSubLoop.ActFn { _ -> "failed: timeout" },
                sense = DelegateSubLoop.SenseFn { "screen" },
                isCancelled = { false }
            )
        }
        assertEquals("FAILURES", result.endReason)
        assertTrue(result.delegateDisabledForRun)
    }

    @Test fun `model failure disables the delegate`() {
        val result = run(modelReturns = listOf(null))
        assertEquals("MODEL_FAILED", result.endReason)
        assertTrue(result.delegateDisabledForRun)
    }

    @Test fun `cancel disables the delegate`() {
        val result = runBlocking {
            DelegateSubLoop().run(
                job = "scroll",
                parentCallsLeft = 10,
                decide = DelegateSubLoop.DecideFn { _, _ -> "tap 1" },
                act = DelegateSubLoop.ActFn { _ -> "ok" },
                sense = DelegateSubLoop.SenseFn { "screen" },
                isCancelled = { true }
            )
        }
        assertEquals("CANCELLED", result.endReason)
        assertTrue(result.delegateDisabledForRun)
    }

    @Test fun `parent budget slice is respected`() {
        val result = run(modelReturns = List(20) { "tap 1" }, maxCalls = 2)
        assertEquals("BUDGET", result.endReason)
        assertEquals(2, result.callsUsed)
    }
}
