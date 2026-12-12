package com.jarvis.autonomous.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.34.0-PRO (vc 79) — Browser persistence models: tab state,
 * browser history, and browser-task records (design §2 + §3).
 *
 * Three new Jarvis Store sections (see JarvisStore.SEC_BROWSER_*):
 * - `browser_tabs`: one record per tab (live or saved). Written
 *   through the Store's atomic tmp+rename + read-back path, same
 *   durability as `loop_task` and `agent_plan`.
 * - `browser_history`: append-only list, last 500 entries.
 *   ON-DEVICE ONLY — never synced to the hub, never in any
 *   training payload or diagnostics (§2.3 privacy hard rule).
 * - `browser_tasks`: one record per browser task (search /
 *   browser_job / loop), auto-saved after EVERY completed step
 *   and on every status change (§3.1).
 *
 * Pure Kotlin + org.json — zero Android imports — so this file
 * unit-tests on a plain JVM. The Store section read/write itself
 * stays in JarvisStore / the callers; this file owns the shapes,
 * the caps, and the resume math.
 */
enum class BrowserTabKind {
    FOREGROUND, BACKGROUND,
    // 1.76.0 (vc141): separate hidden backend browser for AI
    // Mode / live search. Never in the tab strip, never a
    // mini-screen/HUD surface, DOM/JS-bridge driven (no
    // Accessibility), cookies persist, history never shown
    // or synced.
    HIDDEN_BACKEND
}

data class BrowserTabState(
    val tabId: String,
    val kind: BrowserTabKind,
    val url: String,
    val title: String,
    val scrollX: Int = 0,
    val scrollY: Int = 0,
    val historyStack: List<String> = emptyList(),
    val historyIndex: Int = -1,
    val taskId: String? = null,
    // Samajhdar P3: what this tab is FOR (short distilled label,
    // e.g. "flow99 login setup"). Default "" keeps old persisted
    // records readable (backward-compatible JSON).
    val purpose: String = "",
    val createdAtMs: Long = 0L,
    val lastUsedMs: Long = 0L
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("tabId", tabId)
        put("kind", kind.name.lowercase())
        // 1.98.0: credential-shaped query params kabhi save nahi.
        put("url", PageState1980.safeUrl(url))
        put("title", title)
        put("scrollX", scrollX)
        put("scrollY", scrollY)
        put("historyStack", JSONArray(historyStack.map { PageState1980.safeUrl(it) }))
        put("historyIndex", historyIndex)
        if (taskId != null) put("taskId", taskId)
        if (purpose.isNotBlank()) put("purpose", purpose)
        put("createdAtMs", createdAtMs)
        put("lastUsedMs", lastUsedMs)
    }

    companion object {
        fun fromJson(obj: JSONObject?): BrowserTabState? {
            if (obj == null) return null
            return try {
                val stack = mutableListOf<String>()
                val arr = obj.optJSONArray("historyStack")
                if (arr != null) for (i in 0 until arr.length()) {
                    stack.add(arr.optString(i))
                }
                BrowserTabState(
                    tabId = obj.optString("tabId", ""),
                    kind = if (obj.optString("kind", "foreground") == "background") {
                        BrowserTabKind.BACKGROUND
                    } else {
                        BrowserTabKind.FOREGROUND
                    },
                    url = obj.optString("url", ""),
                    title = obj.optString("title", ""),
                    scrollX = obj.optInt("scrollX", 0),
                    scrollY = obj.optInt("scrollY", 0),
                    historyStack = stack,
                    historyIndex = obj.optInt("historyIndex", -1),
                    taskId = obj.optString("taskId", null),
                    purpose = obj.optString("purpose", ""),
                    createdAtMs = obj.optLong("createdAtMs", 0L),
                    lastUsedMs = obj.optLong("lastUsedMs", 0L)
                ).takeIf { it.tabId.isNotBlank() }
            } catch (e: Exception) {
                null
            }
        }
    }
}

/** Tab persistence: encode/decode the whole `browser_tabs` section. */
object BrowserTabStore {
    fun encode(tabs: List<BrowserTabState>): JSONObject = JSONObject().apply {
        put("tabs", JSONArray(tabs.map { it.toJson() }))
        put("updatedAtMs", System.currentTimeMillis())
    }

