package com.jarvis.autonomous.data

/**
 * P3.5 (1.31.0) — last-plan recall for the planner.
 *
 * AgentPlanStore.loadVersions (1.30.0 G15) keeps the last 3 versions
 * per goal, but until now nothing read them back into a plan: a
 * re-planned goal started from zero and could repeat the exact steps
 * that just failed. This object renders the most recent version for
 * a goal as a short prompt block (~600 chars) — goal, outcome, steps
 * done / failed, why it changed — so the next planNext call can see
 * what already happened.
 *
 * Pure: no Android, no I/O — the caller supplies the versions
 * (AgentPlanStore.loadVersions). NOT wired into planNext here — the
 * coordinator wires it during integration (see the integration note
 * at the bottom of this file). Unit-tested on the JVM harness.
 */
object PlanRecall {

    /** Hard cap for the rendered block (prompt budget). */
    const val MAX_BLOCK_CHARS = 600

    /** Goal matching: trimmed, case-insensitive equality. A version
     *  recorded under "  Flipify dealer dhundo  " matches the goal
     *  "flipify dealer dhundo". No fuzzy matching — a near-identical
     *  goal is a different goal, and guessing would inject the wrong
     *  plan's history into the prompt. */
    fun matchesGoal(storedGoal: String, goal: String): Boolean {
        val a = storedGoal.trim().lowercase()
        val b = goal.trim().lowercase()
        return a.isNotEmpty() && a == b
    }

    /**
     * Renders the most recent version for [goal] as a short prompt
     * block, or "" when no version matches (the planner prompt is
     * then unchanged — a first-time goal recalls nothing).
     *
     * Shape (one line per fact, plain words — the planner is an LLM
     * reading a prompt, not a parser):
     *   Pichla plan — "<goal>": <outcome>. Steps: <done> done,
     *   <failed> failed (of <n>). [Failed: <titles>.] Badla kyun:
     *   <reason>.
     * The steps line is omitted when the version carries no plan
     * (old versions may lack one); the reason line is omitted when
     * the version carries no reason. The whole block is capped at
     * MAX_BLOCK_CHARS at a word boundary.
     */
    fun recallBlockForGoal(
        goal: String,
        versions: List<AgentPlanStore.PlanVersion>
    ): String {
        if (goal.isBlank()) return ""
        val latest = versions
            .filter { matchesGoal(it.goal, goal) }
            .maxByOrNull { it.savedAtMs }
            ?: return ""
        val out = StringBuilder()
        out.append("Pichla plan — \"").append(goal.trim().take(120)).append("\": ")
        val outcome = latest.outcome.trim()
        out.append(if (outcome.isNotBlank()) outcome.take(120) else "outcome nahi likha")
        out.append(".")
        val plan = latest.plan
        if (plan != null) {
            val steps = plan.steps
            val done = steps.count { it.state == PlanState.DONE }
            val failed = steps.count { it.state == PlanState.FAILED }
            out.append(" Steps: ").append(done).append(" done, ")
                .append(failed).append(" failed (of ").append(steps.size).append(").")
            if (failed > 0) {
                val titles = steps.filter { it.state == PlanState.FAILED }
                    .mapNotNull { it.title.trim().takeIf { t -> t.isNotEmpty() } }
                    .take(2)
                if (titles.isNotEmpty()) {
                    out.append(" Failed: ").append(titles.joinToString("; ").take(160)).append(".")
                }
            }
        }
        val reason = latest.reason.trim()
        if (reason.isNotBlank()) {
            out.append(" Badla kyun: ").append(reason.take(200))
        }
        return truncateAtWord(out.toString(), MAX_BLOCK_CHARS)
    }

    private fun truncateAtWord(text: String, maxLength: Int): String {
        if (text.length <= maxLength) return text
        val cut = text.substring(0, maxLength)
        val lastSpace = cut.lastIndexOf(' ')
        if (lastSpace > maxLength / 2) {
            return cut.substring(0, lastSpace).trim() + "…"
        }
        return cut.trim() + "…"
    }
}
