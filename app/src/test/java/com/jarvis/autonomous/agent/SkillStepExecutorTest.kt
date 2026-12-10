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
    fun `steps are capped at twenty (1_36_19 L5)`() {
        val steps = (1..25).map { "S$it" }
        assertEquals((1..20).map { "S$it" }, SkillStepExecutor.stepsToRun(steps))
        assertEquals(listOf("A", "B"), SkillStepExecutor.stepsToRun(listOf("A", "B")))
        assertTrue(SkillStepExecutor.stepsToRun(emptyList()).isEmpty())
        assertTrue(SkillStepExecutor.stepsTruncated(steps))
        assertFalse(SkillStepExecutor.stepsTruncated((1..20).map { "S$it" }))
    }

    @Test
    fun `max steps constant is twenty`() {
        assertEquals(20, SkillStepExecutor.MAX_SKILL_STEPS)
    }

    @Test
    fun `remainingSteps returns the steps beyond the cap`() {
        val steps = (1..25).map { "S$it" }
        assertEquals((21..25).map { "S$it" }, SkillStepExecutor.remainingSteps(steps))
        assertTrue(SkillStepExecutor.remainingSteps((1..20).map { "S$it" }).isEmpty())
        assertTrue(SkillStepExecutor.remainingSteps(listOf("A", "B")).isEmpty())
        assertTrue(SkillStepExecutor.remainingSteps(emptyList()).isEmpty())
    }

    // ---- 1.36.18 (U10): per-skill manifest steps -> real actions ----

    @Test
    fun `override replaces manifest steps for learn and weather and music`() {
        assertEquals(
            listOf("LEARN_SKILL"),
            SkillStepExecutor.stepsForSkill("cat-learn-skill", listOf("follow-skill-instructions"))
        )
        assertEquals(
            listOf("WEATHER_NEWS"),
            SkillStepExecutor.stepsForSkill("cat-weather-news", listOf("follow-skill-instructions"))
        )
        assertEquals(
            listOf("MEDIA_CONTROL"),
            SkillStepExecutor.stepsForSkill("cat-music-media", listOf("follow-skill-instructions"))
        )
        assertEquals(
            listOf("PACKAGE_TRACKING"),
            SkillStepExecutor.stepsForSkill("cat-package-tracking", listOf("follow-skill-instructions"))
        )
        assertEquals(
            listOf("PODCAST_PLAY"),
            SkillStepExecutor.stepsForSkill("cat-podcasts-audiobooks", listOf("follow-skill-instructions"))
        )
    }

    // ---- 1.48.0 (P2, N8/N9/N10): expense, data-analysis,
    // contacts overrides ----

    @Test
    fun `override replaces manifest steps for expense and data-analysis and contacts`() {
        assertEquals(
            listOf("EXPENSE_TRACKER"),
            SkillStepExecutor.stepsForSkill("cat-expense-tracker", listOf("follow-skill-instructions"))
        )
        assertEquals(
            listOf("ANALYSE_DATA"),
            SkillStepExecutor.stepsForSkill("cat-data-analysis", listOf("follow-skill-instructions"))
        )
        assertEquals(
            listOf("CONTACTS"),
            SkillStepExecutor.stepsForSkill("cat-contacts-relationships", listOf("follow-skill-instructions"))
        )
    }

    @Test
    fun `no override means manifest steps run as-is`() {
        val manifest = listOf("RESUME_TASK", "SHOW_SCREEN")
        assertEquals(manifest, SkillStepExecutor.stepsForSkill("cat-unknown", manifest))
    }

    // ---- isFollowInstructionsStep ----

    @Test
    fun `follow-instructions step is recognised exactly`() {
        assertTrue(SkillStepExecutor.isFollowInstructionsStep("follow-skill-instructions"))
        assertFalse(SkillStepExecutor.isFollowInstructionsStep("FOLLOW-SKILL-INSTRUCTIONS"))
        assertFalse(SkillStepExecutor.isFollowInstructionsStep("RESUME_TASK"))
    }
}