    fun decode(section: Any?): List<BrowserTabState> {
        val obj = section as? JSONObject ?: return emptyList()
        val arr = obj.optJSONArray("tabs") ?: return emptyList()
        val out = mutableListOf<BrowserTabState>()
        for (i in 0 until arr.length()) {
            BrowserTabState.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out
    }

    /**
     * Eviction choice (§1.2 — never evict the user's work):
     * (1) idle background tab with a finished task, (2) idle
     * background tab with a queued task (state saved, task
     * re-queues), (3) null = the engine WAITS (task stays queued,
     * chat line says so) — never evict a foreground/user tab and
     * never evict a background tab whose task is mid-step. A
     * mid-step tab is never destroyed; the step finishes first.
     * [finishedTaskTabIds] / [queuedTaskTabIds] are the tab ids
     * whose tasks are finished / queued; [midStepTabIds] are the
     * tabs with a step in flight. [lastUsedMs] breaks ties
     * (least-recently-used first).
     */
    fun evictionCandidate(
        tabs: List<BrowserTabState>,
        finishedTaskTabIds: Set<String>,
        queuedTaskTabIds: Set<String>,
        midStepTabIds: Set<String>
    ): BrowserTabState? {
        // Samajhdar P3: purpose-less idle tabs evict first — a
        // tab with a named purpose is somebody's work; LRU breaks
        // ties inside each band.
        val idleBg = tabs.filter {
            it.kind == BrowserTabKind.BACKGROUND && it.tabId !in midStepTabIds
        }.sortedWith(
            compareBy<BrowserTabState> { if (it.purpose.isBlank()) 0 else 1 }
                .thenBy { it.lastUsedMs }
        )
        return idleBg.firstOrNull { it.tabId in finishedTaskTabIds }
            ?: idleBg.firstOrNull { it.tabId in queuedTaskTabIds }
    }
}

data class BrowserHistoryEntry(
    val url: String,
    val title: String,
    val visitedAtMs: Long,
    val tabId: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("url", url)
        put("title", title)
        put("visitedAtMs", visitedAtMs)
        put("tabId", tabId)
    }

    companion object {
        fun fromJson(obj: JSONObject?): BrowserHistoryEntry? {
            if (obj == null) return null
            return try {
                BrowserHistoryEntry(
                    url = obj.optString("url", ""),
                    title = obj.optString("title", ""),
                    visitedAtMs = obj.optLong("visitedAtMs", 0L),
                    tabId = obj.optString("tabId", "")
                ).takeIf { it.url.isNotBlank() }
            } catch (e: Exception) {
                null
            }
        }
    }
}

/** Browser history (§2.3): last 500, consecutive duplicates deduped, newest-first read. */
object BrowserHistoryStore {
    const val MAX_ENTRIES = 500

    /** Last 10 recently-closed tabs, kept re-openable by tap (§2.4). */
    const val MAX_RECENTLY_CLOSED = 10

    fun encode(entries: List<BrowserHistoryEntry>, recentlyClosed: List<BrowserTabState>): JSONObject =
        JSONObject().apply {
            put("entries", JSONArray(entries.map { it.toJson() }))
            put("recentlyClosed", JSONArray(recentlyClosed.map { it.toJson() }))
        }

