package com.jarvis.autonomous.agent

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (c, half 2): parallel
 * background tabs for independent sub-tasks.
 *
 * The model splits one goal into independent sub-tasks (the
 * `fan_out` agent step) and the driver runs each in its OWN
 * background tab, concurrently, then merges the results into ONE
 * synthesis round. The win is wall time on multi-site work
 * ("compare X on A and B") — the tabs already run concurrently
 * at the browse level (1.34.0 per-tab mutexes); this is the
 * agent-level fan-out on top of them.
 *
 * Hard bounds (the concurrency is real, so the caps are too):
 * - [MAX_FANOUT_TASKS] = 3 sub-tasks. Sub-tasks run as children
 *   of the PARENT task (direct `runAutonomousBrowserTaskInner`
 *   calls — no separate TaskRegistry slot each, so the registry's
 *   3-slot dispatcher does NOT queue them); the cap is enforced
 *   here by [validate], by the 5 background-tab limit, and by
 *   the shared parent deadline. A 4th would only add LLM calls
 *   and tabs for no synthesis gain.
 * - [MAX_PER_HOST] = 2 tabs per host: tabs on one host share the
 *   login session, and a third parallel tab on the same site adds
 *   rate-limit risk for no synthesis gain.
 * - ONE fan_out per parent task (no nested fan-out — a sub-task
 *   that emits fan_out is treated as a failed step, never fanned
 *   again). Sub-tasks share the parent's deadline (the driver
 *   passes it down) and never speak, post to chat, or park a
 *   pending need of their own — the parent merges and speaks once.
 * - URLs must be distinct (a duplicate is the same sub-task twice).
 */
object BrowserParallelPolicy {

    /** Max sub-tasks in one fan_out. */
    const val MAX_FANOUT_TASKS = 3

    /** Max sub-tasks on one host. */
    const val MAX_PER_HOST = 2

    /** One fan-out sub-task: its own goal + its own start URL. */
    data class FanOutTask(val goal: String, val url: String)

    /** Host of a URL ("" when unparseable — never throws). */
    fun hostOf(url: String): String = runCatching {
        val host = url.substringAfter("://", url).substringBefore("/").substringBefore("?").substringBefore(":")
            .trim().lowercase()
        if (host.isBlank() || host.any { it.isWhitespace() }) "" else host
    }.getOrDefault("")

    /**
     * Validate a fan_out task list (already JSON-parsed by the
     * caller): 2..[MAX_FANOUT_TASKS] tasks, each with a non-blank
     * goal + http(s) URL, distinct URLs, ≤ [MAX_PER_HOST] per host.
     * Null on ANY defect (fail-closed — the driver treats null as
     * a malformed step).
     */
    fun validate(tasks: List<FanOutTask>): List<FanOutTask>? {
        if (tasks.size < 2 || tasks.size > MAX_FANOUT_TASKS) return null
        if (tasks.any { it.goal.isBlank() || it.url.isBlank() }) return null
        if (tasks.any { !it.url.startsWith("http://") && !it.url.startsWith("https://") }) return null
        val urls = tasks.map { it.url.trim() }
        if (urls.distinct().size != urls.size) return null
        val perHost = HashMap<String, Int>()
        for (task in tasks) {
            val host = hostOf(task.url)
            if (host.isBlank()) return null
            val n = (perHost[host] ?: 0) + 1
            if (n > MAX_PER_HOST) return null
            perHost[host] = n
        }
        return tasks
    }

    /**
     * Merge finished sub-task results into the synthesis text the
     * next sense round sees: one numbered line per sub-task (done
     * or failed, with its result), so the model can emit `done`
     * with the combined answer. No URLs in the merged lines —
     * results are spoken text, never mechanics.
     */
    /**
     * 2.3.4 L3: ek sub-task ka tab band/cancel ho to uska sach
     * fail result — baki sub-task zinda rahenge (supervisor
     * isolation driver me). Parent STOP (poora fan-out cancel)
     * isse alag hai, wo sab rokega.
     */
    fun cancelledLine(task: FanOutTask): String =
        "Ye sub-task beech me ruk gaya bhai (${task.goal.take(60)}) — " +
            "baki parallel sub-task chal rahe hain."

    fun mergeResults(results: List<Pair<FanOutTask, Pair<Boolean, String>>>): String {
        val sb = StringBuilder()
        sb.appendLine("Parallel sub-tasks (${results.size}) — inhe milakar jawab do:")
        for ((i, entry) in results.withIndex()) {
            val (task, outcome) = entry
            val (done, line) = outcome
            sb.appendLine("${i + 1}. [${task.goal.take(80)}] ${if (done) "ho gaya" else "nahi hua"}: ${line.take(300)}")
        }
        return sb.toString()
    }
}
