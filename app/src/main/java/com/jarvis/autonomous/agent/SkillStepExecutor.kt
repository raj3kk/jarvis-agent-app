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
 *    - an unknown step action fails the skill honestly and
 *      triggers ONE learn attempt (the self-extension loop,
 *      1.36.18 U3 learn-or-fail) — never a silent success,
 *      never a crash, never skipped-quietly.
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

    /** Max manifest steps executed for one EXECUTE_SKILL turn.
     * 1.36.18 (Unrestricted U3): raised 5 → 20 to match
     * CapabilityClassifier.MAX_STEPS — a skill with more steps
     * than the cap is TRUNCATED and the truncation is reported
     * (see [stepsTruncated]), never silently dropped.
     * 1.36.19 (L5): beyond the cap the remaining steps are
     * persisted in the durable task journal by the engine and
     * continued as a resumable skill task — never silently
     * dropped, never a silent success. */
    const val MAX_SKILL_STEPS = 20

    /**
     * 1.36.18 (Unrestricted U10): deterministic per-skill step
     * overrides. The server catalog is the source of truth for
     * manifest steps, but a manifest that still says only
     * "follow-skill-instructions" for a skill whose work maps to
     * a REAL planner action wastes the executor: the engine runs
     * the override instead. The override is client-side and
     * deterministic — it never invents a step the planner
     * cannot run ([isKnownActionStep] still gates it).
     *
     * - cat-learn-skill → LEARN_SKILL (the 1.36.18 planner
     *   action): a LEARN_SKILL emitted for the skill runs the
     *   self-extension loop instead of arming a playbook.
     * - cat-weather-news → WEATHER_NEWS (1.36.18 P0, N1): the
     *   weather + headlines action — deterministic Open-Meteo
     *   fetch, never a playbook improvisation (the model has no
     *   HTTP tool, so a playbook-only weather skill could only
     *   hallucinate temperatures).
     * - cat-music-media → MEDIA_CONTROL (1.36.18 P0, N2): the
     *   existing media action — MediaSession first, Accessibility
     *   keys as fallback; PLAY:/SPOTIFY:/WHAT_IS_PLAYING ride
     *   the same action via the skillArgs → text handoff.
     * - cat-package-tracking → PACKAGE_TRACKING (1.49.0 P3,
     *   N11): the parcel action — deterministic SMS parsing,
     *   never a playbook improvisation (the model has no inbox
     *   tool, so a playbook-only tracking skill could only
     *   hallucinate a status).
     * - cat-podcasts-audiobooks → PODCAST_PLAY (1.49.0 P3,
     *   N12): the podcast action — MediaSession transport +
     *   media-search intent for play-by-name (the same path as
     *   N2's PLAY:, scoped to podcasts).
     *
     * Every other skill keeps its manifest steps. Skills whose
     * work maps to NO planner action (email, scheduling, cron,
     * documents, supabase, terminal — plan tools only, no
     * planner action exists) have no deterministic override:
     * they run via EXECUTE_SKILL's playbook as before. The
     * server-catalog follow-up (manifest steps should name the
     * real action server-side) is tracked in BUILD_NOTES.
     */
    val STEP_OVERRIDES: Map<String, List<String>> = mapOf(
        "cat-learn-skill" to listOf("LEARN_SKILL"),
        "cat-weather-news" to listOf("WEATHER_NEWS"),
        "cat-music-media" to listOf("MEDIA_CONTROL"),
        // 1.48.0 (P2, N8/N9/N10): the expense ledger, the CSV
        // analyser and the contacts skill run their dedicated
        // planner actions instead of arming a playbook (the model
        // has no SMS/CSV/contacts tool, so a playbook-only run
        // could only hallucinate totals, figures or numbers).
        "cat-expense-tracker" to listOf("EXPENSE_TRACKER"),
        "cat-data-analysis" to listOf("ANALYSE_DATA"),
        "cat-contacts-relationships" to listOf("CONTACTS"),
        "cat-package-tracking" to listOf("PACKAGE_TRACKING"),
        "cat-podcasts-audiobooks" to listOf("PODCAST_PLAY"),
        // Common-services top slice: the four roz-marra skills
        // run the deterministic COMMON_SERVICE pattern engine
        // instead of arming a playbook (the model has no
        // entity-validation / source-routing tool, so a
        // playbook-only run could only hallucinate a status).
        "cat-train-enquiry" to listOf("COMMON_SERVICE"),
        "cat-vehicle-details" to listOf("COMMON_SERVICE"),
        "cat-bills-recharge" to listOf("COMMON_SERVICE"),
        "cat-roz-marra-lookup" to listOf("COMMON_SERVICE"),
        // 1.78.0 (vc143 point 3, demand order): top prompt-only
        // skills whose work already maps to a REAL planner action
        // run it deterministically instead of arming a playbook.
        // Gates stay: engine checkExecutionGate + skill gate +
        // RiskGuard run before every step; money/OTP user-only.
        "cat-reminders" to listOf("SET_ALARM"),
        "cat-calls" to listOf("CALL"),
        "cat-whatsapp-messaging" to listOf("WHATSAPP_SEND"),
        "cat-health-connect" to listOf("HEALTH_READ"),
        "cat-upi-helper" to listOf("UPI_HELPER"),
        "cat-chat-export" to listOf("CHAT_EXPORT"),
        "cat-task-control" to listOf("RESUME_TASK"),
        "cat-notification-triage" to listOf("REPLY_NOTIFICATION"),
        "cat-trained-memory" to listOf("SAVE_MEMORY"),
        "cat-live-screen" to listOf("SHOW_SCREEN"),
        "cat-saved-routines" to listOf("ROUTINE"),
        "cat-navigation" to listOf("NAVIGATE_MAPS"),
        "cat-image-generation" to listOf("GENERATE_IMAGE"),
        "cat-translation" to listOf("TRANSLATE"),
        "cat-smart-home" to listOf("SMART_HOME"),
        "cat-cron-jobs" to listOf("AUTOMATION"),
        "cat-browser-clipboard" to listOf("COPY_CLIPBOARD"),
        "cat-browser-tabs" to listOf("TAB_LIST"),
        "cat-device-control" to listOf("OPEN_APP"),
        "cat-cafe-intake" to listOf("CAFE"),
        "cat-certificates-edistrict" to listOf("CAFE"),
        "cat-scholarship-apply" to listOf("CAFE"),
        // 1.94.0 Cafe 2 + common slice2.
        "cat-cafe-central" to listOf("CAFE"),
        "cat-booking-prepare" to listOf("COMMON_SERVICE"),
        // 1.95.0 (vc160): scraping deterministic SCRAPE engine.
        "cat-web-scraping" to listOf("SCRAPE"),
        // 1.97.0 slice3 shop/daily-money deterministic engine.
        "cat-shopping-compare" to listOf("COMMON_SERVICE"),
        "cat-daily-money" to listOf("COMMON_SERVICE")
    )

    /** The manifest steps for [skillId], or its deterministic
     * override when one exists (U10). */
    fun stepsForSkill(skillId: String, manifestSteps: List<String>): List<String> =
        STEP_OVERRIDES[skillId] ?: manifestSteps

    /** True when [steps] exceeds the cap (the run is truncated). */
    fun stepsTruncated(steps: List<String>): Boolean = steps.size > MAX_SKILL_STEPS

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

    /**
     * 1.36.19 (L5): the manifest steps this turn does NOT run —
     * the engine persists them in the durable task journal as a
     * resumable skill task (skillId + remaining steps + index),
     * so a long skill continues instead of being truncated.
     * Empty for every skill with ≤ [MAX_SKILL_STEPS] steps.
     */
    fun remainingSteps(steps: List<String>): List<String> = steps.drop(MAX_SKILL_STEPS)

    /** True when a step is the follow-instructions playbook step. */
    fun isFollowInstructionsStep(step: String): Boolean = step == FOLLOW_INSTRUCTIONS
}
