package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.65.0 — SkillLifecycle (Mika §11): Eligibility + trial → formal / archive. */
class SkillLifecycleTest {

    @Test
    fun `eligible run passes all four conditions`() {
        val result = SkillLifecycle.checkEligibility(
            actionVerbs = 5, skippedHandover = false, isReplay = false, userFinishedIt = false
        )
        assertTrue(result.eligible)
    }

    @Test
    fun `fewer than 5 action verbs is ineligible`() {
        val result = SkillLifecycle.checkEligibility(
            actionVerbs = 4, skippedHandover = false, isReplay = false, userFinishedIt = false
        )
        assertFalse(result.eligible)
        assertTrue(result.reason.contains("4"))
    }

    @Test
    fun `skipped handover is ineligible`() {
        assertFalse(
            SkillLifecycle.checkEligibility(8, true, false, false).eligible
        )
    }

    @Test
    fun `replay is ineligible`() {
        assertFalse(
            SkillLifecycle.checkEligibility(8, false, true, false).eligible
        )
    }

    @Test
    fun `user finished it is ineligible`() {
        assertFalse(
            SkillLifecycle.checkEligibility(8, false, false, true).eligible
        )
    }

    @Test
    fun `countActionVerbs counts non-failed steps only`() {
        val trajectory = listOf(
            "Step 1: TAP_NODE -> ok",
            "Step 2: TYPE_TEXT -> ok",
            "Step 3: TAP_NODE -> success=false",
            "Step 4: WAIT -> ok",
            "Plan: open WhatsApp first",
            "Step 5: SCROLL -> failed: no element",
            "Step 6: TAP_XY -> ok"
        )
        assertEquals(4, SkillLifecycle.countActionVerbs(trajectory))
    }

    @Test
    fun `hasSkippedHandover finds HAND_TO_USER`() {
        assertTrue(
            SkillLifecycle.hasSkippedHandover(listOf("Step 1: ok", "HAND_TO_USER: password"))
        )
        assertFalse(
            SkillLifecycle.hasSkippedHandover(listOf("Step 1: ok", "Step 2: ok"))
        )
    }

    @Test
    fun `two bad of last three archives`() {
        assertTrue(SkillLifecycle.shouldArchive(listOf(true, false, false)))
        assertTrue(SkillLifecycle.shouldArchive(listOf(false, false)))
        assertFalse(SkillLifecycle.shouldArchive(listOf(true, true, false)))
        assertFalse(SkillLifecycle.shouldArchive(listOf(true, false)))
    }

    @Test
    fun `three consecutive good uses promote a trial to formal`() {
        var state = SkillLifecycle.State.TRIAL
        var uses = emptyList<Boolean>()
        var streak = 0
        repeat(3) {
            val next = SkillLifecycle.recordUse(state, uses, streak, true)
            state = next.first
            uses = next.second
            streak = next.third
        }
        assertEquals(SkillLifecycle.State.FORMAL, state)
    }

    @Test
    fun `two bad of last three archive a trial`() {
        var state = SkillLifecycle.State.TRIAL
        var uses = emptyList<Boolean>()
        var streak = 0
        for (ok in listOf(true, false, false)) {
            val next = SkillLifecycle.recordUse(state, uses, streak, ok)
            state = next.first
            uses = next.second
            streak = next.third
        }
        assertEquals(SkillLifecycle.State.ARCHIVED, state)
    }

    @Test
    fun `a formal skill is not auto-archived`() {
        val (state, _, _) = SkillLifecycle.recordUse(
            SkillLifecycle.State.FORMAL, listOf(true, false), 0, false
        )
        assertEquals(SkillLifecycle.State.FORMAL, state)
    }

    @Test
    fun `an archived skill stays archived`() {
        val (state, _, _) = SkillLifecycle.recordUse(
            SkillLifecycle.State.ARCHIVED, listOf(false, false), 0, true
        )
        assertEquals(SkillLifecycle.State.ARCHIVED, state)
    }

    @Test
    fun learnOnDemandBypassesDraftGate() {
        // Samajhdar P5: a short/handover/replay trajectory still
        // learns on demand; the draft path keeps every check.
        val onDemand = SkillLifecycle.checkEligibility(
            actionVerbs = 1, skippedHandover = true,
            isReplay = true, userFinishedIt = false,
            mode = SkillLifecycle.LearnMode.LEARN_ON_DEMAND
        )
        assertTrue(onDemand.eligible)
        val draft = SkillLifecycle.checkEligibility(
            actionVerbs = 1, skippedHandover = true,
            isReplay = true, userFinishedIt = false,
            mode = SkillLifecycle.LearnMode.DRAFT_FROM_RUN
        )
        assertFalse(draft.eligible)
    }
}
