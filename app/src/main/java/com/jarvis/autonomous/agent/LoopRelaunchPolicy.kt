package com.jarvis.autonomous.agent

import org.json.JSONObject

/**
 * 1.36.19-PRO (vc 101) — the durable loop-relaunch cap with
 * stuck-detection (L6).
 *
 * Pure Kotlin — zero Android imports — so it unit-tests on a
 * plain JVM, exactly like TaskBudget and ModelRouter. The
 * persistence half is [LoopRelaunchStore] (data package, Jarvis
 * Store section [com.jarvis.autonomous.data.JarvisStore.SEC_LOOP_RELAUNCH]);
 * this file is the pure policy half.
 *
 * THE GAP: the loop relaunch cap was a per-process
 * `loopRelaunchCounts` map (JarvisAgentEngine) — every process
 * kill FORGOT the count, so a task that kept dying could
 * relaunch forever, 2 times per process run, with no memory
 * that it had already failed the same way twice. The cap is
 * now durable (per goal, per IST day) and the policy adds
 * stuck-detection: a goal that relaunches to the cap with NO
 * progress (the same step count / the same failure) is marked
 * STUCK, the relaunch stops, and the user hears a line naming
 * the stuck point instead of watching the same failure repeat.
 *
 * The cap number is unchanged (2 relaunches per goal per day)
 * — only the memory is new. A goal that makes PROGRESS on a
 * relaunch is not stuck (it just used up its 2 relaunches for
 * the day); the user can still restart it by hand. A new IST
 * day resets the count.
 */
object LoopRelaunchPolicy {

    /** Max loop relaunches per goal per IST day (unchanged from the in-memory cap). */
    const val MAX_RELAUNCHES_PER_GOAL_PER_DAY = 2

    data class GoalRecord(
        /** "yyyy-MM-dd" IST — the cap bucket. */
        val day: String,
        /** Relaunches used today. */
        val count: Int,
        /** The step count the goal had reached at the last relaunch. */
        val lastStepCount: Int,
        /** True when the goal hit the cap with no progress (see [afterRelaunch]). */
        val stuck: Boolean
    )

    /** True when [goalHash] may relaunch today (no record, a new day, under the cap, not stuck). */
    fun canRelaunch(record: GoalRecord?, day: String): Boolean {
        if (record == null) return true
        if (record.day != day) return true
        if (record.stuck) return false
        return record.count < MAX_RELAUNCHES_PER_GOAL_PER_DAY
    }

    /**
     * The record after one relaunch. A new day (or no record)
     * starts at count 1. STUCK is set when the cap is reached
     * AND the goal made no progress since the last relaunch
     * ([stepCount] <= the recorded step count) — the same
     * failure repeating. A relaunch that advanced the step count
     * is not stuck, it just used up the day's relaunches.
     */
    fun afterRelaunch(record: GoalRecord?, day: String, stepCount: Int): GoalRecord {
        if (record == null || record.day != day) {
            return GoalRecord(day = day, count = 1, lastStepCount = stepCount, stuck = false)
        }
        val newCount = record.count + 1
        val stuck = newCount >= MAX_RELAUNCHES_PER_GOAL_PER_DAY && stepCount <= record.lastStepCount
        return GoalRecord(day = day, count = newCount, lastStepCount = stepCount, stuck = stuck)
    }

    /** The Store section root {goals:{goalHash:{day,count,lastStepCount,stuck}},updatedAtMs}. */
    fun toRoot(goals: Map<String, GoalRecord>, nowMs: Long): JSONObject = JSONObject().apply {
        val map = JSONObject()
        for ((hash, rec) in goals) {
            map.put(hash, JSONObject().apply {
                put("day", rec.day)
                put("count", rec.count)
                put("lastStepCount", rec.lastStepCount)
                put("stuck", rec.stuck)
            })
        }
        put("goals", map)
        put("updatedAtMs", nowMs)
    }

    /** All goal records in a Store section root (absent/corrupt = empty, never a crash). */
    fun parseAll(root: JSONObject?): Map<String, GoalRecord> {
        if (root == null) return emptyMap()
        val map = root.optJSONObject("goals") ?: return emptyMap()
        val out = mutableMapOf<String, GoalRecord>()
        val keys = map.keys()
        while (keys.hasNext()) {
            val hash = keys.next()
            val obj = map.optJSONObject(hash) ?: continue
            val day = obj.optString("day", "")
            if (day.isBlank()) continue
            out[hash] = GoalRecord(
                day = day,
                count = obj.optInt("count", 0),
                lastStepCount = obj.optInt("lastStepCount", 0),
                stuck = obj.optBoolean("stuck", false)
            )
        }
        return out
    }
}
