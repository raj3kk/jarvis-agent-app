package com.jarvis.autonomous.agent

/**
 * 1.34.0-PRO (vc 79) — TaskRegistry (design §1.3, G13 fix).
 *
 * Replaces the single `activeTaskJob` + queue-max-2 shape that made
 * multi-tasking impossible: one task at a time, a second EXECUTE
 * superseding the first (W1). The registry is `taskId -> TaskRecord`,
 * in-memory in the FGS (the durable mirror lives in `browser_tasks`,
 * see data/BrowserTabs.kt — the registry is the live view, the Store
 * section is the durable view).
 *
 * - Max concurrent running tasks = live background tabs + 1
 *   foreground job = [MAX_CONCURRENT] (2 background + 1
 *   user-watched). A 4th task does not supersede and does not die —
 *   it QUEUES durably with a named-position chat line.
 * - Supersede scope change: a new EXECUTE supersedes only a task
 *   of the SAME KIND on the SAME TAB (or an explicit cancel for
 *   that task). It never kills an unrelated background task.
 * - Dispatcher: when a tab frees or a task completes, the registry
 *   starts the next queued task (FIFO, except a user-marked
 *   priority task jumps the queue — `priority`, set by "pehle ye
 *   karo").
 * - Budgets stay per-task (F23 KEEP: 10 units / 20 calls default,
 *   hard 20 / 40, 15-min watchdog). Parallel tasks each get their
 *   own budget — three tasks do not share one budget, and a runaway
 *   task cannot eat the others' budget. The budget itself lives in
 *   [TaskBudget]; the record only carries its snapshot counters.
 * - Single-writer rule: one task owns one tab. Two tasks never
 *   share a tab.
 *
 * Pure Kotlin — zero Android imports — so this file unit-tests on
 * a plain JVM, exactly like TaskBudget. The engine owns the actual
 * coroutine Jobs (Map<taskId, Job>); the registry owns the
 * bookkeeping, never the Job objects.
 */
enum class BrowserTaskKind {
    SEARCH, BROWSER_JOB, LOOP,
    /** 1.36.8 (vc 90): the autonomous browser agent's sense→plan→act tasks. */
    BROWSER_AGENT
}

enum class BrowserTaskStatus {
    RUNNING, QUEUED, PARKED, DONE, FAILED
}

data class TaskRecord(
    val taskId: String,
    val goal: String,
    val kind: BrowserTaskKind,
    val status: BrowserTaskStatus,
    /** Owning tab id, or null when the task has no tab yet (queued). */
    val tabId: String?,
    /** User-marked priority ("pehle ye karo") — jumps the queue. */
    val priority: Boolean = false,
    /** Per-task budget snapshot counters (F23 KEEP). */
    val llmCallsUsed: Int = 0,
    val workUnitsDone: Int = 0,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L
)

sealed interface RegisterOutcome {
    /** A running slot was free — the task starts now. */
    data class Started(val record: TaskRecord) : RegisterOutcome

    /** All slots busy — the task queues at [position] (1-based). */
    data class Queued(val record: TaskRecord, val position: Int) : RegisterOutcome
}