    fun decodeEntries(section: Any?): List<BrowserHistoryEntry> {
        val obj = section as? JSONObject ?: return emptyList()
        val arr = obj.optJSONArray("entries") ?: return emptyList()
        val out = mutableListOf<BrowserHistoryEntry>()
        for (i in 0 until arr.length()) {
            BrowserHistoryEntry.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out
    }

    fun decodeRecentlyClosed(section: Any?): List<BrowserTabState> {
        val obj = section as? JSONObject ?: return emptyList()
        val arr = obj.optJSONArray("recentlyClosed") ?: return emptyList()
        val out = mutableListOf<BrowserTabState>()
        for (i in 0 until arr.length()) {
            BrowserTabState.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out
    }

    /**
     * Append a visit (oldest-first list in, oldest-first list
     * out). Consecutive duplicate URLs are deduped; the cap drops
     * the oldest silently. A re-visit of the same URL later is a
     * new entry (only CONSECUTIVE duplicates collapse).
     */
    fun add(
        entries: List<BrowserHistoryEntry>,
        url: String,
        title: String,
        tabId: String,
        nowMs: Long = System.currentTimeMillis()
    ): List<BrowserHistoryEntry> {
        if (url.isBlank()) return entries
        if (entries.isNotEmpty() && entries.last().url == url) return entries
        val grown = entries + BrowserHistoryEntry(url, title, nowMs, tabId)
        return if (grown.size > MAX_ENTRIES) grown.takeLast(MAX_ENTRIES) else grown
    }

    /** Delete one entry by url + timestamp (long-press delete). */
    fun deleteOne(
        entries: List<BrowserHistoryEntry>,
        url: String,
        visitedAtMs: Long
    ): List<BrowserHistoryEntry> =
        entries.filterNot { it.url == url && it.visitedAtMs == visitedAtMs }

    /** Newest-first view for the History UI. */
    fun newestFirst(entries: List<BrowserHistoryEntry>): List<BrowserHistoryEntry> =
        entries.reversed()

    /** Record a closed tab for the recently-closed list (cap 10, newest first). */
    fun recordClosed(
        recentlyClosed: List<BrowserTabState>,
        tab: BrowserTabState
    ): List<BrowserTabState> =
        (listOf(tab) + recentlyClosed.filterNot { it.tabId == tab.tabId })
            .take(MAX_RECENTLY_CLOSED)
}

data class BrowserTaskRecord(
    val taskId: String,
    val goal: String,
    val kind: String, // search | browser_job | loop
    val status: String, // RUNNING | QUEUED | PARKED | DONE | FAILED | CANCELLED
    // 1.36.16 (Audit 1 K3): CANCELLED — the user stopped the task
    // (runBrowserTask's CancellationException path). It is a
    // terminal status: the registry removes the record (it has no
    // CANCELLED state) but the durable record keeps it, grouped
    // with the done tasks in the Work tab.
    val tabId: String? = null,
    val currentUrl: String = "",
    val stepIndex: Int = -1,
    val steps: List<String> = emptyList(),
    val lastResult: String = "",
    val llmCallsUsed: Int = 0,
    val workUnitsDone: Int = 0,
    val priority: Boolean = false,
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    /** Parked TALK turn (BUSY-6): persisted here, not in-memory only. */
    val parkedTurnText: String? = null,
    val parkedTurnReceivedMs: Long = 0L,
    /** Discarded from the Force-Stop resume card — record stays, never silently deleted. */
    val discarded: Boolean = false,
    /** 1.79.0 (vc144): owning chat section ("" = legacy pre-section). */
    val sectionId: String = ""
) {
    /** Display status: a discarded task reads "DONE-discarded" (§3.2). */
    fun displayStatus(): String = if (discarded) "DONE-discarded" else status

    fun toJson(): JSONObject = JSONObject().apply {
        put("taskId", taskId)
        put("goal", goal)
        put("kind", kind)
        put("status", status)
        if (tabId != null) put("tabId", tabId)
        put("currentUrl", currentUrl)
        put("stepIndex", stepIndex)
        put("steps", JSONArray(steps))
        put("lastResult", lastResult)
        put("llmCallsUsed", llmCallsUsed)
        put("workUnitsDone", workUnitsDone)
        put("priority", priority)
        put("createdAtMs", createdAtMs)
        put("updatedAtMs", updatedAtMs)
        if (parkedTurnText != null) put("parkedTurnText", parkedTurnText)
        put("parkedTurnReceivedMs", parkedTurnReceivedMs)
        put("discarded", discarded)
        put("sectionId", sectionId)
    }

    companion object {
        fun fromJson(obj: JSONObject?): BrowserTaskRecord? {
            if (obj == null) return null
            return try {
                val steps = mutableListOf<String>()
                val arr = obj.optJSONArray("steps")
                if (arr != null) for (i in 0 until arr.length()) steps.add(arr.optString(i))
                BrowserTaskRecord(
                    taskId = obj.optString("taskId", ""),
                    goal = obj.optString("goal", ""),
                    kind = obj.optString("kind", "search"),
                    status = obj.optString("status", "QUEUED"),
                    tabId = obj.optString("tabId", null),
                    currentUrl = obj.optString("currentUrl", ""),
                    stepIndex = obj.optInt("stepIndex", -1),
                    steps = steps,
                    lastResult = obj.optString("lastResult", ""),
                    llmCallsUsed = obj.optInt("llmCallsUsed", 0),
                    workUnitsDone = obj.optInt("workUnitsDone", 0),
                    priority = obj.optBoolean("priority", false),
                    createdAtMs = obj.optLong("createdAtMs", 0L),
                    updatedAtMs = obj.optLong("updatedAtMs", 0L),
                    parkedTurnText = obj.optString("parkedTurnText", null),
                    parkedTurnReceivedMs = obj.optLong("parkedTurnReceivedMs", 0L),
                    discarded = obj.optBoolean("discarded", false),
                    sectionId = obj.optString("sectionId", "")
                ).takeIf { it.taskId.isNotBlank() }
            } catch (e: Exception) {
                null
            }
        }
    }
}

/** Browser-task memory (§3): encode/decode + resume math + the Force-Stop card data. */
object BrowserTaskStore {
    fun encode(tasks: List<BrowserTaskRecord>): JSONObject = JSONObject().apply {
        put("tasks", JSONArray(tasks.map { it.toJson() }))
        put("updatedAtMs", System.currentTimeMillis())
    }

    fun decode(section: Any?): List<BrowserTaskRecord> {
        val obj = section as? JSONObject ?: return emptyList()
        val arr = obj.optJSONArray("tasks") ?: return emptyList()
        val out = mutableListOf<BrowserTaskRecord>()
        for (i in 0 until arr.length()) {
            BrowserTaskRecord.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out
    }

    /**
     * Resume point (§3.2): from `stepIndex + 1`, NEVER step 0.
     * Extracts and lastResult are kept on the record, so a resumed
     * task does not re-extract what it already has.
     */
    fun resumeStepIndex(record: BrowserTaskRecord): Int = record.stepIndex + 1

    /** Unfinished tasks for the Force-Stop resume card (§3.2): RUNNING / QUEUED / PARKED, oldest first.
     *  1.36.19 (J3): FAILED with progress (stepIndex > 0 — steps
     *  ran, the tab + current URL are saved) also appears — a
     *  browser task that died at a ceiling is resumable from the
     *  step it reached, not lost. A FAILED task with no progress
     *  (stepIndex <= 0) stays off the card. */
    fun unfinishedForResumeCard(
        tasks: List<BrowserTaskRecord>,
        nowMs: Long = System.currentTimeMillis()
    ): List<BrowserTaskRecord> =
        tasks.filter {
            // 1.79.0 (vc144, P1/P2): FAILED/PARKED expire after
            // 24 h (auto-archive in the engine) and greeting/chat
            // goals are never unfinished work — the card that
            // re-showed the same 4 tasks for 14 hours ends here.
            !it.discarded &&
                !com.jarvis.autonomous.agent.ChatLoopGuard.isCardEntryExpired(it.status, it.updatedAtMs, nowMs) &&
                !com.jarvis.autonomous.agent.ChatLoopGuard.isNonResumableGoal(it.goal) && (
                it.status in setOf("RUNNING", "QUEUED", "PARKED") ||
                    (it.status == "FAILED" && it.stepIndex > 0)
            )
        }.sortedBy { it.createdAtMs }

    /** The "adhure kaam" card line (§3.2): "3 kaam adhure hain". */
    fun resumeCardLine(tasks: List<BrowserTaskRecord>): String? {
        val unfinished = unfinishedForResumeCard(tasks)
        if (unfinished.isEmpty()) return null
        val n = unfinished.size
        return "$n kaam adhure hain — Resume ya Discard karo."
    }

    /** Discard from the card: status DONE + discarded=true; the record stays (§3.2). */
    fun markDiscarded(record: BrowserTaskRecord): BrowserTaskRecord =
        record.copy(status = "DONE", discarded = true, updatedAtMs = System.currentTimeMillis())

    /**
     * 1.36.7 (Work tab §1.2): keep the previous record's step info
     * when the incoming record carries none. `runBrowserTask`'s
     * terminal saves build a fresh record (stepIndex = -1, steps =
     * []) — without this merge the per-step progress saved by
     * AgentPlanExecutor (stepIndex + steps + currentUrl) was WIPED
     * on DONE/FAILED, so a DONE report could never say how many
     * steps ran. The per-step path is the source of truth and is
     * untouched; only a step-less overwrite keeps the old progress.
     * A parked turn is kept the same way (the PARKED card shows it).
     */
    fun mergeStepInfo(
        prev: BrowserTaskRecord?,
        incoming: BrowserTaskRecord
    ): BrowserTaskRecord {
        if (prev == null) return incoming
        if (prev.taskId != incoming.taskId) return incoming
        val keepSteps = incoming.steps.isEmpty() && incoming.stepIndex < 0
        if (!keepSteps && incoming.currentUrl.isBlank() && incoming.parkedTurnText == null) {
            return incoming
        }
        return incoming.copy(
            stepIndex = if (keepSteps) prev.stepIndex else incoming.stepIndex,
            steps = if (keepSteps) prev.steps else incoming.steps,
            currentUrl = if (incoming.currentUrl.isBlank()) prev.currentUrl else incoming.currentUrl,
            parkedTurnText = incoming.parkedTurnText ?: prev.parkedTurnText,
            parkedTurnReceivedMs = if (incoming.parkedTurnText == null) prev.parkedTurnReceivedMs else incoming.parkedTurnReceivedMs,
            sectionId = incoming.sectionId.ifBlank { prev.sectionId }
        )
    }

    /** A task whose durable-queue slot is full spills here as QUEUED (GEN-2, §3.1). */
    fun spillAsQueued(taskId: String, goal: String, kind: String, nowMs: Long = System.currentTimeMillis()): BrowserTaskRecord =
        BrowserTaskRecord(
            taskId = taskId, goal = goal, kind = kind, status = "QUEUED",
            createdAtMs = nowMs, updatedAtMs = nowMs
        )
}

/**
 * Force-Stop resume-card commands (§3.2): the card lists unfinished
 * tasks with Resume / Discard per task. Chat has no tap targets, so
 * the user answers by naming the task: "X dobara shuru karo" /
 * "X chhod do". Matching is a plain substring on the goal (case-insensitive).
 */
sealed interface ResumeCardAction {
    data class Resume(val taskId: String) : ResumeCardAction
    data class Discard(val taskId: String) : ResumeCardAction
    data object ResumeAll : ResumeCardAction
    data object DiscardAll : ResumeCardAction
}

object ResumeCardCommand {
    private val RESUME_WORDS = listOf("dobara shuru", "resume", "phir se shuru", "aage badhao", "jaari rakho")
    private val DISCARD_WORDS = listOf("chhod do", "discard", "chhodo", "rehne do", "cancel karo")

    fun parse(lower: String, unfinished: List<BrowserTaskRecord>): ResumeCardAction? {
        if (unfinished.isEmpty()) return null
        val isResume = RESUME_WORDS.any { lower.contains(it) }
        val isDiscard = DISCARD_WORDS.any { lower.contains(it) }
        if (!isResume && !isDiscard) return null
        // "adhure kaam" without a name = all of them.
        val named = unfinished.firstOrNull { task ->
            task.goal.lowercase().let { goal ->
                goal.isNotBlank() && lower.contains(goal.take(40))
            }
        }
        if (named == null) {
            if (lower.contains("adhure kaam") || lower.contains("saare") || lower.contains("sab")) {
                return if (isResume) ResumeCardAction.ResumeAll else ResumeCardAction.DiscardAll
            }
            return null
        }
        return if (isResume) ResumeCardAction.Resume(named.taskId)
        else ResumeCardAction.Discard(named.taskId)
    }
}
