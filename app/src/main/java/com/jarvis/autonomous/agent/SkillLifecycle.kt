package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — Mika §11: the personal-skill lifecycle.
 *
 * A skill Jarvis learns is not formal on day one. It starts as a
 * TRIAL, becomes FORMAL after 3 consecutive good uses, and is
 * ARCHIVED when it fails twice in its last 3 uses. And a skill is
 * only DRAFTED from a run that qualifies (the Eligibility gate):
 * enough actions, no skipped handover, not a replay, and the user
 * did not finish the task themselves.
 *
 * Pure Kotlin — no Android imports. The persisted record lives in
 * `data/SkillLifecycleStore.kt`; the engine wires the gate into
 * LEARN_SKILL and the use-recording into EXECUTE_SKILL.
 */
object SkillLifecycle {

    /** A run qualifies for drafting only with this many non-failed steps. */
    const val MIN_ACTION_VERBS = 5

    /** Consecutive good uses that promote a trial skill to formal. */
    const val GOOD_USES_TO_FORMAL = 3

    /** Bad uses in the last 3 that archive a trial skill. */
    const val BAD_OF_LAST_THREE_TO_ARCHIVE = 2

    /** How many recent uses the archive rule looks at. */
    const val LAST_USES_KEPT = 3

    enum class State { TRIAL, FORMAL, ARCHIVED }

    data class Eligibility(val eligible: Boolean, val reason: String)

    /**
     * Samajhdar P5: which learn path is asking. The ≥5-step /
     * handover / replay / user-finished gate is for DRAFTING a
     * skill from a finished run. Learn-on-demand (the user or
     * planner asked Jarvis to learn a capability now) must not
     * be refused for a short trajectory — its safety gate is the
     * capability classification inside the learn loop (SL-12),
     * not the run shape.
     */
    enum class LearnMode { DRAFT_FROM_RUN, LEARN_ON_DEMAND }

    /**
     * Mika's Eligibility gate for drafting a personal skill from a
     * run: enough non-failed actions (≥5), no skipped handover
     * (the run never handed a step to the user), not a replay (the
     * run is not a resumed/replayed trajectory), and the user did
     * not finish the task themselves.
     */
    fun checkEligibility(
        actionVerbs: Int,
        skippedHandover: Boolean,
        isReplay: Boolean,
        userFinishedIt: Boolean,
        mode: LearnMode = LearnMode.DRAFT_FROM_RUN
    ): Eligibility {
        if (mode == LearnMode.LEARN_ON_DEMAND) {
            return Eligibility(true, "")
        }
        if (actionVerbs < MIN_ACTION_VERBS) {
            return Eligibility(
                false,
                "only $actionVerbs non-failed steps (need $MIN_ACTION_VERBS) — too small a run to learn a skill from"
            )
        }
        if (skippedHandover) {
            return Eligibility(false, "the run handed a step to the user — a skill must not be drafted from a handover")
        }
        if (isReplay) {
            return Eligibility(false, "the run is a replay/resume — a skill is drafted from a fresh run, not a replay")
        }
        if (userFinishedIt) {
            return Eligibility(false, "the user finished the task themselves — there is nothing for Jarvis to learn from it")
        }
        return Eligibility(true, "")
    }

    /**
     * Count a run's non-failed action verbs from its trajectory
     * ("Step N: ..." lines). A line counts when it is a step the
     * loop actually ran and its summary does not say it failed,
     * was blocked, or errored. Plan lines and questions are not
     * actions.
     */
    fun countActionVerbs(trajectory: List<String>): Int {
        var count = 0
        for (line in trajectory) {
            if (!line.startsWith("Step ")) continue
            val lower = line.lowercase()
            if (lower.contains("success=false") || lower.contains("failed") ||
                lower.contains("blocked") || lower.contains("error")
            ) continue
            count++
        }
        return count
    }

    /** True when the trajectory contains a hand-off to the user. */
    fun hasSkippedHandover(trajectory: List<String>): Boolean =
        trajectory.any { it.contains("HAND_TO_USER") }

    /**
     * The archive rule, exactly: 2 or more bad uses in the last 3
     * (fewer than 3 recorded uses still count — 2 bad of 2 is 2 bad).
     */
    fun shouldArchive(lastUses: List<Boolean>): Boolean =
        lastUses.takeLast(LAST_USES_KEPT).count { !it } >= BAD_OF_LAST_THREE_TO_ARCHIVE

    /**
     * One recorded use, from the current state + last uses + good
     * streak. TRIAL + 3 consecutive good uses → FORMAL. TRIAL + 2
     * bad of last 3 → ARCHIVED. FORMAL keeps its state (its uses
     * are still recorded — a formal skill is not auto-archived).
     * Returns (new state, new last uses, new good streak).
     */
    fun recordUse(
        state: State,
        lastUses: List<Boolean>,
        goodStreak: Int,
        ok: Boolean
    ): Triple<State, List<Boolean>, Int> {
        val uses = (lastUses + ok).takeLast(LAST_USES_KEPT)
        val streak = if (ok) goodStreak + 1 else 0
        val next = when (state) {
            State.ARCHIVED -> State.ARCHIVED
            State.FORMAL -> State.FORMAL
            State.TRIAL -> when {
                shouldArchive(uses) -> State.ARCHIVED
                streak >= GOOD_USES_TO_FORMAL -> State.FORMAL
                else -> State.TRIAL
            }
        }
        return Triple(next, uses, streak)
    }
}
