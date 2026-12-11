package com.jarvis.autonomous.agent

import org.json.JSONObject

/**
 * R1 (1.16.0-PRO) — N3 budget carve-out (REDESIGN_PLAN.md §9.3).
 *
 * The loop runs until DONE (verified) or the task budget is exhausted
 * or the watchdog fires — it NEVER stops after N steps. The old
 * step-count stop (`maxAutonomousSteps`, "Step N/M") is gone; budgets
 * below replace it.
 *
 * 1.30.0 (F23 — CEO decision 2026-12-05): defaults KEEP —
 * 10 units / 20 LLM calls per task. Conservative by design; raise
 * only if the user hits the limit in practice. The numbers below
 * are the confirmed defaults.
 * Do NOT silently keep any 5-call stop: the hub's 5-calls/turn cap
 * does NOT apply to the phone path — the phone calls Gemini/Groq
 * DIRECTLY via LlmClient (BYOK; LlmClient.kt documents there is NO
 * app→hub LLM call path, the hub /api/llm/route needs
 * x-internal-secret which the phone never has). The phone budget is
 * its own, per task, counted here.
 *
 * Pure Kotlin — ZERO Android imports — so this file unit-tests on a
 * plain JVM, exactly like the te/1 protocol files.
 */
object TaskBudgetDefaults {
    /** Work units per task (default). A plan has at most 8 items
     *  (planner cap, LlmClient.parsePlanJson), so 10 covers any
     *  single plan plus build-loop retries. */
    const val WORK_UNITS_DEFAULT = 10
    /** Work units per task (hard — never exceeded). */
    const val WORK_UNITS_HARD = 20
    /** Fix attempts per work unit (CFD loop, §9.2) — then PARK +
     *  escalate, never a third blind retry. Matches the old
     *  FIX_MAX_ATTEMPTS = 2. */
    const val FIX_ATTEMPTS_PER_UNIT = 2
    /** Watchdog: a task that runs longer than this stops (the
     *  15-min te/1 DEFAULT_TIMEOUT_MS, kept). */
    const val WATCHDOG_MINUTES = 15
    /** LLM calls per task (default). A 10-unit task needs ~10–20
     *  calls; the old hub 5-calls/turn cap would kill it. */
    const val LLM_CALLS_DEFAULT = 20
    /** LLM calls per task (hard — never exceeded). */
    const val LLM_CALLS_HARD = 40
    /** 1.65.0 (OPU loop — DelegateSubLoop): max LLM calls a
     *  delegated sub-loop may draw from the parent task's
     *  budget. Drawn FROM the parent's 20/40, never extra — a
     *  delegation never grows the task's total budget. */
    const val DELEGATE_MAX_CALLS = 10
    /** 1.65.0 (OPU loop — §3.6 speculation): max times the
     *  loop may cancel + resend a decide call on a changed
     *  screen in one step (ScreenSettle.MAX_SPECULATION_RESTARTS
     *  is the same number — one source, kept in sync here). */
    const val SPECULATION_MAX_RESTARTS = 2
}

/** Persisted budget snapshot — lives in agent_plan.json (§9.3:
 *  "Record budget state in the persisted plan"). 1.30.0 (W5):
 *  execution counters ride in the same snapshot so a resumed plan
 *  keeps counting instead of restarting from zero. */
data class TaskBudgetState(
    val startedAtMs: Long,
    val llmCallsUsed: Int,
    val workUnitsDone: Int,
    val fixAttempts: Map<String, Int>,
    val stepsExecuted: Int = 0,
    val stepsSkipped: Int = 0,
    val stepsFailed: Int = 0,
    val filesWritten: Int = 0,
    val shellCalls: Int = 0,
    val networkCalls: Int = 0,
    // 1.31.0 (P4.3): per-task LLM ATTEMPT count (planNext
    // re-plan iterations, not model calls — see noteLlmAttempt).
    // 0 for plans persisted before 1.31.0 (optInt default).
    val llmAttemptsUsed: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("startedAtMs", startedAtMs)
        put("llmCallsUsed", llmCallsUsed)
        put("workUnitsDone", workUnitsDone)
        put("fixAttempts", JSONObject(fixAttempts))
        put("stepsExecuted", stepsExecuted)
        put("stepsSkipped", stepsSkipped)
        put("stepsFailed", stepsFailed)
        put("filesWritten", filesWritten)
        put("shellCalls", shellCalls)
        put("networkCalls", networkCalls)
        put("llmAttemptsUsed", llmAttemptsUsed)
    }

    companion object {
        fun fromJson(obj: JSONObject?): TaskBudgetState? {
            if (obj == null) return null
            return try {
                val fixes = mutableMapOf<String, Int>()
                val fixObj = obj.optJSONObject("fixAttempts")
                if (fixObj != null) {
                    val keys = fixObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        fixes[k] = fixObj.optInt(k, 0)
                    }
                }
                TaskBudgetState(
                    startedAtMs = obj.optLong("startedAtMs", 0L),
                    llmCallsUsed = obj.optInt("llmCallsUsed", 0),
                    workUnitsDone = obj.optInt("workUnitsDone", 0),
                    fixAttempts = fixes,
                    stepsExecuted = obj.optInt("stepsExecuted", 0),
                    stepsSkipped = obj.optInt("stepsSkipped", 0),
                    stepsFailed = obj.optInt("stepsFailed", 0),
                    filesWritten = obj.optInt("filesWritten", 0),
                    shellCalls = obj.optInt("shellCalls", 0),
                    networkCalls = obj.optInt("networkCalls", 0),
                    llmAttemptsUsed = obj.optInt("llmAttemptsUsed", 0)
                ).takeIf { it.startedAtMs > 0 }
            } catch (e: Exception) {
                null
            }
        }
    }
}

