package com.jarvis.autonomous.agent

/**
 * R2.7 (1.17.0-PRO) — ToolRegistry: the Executor's tool table.
 *
 * Today the model does NOT pick tools (the planner emits step kinds
 * and the executor dispatches them). The registry is the single place
 * that names every tool the Executor can run, what it does, what args
 * it takes (schema = arg KEYS only, never values — values can be PII
 * and never go in a trajectory or a log), and which safety gate it
 * sits behind. AgentPlanExecutor.executeStep resolves through here
 * first: an unknown kind fails with the T-NO-HANDLER marker (the
 * self-extension detector keys on it) instead of silently doing
 * nothing.
 *
 * Trajectory (mini-swe shape): after every step, runPlan appends one
 * line to the plan's persisted trajectory ([PlanTrajectoryEntry] in
 * data/AgentPlanStore.kt) — tool name + outcome + verdict, no args,
 * no content. The LOOP path already carries the same shape in
 * runAutonomousLoop's previousActions (fed to the planner's next
 * decideNextStep call).
 */
object ToolRegistry {

    enum class GateLevel {
        /** No gate — read-only or harmless local work. */
        SAFE,
        /** Ask the user once (R1 no-step: PARK, never mid-task). */
        CONFIRM,
        /** One of the 5 hard gates: otp / login / payment / biometric /
         *  destructive_confirm. These stop the loop by design. */
        SENSITIVE
    }

    data class ArgSpec(
        val name: String,
        val type: String = "string",
        val required: Boolean = true,
        val formatHint: String = "",
    )

    data class ToolEntry(
        val name: String,
        val description: String,
        /** Arg KEYS only (schema), never values. */
        val args: List<String>,
        val gate: GateLevel,
        // 2.3.6 additive schema (purane entry bina tode)
        val category: String = "core",
        val argSpecs: List<ArgSpec> = emptyList()
    ) {
        fun effectiveArgSpecs(): List<ArgSpec> =
            if (argSpecs.isNotEmpty()) argSpecs
            else args.map { ArgSpec(it) }
    }

    private fun categoryOf(name: String): String = when {
        name.startsWith("GMAIL") || name.startsWith("MAIL") -> "mail"
        name.startsWith("FILE") || name.contains("DOC") -> "file"
        name.startsWith("SCHEDULE") || name.contains("REMIND") -> "schedule"
        name.contains("BROWSER") || name.contains("HTTP") -> "browser"
        name in setOf("BUILD", "GITHUB_PUSH", "SUPABASE_TABLES",
            "VERCEL_DEPLOY") -> "build"
        name.contains("SHELL") || name.contains("TERMINAL") -> "shell"
        else -> "core"
    }

