package com.jarvis.autonomous.agent

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.66.0-PRO (vc 131) — the durable skill-run record, superpowers
 * Phase 3 (obra/superpowers v7.0.2, adapted).
 *
 * Pure Kotlin — zero Android imports — so it unit-tests on a
 * plain JVM, exactly like TaskJournal. The persistence half is
 * [com.jarvis.autonomous.data.SkillRunStore] (data package,
 * Jarvis Store section
 * [com.jarvis.autonomous.data.JarvisStore.SEC_SKILL_RUNS]); this
 * file is the pure record + policy half.
 *
 * THE GAP: the 1.36.19 task journal (SKILL kind) records a skill
 * run's step INDEX + remaining steps — the resume pointer — but
 * NOT what each step DID. A skill killed mid-run left "step 3 of
 * 7, 4 steps remaining" and no evidence of the three steps'
 * results; a run that ended FAILED left the failure in the chat
 * line only, which scrolls away. The run record is the evidence:
 * skill id, start time, and every step's result, persisted as the
 * steps run — so a kill mid-skill loses nothing, and a truncation
 * is recorded, never silent.
 *
 * SPLIT WITH THE JOURNAL (deliberate — neither replaces the
 * other): the journal is the RESUME source (stepIndex +
 * remainingSkillSteps, read by the backstop / resume card); the
 * run record is the AUDIT trail (step + result per step). The
 * engine writes both, in the same places, in executeSkillSteps.
 *
 * SAFETY: the record holds skill ids, goal text and step
 * outcomes — never credentials, never keys, never payment data.
 * Runs are capped ([MAX_RUNS] = 20, terminal runs older than 7
 * days pruned) so the Store section stays small; every write is
 * one Store section flush (the same durable-record pattern as
 * loop_task / browser_tasks / task_journal).
 */
enum class SkillRunStatus {
    RUNNING,
    DONE,
    FAILED
}

data class SkillRunStep(
    /** The manifest step action (e.g. "RESUME_TASK", "follow-skill-instructions"). */
    val step: String,
    /** The step's outcome, as reported ("step 'X' -> ok: …" / "… -> fail: …" / "playbook armed"). */
    val result: String,
    val atMs: Long
)

data class SkillRun(
    /** Stable per run: skillId + "|" + startedAtMs. */
    val id: String,
    val skillId: String,
    val goal: String,
    val startedAtMs: Long,
    val steps: List<SkillRunStep>,
    val status: SkillRunStatus,
    /** True when steps arrived after the [MAX_STEPS_PER_RUN] cap — the record is honest about the cut. */
    val truncated: Boolean,
    val updatedAtMs: Long
)

object SkillRunRecord {

    /** Max run records kept (oldest terminal runs pruned first). */
    const val MAX_RUNS = 20

    /** Max step outcomes kept per run (SkillStepExecutor caps a run at 20 steps — this is the backstop). */
    const val MAX_STEPS_PER_RUN = 20

    /** Prune DONE/FAILED runs older than this (7 days). */
    const val PRUNE_AFTER_MS = 7L * 24L * 60L * 60L * 1000L

    /** Stable id for one run: skill id + start time. */
    fun runId(skillId: String, startedAtMs: Long): String = "$skillId|$startedAtMs"

    /** A new RUNNING run with no steps yet. */
    fun start(id: String, skillId: String, goal: String, nowMs: Long): SkillRun =
        SkillRun(
            id = id,
            skillId = skillId,
            goal = goal,
            startedAtMs = nowMs,
            steps = emptyList(),
            status = SkillRunStatus.RUNNING,
            truncated = false,
            updatedAtMs = nowMs
        )

    /**
     * Append one step outcome. Past the cap the step is dropped
     * and [SkillRun.truncated] is set — the record says the cut
     * happened instead of silently losing the step.
     */
    fun recordStep(run: SkillRun, step: String, result: String, nowMs: Long): SkillRun {
        if (run.steps.size >= MAX_STEPS_PER_RUN) {
            return run.copy(truncated = true, updatedAtMs = nowMs)
        }
        return run.copy(
            steps = run.steps + SkillRunStep(step, result.take(200), nowMs),
            updatedAtMs = nowMs
        )
    }

    /** Close a run: DONE when [ok], FAILED otherwise. */
    fun finish(run: SkillRun, ok: Boolean, nowMs: Long): SkillRun =
        run.copy(
            status = if (ok) SkillRunStatus.DONE else SkillRunStatus.FAILED,
            updatedAtMs = nowMs
        )