/** Per-task budget for one Executor run (plan or loop). */
class TaskBudget(
    val workUnitsDefault: Int = TaskBudgetDefaults.WORK_UNITS_DEFAULT,
    val workUnitsHard: Int = TaskBudgetDefaults.WORK_UNITS_HARD,
    val fixAttemptsPerUnit: Int = TaskBudgetDefaults.FIX_ATTEMPTS_PER_UNIT,
    watchdogMinutes: Int = TaskBudgetDefaults.WATCHDOG_MINUTES,
    val llmCallsDefault: Int = TaskBudgetDefaults.LLM_CALLS_DEFAULT,
    llmCallsHard: Int = TaskBudgetDefaults.LLM_CALLS_HARD,
    startedAtMs: Long = System.currentTimeMillis()
) {
    // 1.75.0 (VOICE_FIX L3): mutable — progress extends them.
    var watchdogMinutes: Int = watchdogMinutes
        private set
    var llmCallsHard: Int = llmCallsHard
        private set
    var startedAtMs: Long = startedAtMs
        private set
    var progressExtensions: Int = 0
        private set
    private var lastProgressMark: Int = 0
    var llmCallsUsed: Int = 0
        private set
    // 1.31.0 (P4.3): LLM ATTEMPTS per task — the number of
    // planner/loop retry-chain iterations, NOT model calls. One
    // planNext call is 1 attempt in the common case (first
    // candidate succeeds) and up to 2 on a parse error (+1 on a
    // transient 429); a decideNextStep turn is 1 attempt. The
    // attempt count is the honest metering the old worst-case
    // charge (12 calls per planNext) was papering over: attempts
    // are what the retry chain actually spends, calls are what
    // the hard budget caps. Diagnostic only — attempts never
    // stop a task by themselves.
    var llmAttemptsUsed: Int = 0
        private set
    var workUnitsDone: Int = 0
        private set
    private val fixAttempts = mutableMapOf<String, Int>()

    // 1.30.0 (W5): execution counters — the executor records what
    // actually ran, so a plan can be audited after the fact and a
    // resumed plan keeps counting. Counters are diagnostic only:
    // they never stop a task by themselves (the LLM/work-unit
    // budgets above are the only stops).
    var stepsExecuted: Int = 0
        private set
    var stepsSkipped: Int = 0
        private set
    var stepsFailed: Int = 0
        private set
    var filesWritten: Int = 0
        private set
    var shellCalls: Int = 0
        private set
    var networkCalls: Int = 0
        private set

    fun noteStepExecuted() { stepsExecuted++ }
    fun noteStepSkipped() { stepsSkipped++ }
    fun noteStepFailed() { stepsFailed++ }
    fun noteFileWritten() { filesWritten++ }
    fun noteShellCall() { shellCalls++ }
    fun noteNetworkCall() { networkCalls++ }

    /**
     * 1.75.0 (VOICE_FIX L3): extend while VERIFIED progress
     * accrues — [progressMark] (trajectory size / units done)
     * must have grown since the last extension. Caps become
     * runaway guards: max 8 extensions, each +15 min watchdog
     * (clock restarts) and +20 LLM calls.
     */
    fun extendForProgress(progressMark: Int): Boolean {
        if (progressExtensions >= 8) return false
        if (progressMark <= lastProgressMark) return false
        lastProgressMark = progressMark
        progressExtensions++
        startedAtMs = System.currentTimeMillis()
        llmCallsHard += 20
        return true
    }

    /** True when the 15-min watchdog has fired. */
    fun watchdogExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        nowMs - startedAtMs >= watchdogMinutes * 60_000L

    /** Record one LLM call. Returns false when the HARD LLM budget
     *  is exhausted — the caller must stop the task, never make
     *  another call. */
    fun noteLlmCall(): Boolean {
        if (llmCallsUsed >= llmCallsHard) return false
        llmCallsUsed++
        return true
    }

    /** Record one LLM attempt (one retry-chain iteration — a
     *  planNext re-plan, or one decideNextStep turn). Always
     *  succeeds: attempts are metered, never capped (the call
     *  budget above is the only stop). */
    fun noteLlmAttempt() {
        llmAttemptsUsed++
    }

    /** True when the DEFAULT LLM budget is reached (soft warning —
     *  the task may continue to the hard cap). */
    fun llmDefaultReached(): Boolean = llmCallsUsed >= llmCallsDefault

    /** Record one finished work unit. Returns false when the HARD
     *  work-unit budget is exhausted. */
    fun noteWorkUnitDone(): Boolean {
        if (workUnitsDone >= workUnitsHard) return false
        workUnitsDone++
        return true
    }

    /** Record one fix attempt for a unit. Returns false when that
     *  unit already used its fix attempts — the caller must PARK +
     *  escalate, never retry again. */
    fun noteFixAttempt(unitId: String): Boolean {
        val used = (fixAttempts[unitId] ?: 0) + 1
        fixAttempts[unitId] = used
        return used <= fixAttemptsPerUnit
    }

    fun fixAttemptsUsed(unitId: String): Int = fixAttempts[unitId] ?: 0

    /** 1.30.0 (W5): a user re-engagement restarts the fix budget
     *  for one unit — the executor calls this when the user
     *  explicitly answers a parked question ("dobara try karo").
     *  Extension attempts are tracked separately (the executor's
     *  extendedAfterExtension set), so this never re-opens an
     *  extension. */
    fun resetFixAttempts(unitId: String) { fixAttempts.remove(unitId) }

    /** One line for the LLM prompt so the model knows the remaining
     *  budget — it must never be told a step count exists. */
    fun summaryForPrompt(nowMs: Long = System.currentTimeMillis()): String =
        "LLM calls used $llmCallsUsed of $llmCallsHard; " +
            "work units done $workUnitsDone of $workUnitsHard; " +
            "watchdog ${(nowMs - startedAtMs) / 60_000L} of $watchdogMinutes min used"

    /** One line for diagnostics / chat: what the task actually did.
     *  1.31.0 (P4.3): the llm calls/attempts part rides along ONLY
     *  when there is LLM activity to report — a fresh budget's line
     *  stays exactly as before (existing tests pin the string). */
    fun countersLine(): String {
        val base = "steps ok=$stepsExecuted skipped=$stepsSkipped failed=$stepsFailed; " +
            "files=$filesWritten shell=$shellCalls net=$networkCalls"
        return if (llmCallsUsed == 0 && llmAttemptsUsed == 0) base
        else "$base; llm calls=$llmCallsUsed attempts=$llmAttemptsUsed"
    }

    fun snapshot(): TaskBudgetState = TaskBudgetState(
        startedAtMs = startedAtMs,
        llmCallsUsed = llmCallsUsed,
        workUnitsDone = workUnitsDone,
        fixAttempts = fixAttempts.toMap(),
        stepsExecuted = stepsExecuted,
        stepsSkipped = stepsSkipped,
        stepsFailed = stepsFailed,
        filesWritten = filesWritten,
        shellCalls = shellCalls,
        networkCalls = networkCalls,
        llmAttemptsUsed = llmAttemptsUsed
    )

    companion object {
        /** Restore from a persisted plan (resume path) — counters
         *  continue. 1.28.5 (NS-2): [deadIntervalMs] extends the
         *  deadline by the time Jarvis was dead (now - updatedAtMs
         *  at resume); 0 keeps the original deadline. Without the
         *  extension a kill at minute 5 + revive at minute 15+
         *  left ~0 min and the resumed plan instantly failed
         *  "15 minute ho gaye" without doing any further work. */
        fun restore(state: TaskBudgetState, deadIntervalMs: Long = 0L): TaskBudget {
            val budget = TaskBudget(startedAtMs = state.startedAtMs + deadIntervalMs.coerceAtLeast(0L))
            budget.llmCallsUsed = state.llmCallsUsed
            budget.workUnitsDone = state.workUnitsDone
            budget.fixAttempts.putAll(state.fixAttempts)
            budget.stepsExecuted = state.stepsExecuted
            budget.stepsSkipped = state.stepsSkipped
            budget.stepsFailed = state.stepsFailed
            budget.filesWritten = state.filesWritten
            budget.shellCalls = state.shellCalls
            budget.networkCalls = state.networkCalls
            budget.llmAttemptsUsed = state.llmAttemptsUsed
            return budget
        }
    }
}
