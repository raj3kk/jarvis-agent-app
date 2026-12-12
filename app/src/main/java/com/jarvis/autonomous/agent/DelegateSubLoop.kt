package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — OpenPhoneUse §3.9: Sol + Luna helper
 * (`delegate`), Jarvis-shaped.
 *
 * The main model delegates a concrete repetitive job ("scroll
 * the results to the end and collect name and price") to the
 * fast model (ModelRouter.fastModel). The sub-loop runs the
 * same sense→act loop with the same checkExecutionGate +
 * RiskGuard; it is bounded (own step limit, own slice of the
 * parent's TaskBudget — default 10 calls, drawn from the
 * parent's 20/40, never extra); it stops on report / 3
 * consecutive failures / user cancel / step limit / model
 * failure (then `delegate` is not offered again that run); it
 * returns a report + the final screen to the main model, which
 * makes every decision itself.
 *
 * This file is the bounded sub-loop driver: it owns the budget
 * slice, the stop rules, and the report shape. The engine
 * supplies the sense + act callbacks (the same ones the main
 * loop uses) and the fast-model decide function.
 *
 * Pure orchestration — no Android imports (the callbacks carry
 * the Android work). Unit-tested with fake callbacks.
 */
class DelegateSubLoop(
    /** Max LLM calls the sub-loop may draw from the parent's budget. */
    private val maxCalls: Int = MAX_CALLS,
    /** Max steps before the sub-loop reports (unfinished) and stops. */
    private val maxSteps: Int = MAX_STEPS,
    /** Consecutive failures that end the sub-loop. */
    private val maxConsecutiveFailures: Int = MAX_CONSECUTIVE_FAILURES
) {

    companion object {
        /** Default call slice from the parent's TaskBudget (20/40 — never extra). */
        const val MAX_CALLS = 10

        /** Default step cap for one delegation. */
        const val MAX_STEPS = 12

        /** Consecutive failures that end the sub-loop. */
        const val MAX_CONSECUTIVE_FAILURES = 3
    }

    /** One sub-loop step, as the main model reads it back. */
    data class SubStep(val action: String, val outcome: String)

    data class SubResult(
        /** The report the sub-loop hands back (plain words, no coordinates). */
        val report: String,
        val steps: List<SubStep>,
        val callsUsed: Int,
        /** How the sub-loop ended: REPORTED / STEP_LIMIT / FAILURES / CANCELLED / MODEL_FAILED. */
        val endReason: String,
        /** True when `delegate` must not be offered again this run. */
        val delegateDisabledForRun: Boolean
    )

    /** The fast-model decide function: (job + screen text) -> next action line, or null on failure. */
    fun interface DecideFn {
        suspend fun decide(job: String, screenText: String): String?
    }

    /** The act function: (action line) -> outcome ("ok" / "failed: ..."), or "REPORT: ..." to finish. */
    fun interface ActFn {
        suspend fun act(actionLine: String): String
    }

    /** The sense function: current screen text for the sub-loop. */
    fun interface SenseFn {
        suspend fun sense(): String
    }

    /**
     * Run one delegation. [parentCallsLeft] is the parent's
     * remaining TaskBudget calls — the sub-loop draws at most
     * [maxCalls] AND at most [parentCallsLeft] (never extra).
     * [isCancelled] is checked before every step (HUD stop /
     * chat stop). Returns the report + the final screen text
     * (via [SenseFn] at the end) to the main model.
     */
    suspend fun run(
        job: String,
        parentCallsLeft: Int,
        decide: DecideFn,
        act: ActFn,
        sense: SenseFn,
        isCancelled: suspend () -> Boolean
    ): SubResult {
        val callBudget = minOf(maxCalls, parentCallsLeft.coerceAtLeast(0))
        val steps = ArrayList<SubStep>()
        var callsUsed = 0
        var failures = 0
        var endReason = "REPORTED"
        var report = ""
        var step = 0
        while (step < maxSteps) {
            if (isCancelled()) {
                endReason = "CANCELLED"
                break
            }
            if (callsUsed >= callBudget) {
                endReason = "BUDGET"
                break
            }
            val screen = sense.sense()
            val actionLine = decide.decide(job, screen)
            callsUsed++
            if (actionLine == null) {
                endReason = "MODEL_FAILED"
                break
            }
            val trimmed = actionLine.trim()
            if (trimmed.startsWith("REPORT:", ignoreCase = true)) {
                report = trimmed.removePrefix("REPORT:").trim()
                    .ifBlank { "Sub-task done — no detail reported." }
                endReason = "REPORTED"
                break
            }
            val outcome = act.act(trimmed)
            steps.add(SubStep(trimmed, outcome))
            if (outcome.startsWith("ok", ignoreCase = true)) {
                failures = 0
            } else {
                failures++
                if (failures >= maxConsecutiveFailures) {
                    endReason = "FAILURES"
                    break
                }
            }
            step++
        }
        if (step >= maxSteps && endReason == "REPORTED" && report.isBlank()) {
            endReason = "STEP_LIMIT"
            report = "Sub-task hit its step limit ($maxSteps) — unfinished work remains."
        }
        if (report.isBlank()) {
            report = when (endReason) {
                "BUDGET" -> "Sub-task stopped: parent budget slice used up ($callsUsed calls)."
                "FAILURES" -> "Sub-task stopped: $maxConsecutiveFailures consecutive failures."
                "CANCELLED" -> "Sub-task stopped by the user."
                "MODEL_FAILED" -> "Sub-task stopped: the fast model failed to decide."
                else -> "Sub-task ended ($endReason) after ${steps.size} steps."
            }
        }
        // 1.96.0 (U5/U9/U10): subagent discussion stays background;
        // the report to the main model carries the Survival1960
        // next step so a stuck/dead helper never stops the work —
        // restart, do-it-self, or resume. User hears only the
        // final result from the main model, never this report.
        val survival = Survival1960.forSubagentEnd(endReason)
        if (survival != null) {
            report += " [survival: ${survival.condition} -> ${survival.action}" +
                (if (survival.parkReason.isNotBlank()) " park=${survival.parkReason}" else "") + "]"
        }
        val disable = endReason in setOf("FAILURES", "MODEL_FAILED", "CANCELLED")
        return SubResult(report, steps, callsUsed, endReason, disable)
    }
}
