package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * 1.4.21 Agent Mode — persisted plan model + store + encrypted
 * provider secrets. Pehle-Jaanch §3b/§3c is the design authority.
 *
 * Plan file: filesDir/agent_plan.json (app-private files dir, NOT
 * SharedPreferences — it survives a prefs clear and is never mixed
 * with settings). Writes are atomic: agent_plan.json.tmp then a
 * rename. A corrupt/unparseable file is treated as NO plan (a
 * diagnostic is logged, never a crash, never a resume of garbage).
 * Evidence strings are short facts (commit SHA, URLs, validation
 * result, HTTP status) — NEVER a token, never file contents, never
 * the user's utterance beyond the goal itself.
 *
 * Secrets file: EncryptedSharedPreferences "jarvis_agent_secrets"
 * (MasterKey AES256_GCM). Keys exactly: supabase_pat,
 * supabase_project_ref, vercel_token. Tokens are
 * sent ONLY as Authorization: Bearer headers, never as URL query
 * params, and never appear in a log, chat line, plan JSON, or
 * returned status string.
 *
 * R1 (1.16.0-PRO, REDESIGN_PLAN.md §4.1): the GitHub PAT is GONE —
 * no github_pat key, no GitHub field in AI Brain, no direct GitHub
 * call from the phone. GitHub goes through the hub
 * (HubGithubClient: POST /api/github/fetch, /api/github/pr-request,
 * /api/escalate, device-signed; admin token lives in the hub Worker
 * secret). Supabase/Vercel tokens STAY — they are the user's own
 * projects; only GitHub moved server-side.
 */
enum class PlanState {
    PENDING, RUNNING, DONE, FAILED, BLOCKED, SKIPPED,
    /** 3c: a browser step is waiting on the user (captcha assist).
     *  Persisted like RUNNING; resume demotes it to PENDING with
     *  verify-before-re-run (never blindly re-run). */
    AWAITING_USER,
    /** 1.30.0 (E10): the step ran but fetched NOTHING (empty inbox,
     *  file with no readable content). Terminal like DONE for the
     *  loop (advance, never re-run), but finishPlan never counts
     *  it as a completed unit. */
    EMPTY
}

data class PlanStep(
    val id: String,
    val kind: String,
    val title: String,
    val detail: String = "",
    val state: PlanState = PlanState.PENDING,
    val evidence: String = "",
    val attempts: Int = 0,
    val updatedAtMs: Long = 0L,
    val needsGate: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("kind", kind)
        put("title", title)
        put("detail", detail)
        put("state", state.name)
        put("evidence", evidence)
        put("attempts", attempts)
        put("updatedAtMs", updatedAtMs)
        put("needsGate", needsGate)
    }

    companion object {
        fun fromJson(obj: JSONObject): PlanStep? {
            return try {
                val stateName = obj.optString("state", "PENDING")
                val state = runCatching { PlanState.valueOf(stateName) }.getOrDefault(PlanState.PENDING)
                PlanStep(
                    id = obj.optString("id", ""),
                    kind = obj.optString("kind", ""),
                    title = obj.optString("title", ""),
                    detail = obj.optString("detail", ""),
                    state = state,
                    evidence = obj.optString("evidence", ""),
                    attempts = obj.optInt("attempts", 0),
                    updatedAtMs = obj.optLong("updatedAtMs", 0L),
                    needsGate = obj.optBoolean("needsGate", false)
                ).takeIf { it.id.isNotBlank() && it.kind.isNotBlank() }
            } catch (e: Exception) {
                null
            }
        }
    }
}

/** Internal work-unit snapshot (never rendered — the plan card shows
 *  only plain-words status, never a unit list). */
data class PlanStepView(
    val id: String,
    val kind: String,
    val title: String,
    val detail: String,
    val state: PlanState,
    val evidence: String
)

/** Snapshot of a plan (read by the plan card + FGS notification).
 *  R1: the card renders only the goal + current activity in plain
 *  words — the unit list stays internal, never shown. */
data class PlanView(
    val planId: String,
    val goal: String,
    val steps: List<PlanStepView>,
    val completed: Boolean,
    val sectionId: String = ""
)

