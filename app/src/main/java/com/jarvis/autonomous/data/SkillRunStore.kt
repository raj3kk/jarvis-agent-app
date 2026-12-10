package com.jarvis.autonomous.data

import com.jarvis.autonomous.agent.SkillRun
import com.jarvis.autonomous.agent.SkillRunRecord
import com.jarvis.autonomous.agent.SkillRunStatus
import org.json.JSONObject

/**
 * 1.56.0-PRO (vc 121) — the persistence half of the durable
 * skill-run record (superpowers Phase 3).
 *
 * Thin wrappers over Jarvis Store sections; all policy lives in
 * the pure file ([SkillRunRecord]). Every write is one Store
 * section flush (the durable-record pattern — the same as
 * loop_task / browser_tasks / task_journal). All reads are
 * runCatching-guarded: a corrupt section reads as empty, never
 * a crash on the run path.
 */
object SkillRunStore {

    /** All run records (empty when the section is absent or corrupt). */
    fun load(): List<SkillRun> =
        runCatching {
            SkillRunRecord.parseAll(JarvisStore.getSection(JarvisStore.SEC_SKILL_RUNS) as? JSONObject)
        }.getOrDefault(emptyList())

    /** Persist [runs] (pruned first). False when the Store is not loaded or the flush failed. */
    fun save(runs: List<SkillRun>): Boolean =
        runCatching {
            JarvisStore.setSection(
                JarvisStore.SEC_SKILL_RUNS,
                SkillRunRecord.toRoot(SkillRunRecord.prune(runs, System.currentTimeMillis()), System.currentTimeMillis())
            )
        }.getOrDefault(false)

    /** Start a run and persist it. Returns the new run. */
    fun start(id: String, skillId: String, goal: String, nowMs: Long = System.currentTimeMillis()): SkillRun {
        val run = SkillRunRecord.start(id, skillId, goal, nowMs)
        save(SkillRunRecord.upsert(load(), run))
        return run
    }

    /** Append one step outcome to the run [id] and persist. Null when the run id is unknown. */
    fun recordStep(id: String, step: String, result: String, nowMs: Long = System.currentTimeMillis()): SkillRun? {
        val runs = load()
        val run = runs.firstOrNull { it.id == id } ?: return null
        val updated = SkillRunRecord.recordStep(run, step, result, nowMs)
        save(SkillRunRecord.upsert(runs, updated))
        return updated
    }

    /** Close the run [id] (DONE when [ok], FAILED otherwise) and persist. Null when the run id is unknown. */
    fun finish(id: String, ok: Boolean, nowMs: Long = System.currentTimeMillis()): SkillRun? {
        val runs = load()
        val run = runs.firstOrNull { it.id == id } ?: return null
        val updated = SkillRunRecord.finish(run, ok, nowMs)
        save(SkillRunRecord.upsert(runs, updated))
        return updated
    }

    /** Runs killed mid-skill (still RUNNING) — newest first. */
    fun unfinished(): List<SkillRun> = SkillRunRecord.unfinished(load())
}
