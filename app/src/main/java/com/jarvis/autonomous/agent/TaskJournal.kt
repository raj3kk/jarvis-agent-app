package com.jarvis.autonomous.agent

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 1.36.19-PRO (vc 101) — the durable task journal (L1).
 *
 * Pure Kotlin — zero Android imports — so it unit-tests on a
 * plain JVM, exactly like TaskBudget and ModelRouter. The
 * persistence half is [TaskJournalStore] (data package, Jarvis
 * Store section [com.jarvis.autonomous.data.JarvisStore.SEC_TASK_JOURNAL]);
 * this file is the pure record + policy half.
 *
 * THE GAP: a task that died mid-flight had THREE partial durable
 * records (loop_task {goal, startedAtMs}, agent_plan.json, the
 * browser_tasks section) and NO single resume source — and the
 * in-memory TaskRegistry forgot everything on a process kill.
 * A loop task killed at minute 5 was resumable only through the
 * loop_task record (which the clear-before-defer bug then lost);
 * a skill run killed mid-way had no record at all; a browser
 * task that FAILED with progress was invisible to the resume
 * card. The journal is the ONE record for every kind:
 *  - [TaskKind.LOOP]: an autonomous loop run (goal + trajectory
 *    + budget snapshot + chunk index).
 *  - [TaskKind.PLAN]: a multi-step plan run (agent_plan.json
 *    stays the step source; the journal entry is the resume
 *    pointer + chunk index).
 *  - [TaskKind.BROWSER]: a browser-agent task (taskId + tab URL
 *    + stepIndex, mirroring the browser_tasks record).
 *  - [TaskKind.SKILL]: a long skill run (skillId + remaining
 *    manifest steps — L5; the 5-step truncation used to drop
 *    the rest silently).
 *
 * CONTINUATION (L2): when a run hits a ceiling (12 steps /
 * 12 min / 15-min watchdog / 10 units / 20 LLM calls) with
 * progress saved, the engine does NOT fail it terminally — it
 * writes the next chunk as a QUEUED journal entry (same id,
 * chunkIndex+1, trajectory carried over, fresh budget) and
 * continues. [MAX_CONTINUATION_CHUNKS] caps that per goal per
 * day (8 chunks ≈ 2 hours of loop work); the cap hit PARKS
 * the task (never FAILED) and asks the user whether to go on.
 * Browser tasks get their own cap ([MAX_BROWSER_CONTINUATIONS]
 * = 4 per task).
 *
 * AGE (L4): a journal entry is auto-resumable for 72 h from its
 * last update ([AUTO_RESUME_MAX_AGE_MS]) — the browser-task
 * 24 h cliff measured from creation is the old rule; the
 * journal measures from last PROGRESS (updatedAtMs), and a
 * chunk completion re-stamps it, so an actively-progressing
 * task never goes stale mid-work.
 *
 * SAFETY: the journal holds goals, trajectories and step
 * indices — never credentials, never keys, never payment
 * data. Entries are capped ([MAX_ENTRIES] = 20, DONE/FAILED/
 * STUCK older than 7 days pruned) so the Store section stays
 * small; every write is one Store section flush (the same
 * durable-record pattern as loop_task / browser_tasks).
 */
enum class TaskKind {
    PLAN,
    LOOP,
    BROWSER,
    SKILL
}

enum class JournalStatus {
    RUNNING,
    QUEUED,
    CONTINUED,
    PARKED,
    DONE,
    FAILED,
    STUCK,
    // 1.65.0 (OPU loop): WAITING_USER — the run parked at a
    // hand-off (login wall / captcha / OTP / payment) and waits
    // for the user to finish that step; PAUSED — the global
    // pause (PauseControl) halted the run at the next step.
    // Neither is a failure and neither is back-filled.
    WAITING_USER,
    PAUSED
}

data class JournalEntry(
    /** Stable per task: kind + "|" + goalHash + "|" + dayKey. */
    val id: String,
    val kind: TaskKind,
    val goal: String,
    /** 0 = first run, 1+ = continuation chunks (L2). */
    val chunkIndex: Int,
    val status: JournalStatus,
    /** Loop step / browser step / skill step index reached. */
    val stepIndex: Int,
    /** previousActions, capped at [TaskJournal.MAX_TRAJECTORY]. */
    val trajectory: List<String>,
    val llmCallsUsed: Int,
    val workUnitsDone: Int,
    /** SKILL kind only. */
    val skillId: String,
    /** SKILL kind only — the manifest steps this run did not reach (L5). */
    val remainingSkillSteps: List<String>,
    /** BROWSER kind only. */
    val browserTaskId: String,
    /** BROWSER kind only. */
    val browserUrl: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    /** "yyyy-MM-dd" IST — the continuation-cap bucket (L2). */
    val dayKey: String,
    // 1.65.0 (OPU loop — origin + surface): where the run came
    // from (ui|channel|trigger|child — RunOrigin.parseOrigin),
    // whether the user was present (present|reachable|
    // unattended), which surface it ran on (foreground|hidden —
    // hidden = the trusted virtual display), and the Phone Seat
    // it held ("" when it never took one). All defaulted so old
    // journal records read back unchanged (fromJson defaults).
    val origin: String = "",
    val attendance: String = "",
    val executionSurface: String = "",
    val seatId: String = ""
)

