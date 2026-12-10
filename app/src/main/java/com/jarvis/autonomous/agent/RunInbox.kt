package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — RunInbox-lite (§4.1).
 *
 * One inbox for the runs a user steers, parks, cancels, or is
 * asked about. A steer parks the running run and queues the new
 * one (park+queue, never silently dropped); a run waiting on the
 * user can be answered (confirm/answer) or handed back; any run
 * can be cancelled per-run. The inbox is the record — the loop
 * journal still owns resume; the inbox tells the user (and the
 * model) what is parked, waiting, or cancelled, and why.
 *
 * Pure Kotlin — no Android imports. Persistence is
 * `data/RunInboxStore.kt` (a JarvisStore section).
 */
object RunInbox {

    enum class RunState { RUNNING, WAITING_USER, PAUSED, DONE, FAILED, CANCELLED }

    data class RunRecord(
        val id: String,
        val goal: String,
        val origin: String,
        val state: RunState,
        val createdAtMs: Long,
        val updatedAtMs: Long,
        val answer: String? = null,
        val reason: String? = null
    )

    data class Inbox(val runs: List<RunRecord> = emptyList()) {
        fun active(): RunRecord? = runs.firstOrNull { it.state == RunState.RUNNING }
        fun pending(): List<RunRecord> =
            runs.filter { it.state == RunState.WAITING_USER || it.state == RunState.PAUSED }
        fun find(id: String): RunRecord? = runs.firstOrNull { it.id == id }
        fun findByGoal(goal: String): RunRecord? = runs.firstOrNull { it.goal == goal }
    }

    /** Stable id for a run (String.hashCode is specified — the id survives a restart). */
    fun runId(goal: String, nowMs: Long): String = "run-$nowMs-${goal.hashCode()}"

    /** Enqueue a run (RUNNING). An already-RUNNING run is parked first (steer = park+queue). */
    fun enqueue(inbox: Inbox, goal: String, origin: String, nowMs: Long): Pair<Inbox, RunRecord> {
        val parked = inbox.runs.map {
            if (it.state == RunState.RUNNING) it.copy(state = RunState.PAUSED, updatedAtMs = nowMs, reason = "steered: '$goal'")
            else it
        }
        val record = RunRecord(
            id = runId(goal, nowMs), goal = goal, origin = origin,
            state = RunState.RUNNING, createdAtMs = nowMs, updatedAtMs = nowMs
        )
        return Inbox(parked + record) to record
    }

    /** Park the running run and queue the new goal (the steer operation). */
    fun steer(inbox: Inbox, newGoal: String, origin: String, nowMs: Long): Pair<Inbox, RunRecord> =
        enqueue(inbox, newGoal, origin, nowMs)

    /** Cancel one run (only a live run can be cancelled — terminal states stay as they are). */
    fun cancel(inbox: Inbox, runId: String, nowMs: Long): Inbox {
        val runs = inbox.runs.map {
            if (it.id == runId && it.state in setOf(RunState.RUNNING, RunState.WAITING_USER, RunState.PAUSED)) {
                it.copy(state = RunState.CANCELLED, updatedAtMs = nowMs, reason = "cancelled by user")
            } else it
        }
        return Inbox(runs)
    }

    /** Answer a run that is waiting on the user — it goes back to RUNNING with the answer attached. */
    fun confirm(inbox: Inbox, runId: String, answer: String, nowMs: Long): Pair<Inbox, RunRecord?> {
        var answered: RunRecord? = null
        val runs = inbox.runs.map {
            if (it.id == runId && it.state == RunState.WAITING_USER) {
                answered = it.copy(state = RunState.RUNNING, updatedAtMs = nowMs, answer = answer)
                answered!!
            } else it
        }
        return Inbox(runs) to answered
    }

    /** The user answers with free text (same as confirm — the answer rides the resumed run). */
    fun answer(inbox: Inbox, runId: String, text: String, nowMs: Long): Pair<Inbox, RunRecord?> =
        confirm(inbox, runId, text, nowMs)

    /** Hand a run back to the user (WAITING_USER) with the reason — the loop parks, it does not drop. */
    fun handback(inbox: Inbox, runId: String, reason: String, nowMs: Long): Inbox {
        val runs = inbox.runs.map {
            if (it.id == runId && it.state == RunState.RUNNING) {
                it.copy(state = RunState.WAITING_USER, updatedAtMs = nowMs, reason = reason)
            } else it
        }
        return Inbox(runs)
    }

    /** Mark a run terminal (DONE / FAILED) by id — a no-op for an unknown id. */
    fun markTerminal(inbox: Inbox, runId: String, done: Boolean, nowMs: Long): Inbox {
        val runs = inbox.runs.map {
            if (it.id == runId && it.state in setOf(RunState.RUNNING, RunState.WAITING_USER, RunState.PAUSED)) {
                it.copy(state = if (done) RunState.DONE else RunState.FAILED, updatedAtMs = nowMs)
            } else it
        }
        return Inbox(runs)
    }

    /** Plain-words line for the Work tab / chat ("2 kaam ruke hue hain…"). */
    fun pendingLine(inbox: Inbox): String {
        val pending = inbox.pending()
        if (pending.isEmpty()) return ""
        return pending.joinToString("; ") { record ->
            val what = if (record.state == RunState.WAITING_USER) "jawab chahiye" else "ruka hua"
            "'${record.goal.take(60)}' — $what"
        }
    }
}
