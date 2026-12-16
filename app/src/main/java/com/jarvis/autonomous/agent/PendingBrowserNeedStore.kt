package com.jarvis.autonomous.agent

import org.json.JSONObject

/**
 * 1.36.16-PRO (vc 98) — the durable parked-browser-agent need
 * (Audit 1 K1). Pure Kotlin — zero Android imports — so it
 * unit-tests on a plain JVM.
 *
 * THE GAP: a browser agent parked with a need_info question
 * (credential / OTP / choice genuinely missing) kept the question
 * in memory only (`JarvisAgentEngine.pendingBrowserAgentNeed`) —
 * the comment at the declaration even said so: "In-memory only:
 * after a process kill the user re-asks and the agent restarts
 * from a search (known limit, BUILD_NOTES)". A process kill
 * (Android reclaims the app, the user force-stops it, the phone
 * reboots) lost the parked question, the tab, and the task — the
 * user had to start over from a search.
 *
 * THE FIX: the need is written to the Jarvis Store section
 * [JarvisStore.SEC_PENDING_BROWSER_NEED] on every set/clear
 * (setSection flushes to disk synchronously — the write survives
 * a kill in the same instant), and restored lazily at the read
 * sites (the TALK-turn resume check + resumeBrowserAgentTask).
 * The restore is age-checked against the same 30-minute bound
 * the loop resume uses (LOOP_RESUME_MAX_AGE_MS) — a need older
 * than that is stale (the page/session moved on) and is cleared
 * instead of resumed. The restore does NOT resurrect the tab:
 * if the background tab is gone, resumeBrowserAgentTask still
 * fails honestly ("Browser tab band ho gaya — dobara bolo…").
 */
data class PendingBrowserNeed(
    val taskId: String,
    val goal: String,
    val tabId: String,
    val currentUrl: String,
    val question: String,
    /** When the need was parked (epoch ms). 0 = unknown (old rows). */
    val createdAtMs: Long = 0L,
    // 2.1.0 F-21: rukne par screenshot+info.
    val pageTitle: String = "",
    val pageInfo: String = "",
    val hasScreenshot: Boolean = false
)

object PendingBrowserNeedStore {

    /** Encode one need as a section JSONObject. */
    fun toJson(need: PendingBrowserNeed): JSONObject = JSONObject().apply {
        put("taskId", need.taskId)
        put("goal", need.goal)
        put("tabId", need.tabId)
        put("currentUrl", need.currentUrl)
        put("question", need.question)
        put("createdAtMs", need.createdAtMs)
        put("pageTitle", need.pageTitle)
        put("pageInfo", need.pageInfo)
        put("hasScreenshot", need.hasScreenshot)
    }

    /** Decode a section value back. Null on null / wrong type / missing taskId. */
    fun fromJson(section: Any?): PendingBrowserNeed? {
        val obj = section as? JSONObject ?: return null
        val taskId = obj.optString("taskId", "")
        if (taskId.isBlank()) return null
        return PendingBrowserNeed(
            taskId = taskId,
            goal = obj.optString("goal", ""),
            tabId = obj.optString("tabId", ""),
            currentUrl = obj.optString("currentUrl", ""),
            question = obj.optString("question", ""),
            createdAtMs = obj.optLong("createdAtMs", 0L),
            pageTitle = obj.optString("pageTitle", ""),
            pageInfo = obj.optString("pageInfo", ""),
            hasScreenshot = obj.optBoolean("hasScreenshot", false)
        )
    }

    /**
     * True when the need is still resumable: a need with no
     * timestamp (0 — written before the timestamp existed) is
     * treated as fresh once (it was parked this session or the
     * last one; the tab check still guards it), otherwise the
     * age must be within [maxAgeMs].
     */
    fun isFresh(need: PendingBrowserNeed, nowMs: Long, maxAgeMs: Long): Boolean {
        if (need.createdAtMs <= 0L) return true
        val age = nowMs - need.createdAtMs
        return age in 0..maxAgeMs
    }
}
