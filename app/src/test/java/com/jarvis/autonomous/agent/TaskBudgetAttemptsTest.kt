package com.jarvis.autonomous.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.31.0 (P4.3) — LLM ATTEMPT metering: planNext retry-chain
 * iterations counted separately from model calls, persisted in
 * the budget snapshot, and surfaced in the diagnostics line.
 * Pure JVM — no Android.
 */
class TaskBudgetAttemptsTest {

    @Test
    fun attemptsStartAtZero() {
        assertEquals(0, TaskBudget().llmAttemptsUsed)
    }

    @Test
    fun noteLlmAttemptCountsEachAttempt() {
        val budget = TaskBudget()
        budget.noteLlmAttempt()
        budget.noteLlmAttempt()
        budget.noteLlmAttempt()
        assertEquals(3, budget.llmAttemptsUsed)
    }

    @Test
    fun attemptsAreIndependentOfCalls() {
        val budget = TaskBudget()
        budget.noteLlmCall()
        budget.noteLlmAttempt()
        budget.noteLlmAttempt()
        assertEquals(1, budget.llmCallsUsed)
        assertEquals(2, budget.llmAttemptsUsed)
    }

    @Test
    fun attemptsNeverStopATask() {
        // Attempts are metered, never capped — the call budget is
        // the only stop. 100 attempts still record fine.
        val budget = TaskBudget()
        repeat(100) { budget.noteLlmAttempt() }
        assertEquals(100, budget.llmAttemptsUsed)
    }

    @Test
    fun countersLineSurfacesAttempts() {
        val budget = TaskBudget()
        budget.noteLlmCall()
        budget.noteLlmAttempt()
        budget.noteLlmAttempt()
        val line = budget.countersLine()
        assertTrue(line.contains("calls=1"))
        assertTrue(line.contains("attempts=2"))
    }

    @Test
    fun attemptsSurviveASnapshotRestoreRoundTrip() {
        val budget = TaskBudget()
        budget.noteLlmCall()
        budget.noteLlmAttempt()
        budget.noteLlmAttempt()
        val restored = TaskBudget.restore(budget.snapshot())
        assertEquals(1, restored.llmCallsUsed)
        assertEquals(2, restored.llmAttemptsUsed)
    }

    @Test
    fun oldStateWithoutAttemptsRestoresAsZero() {
        val json = JSONObject().apply {
            put("startedAtMs", System.currentTimeMillis())
            put("llmCallsUsed", 5)
            put("workUnitsDone", 1)
            put("fixAttempts", JSONObject())
        }
        val state = TaskBudgetState.fromJson(json)!!
        assertEquals(0, state.llmAttemptsUsed)
        assertEquals(5, TaskBudget.restore(state).llmCallsUsed)
    }

    @Test
    fun attemptsRideInTheSnapshotJson() {
        val budget = TaskBudget()
        budget.noteLlmAttempt()
        val json = budget.snapshot().toJson()
        assertEquals(1, json.optInt("llmAttemptsUsed", -1))
    }
}
