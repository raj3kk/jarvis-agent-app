package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.BrowserTaskRecord

/**
 * 1.36.7-PRO (vc 89) — Work tab policy (pure logic for the Work tab
 * + the planner RESUME action).
 *
 * Everything here is a pure function over [BrowserTaskRecord]s —
 * zero Android imports — so it unit-tests on a plain JVM, exactly
 * like TaskBudget / TaskRegistry. The UI (WorkScreen) renders what
 * these functions return; the engine (JarvisAgentEngine) calls
 * [resolveTaskRef] for the RESUME_TASK decision action and
 * [parseTaskInstruction] for the "[Kaam: ...]" instruction prefix.
 *
 * The DONE report ([buildReport]) is DERIVED from the record's own
 * fields — never invented, never a model call: what happened comes
 * from `lastResult` + the completed steps, what did NOT happen from
 * the steps past `stepIndex`. A record with no step info reports
 * honestly ("steps ka hisaab nahi hai") instead of guessing.
 */
object WorkTaskPolicy {

    /** Statuses shown in the ACTIVE section (unfinished, not discarded). */
    private val ACTIVE_STATUSES = setOf("RUNNING", "QUEUED", "PARKED")

    /** Statuses shown in the DONE section (incl. discarded). */
    // 1.36.16 (Audit 1 K3): CANCELLED is a finished status too —
    // runBrowserTask writes it when the user stops a task. Without
    // it, a cancelled record matches NEITHER filter in groupTasks
    // and vanishes from the Work tab entirely.
    private val DONE_STATUSES = setOf("DONE", "FAILED", "CANCELLED")

    /**
     * Split the records into (ACTIVE, DONE), each newest-first
     * (by updatedAtMs). ACTIVE = RUNNING / QUEUED / PARKED and not
     * discarded. DONE = DONE / FAILED (discarded included — a
     * discarded task is a finished task with a "chhod diya" remark).
     * Any other status (should not happen) lands in DONE so it is
     * visible instead of silently dropped.
     */
    fun groupTasks(
        records: List<BrowserTaskRecord>
    ): Pair<List<BrowserTaskRecord>, List<BrowserTaskRecord>> {
        val sorted = records.sortedByDescending { it.updatedAtMs }
        val active = sorted.filter { it.status in ACTIVE_STATUSES && !it.discarded }
        val done = sorted.filter { it.status in DONE_STATUSES || it.discarded }
        return active to done
    }

    /**
     * Resolve a task reference (task id or goal text) to one record.
     * Exact taskId wins first (a restart creates a second record
     * with the SAME goal, so an id must never match the older run).
     * Otherwise the NEWEST unfinished task whose goal contains the
     * reference (case-insensitive); failing that, the newest task
     * whose goal contains it. Blank reference → null. Never throws.
     */
    fun resolveTaskRef(
        ref: String,
        records: List<BrowserTaskRecord>
    ): BrowserTaskRecord? {
        val trimmed = ref.trim()
        if (trimmed.isBlank()) return null
        records.firstOrNull { it.taskId == trimmed }?.let { return it }
        val lower = trimmed.lowercase()
        val byGoal = records.filter { it.goal.lowercase().contains(lower) }
        if (byGoal.isEmpty()) return null
        // Newest first: a restarted goal's latest run is the target.
        val newestFirst = byGoal.sortedByDescending { it.updatedAtMs }
        return newestFirst.firstOrNull { it.status in ACTIVE_STATUSES && !it.discarded }
            ?: newestFirst.first()
    }

    /**
     * Parse the Work tab's instruction prefix: "[Kaam: <goal>]
     * <instruction>". Returns (goal, instruction), or null when the
     * text has no such prefix, an empty goal, or an empty
     * instruction. The match is case-insensitive on "[kaam:"; the
     * goal keeps its original case (it is matched case-insensitively
     * downstream by [resolveTaskRef]).
     */
    fun parseTaskInstruction(text: String): Pair<String, String>? {
        val trimmed = text.trim()
        if (!trimmed.startsWith("[Kaam:", ignoreCase = true)) return null
        val close = trimmed.indexOf(']')
        if (close < 0) return null
        val goal = trimmed.substring(7, close).trim()
        val instruction = trimmed.substring(close + 1).trim()
        if (goal.isBlank() || instruction.isBlank()) return null
        return goal to instruction
    }