    fun toJson(r: SkillRun): JSONObject = JSONObject().apply {
        put("id", r.id)
        put("skillId", r.skillId)
        put("goal", r.goal)
        put("startedAtMs", r.startedAtMs)
        put("steps", JSONArray().apply {
            for (s in r.steps) {
                put(JSONObject().apply {
                    put("step", s.step)
                    put("result", s.result)
                    put("atMs", s.atMs)
                })
            }
        })
        put("status", r.status.name)
        put("truncated", r.truncated)
        put("updatedAtMs", r.updatedAtMs)
    }

    /** Null when the record is missing its id/skillId (corrupt — never crash on it). */
    fun fromJson(obj: JSONObject): SkillRun? {
        val id = obj.optString("id", "")
        val skillId = obj.optString("skillId", "")
        if (id.isBlank() || skillId.isBlank()) return null
        val status = runCatching { SkillRunStatus.valueOf(obj.optString("status", "")) }.getOrNull()
            ?: SkillRunStatus.RUNNING
        val steps = mutableListOf<SkillRunStep>()
        obj.optJSONArray("steps")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val step = s.optString("step", "")
                if (step.isBlank()) continue
                steps.add(SkillRunStep(step, s.optString("result", ""), s.optLong("atMs", 0L)))
            }
        }
        return SkillRun(
            id = id,
            skillId = skillId,
            goal = obj.optString("goal", ""),
            startedAtMs = obj.optLong("startedAtMs", 0L),
            steps = steps.take(MAX_STEPS_PER_RUN),
            status = status,
            truncated = obj.optBoolean("truncated", false),
            updatedAtMs = obj.optLong("updatedAtMs", 0L)
        )
    }

    /** The Store section root {runs:[...],updatedAtMs}. */
    fun toRoot(runs: List<SkillRun>, nowMs: Long): JSONObject = JSONObject().apply {
        put("runs", JSONArray().apply {
            for (r in runs) put(toJson(r))
        })
        put("updatedAtMs", nowMs)
    }

    /** All runs in a Store section root (absent/corrupt = empty, never a crash). */
    fun parseAll(root: JSONObject?): List<SkillRun> {
        if (root == null) return emptyList()
        val arr = root.optJSONArray("runs") ?: return emptyList()
        val out = mutableListOf<SkillRun>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            fromJson(obj)?.let { out.add(it) }
        }
        return out
    }

    /**
     * Insert or replace [run] by id, newest first, capped at
     * [MAX_RUNS]. Over capacity, the oldest TERMINAL runs (DONE /
     * FAILED) are dropped first; a live (RUNNING) run is never
     * dropped for a terminal one — a kill mid-skill must not lose
     * its record to an old completed run.
     */
    fun upsert(runs: List<SkillRun>, run: SkillRun): List<SkillRun> {
        val kept = runs.filter { it.id != run.id }.toMutableList()
        kept.add(0, run)
        if (kept.size <= MAX_RUNS) return kept
        val terminal = setOf(SkillRunStatus.DONE, SkillRunStatus.FAILED)
        val dropCount = kept.size - MAX_RUNS
        val dropIds = kept.filter { it.status in terminal }
            .sortedBy { it.updatedAtMs }
            .take(dropCount)
            .map { it.id }
            .toSet()
        val remaining = kept.filter { it.id !in dropIds }
        if (remaining.size <= MAX_RUNS) return remaining
        return remaining.sortedByDescending { it.updatedAtMs }.take(MAX_RUNS)
    }

    /** Runs killed mid-skill (still RUNNING) — the evidence a kill leaves behind. Newest first. */
    fun unfinished(runs: List<SkillRun>): List<SkillRun> =
        runs.filter { it.status == SkillRunStatus.RUNNING }
            .sortedByDescending { it.updatedAtMs }

    /** Drop terminal runs older than 7 days; cap at [MAX_RUNS]. A RUNNING run is never pruned by age — a kill mid-skill must not lose its record. */
    fun prune(runs: List<SkillRun>, nowMs: Long): List<SkillRun> {
        val kept = runs.filter {
            it.status == SkillRunStatus.RUNNING ||
                it.updatedAtMs <= 0 || nowMs - it.updatedAtMs <= PRUNE_AFTER_MS
        }
        return kept.sortedByDescending { it.updatedAtMs }.take(MAX_RUNS)
    }
}