object TaskJournal {

    /** Max journal entries kept (DONE/FAILED/STUCK oldest pruned first). */
    const val MAX_ENTRIES = 20

    /** Max trajectory lines kept per entry (previousActions, last 12). */
    const val MAX_TRAJECTORY = 12

    /** L2: max continuation chunks per goal per day (8 ≈ 2 h of loop work). */
    const val MAX_CONTINUATION_CHUNKS = 8

    /** L2: max continuations per browser task. */
    const val MAX_BROWSER_CONTINUATIONS = 4

    /** L4: auto-resume window from last progress (72 h). */
    const val AUTO_RESUME_MAX_AGE_MS = 72L * 60L * 60L * 1000L

    /** Prune DONE/FAILED/STUCK entries older than this (7 days). */
    const val PRUNE_AFTER_MS = 7L * 24L * 60L * 60L * 1000L

    /** The IST day bucket for [ms] ("yyyy-MM-dd"). */
    fun dayKeyFor(ms: Long): String {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("Asia/Kolkata")
        return fmt.format(Date(ms))
    }

    /** Stable id for one task: kind + goal hash + IST day. */
    fun entryId(kind: TaskKind, goal: String, dayKey: String): String =
        kind.name + "|" + goal.hashCode().toString(16) + "|" + dayKey

    fun toJson(e: JournalEntry): JSONObject = JSONObject().apply {
        put("id", e.id)
        put("kind", e.kind.name)
        put("goal", e.goal)
        put("chunkIndex", e.chunkIndex)
        put("status", e.status.name)
        put("stepIndex", e.stepIndex)
        put("trajectory", JSONArray(e.trajectory.takeLast(MAX_TRAJECTORY)))
        put("llmCallsUsed", e.llmCallsUsed)
        put("workUnitsDone", e.workUnitsDone)
        put("skillId", e.skillId)
        put("remainingSkillSteps", JSONArray(e.remainingSkillSteps))
        put("browserTaskId", e.browserTaskId)
        put("browserUrl", e.browserUrl)
        put("createdAtMs", e.createdAtMs)
        put("updatedAtMs", e.updatedAtMs)
        put("dayKey", e.dayKey)
        put("origin", e.origin)
        put("attendance", e.attendance)
        put("executionSurface", e.executionSurface)
        put("seatId", e.seatId)
    }

    /** Null when the record is missing its id/kind/goal (corrupt — never crash on it). */
    fun fromJson(obj: JSONObject): JournalEntry? {
        val id = obj.optString("id", "")
        val goal = obj.optString("goal", "")
        if (id.isBlank() || goal.isBlank()) return null
        val kind = runCatching { TaskKind.valueOf(obj.optString("kind", "")) }.getOrNull() ?: return null
        val status = runCatching { JournalStatus.valueOf(obj.optString("status", "")) }.getOrNull()
            ?: JournalStatus.RUNNING
        val trajectory = mutableListOf<String>()
        obj.optJSONArray("trajectory")?.let { arr ->
            for (i in 0 until arr.length()) trajectory.add(arr.optString(i, ""))
        }
        val remaining = mutableListOf<String>()
        obj.optJSONArray("remainingSkillSteps")?.let { arr ->
            for (i in 0 until arr.length()) remaining.add(arr.optString(i, ""))
        }
        return JournalEntry(
            id = id,
            kind = kind,
            goal = goal,
            chunkIndex = obj.optInt("chunkIndex", 0),
            status = status,
            stepIndex = obj.optInt("stepIndex", 0),
            trajectory = trajectory.filter { it.isNotBlank() }.takeLast(MAX_TRAJECTORY),
            llmCallsUsed = obj.optInt("llmCallsUsed", 0),
            workUnitsDone = obj.optInt("workUnitsDone", 0),
            skillId = obj.optString("skillId", ""),
            remainingSkillSteps = remaining.filter { it.isNotBlank() },
            browserTaskId = obj.optString("browserTaskId", ""),
            browserUrl = obj.optString("browserUrl", ""),
            createdAtMs = obj.optLong("createdAtMs", 0L),
            updatedAtMs = obj.optLong("updatedAtMs", 0L),
            dayKey = obj.optString("dayKey", ""),
            origin = obj.optString("origin", ""),
            attendance = obj.optString("attendance", ""),
            executionSurface = obj.optString("executionSurface", ""),
            seatId = obj.optString("seatId", "")
        )
    }

