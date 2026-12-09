package com.jarvis.autonomous.browser

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (c, half 1): batched steps.
 *
 * One LLM call, several actions (OpenPhoneUse's `batch`): the model
 * returns ONE `batch` step holding up to [MAX_BATCH_STEPS]
 * sub-steps; the driver runs them in ONE JobEngine run and
 * re-senses ONCE after. The win is fewer LLM calls per task, not
 * more actions — the per-task action budget ([MAX_TOTAL_ACTIONS])
 * still bounds the run.
 *
 * Fail-closed rules (the whole batch is rejected when ANY breaks —
 * a half-valid batch never executes):
 * - 1..5 sub-steps; each parses via BrowserAgentPolicy.parseStep.
 * - NO nested batch / fan_out, NO terminal `done` / `need_info`
 *   inside (a batch never ends the task — the sense round after
 *   it decides that).
 * - NO `cookies_clear` inside (a destructive step never rides
 *   silently inside a batch).
 * - `goto` only as the LAST sub-step: everything after a goto
 *   would act on a page the model has not sensed yet.
 * - ANY gated sub-step (payment / destructive submit — see
 *   [BrowserAgentPolicy.requiresUserForStep]) parks the WHOLE
 *   batch: the driver never executes a safe prefix and then parks
 *   mid-batch with a half-filled form.
 *
 * Execution: [batchToJobSteps] converts to the JobEngine steps
 * array (the engine's own validateSteps still owns the final
 * check). Verification is the NEXT sense round — the loop
 * re-reads the page after the batch, exactly as after a single
 * step. A batch that fails mid-way fails the job honestly (the
 * engine reports which step index failed); the loop re-senses and
 * re-plans instead of blindly retrying the batch.
 */
object BrowserBatchPolicy {

    /** Max sub-steps in one batch. */
    const val MAX_BATCH_STEPS = 5

    /** Max executed actions (single steps + batch sub-steps) per autonomous browser task. */
    const val MAX_TOTAL_ACTIONS = 30

    /** Actions that may never appear inside a batch. */
    val FORBIDDEN_IN_BATCH = setOf("batch", "fan_out", "done", "need_info", "cookies_clear")

    /**
     * Parse + validate a batch step object.
     * `{"action":"batch","steps":[{...},...]}` → the sub-steps, or
     * null on ANY defect (fail-closed — the driver treats null as
     * a malformed step, with its one repair retry).
     */
    fun parseBatch(rawJson: String): List<BrowserAgentPolicy.BrowserAgentStep>? {
        return try {
            val obj = JSONObject(rawJson)
            if (obj.optString("action", "") != "batch") return null
            val arr = obj.optJSONArray("steps") ?: return null
            if (arr.length() < 1 || arr.length() > MAX_BATCH_STEPS) return null
            val out = ArrayList<BrowserAgentPolicy.BrowserAgentStep>()
            for (i in 0 until arr.length()) {
                val sub = arr.optJSONObject(i) ?: return null
                if (sub.optString("action", "") in FORBIDDEN_IN_BATCH) return null
                val step = BrowserAgentPolicy.parseStep(sub.toString()) ?: return null
                if (step.action == "goto" && i != arr.length() - 1) return null
                out.add(step)
            }
            out
        } catch (e: Exception) {
            null
        }
    }

    /** True when any sub-step needs the user — the whole batch parks (no partial execution). */
    fun batchNeedsUser(steps: List<BrowserAgentPolicy.BrowserAgentStep>, goal: String = ""): Boolean =
        steps.any { BrowserAgentPolicy.requiresUserForStep(it, goal) }

    /** Convert validated sub-steps into the JobEngine steps array (null when any has no job form). */
    fun batchToJobSteps(steps: List<BrowserAgentPolicy.BrowserAgentStep>): JSONArray? {
        val arr = JSONArray()
        for (step in steps) {
            val jobStep = BrowserAgentPolicy.stepToJobJson(step) ?: return null
            arr.put(jobStep)
        }
        return arr
    }

    /** Short chat label for one executed batch (no URLs — progress is mechanics). */
    fun describeBatch(steps: List<BrowserAgentPolicy.BrowserAgentStep>): String {
        val labels = steps.map { step ->
            when (step.action) {
                "goto" -> "page khola"
                "click_link" -> "link click kiya"
                "fill_form" -> "form bhara"
                "type" -> "type kiya"
                "extract" -> "data nikala"
                "tap_xy" -> "tap kiya"
                "swipe" -> "swipe kiya"
                "pinch" -> "zoom kiya"
                "long_press" -> "long press kiya"
                "copy" -> "copy kiya"
                "paste" -> "paste kiya"
                "cookies_count" -> "cookies gine"
                else -> step.action
            }
        }
        return "batch (${steps.size} actions): ${labels.joinToString(", ")}"
    }
}
