package com.jarvis.autonomous.data

import com.jarvis.autonomous.agent.JournalEntry
import com.jarvis.autonomous.agent.LoopRelaunchPolicy
import com.jarvis.autonomous.agent.TaskJournal
import org.json.JSONObject

/**
 * 1.36.19-PRO (vc 101) — the persistence half of the durable
 * task journal (L1) and the durable loop-relaunch cap (L6).
 *
 * Thin wrappers over Jarvis Store sections; all policy lives in
 * the pure files ([TaskJournal], [LoopRelaunchPolicy]). Every
 * write is one Store section flush (the durable-record pattern
 * — the same as loop_task / browser_tasks). All reads are
 * runCatching-guarded: a corrupt section reads as empty, never
 * a crash on the resume path.
 */
object TaskJournalStore {

    /** All journal entries (empty when the section is absent or corrupt). */
    fun load(): List<JournalEntry> =
        runCatching {
            TaskJournal.parseAll(JarvisStore.getSection(JarvisStore.SEC_TASK_JOURNAL) as? JSONObject)
        }.getOrDefault(emptyList())

    /** Persist [entries] (pruned first). False when the Store is not loaded or the flush failed. */
    fun save(entries: List<JournalEntry>): Boolean =
        runCatching {
            JarvisStore.setSection(
                JarvisStore.SEC_TASK_JOURNAL,
                TaskJournal.toRoot(TaskJournal.prune(entries, System.currentTimeMillis()), System.currentTimeMillis())
            )
        }.getOrDefault(false)

    /** Insert or replace [entry] by id and persist. Returns the updated list. */
    fun upsert(entry: JournalEntry): List<JournalEntry> {
        val updated = TaskJournal.upsert(load(), entry)
        save(updated)
        return updated
    }

    /** Mark one entry's status (and stamp updatedAtMs). No-op when the id is unknown. */
    fun markStatus(id: String, status: com.jarvis.autonomous.agent.JournalStatus): List<JournalEntry> {
        val now = System.currentTimeMillis()
        val updated = load().map {
            if (it.id == id) it.copy(status = status, updatedAtMs = now) else it
        }
        save(updated)
        return updated
    }

    /** Remove one entry by id (a completed task with nothing left to resume). No-op when unknown. */
    fun remove(id: String): List<JournalEntry> {
        val updated = load().filterNot { it.id == id }
        save(updated)
        return updated
    }
}

object LoopRelaunchStore {

    /** All per-goal relaunch records (empty when the section is absent or corrupt). */
    fun load(): Map<String, LoopRelaunchPolicy.GoalRecord> =
        runCatching {
            LoopRelaunchPolicy.parseAll(JarvisStore.getSection(JarvisStore.SEC_LOOP_RELAUNCH) as? JSONObject)
        }.getOrDefault(emptyMap())

    /** Persist [goals]. False when the Store is not loaded or the flush failed. */
    fun save(goals: Map<String, LoopRelaunchPolicy.GoalRecord>): Boolean =
        runCatching {
            JarvisStore.setSection(
                JarvisStore.SEC_LOOP_RELAUNCH,
                LoopRelaunchPolicy.toRoot(goals, System.currentTimeMillis())
            )
        }.getOrDefault(false)

    /** Record one relaunch for [goalHash] and persist. Returns the updated record. */
    fun recordRelaunch(goalHash: String, dayKey: String, stepCount: Int): LoopRelaunchPolicy.GoalRecord {
        val goals = load().toMutableMap()
        val updated = LoopRelaunchPolicy.afterRelaunch(goals[goalHash], dayKey, stepCount)
        goals[goalHash] = updated
        save(goals)
        return updated
    }
}