    /** The Store section root {entries:[...],updatedAtMs}. */
    fun toRoot(entries: List<JournalEntry>, nowMs: Long): JSONObject = JSONObject().apply {
        put("entries", JSONArray().apply {
            for (e in entries) put(toJson(e))
        })
        put("updatedAtMs", nowMs)
    }

    /** All entries in a Store section root (absent/corrupt = empty, never a crash). */
    fun parseAll(root: JSONObject?): List<JournalEntry> {
        if (root == null) return emptyList()
        val arr = root.optJSONArray("entries") ?: return emptyList()
        val out = mutableListOf<JournalEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            fromJson(obj)?.let { out.add(it) }
        }
        return out
    }

    /**
     * Insert or replace [entry] by id, newest first, capped at
     * [MAX_ENTRIES]. Over capacity, the oldest TERMINAL entries
     * (DONE / FAILED / STUCK) are dropped first; a live entry is
     * never dropped for a terminal one.
     */
    fun upsert(entries: List<JournalEntry>, entry: JournalEntry): List<JournalEntry> {
        val kept = entries.filter { it.id != entry.id }.toMutableList()
        kept.add(0, entry)
        if (kept.size <= MAX_ENTRIES) return kept
        val terminal = setOf(JournalStatus.DONE, JournalStatus.FAILED, JournalStatus.STUCK)
        val dropCount = kept.size - MAX_ENTRIES
        val dropIds = kept.filter { it.status in terminal }
            .sortedBy { it.updatedAtMs }
            .take(dropCount)
            .map { it.id }
            .toSet()
        val remaining = kept.filter { it.id !in dropIds }
        if (remaining.size <= MAX_ENTRIES) return remaining
        return remaining.sortedByDescending { it.updatedAtMs }.take(MAX_ENTRIES)
    }

    /** Entries the backstop / FGS may auto-resume (L1/L4). */
    fun resumableForAutoResume(entries: List<JournalEntry>, nowMs: Long): List<JournalEntry> =
        entries.filter {
            it.status in setOf(JournalStatus.RUNNING, JournalStatus.QUEUED, JournalStatus.CONTINUED) &&
                it.updatedAtMs > 0 && nowMs - it.updatedAtMs <= AUTO_RESUME_MAX_AGE_MS
        }.sortedByDescending { it.updatedAtMs }

    /**
     * Entries for the resume card (J3): auto-resumable ones PLUS
     * FAILED-with-progress (stepIndex > 0 or a trajectory) — a
     * browser task that FAILED after doing real work is resumable
     * by hand, never hidden.
     */
    fun resumableForCard(entries: List<JournalEntry>, nowMs: Long): List<JournalEntry> {
        val auto = resumableForAutoResume(entries, nowMs)
        val failedWithProgress = entries.filter {
            it.status == JournalStatus.FAILED &&
                (it.stepIndex > 0 || it.trajectory.isNotEmpty()) &&
                it.updatedAtMs > 0 && nowMs - it.updatedAtMs <= AUTO_RESUME_MAX_AGE_MS
        }
        return (auto + failedWithProgress).distinctBy { it.id }.sortedByDescending { it.updatedAtMs }
    }

    /** Highest chunkIndex for [goal] on [dayKey] (0 when the goal never ran that day). */
    fun continuationCount(entries: List<JournalEntry>, goal: String, dayKey: String): Int =
        entries.filter { it.goal == goal && it.dayKey == dayKey }
            .maxOfOrNull { it.chunkIndex }?.plus(1) ?: 0

    /** True when [goal] may take another continuation chunk today (L2 cap). */
    fun canContinue(entries: List<JournalEntry>, goal: String, dayKey: String): Boolean =
        continuationCount(entries, goal, dayKey) < MAX_CONTINUATION_CHUNKS

    /** Drop terminal entries older than 7 days; cap at [MAX_ENTRIES]. */
    fun prune(entries: List<JournalEntry>, nowMs: Long): List<JournalEntry> {
        val kept = entries.filter {
            it.status !in setOf(JournalStatus.DONE, JournalStatus.FAILED, JournalStatus.STUCK) ||
                it.updatedAtMs <= 0 || nowMs - it.updatedAtMs <= PRUNE_AFTER_MS
        }
        return kept.sortedByDescending { it.updatedAtMs }.take(MAX_ENTRIES)
    }
}
