package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.16-PRO (vc 98) — the generic skill-step executor (Audit 1
 * D1 / Audit 3 S3-2). Pure JVM: the routing answer (which planner
 * action runs a skill) and the step rules, with no Android.
 */
class SkillStepExecutorTest {

    // ---- isKnownActionStep ----

    @Test
    fun `known planner actions are runnable steps`() {
        assertTrue(SkillStepExecutor.isKnownActionStep("RESUME_TASK"))
        assertTrue(SkillStepExecutor.isKnownActionStep("SHOW_SCREEN"))
        assertTrue(SkillStepExecutor.isKnownActionStep("FILE_LIST"))
        assertTrue(SkillStepExecutor.isKnownActionStep("NONE"))
    }

    @Test
    fun `EXECUTE_SKILL is never a runnable step (no recursion)`() {
        assertFalse(SkillStepExecutor.isKnownActionStep("EXECUTE_SKILL"))
    }

    @Test
    fun `unknown step actions are not runnable`() {
        assertFalse(SkillStepExecutor.isKnownActionStep("BOGUS_ACTION"))
        assertFalse(SkillStepExecutor.isKnownActionStep(""))
        assertFalse(SkillStepExecutor.isKnownActionStep("follow-skill-instructions"))
    }

    // ---- canExecute ----

    @Test
    fun `steps alone make a skill executable`() {
        assertTrue(SkillStepExecutor.canExecute(listOf("follow-skill-instructions"), ""))
    }

    @Test
    fun `instructions alone make a skill executable`() {
        assertTrue(SkillStepExecutor.canExecute(emptyList(), "Do the thing."))
    }

    @Test
    fun `neither steps nor instructions means prompt-only`() {
        assertFalse(SkillStepExecutor.canExecute(emptyList(), ""))
        assertFalse(SkillStepExecutor.canExecute(emptyList(), "   "))
    }

    // ---- executionAction ----

    @Test
    fun `dedicated action wins over the generic executor`() {
        // Health Connect has HEALTH_READ — even with steps, the
        // dedicated action is the answer.
        assertEquals(
            "HEALTH_READ",
            SkillStepExecutor.executionAction(
                "cat-health-connect", listOf("follow-skill-instructions"), "Read health."
            )
        )
        assertEquals(
            "FILE_LIST",
            SkillStepExecutor.executionAction("cat-files-on-device", emptyList(), "")
        )
        assertEquals(
            "SHOW_SCREEN",
            SkillStepExecutor.executionAction("cat-live-screen", emptyList(), "")
        )
    }

    @Test
    fun `stepped skill without a dedicated action runs via EXECUTE_SKILL`() {
        // cat-browser-cookies has steps but no dedicated action
        // (Audit 3 §2b) — the generic executor is its only path.
        assertEquals(
            "EXECUTE_SKILL",
            SkillStepExecutor.executionAction(
                "cat-browser-cookies", listOf("follow-skill-instructions"), ""
            )
        )
    }

    @Test
    fun `instructions-only skill runs via EXECUTE_SKILL`() {
        assertEquals(
            "EXECUTE_SKILL",
            SkillStepExecutor.executionAction("cat-morning-briefing", emptyList(), "Brief me.")
        )
    }

    @Test
    fun `skill with nothing executable returns null`() {
        assertNull(
            SkillStepExecutor.executionAction("cat-flipify-store", emptyList(), "")
        )
        assertNull(SkillStepExecutor.executionAction("cat-unknown", emptyList(), ""))
    }

    // ---- stepsToRun ----

    @Test
    fun `steps are capped at five`() {
        val steps = listOf("A", "B", "C", "D", "E", "F", "G")
        assertEquals(listOf("A", "B", "C", "D", "E"), SkillStepExecutor.stepsToRun(steps))
        assertEquals(listOf("A", "B"), SkillStepExecutor.stepsToRun(listOf("A", "B")))
        assertTrue(SkillStepExecutor.stepsToRun(emptyList()).isEmpty())
    }

    @Test
    fun `max steps constant is five`() {
        assertEquals(5, SkillStepExecutor.MAX_SKILL_STEPS)
    }

    // ---- isFollowInstructionsStep ----

    @Test
    fun `follow-instructions step is recognised exactly`() {
        assertTrue(SkillStepExecutor.isFollowInstructionsStep("follow-skill-instructions"))
        assertFalse(SkillStepExecutor.isFollowInstructionsStep("FOLLOW-SKILL-INSTRUCTIONS"))
        assertFalse(SkillStepExecutor.isFollowInstructionsStep("RESUME_TASK"))
    }
}