class TaskRegistry(
    val maxConcurrent: Int = MAX_CONCURRENT
) {
    companion object {
        /** 2 background tabs + 1 user-watched foreground job (§1.3). */
        const val MAX_CONCURRENT = 3
    }

    private val tasks = LinkedHashMap<String, TaskRecord>()

    /** Register a task: starts now when a slot is free, else queues. */
    fun register(record: TaskRecord): RegisterOutcome {
        val now = record.copy(
            status = if (runningCount() < maxConcurrent) {
                BrowserTaskStatus.RUNNING
            } else {
                BrowserTaskStatus.QUEUED
            },
            updatedAtMs = System.currentTimeMillis()
        )
        tasks[now.taskId] = now
        return if (now.status == BrowserTaskStatus.RUNNING) {
            RegisterOutcome.Started(now)
        } else {
            RegisterOutcome.Queued(now, queuePosition(now.taskId))
        }
    }

    /** Mark a task DONE / FAILED / PARKED. Returns the updated record, or null. */
    fun finish(taskId: String, status: BrowserTaskStatus): TaskRecord? {
        val rec = tasks[taskId] ?: return null
        require(status == BrowserTaskStatus.DONE || status == BrowserTaskStatus.FAILED ||
            status == BrowserTaskStatus.PARKED) { "finish() takes a terminal/parked status, got $status" }
        val updated = rec.copy(status = status, updatedAtMs = System.currentTimeMillis())
        tasks[taskId] = updated
        return updated
    }

    /** Cancel one task by id (any status). True when it existed. */
    fun cancel(taskId: String): Boolean {
        val rec = tasks.remove(taskId) ?: return false
        // A cancelled RUNNING task frees its slot — the dispatcher
        // picks the next queued task (see nextQueued()).
        return rec != null
    }

    /**
     * Scoped supersede (§1.3): cancel only the RUNNING tasks of the
     * SAME KIND on the SAME TAB as the new task. Returns the
     * cancelled task ids (empty = nothing superseded). An unrelated
     * background task is never touched.
     */
    fun supersedeSameKindSameTab(kind: BrowserTaskKind, tabId: String?): List<String> {
        val victims = tasks.values.filter {
            it.status == BrowserTaskStatus.RUNNING && it.kind == kind && it.tabId == tabId
        }.map { it.taskId }
        victims.forEach { tasks.remove(it) }
        return victims
    }

    /** Number of RUNNING tasks right now. */
    fun runningCount(): Int = tasks.values.count { it.status == BrowserTaskStatus.RUNNING }

    /** True when a running slot is free. */
    fun hasFreeSlot(): Boolean = runningCount() < maxConcurrent

    /** The RUNNING tasks (for the per-task progress lines). */
    fun runningTasks(): List<TaskRecord> =
        tasks.values.filter { it.status == BrowserTaskStatus.RUNNING }

    /** 1-based queue position of a QUEUED task, or 0 when not queued. */
    fun queuePosition(taskId: String): Int {
        val queued = tasks.values.filter { it.status == BrowserTaskStatus.QUEUED }
        val idx = queued.indexOfFirst { it.taskId == taskId }
        return if (idx < 0) 0 else idx + 1
    }

    /**
     * Dispatcher (§1.3): the next queued task to start when a slot
     * frees — FIFO, except a priority task jumps the queue. Returns
     * null when nothing is queued. The caller marks it RUNNING via
     * [promoteToRunning].
     */
    fun nextQueued(): TaskRecord? {
        val queued = tasks.values.filter { it.status == BrowserTaskStatus.QUEUED }
        if (queued.isEmpty()) return null
        return queued.firstOrNull { it.priority } ?: queued.first()
    }

    /** Promote a QUEUED task to RUNNING (dispatcher start). Null when not queued. */
    fun promoteToRunning(taskId: String): TaskRecord? {
        val rec = tasks[taskId] ?: return null
        if (rec.status != BrowserTaskStatus.QUEUED) return null
        if (runningCount() >= maxConcurrent) return null
        val updated = rec.copy(status = BrowserTaskStatus.RUNNING, updatedAtMs = System.currentTimeMillis())
        tasks[taskId] = updated
        return updated
    }

    /** One record by id, or null. */
    fun get(taskId: String): TaskRecord? = tasks[taskId]

    /** All records, insertion order (for the durable mirror + diagnostics). */
    fun snapshot(): List<TaskRecord> = tasks.values.toList()

    /** The named-position queue line (§1.3): "2 kaam chal rahe hain, 'X' queue me hai — pehla khatm hote hi shuru hoga". */
    fun queueLine(record: TaskRecord): String {
        val running = runningCount()
        val pos = queuePosition(record.taskId)
        return "$running kaam chal rahe hain, '${record.goal.take(60)}' queue me hai" +
            (if (pos > 1) " (position $pos)" else "") +
            " — pehla khatm hote hi shuru hoga."
    }
}