/** R2.7 (ToolRegistry): one trajectory line — tool name + outcome +
 *  verdict, NO args, NO content (mini-swe shape). Arg values can be
 *  PII (an email body, a URL with a token) and never go in a
 *  trajectory, a log, or a plan file. */
data class PlanTrajectoryEntry(
    val tool: String,
    val outcome: String,
    val verdict: String,
    val tsMs: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("tool", tool)
        put("outcome", outcome)
        put("verdict", verdict)
        put("tsMs", tsMs)
    }

    companion object {
        fun fromJson(obj: JSONObject?): PlanTrajectoryEntry? {
            if (obj == null) return null
            return runCatching {
                PlanTrajectoryEntry(
                    tool = obj.optString("tool", ""),
                    outcome = obj.optString("outcome", ""),
                    verdict = obj.optString("verdict", ""),
                    tsMs = obj.optLong("tsMs", 0L)
                ).takeIf { it.tool.isNotBlank() }
            }.getOrNull()
        }
    }
}

data class AgentPlan(
    val planId: String,
    val goal: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val currentStepId: String?,
    val answeredClarifications: List<String>,
    val steps: List<PlanStep>,
    /** Terminal record: every step DONE, or terminally BLOCKED/FAILED
     *  after asking, or user-declined. A completed plan is NEVER
     *  auto-resumed; a new plan overwrites the file. */
    val completed: Boolean = false,
    /** R1 (N3, §9.3): persisted task-budget state (LLM calls used,
     *  work units done, fix attempts, started-at). Absent on old
     *  plans — fromJson treats that as a fresh budget. */
    val budget: com.jarvis.autonomous.agent.TaskBudgetState? = null,
    /** R2.7 (ToolRegistry): persisted per-step trajectory — tool
     *  name + outcome + verdict, NO args, NO content (mini-swe
     *  shape). Absent on old plans — fromJson defaults to empty. */
    val trajectory: List<PlanTrajectoryEntry> = emptyList(),
    /** 1.30.0 (G14): two-way escalation record — when a fix was
     *  escalated to Main, the plan records WHEN + WHAT was asked,
     *  so the Talker / "mere kaam" view can say "Main ko bheja
     *  hua hai". The round-trip (hub job-status route → resume
     *  offer) is server-side owed; until it exists, this record
     *  plus the Talker line is the whole feature. 0 = never
     *  escalated. Absent on old plans. */
    val escalatedAtMs: Long = 0L,
    val escalationNeed: String = "",
    /** 1.81.0 (vc146 plan stamp): chat section the plan was born
     *  in. Completion summary is indexed under this section, so
     *  one section's plan never lands in another's memory.
     *  Absent on old plans — blank = legacy. */
    val sectionId: String = ""
) {
    fun toView(): PlanView = PlanView(
        planId = planId,
        goal = goal,
        steps = steps.map {
            PlanStepView(it.id, it.kind, it.title, it.detail, it.state, it.evidence)
        },
        completed = completed,
        sectionId = sectionId
    )

    fun toJson(): JSONObject = JSONObject().apply {
        put("planId", planId)
        put("goal", goal)
        put("createdAtMs", createdAtMs)
        put("updatedAtMs", updatedAtMs)
        if (currentStepId != null) put("currentStepId", currentStepId) else put("currentStepId", JSONObject.NULL)
        put("answeredClarifications", JSONArray(answeredClarifications))
        put("steps", JSONArray(steps.map { it.toJson() }))
        put("completed", completed)
        if (budget != null) put("budget", budget.toJson())
        if (trajectory.isNotEmpty()) {
            put("trajectory", JSONArray(trajectory.map { it.toJson() }))
        }
        if (escalatedAtMs > 0) put("escalatedAtMs", escalatedAtMs)
        if (escalationNeed.isNotBlank()) put("escalationNeed", escalationNeed)
        if (sectionId.isNotBlank()) put("sectionId", sectionId)
    }

    companion object {
        fun fromJson(raw: String): AgentPlan? {
            return try {
                val obj = JSONObject(raw)
                val planId = obj.optString("planId", "")
                val goal = obj.optString("goal", "")
                if (planId.isBlank() || goal.isBlank()) return null
                val clarifications = mutableListOf<String>()
                val clarArr = obj.optJSONArray("answeredClarifications")
                if (clarArr != null) {
                    for (i in 0 until clarArr.length()) {
                        clarArr.optString(i, "").takeIf { it.isNotBlank() }?.let { clarifications.add(it) }
                    }
                }
                val steps = mutableListOf<PlanStep>()
                val stepsArr = obj.optJSONArray("steps") ?: return null
                for (i in 0 until stepsArr.length()) {
                    val stepObj = stepsArr.optJSONObject(i) ?: return null
                    steps.add(PlanStep.fromJson(stepObj) ?: return null)
                }
                if (steps.isEmpty()) return null
                val trajectory = mutableListOf<PlanTrajectoryEntry>()
                val trajArr = obj.optJSONArray("trajectory")
                if (trajArr != null) {
                    for (i in 0 until trajArr.length()) {
                        PlanTrajectoryEntry.fromJson(trajArr.optJSONObject(i) ?: continue)
                            ?.let { trajectory.add(it) }
                    }
                }
                AgentPlan(
                    planId = planId,
                    goal = goal,
                    createdAtMs = obj.optLong("createdAtMs", 0L),
                    updatedAtMs = obj.optLong("updatedAtMs", 0L),
                    currentStepId = if (obj.isNull("currentStepId")) null else obj.optString("currentStepId", "").takeIf { it.isNotBlank() },
                    answeredClarifications = clarifications,
                    steps = steps,
                    completed = obj.optBoolean("completed", false),
                    budget = com.jarvis.autonomous.agent.TaskBudgetState.fromJson(obj.optJSONObject("budget")),
                    trajectory = trajectory,
                    escalatedAtMs = obj.optLong("escalatedAtMs", 0L),
                    escalationNeed = obj.optString("escalationNeed", ""),
                    sectionId = obj.optString("sectionId", "")
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}

object AgentPlanStore {
    const val FILE_NAME = "agent_plan.json"
    private const val TMP_NAME = "agent_plan.json.tmp"

    /** 1.28.5 (W4): one-deep backup of the unfinished plan that
     *  startNewPlan overwrote. A raw file, so it survives whether
     *  the live plan sits in agent_plan.json or the Jarvis Store. */
    const val BAK_FILE_NAME = "agent_plan.bak"

    /** Read the .bak plan, or null when there is none / it is
     *  corrupt (logged once as a diagnostic, never a crash). */
    fun loadBak(context: Context): AgentPlan? {
        val file = File(context.filesDir, BAK_FILE_NAME)
        if (!file.exists()) return null
        val raw = runCatching { file.readText() }.getOrNull() ?: return null
        val plan = AgentPlan.fromJson(raw)
        if (plan == null) {
            JarvisStateRepository.addDiagnostic(
                "plan", "PLAN_BAK_CORRUPT",
                "agent_plan.bak corrupt/unparseable hai — purana plan wapas nahi la sakta."
            )
        }
        return plan
    }

    /** Write the .bak plan. False when the write failed (the caller
     *  must not overwrite the live plan on a failed backup). */
    fun saveBak(context: Context, plan: AgentPlan): Boolean {
        return runCatching {
            File(context.filesDir, BAK_FILE_NAME).writeText(plan.toJson().toString())
            true
        }.onFailure { e ->
            JarvisStateRepository.addDiagnostic(
                "plan", "PLAN_BAK_FAIL",
                "Purana plan backup nahi ho paya: ${e.javaClass.simpleName}"
            )
        }.getOrDefault(false)
    }

    /** Delete the .bak file (after a consumed restore). */
    fun clearBak(context: Context) {
        runCatching { File(context.filesDir, BAK_FILE_NAME).delete() }
    }

    // ---- 1.30.0 (G15): plan versions ----
    //
    // The last 3 versions per goal, in filesDir/agent_plan_versions.json
    // (raw file, like .bak — NOT a Jarvis Store section, so no
    // cross-owner file conflict). Each version records the goal, the
    // full steps, the outcome, and why it changed. Written on every
    // terminal transition (finish / abort / supersede) by the
    // executor; read by the "mere kaam" view / diagnostics. A corrupt
    // versions file is treated as empty (never a crash).

    const val VERSIONS_FILE_NAME = "agent_plan_versions.json"
    const val MAX_VERSIONS_PER_GOAL = 3
    const val MAX_VERSIONS_TOTAL = 12

    data class PlanVersion(
        val goal: String,
        val planId: String,
        val savedAtMs: Long,
        val outcome: String,
        val reason: String,
        val plan: AgentPlan?
    )

    fun saveVersion(context: Context, plan: AgentPlan, outcome: String, reason: String) {
        runCatching {
            val versions = loadVersions(context).toMutableList()
            versions.add(
                PlanVersion(
                    goal = plan.goal,
                    planId = plan.planId,
                    savedAtMs = System.currentTimeMillis(),
                    outcome = outcome,
                    reason = reason.take(300),
                    plan = plan
                )
            )
            // Keep the last 3 per goal (newest first within a goal),
            // cap 12 total.
            val grouped = versions.groupBy { it.goal }
            val pruned = grouped.flatMap { (_, list) -> list.takeLast(MAX_VERSIONS_PER_GOAL) }
                .sortedBy { it.savedAtMs }.takeLast(MAX_VERSIONS_TOTAL)
            val arr = JSONArray()
            for (v in pruned) {
                arr.put(JSONObject().apply {
                    put("goal", v.goal)
                    put("planId", v.planId)
                    put("savedAtMs", v.savedAtMs)
                    put("outcome", v.outcome)
                    put("reason", v.reason)
                    v.plan?.let { put("plan", it.toJson()) }
                })
            }
            val dir = context.filesDir
            val tmp = File(dir, "$VERSIONS_FILE_NAME.tmp")
            FileOutputStream(tmp).use { out ->
                out.write(arr.toString().toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            val target = File(dir, VERSIONS_FILE_NAME)
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
        }.onFailure { e ->
            JarvisStateRepository.addDiagnostic(
                "plan", "PLAN_VERSION_FAIL",
                "Plan version save fail hua: ${e.javaClass.simpleName}"
            )
        }
    }

    fun loadVersions(context: Context): List<PlanVersion> {
        val file = File(context.filesDir, VERSIONS_FILE_NAME)
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<PlanVersion>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val planObj = o.optJSONObject("plan")
                out.add(
                    PlanVersion(
                        goal = o.optString("goal", ""),
                        planId = o.optString("planId", ""),
                        savedAtMs = o.optLong("savedAtMs", 0L),
                        outcome = o.optString("outcome", ""),
                        reason = o.optString("reason", ""),
                        plan = planObj?.let { AgentPlan.fromJson(it.toString()) }
                    )
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    /** 1.31.0 (P3.5): most recent saved version for [goal], or null
     *  when the goal was never versioned. Matching is
     *  PlanRecall.matchesGoal (trimmed, case-insensitive equality).
     *  Read-only helper — adds no write and changes no existing
     *  behaviour; the coordinator's integration calls this (or
     *  PlanRecall.recallBlockForGoal directly on loadVersions). */
    fun latestVersionForGoal(context: Context, goal: String): PlanVersion? {
        if (goal.isBlank()) return null
        return loadVersions(context)
            .filter { PlanRecall.matchesGoal(it.goal, goal) }
            .maxByOrNull { it.savedAtMs }
    }

    // ---- 1.30.0 (P2.3): small plan queue ----
    //
    // Max 2 waiting goals, in filesDir/agent_plan_queue.json. When
    // a plan is already running, a new plan command queues instead
    // of superseding ("ye karke ye karna"). Persisted so a kill
    // does not lose the queued goals. The executor dequeues one
    // goal on every terminal finish (finishPlan only — never on a
    // user decline / abort, and never on a park).

    const val QUEUE_FILE_NAME = "agent_plan_queue.json"
    const val MAX_QUEUED_PLANS = 2

    fun loadQueue(context: Context): List<String> {
        val file = File(context.filesDir, QUEUE_FILE_NAME)
        if (!file.exists()) return emptyList()
        val raw = runCatching { file.readText() }.getOrNull() ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) {
                arr.optString(i, "").takeIf { it.isNotBlank() }?.let { out.add(it) }
            }
            out
        }.getOrDefault(emptyList())
    }

    private fun saveQueue(context: Context, queue: List<String>) {
        runCatching {
            val dir = context.filesDir
            val tmp = File(dir, "$QUEUE_FILE_NAME.tmp")
            FileOutputStream(tmp).use { out ->
                out.write(JSONArray(queue).toString().toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            val target = File(dir, QUEUE_FILE_NAME)
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
        }.onFailure { e ->
            JarvisStateRepository.addDiagnostic(
                "plan", "PLAN_QUEUE_FAIL",
                "Plan queue save fail hua: ${e.javaClass.simpleName}"
            )
        }
    }

    /** False when the queue is already full (max 2) — the caller
     *  then supersedes instead of queuing. */
    fun enqueuePlanGoal(context: Context, goal: String): Boolean {
        val queue = loadQueue(context).toMutableList()
        if (queue.size >= MAX_QUEUED_PLANS) return false
        queue.add(goal)
        saveQueue(context, queue)
        return true
    }

    /**
     * 1.34.0 (multitask §3.2, GEN-2): the durable queue is full —
     * spill the phase-2 goal into `browser_tasks` as a QUEUED
     * record instead of dropping it. The backstop / Force-Stop
     * resume card picks it up from there. Returns false only when
     * the spill itself fails.
     */
    fun spillPlanGoalToBrowserTasks(goal: String): Boolean {
        return runCatching {
            val taskId = "spill-" + System.currentTimeMillis()
            val existing = BrowserTaskStore.decode(
                JarvisStore.getSection(JarvisStore.SEC_BROWSER_TASKS)
            )
            val record = BrowserTaskRecord(
                taskId = taskId, goal = goal.take(200), kind = "loop",
                status = "QUEUED", stepIndex = -1
            )
            JarvisStore.setSection(
                JarvisStore.SEC_BROWSER_TASKS,
                BrowserTaskStore.encode(existing + record)
            )
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                "Plan queue bhari thi — '$goal' ko adhure kaam me save kar diya hai (resume card se dobara shuru kar sakte ho)."
            )
            true
        }.getOrDefault(false)
    }

    /** Removes + returns the oldest queued goal, or null when empty. */
    fun dequeuePlanGoal(context: Context): String? {
        val queue = loadQueue(context).toMutableList()
        if (queue.isEmpty()) return null
        val next = queue.removeAt(0)
        saveQueue(context, queue)
        return next
    }

    // ---- 1.30.0 (T-3): parked-question persistence ----
    //
    // A parked question (loop askUser / plan NeedInfo) used to live
    // in memory only — a kill while waiting lost it forever. It now
    // persists in filesDir/parked_question.json {question, goal,
    // kind, savedAtMs} so the next service start re-asks it. The
    // engine clears it on every answer / topic change / cancel /
    // task boundary (same lifetime as the in-memory field).

    const val PARKED_QUESTION_FILE_NAME = "parked_question.json"

    data class ParkedQuestion(
        val question: String,
        val goal: String,
        val kind: String
    )

    fun saveParkedQuestion(context: Context, question: String, goal: String, kind: String) {
        runCatching {
            val obj = JSONObject().apply {
                put("question", question.take(300))
                put("goal", goal.take(300))
                put("kind", kind)
                put("savedAtMs", System.currentTimeMillis())
            }
            val dir = context.filesDir
            val tmp = File(dir, "$PARKED_QUESTION_FILE_NAME.tmp")
            FileOutputStream(tmp).use { out ->
                out.write(obj.toString().toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            val target = File(dir, PARKED_QUESTION_FILE_NAME)
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
        }.onFailure { e ->
            JarvisStateRepository.addDiagnostic(
                "plan", "PARKED_Q_FAIL",
                "Parked question save fail hua: ${e.javaClass.simpleName}"
            )
        }
    }

    fun loadParkedQuestion(context: Context): ParkedQuestion? {
        val file = File(context.filesDir, PARKED_QUESTION_FILE_NAME)
        if (!file.exists()) return null
        val raw = runCatching { file.readText() }.getOrNull() ?: return null
        return runCatching {
            val o = JSONObject(raw)
            val q = o.optString("question", "")
            if (q.isBlank()) null else ParkedQuestion(
                question = q,
                goal = o.optString("goal", ""),
                kind = o.optString("kind", "")
            )
        }.getOrNull()
    }

    fun clearParkedQuestion(context: Context) {
        runCatching { File(context.filesDir, PARKED_QUESTION_FILE_NAME).delete() }
    }

    // 1.4.22 (item 5d): load() runs on every FGS recreation,
    // demote, plan start and MainActivity resume — a corrupt file
    // must log PLAN_CORRUPT only once per file version, not on
    // every load. Signature = file length + last-modified.
    @Volatile
    private var lastCorruptSignature: String? = null

    /** Atomic write: tmp file + rename. Every write goes through here.
     *  R2.6: once migrated, the plan lives in the Jarvis Store
     *  (SEC_AGENT_PLAN) instead of agent_plan.json. */
    fun save(context: Context, plan: AgentPlan) {
        if (JarvisStore.isMigrated()) {
            JarvisStore.setSection(JarvisStore.SEC_AGENT_PLAN, plan.toJson())
            return
        }
        runCatching {
            val dir = context.filesDir
            val tmp = File(dir, TMP_NAME)
            val target = File(dir, FILE_NAME)
            // F28 (1.28.0): fsync the tmp file before the rename —
            // the Jarvis Store path does tmp+rename+fsync; this
            // legacy path wrote tmp with no sync, so a force-kill
            // in the window before first migration could lose the
            // plan on a fresh install. Store path untouched (already
            // correct).
            FileOutputStream(tmp).use { out ->
                out.write(plan.toJson().toString().toByteArray(Charsets.UTF_8))
                out.fd.sync()
            }
            // renameTo is atomic on the same filesystem; if it fails,
            // fall back to delete + rename so a stale file never
            // survives as the "current" plan.
            if (!tmp.renameTo(target)) {
                target.delete()
                tmp.renameTo(target)
            }
        }.onFailure { e ->
            JarvisStateRepository.addDiagnostic(
                "plan", "PLAN_SAVE_FAIL",
                "Plan save fail hua: ${e.javaClass.simpleName}"
            )
        }
    }

    /** Null = no plan, completed plan, or corrupt file (corrupt is
     *  logged once as a diagnostic, never resumed, never a crash). */
    fun load(context: Context): AgentPlan? {
        if (JarvisStore.isMigrated()) {
            val obj = JarvisStore.getSection(JarvisStore.SEC_AGENT_PLAN) as? JSONObject
                ?: return null
            return AgentPlan.fromJson(obj.toString())
        }
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return null
        val raw = runCatching { file.readText() }.getOrNull() ?: return null
        val plan = AgentPlan.fromJson(raw)
        if (plan == null) {
            val signature = "${file.length()}:${file.lastModified()}"
            if (signature != lastCorruptSignature) {
                lastCorruptSignature = signature
                JarvisStateRepository.addDiagnostic(
                    "plan", "PLAN_CORRUPT",
                    "agent_plan.json corrupt/unparseable hai — plan resume nahi hoga."
                )
            }
        } else {
            lastCorruptSignature = null
        }
        return plan
    }

    fun clear(context: Context) {
        if (JarvisStore.isMigrated()) {
            JarvisStore.setSection(JarvisStore.SEC_AGENT_PLAN, null)
        }
        runCatching {
            File(context.filesDir, FILE_NAME).delete()
            File(context.filesDir, TMP_NAME).delete()
        }
    }

    /**
     * 3c: mark the currently RUNNING step AWAITING_USER (a browser
     * captcha is waiting on the user). Called from the browser layer
     * (JarvisBackgroundBrowser), NOT the executor — the executor's
     * in-memory copy still says RUNNING and overwrites this mark
     * when the step ends (DONE/FAILED). The mark is therefore a
     * persisted display + kill-resume state only: if the process
     * dies while waiting, resume demotes AWAITING_USER to PENDING
     * with verify-before-re-run. No-op when no step is RUNNING (a
     * direct browse with no plan, or the step already ended).
     */
    fun markRunningStepAwaitingUser(context: Context, site: String, taskName: String): Boolean {
        val plan = load(context) ?: return false
        if (plan.completed) return false
        val running = plan.steps.firstOrNull { it.state == PlanState.RUNNING } ?: return false
        val now = System.currentTimeMillis()
        val updated = plan.copy(
            steps = plan.steps.map {
                if (it.id == running.id) {
                    it.copy(
                        state = PlanState.AWAITING_USER,
                        evidence = (it.evidence + " | Captcha — $site par madad chahiye ($taskName)").take(300),
                        updatedAtMs = now
                    )
                } else it
            },
            updatedAtMs = now
        )
        save(context, updated)
        JarvisStateRepository.setPlanState(updated.toView())
        return true
    }
}

/**
 * 1.4.21 Agent Mode — write-capable provider tokens. Encrypted
 * storage ONLY (EncryptedSharedPreferences, MasterKey AES256_GCM).
 * There is deliberately NO fallback to plain SharedPreferences:
 * if the encrypted store cannot be created, the exception
 * propagates and the failure is loud, never a silent plain-text
 * save. Test functions return a status string only — never the
 * token, never the request URL.
 */
object AgentSecrets {
    const val FILE_NAME = "jarvis_agent_secrets"
    // R1: KEY_GITHUB_PAT REMOVED (REDESIGN_PLAN.md §4.1) — GitHub
    // goes through the hub (HubGithubClient); the phone holds no
    // GitHub token any more. A stale github_pat value left in the
    // encrypted store from 1.14.0 is simply never read.
    const val KEY_SUPABASE_PAT = "supabase_pat"
    const val KEY_SUPABASE_PROJECT_REF = "supabase_project_ref"
    // 1.42.0 (N4 smart-home): the Home Assistant long-lived
    // token (pasted once by the user). Encrypted storage ONLY —
    // same rule as every token here (no plain-text fallback).
    const val KEY_HOME_ASSISTANT_TOKEN = "home_assistant_token"
    const val KEY_VERCEL_TOKEN = "vercel_token"

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private fun prefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            FILE_NAME,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    fun get(context: Context, key: String): String {
        return runCatching { prefs(context).getString(key, "") ?: "" }.getOrDefault("")
    }

    fun has(context: Context, key: String): Boolean = get(context, key).isNotBlank()

    /** Persists ONLY when called (Save button tap). A blank value
     *  clears the stored token instead of saving an empty one. */
    fun put(context: Context, key: String, value: String) {
        val p = prefs(context)
        if (value.isBlank()) {
            p.edit().remove(key).apply()
        } else {
            p.edit().putString(key, value.trim()).apply()
        }
    }

    private fun getJson(url: String, token: String): Pair<Int, String> {
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .addHeader("Accept", "application/json")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            return resp.code to body
        }
    }

    /** Supabase: GET the named project via the Management API. */
    suspend fun testSupabase(context: Context): String = withContext(Dispatchers.IO) {
        val token = get(context, KEY_SUPABASE_PAT)
        val ref = get(context, KEY_SUPABASE_PROJECT_REF)
        if (token.isBlank()) return@withContext "Supabase PAT saved nahi hai — pehle token daalo aur SAVE dabao."
        if (ref.isBlank()) return@withContext "Supabase project ref khaali hai — Project Settings se ref daalo aur SAVE dabao."
        try {
            val (code, body) = getJson("https://api.supabase.com/v1/projects/$ref", token)
            if (code == 200) {
                val name = runCatching { JSONObject(body).optString("name", "") }.getOrDefault("")
                "OK (HTTP 200) — Supabase project: ${name.ifBlank { ref }}"
            } else {
                "HTTP $code: ${body.take(200)}"
            }
        } catch (e: Exception) {
            "Network error: ${(e.message ?: "unknown").take(200)}"
        }
    }

    /** Vercel: one cheap GET /v2/user. */
    suspend fun testVercel(context: Context): String = withContext(Dispatchers.IO) {
        val token = get(context, KEY_VERCEL_TOKEN)
        if (token.isBlank()) return@withContext "Vercel token saved nahi hai — pehle token daalo aur SAVE dabao."
        try {
            val (code, body) = getJson("https://api.vercel.com/v2/user", token)
            if (code == 200) {
                val username = runCatching {
                    JSONObject(body).optJSONObject("user")?.optString("username", "") ?: ""
                }.getOrDefault("")
                "OK (HTTP 200) — Vercel user: ${username.ifBlank { "connected" }}"
            } else {
                "HTTP $code: ${body.take(200)}"
            }
        } catch (e: Exception) {
            "Network error: ${(e.message ?: "unknown").take(200)}"
        }
    }
}
