package com.jarvis.autonomous.agent

/**
 * 1.36.16-PRO (vc 98) — the generic skill-step executor (Audit 1
 * D1 / Audit 3 S3-2). Pure Kotlin — zero Android imports — so it
 * unit-tests on a plain JVM, exactly like SkillAttribution.
 *
 * THE GAP: a skill's manifest steps (e.g. cat-task-control's
 * `[{"action":"follow-skill-instructions"}]`) had NO executor —
 * `follow-skill-instructions` appeared only in a comment
 * (SkillsClient.kt:78) and the grep for
 * `executeSkill|runSkill|invokeSkill|SkillExecutor` at tip 48fc2bc0
 * was 0 hits. The ONLY invocation path was prompt injection, so
 * Audit 3 re-counted 32 of 50 skills with no dedicated execution
 * path (the 1.36.14 audit's "24" understates it — §2c of
 * AUDIT3_SKILLS_2026-12-09.md).
 *
 * THE EXECUTOR (two halves — this file is the pure half, the engine
 * is the execution half in JarvisAgentEngine.executeSkillSteps):
 *  - A skill runs via the new `EXECUTE_SKILL` planner action
 *    (DecisionSchema.ACTIONS) with `skillId` (+ optional
 *    `skillArgs` text). The engine resolves the installed skill,
 *    enforces its gate (confirm/approval asks first), then runs
 *    its manifest steps, capped at [MAX_SKILL_STEPS]:
 *    - a step naming a KNOWN planner action ([isKnownActionStep])
 *      runs through the engine's action dispatch (a synthetic
 *      AgentDecision) — e.g. a "RESUME_TASK" step really resumes;
 *    - [FOLLOW_INSTRUCTIONS] arms the skill's instruction
 *      playbook for the loop (the engine records the active
 *      skill; the next decision round carries its instructions
 *      as the goal context and the progress line shows
 *      "Skill: <name>") — the loop does the work under the
 *      playbook, bounded by its own TaskBudget;
 *    - an unknown step action is reported honestly ("step '<x>'
 *      ka executor nahi hai") and skipped — never a silent
 *      success, never a crash.
 *  - [executionAction] is the F4 routing answer for a skill:
 *    its dedicated action when one exists (SkillAttribution),
 *    else EXECUTE_SKILL when it can run at all, else null
 *    (prompt-only by design — the skill has no steps and no
 *    instructions to run). SkillsClient.promptLineForSkill uses
 *    it, so every executable skill gets a named action in the
 *    planner prompt.
 *
 * SAFETY: EXECUTE_SKILL itself is never a runnable step (a skill
 * whose steps name it would recurse forever — [isKnownActionStep]
 * excludes it). Destructive/file steps keep their own gates
 * (FILE_DELETE / FILE_INSTALL_APK are SENSITIVE in the decision
 * gate and the plan registry). The executor never invents a skill:
 * an unknown skillId fails honestly ("Skill install nahi hai").
 */
object SkillStepExecutor {

    /** Max manifest steps executed for one EXECUTE_SKILL turn. */
    const val MAX_SKILL_STEPS = 5

    /** The step action that means "run the skill's instruction playbook". */
    const val FOLLOW_INSTRUCTIONS = "follow-skill-instructions"

    /**
     * True when a manifest step names a planner action the engine
     * can run directly. EXECUTE_SKILL is excluded on purpose — a
     * skill whose steps name it would recurse forever.
     */
    fun isKnownActionStep(step: String): Boolean =
        step in DecisionSchema.ACTIONS && step != "EXECUTE_SKILL"

    /**
     * True when the skill can run at all: it has manifest steps,
     * or an instruction playbook to follow. A skill with neither
     * is prompt-only by design (nothing executable).
     */
    fun canExecute(steps: List<String>, instructions: String): Boolean =
        steps.isNotEmpty() || instructions.isNotBlank()

    /**
     * The planner action that runs this skill: its dedicated
     * action when one exists, else EXECUTE_SKILL when it can run,
     * else null (prompt-only — no steps, no instructions).
     */
    fun executionAction(skillId: String, steps: List<String>, instructions: String): String? {
        SkillAttribution.actionForSkill(skillId)?.let { return it }
        return if (canExecute(steps, instructions)) "EXECUTE_SKILL" else null
    }

    /** The executable steps for one run, capped at [MAX_SKILL_STEPS]. */
    fun stepsToRun(steps: List<String>): List<String> = steps.take(MAX_SKILL_STEPS)

    /** True when a step is the follow-instructions playbook step. */
    fun isFollowInstructionsStep(step: String): Boolean = step == FOLLOW_INSTRUCTIONS
}
