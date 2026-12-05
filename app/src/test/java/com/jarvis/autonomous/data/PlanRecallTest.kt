package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P3.5 (1.31.0) — unit tests for PlanRecall.recallBlockForGoal:
 * the most recent version for the goal renders as a short prompt
 * block; anything else recalls nothing (the planner prompt is then
 * unchanged).
 */
class PlanRecallTest {

    private fun plan(vararg states: PlanState, failedTitles: List<String> = emptyList()): AgentPlan {
        var failedSeen = 0
        val steps = states.mapIndexed { i, state ->
            val title = if (state == PlanState.FAILED) {
                failedTitles.getOrElse(failedSeen++) { "Step $i" }
            } else "Step $i"
            PlanStep(id = "s$i", kind = "tool", title = title, state = state)
        }
        return AgentPlan(
            planId = "p1", goal = "g", createdAtMs = 0L, updatedAtMs = 0L,
            currentStepId = null, answeredClarifications = emptyList(), steps = steps
        )
    }

    private fun version(
        goal: String,
        savedAtMs: Long,
        outcome: String,
        reason: String,
        plan: AgentPlan?
    ) = AgentPlanStore.PlanVersion(
        goal = goal, planId = "p1", savedAtMs = savedAtMs,
        outcome = outcome, reason = reason, plan = plan
    )

    @Test
    fun noVersionsRecallsNothing() {
        assertEquals("", PlanRecall.recallBlockForGoal("kuch karo", emptyList()))
    }

    @Test
    fun otherGoalRecallsNothing() {
        val versions = listOf(
            version("flipify dealer dhundo", 1000L, "done", "ok", null)
        )
        assertEquals("", PlanRecall.recallBlockForGoal("flow99 email check karo", versions))
    }

    @Test
    fun blankGoalRecallsNothing() {
        val versions = listOf(version("g", 1000L, "done", "", null))
        assertEquals("", PlanRecall.recallBlockForGoal("   ", versions))
    }

    @Test
    fun mostRecentVersionWins() {
        val versions = listOf(
            version("g", 1000L, "pehla outcome", "pehla reason", null),
            version("g", 3000L, "doosra outcome", "doosra reason", null),
            version("g", 2000L, "beech wala outcome", "beech reason", null)
        )
        val block = PlanRecall.recallBlockForGoal("g", versions)
        assertTrue(block.contains("doosra outcome"))
        assertTrue(block.contains("doosra reason"))
        assertFalse(block.contains("pehla outcome"))
        assertFalse(block.contains("beech wala outcome"))
    }

    @Test
    fun rendersOutcomeStepsAndReason() {
        val versions = listOf(
            version(
                "g", 1000L, "failed", "dealer ne reply nahi diya",
                plan(PlanState.DONE, PlanState.DONE, PlanState.FAILED, PlanState.PENDING)
            )
        )
        val block = PlanRecall.recallBlockForGoal("g", versions)
        assertTrue(block.contains("failed"))
        assertTrue(block.contains("2 done, 1 failed (of 4)"))
        assertTrue(block.contains("Badla kyun: dealer ne reply nahi diya"))
    }

    @Test
    fun failedStepTitlesAreListed() {
        val versions = listOf(
            version(
                "g", 1000L, "failed", "",
                plan(
                    PlanState.DONE, PlanState.FAILED, PlanState.FAILED,
                    failedTitles = listOf("Dealer email bhejo", "Price list mango")
                )
            )
        )
        val block = PlanRecall.recallBlockForGoal("g", versions)
        assertTrue(block.contains("Dealer email bhejo"))
        assertTrue(block.contains("Price list mango"))
    }

    @Test
    fun goalMatchingIgnoresCaseAndWhitespace() {
        val versions = listOf(
            version("  Flipify Dealer Dhundo ", 1000L, "done", "", null)
        )
        val block = PlanRecall.recallBlockForGoal("flipify dealer dhundo", versions)
        assertTrue(block.contains("done"))
    }

    @Test
    fun versionWithoutPlanOmitsStepsLine() {
        val versions = listOf(version("g", 1000L, "superseded", "naya plan aaya", null))
        val block = PlanRecall.recallBlockForGoal("g", versions)
        assertTrue(block.contains("superseded"))
        assertTrue(block.contains("Badla kyun: naya plan aaya"))
        assertFalse(block.contains("Steps:"))
    }

    @Test
    fun blankOutcomeAndReasonStillRender() {
        val versions = listOf(version("g", 1000L, "", "", null))
        val block = PlanRecall.recallBlockForGoal("g", versions)
        assertTrue(block.contains("outcome nahi likha"))
        assertFalse(block.contains("Badla kyun:"))
    }

    @Test
    fun blockIsCappedAt600Chars() {
        val longOutcome = "outcome ".repeat(60)
        val longReason = "reason ".repeat(60)
        val versions = listOf(
            version(
                "g", 1000L, longOutcome, longReason,
                plan(PlanState.DONE, PlanState.FAILED, failedTitles = listOf("x".repeat(200)))
            )
        )
        val block = PlanRecall.recallBlockForGoal("g", versions)
        assertTrue(block.length <= PlanRecall.MAX_BLOCK_CHARS)
    }

    @Test
    fun matchesGoalIsExactAfterNormalising() {
        assertTrue(PlanRecall.matchesGoal("  G ", "g"))
        assertFalse(PlanRecall.matchesGoal("flipify dealer", "flipify dealer dhundo"))
        assertFalse(PlanRecall.matchesGoal("", "g"))
    }
}