    /** Steps completed so far (0 when the record carries no step info). */
    fun stepsDone(record: BrowserTaskRecord): Int {
        if (record.steps.isEmpty()) return 0
        return (record.stepIndex + 1).coerceIn(0, record.steps.size)
    }

    /** Steps not yet done (empty when the record carries no step list). */
    fun stepsRemaining(record: BrowserTaskRecord): List<String> {
        if (record.steps.isEmpty()) return emptyList()
        val from = (record.stepIndex + 1).coerceIn(0, record.steps.size)
        return record.steps.drop(from)
    }

    /** "2m 30s" / "45s" / "" (when either timestamp is missing). */
    fun formatDuration(record: BrowserTaskRecord): String {
        if (record.createdAtMs <= 0L || record.updatedAtMs <= 0L) return ""
        val ms = (record.updatedAtMs - record.createdAtMs).coerceAtLeast(0L)
        val secs = ms / 1000
        return if (secs < 60) "${secs}s" else "${secs / 60}m ${secs % 60}s"
    }

    /** One-line live status for an ACTIVE task (the card's status line). */
    fun statusLine(record: BrowserTaskRecord): String {
        return when (record.status) {
            "RUNNING" -> {
                val stepPart = if (record.steps.isNotEmpty()) {
                    " — step ${stepsDone(record) + 1}/${record.steps.size}"
                } else ""
                val urlPart = if (record.currentUrl.isNotBlank()) {
                    " — ${record.currentUrl.take(60)}"
                } else ""
                "Chal raha hai$stepPart$urlPart"
            }
            "QUEUED" -> "Queue me hai — slot khali hote hi shuru hoga."
            "PARKED" -> {
                val q = record.parkedTurnText?.takeIf { it.isNotBlank() }
                if (q != null) "Ruka hua — sawaal: $q" else "Ruka hua — aage ka step clear nahi, instruction do."
            }
            else -> record.displayStatus()
        }
    }

    /**
     * The DONE report / remarks (§1.2): what happened, what did NOT
     * happen, full information — derived only from the record.
     * - DONE: outcome + steps done/total + budget + duration +
     *   remaining steps (when any).
     * - FAILED: the reason (lastResult, or "beech me ruk gaya") +
     *   steps done/total + remaining steps.
     * - DONE-discarded: "Chhod diya gaya" + steps done/total.
     * A record with no step list says so ("steps ka hisaab nahi
     * hai") instead of inventing a count.
     */
    fun buildReport(record: BrowserTaskRecord): String {
        val done = stepsDone(record)
        val total = record.steps.size
        val stepPart = if (total > 0) "Steps: $done/$total." else "Steps ka hisaab nahi hai."
        val budgetPart = "Budget: ${record.llmCallsUsed} calls / ${record.workUnitsDone} units."
        val duration = formatDuration(record)
        val durationPart = if (duration.isNotEmpty()) " Time: $duration." else ""
        val remaining = stepsRemaining(record)
        val notDonePart = if (remaining.isNotEmpty()) {
            val shown = remaining.take(3).joinToString("; ") { it.take(60) }
            val more = if (remaining.size > 3) " (+${remaining.size - 3} aur)" else ""
            " Nahi hua: $shown$more."
        } else ""
        return when {
            record.discarded -> {
                "Chhod diya gaya. $stepPart $budgetPart$durationPart$notDonePart"
            }
            record.status == "DONE" -> {
                val what = record.lastResult.takeIf { it.isNotBlank() } ?: "Kaam pura hua."
                "Ho gaya. $what $stepPart $budgetPart$durationPart$notDonePart"
            }
            record.status == "FAILED" -> {
                val reason = record.lastResult.takeIf { it.isNotBlank() } ?: "Beech me ruk gaya."
                "Poora nahi hua. $reason $stepPart $budgetPart$durationPart$notDonePart"
            }
            // 1.36.16 (Audit 1 K3): a task the user stopped is
            // neither done nor failed — say so plainly.
            record.status == "CANCELLED" -> {
                "Rok diya gaya. $stepPart $budgetPart$durationPart$notDonePart"
            }
            else -> statusLine(record)
        }.replace("  ", " ").trim()
    }
}