    private val TOOLS = listOf(
        ToolEntry(
            name = "BUILD",
            description = "In-app code builder: project file likho / badlo, preview server chalao.",
            args = listOf("project", "path", "content"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "GITHUB_PUSH",
            description = "Hub-proxy se GitHub par push karo (phone par kabhi token nahi).",
            args = listOf("repo", "branch", "files", "message"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "SUPABASE_TABLES",
            description = "Supabase project me tables banao (user ka apna project).",
            args = listOf("project_ref", "tables"),
            gate = GateLevel.SENSITIVE
        ),
        ToolEntry(
            name = "VERCEL_DEPLOY",
            description = "Vercel par deploy karo (user ka apna project).",
            args = listOf("project", "branch"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "HTTP_CHECK",
            description = "Kisi URL ko kholo aur status/content check karo.",
            args = listOf("url", "expect"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "GMAIL_SEND",
            description = "Gmail se email bhejo (hub OAuth, phone par token nahi).",
            args = listOf("to", "subject", "body"),
            gate = GateLevel.SENSITIVE
        ),
        ToolEntry(
            name = "GMAIL_READ",
            description = "Gmail inbox padho (hub OAuth, read-only).",
            args = listOf("query", "limit"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "DRIVE_READ",
            description = "Google Drive se file padho (hub OAuth, read-only).",
            args = listOf("file_id", "name"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "BROWSER_JOB",
            description = "WebView browser job: page kholo, tap/type karo, data nikalo (R0 JobEngine).",
            args = listOf("url", "steps"),
            gate = GateLevel.CONFIRM
        ),
        // 1.26.0 (power features — spec §5.3): shell-first phone
        // automation. SHELL_TAP/SHELL_TYPE/SHELL_SCREENSHOT are
        // reversible gestures (SAFE, with the live-mode restriction
        // below); SHELL_APP/SHELL_SETTING change system state, so
        // they sit behind CONFIRM — and destructive SHELL_APP
        // actions (uninstall/clear/disable) are hard-gated in the
        // executor even when the step says needsGate=false.
        ToolEntry(
            name = "SHELL_TAP",
            description = "Screen par (x,y) tap karo (shell `input tap`; Accessibility fallback).",
            args = listOf("x", "y"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "SHELL_TYPE",
            description = "Text type karo (shell `input text`; Accessibility fallback).",
            args = listOf("text"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "SHELL_SCREENSHOT",
            description = "Screen ka screenshot lo (shell `screencap`; read-only).",
            args = listOf("path"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "SHELL_APP",
            description = "App manage karo: launch/install/enable/disable/uninstall/clear/force-stop.",
            args = listOf("action", "package", "apk_path"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "SHELL_SETTING",
            description = "Setting/toggle badlo: brightness, volume, night mode, power saver, DND, wifi, data, bluetooth, airplane.",
            args = listOf("setting", "value"),
            gate = GateLevel.CONFIRM
        ),
        // 1.30.0 (G1): the planner prompt used to hardcode only 6
        // tools while this registry held 14 — the new kinds below
        // close the remaining gaps so the planner can emit every
        // tool the Executor can run. Gate levels follow the same
        // rule as the entries above: reads are SAFE, state-changing
        // writes are CONFIRM, anything touching mail/money is
        // SENSITIVE (enforced in gateStep, not by needsGate).
        ToolEntry(
            name = "CALENDAR_LIST",
            description = "Calendar ke aane wale events dekho (hub OAuth, read-only).",
            args = listOf("max_results"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "CALENDAR_CREATE",
            description = "Calendar me event banao (summary, start/end RFC 3339, description).",
            args = listOf("summary", "start", "end", "description"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "DRIVE_UPLOAD",
            description = "Google Drive par file upload karo (name, mime_type, content_base64; max 1 MB).",
            args = listOf("name", "mime_type", "content_base64"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "NOTIFY",
            description = "User ko ek notification dikhao (title, text) — kaam poora hone ya rukne par.",
            args = listOf("title", "text"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "SCHEDULE_CREATE",
            description = "Kaam schedule karo: cron expression ya ek baar ka time (command, cron|when, label).",
            args = listOf("command", "cron", "when", "label"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "SCHEDULE_LIST",
            description = "Schedule kiye hue kaam ki list dekho (read-only).",
            args = listOf(),
            gate = GateLevel.SAFE
        ),
        // 1.36.16 (Audit 1 D2 + Audit 3 S3-4): the files-on-device
        // plan tools (cat-files-on-device) — the plan-tool half of
        // the FILE_* set (the planner-action half is in
        // DecisionSchema.ACTIONS). Gate levels follow the same rule
        // as the entries above: reads are SAFE, state-changing
        // writes/copies/moves are CONFIRM, deletes and APK installs
        // are SENSITIVE (deletes go to the trash with a 24 h undo,
        // never rm -rf; installs confirm the APK path first).
        ToolEntry(
            name = "FILE_LIST",
            description = "Device ki kisi directory ki listing dikhao (read-only).",
            args = listOf("path"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "FILE_READ",
            description = "Device ki kisi file ka content padho (read-only; max 1 MB).",
            args = listOf("path"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "FILE_WRITE",
            description = "Device par file likho (content pehle dikhao, path confirm karo).",
            args = listOf("path", "content"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "FILE_COPY",
            description = "Device par file copy karo (src se dst tak).",
            args = listOf("src", "dst"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "FILE_MOVE",
            description = "Device par file move/rename karo (src se dst tak).",
            args = listOf("src", "dst"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "FILE_DELETE",
            description = "Device ki file ko trash me daalo (24 ghante ka undo; rm -rf kabhi nahi).",
            args = listOf("path"),
            gate = GateLevel.SENSITIVE
        ),
        ToolEntry(
            name = "FILE_SEARCH",
            description = "Device par file name se dhoondho (dir ke andar, read-only).",
            args = listOf("dir", "query"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "FILE_INSTALL_APK",
            description = "Device par APK install karo (path pehle confirm karo).",
            args = listOf("path"),
            gate = GateLevel.SENSITIVE
        ),
        // 1.65.0 (Phone Control — OPU loop): the three new loop
        // actions as plan tools. HAND_TO_USER parks the run and
        // hands the phone back (login wall / captcha / OTP /
        // payment — SENSITIVE because it ends the run's autonomy
        // and needs the user's own step); DELEGATE hands a
        // bounded repetitive job to the fast-model sub-loop
        // (SAFE — the sub-loop runs the same gates as the main
        // loop and reports back); UPDATE_PLAN rewrites the plan
        // checklist (CONFIRM — it changes what the run does
        // next). HIDDEN_DISPLAY_RUN is the hidden-display
        // execution tool: run a task on the trusted virtual
        // display while the user keeps the main screen (CONFIRM
        // — it takes the one Phone Seat and drives another app
        // out of sight; the overlay STOP button ends it).
        ToolEntry(
            name = "HAND_TO_USER",
            description = "Run park karo aur phone user ko wapas do (login wall / captcha / OTP / payment — reason ke saath).",
            args = listOf("handReason"),
            gate = GateLevel.SENSITIVE
        ),
        ToolEntry(
            name = "DELEGATE",
            description = "Ek concrete repetitive kaam fast model ko do (bounded: 10 calls, 12 steps — report wapas aata hai).",
            args = listOf("delegateTask"),
            gate = GateLevel.SAFE
        ),
        ToolEntry(
            name = "UPDATE_PLAN",
            description = "Plan checklist dobara likho (goal badla ho to — ek item per line).",
            args = listOf("planText"),
            gate = GateLevel.CONFIRM
        ),
        ToolEntry(
            name = "HIDDEN_DISPLAY_RUN",
            description = "Kaam trusted virtual display par chalao (user main screen use karta rahe — Phone Seat 1).",
            args = listOf("goal", "app"),
            gate = GateLevel.CONFIRM
        )
    )

    fun resolve(kind: String): ToolEntry? = TOOLS.firstOrNull { it.name == kind }

    fun all(): List<ToolEntry> = TOOLS.map {
        it.copy(category = categoryOf(it.name),
            argSpecs = it.effectiveArgSpecs())
    }

    /**
     * F1 (1.28.0, audit 2026-11-30): pure gate decision for plan
     * execution, enforced by AgentPlanExecutor.gateStep. The
     * planner's needsGate flag alone never decides:
     * - SENSITIVE always asks — never bypassable by needsGate=false,
     *   and re-asks on a retry (alreadyAsked is ignored).
     * - CONFIRM asks unless already asked for this step (once per
     *   plan step — a fix retry must not re-ask).
     * - SAFE asks only when the planner flagged needsGate (and not
     *   already asked).
     */
    fun shouldAskForStep(gate: GateLevel, needsGate: Boolean, alreadyAsked: Boolean): Boolean =
        when (gate) {
            GateLevel.SENSITIVE -> true
            GateLevel.CONFIRM -> !alreadyAsked
            GateLevel.SAFE -> needsGate && !alreadyAsked
        }

    /** One line per tool, for planner prompts (descriptions only). */
    fun describeForPlanner(): String =
        all().joinToString("\n") { ToolSelectPolicy.describeIndex(it) }

    /** 2.3.6 deferred: index sab ka + detail chuni category ka. */
    fun describeForPlanner(goal: String): String {
        val tools = all()
        val detail = ToolSelectPolicy.detailTools(goal, tools)
        return buildString {
            append(tools.joinToString("\n") {
                ToolSelectPolicy.describeIndex(it) })
            append("\nDetail (chune tool):\n")
            append(detail.joinToString("\n") {
                ToolSelectPolicy.describeDetail(it) })
        }
    }
}
