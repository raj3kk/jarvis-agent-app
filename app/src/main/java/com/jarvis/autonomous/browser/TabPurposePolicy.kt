package com.jarvis.autonomous.browser

import com.jarvis.autonomous.agent.SearchQueryPolicy
import com.jarvis.autonomous.data.BrowserTabKind
import com.jarvis.autonomous.data.BrowserTabState
import java.net.URI

/**
 * Samajhdar P3 — tab purpose: which tab belongs to which work.
 *
 * Tabs used to be engine plumbing only: a task got a background
 * tab, the tab had no purpose/label, the planner had no tab verbs
 * and no tab inventory, and every foreground show overwrote
 * whichever tab was active. This pure policy is the shared brain
 * for the fix:
 * - [labelFor] turns a task goal into the short purpose label
 *   persisted on the tab (distilled keywords, never the raw
 *   sentence — same rule as search, [SearchQueryPolicy.distil]).
 * - [findReusableTab] finds the tab already doing this work (same
 *   purpose, or same host) so a second task reuses it instead of
 *   opening a fourth tab for the same site.
 * - [evictionOrder] prefers evicting purpose-less idle tabs — a
 *   tab with a named purpose is somebody's work, evict it last.
 * - [closeDecision] is the executor-enforced TAB_CLOSE rule: the
 *   user's active foreground tab and a mid-task tab are never
 *   closed without an explicit user confirmation.
 * - [inventoryText] is the compact prompt inventory (cap 5).
 * - [resolveTabRef] resolves the planner's free-text tab reference
 *   (tab id, purpose words, or host) to one tab — exact id first,
 *   then purpose, then host; ambiguous/none resolves to null so
 *   the executor fails honestly instead of guessing.
 *
 * Pure Kotlin — zero Android imports — JVM-tested
 * (TabPurposePolicyTest).
 */
object TabPurposePolicy {

    /** A purpose label is a few keywords, never a sentence. */
    const val MAX_PURPOSE_CHARS = 60

    /** Prompt inventory cap (the live-tab cap is also 5). */
    const val MAX_INVENTORY_TABS = 5

    /** Short purpose label for a task goal ("" when nothing distils). */
    fun labelFor(goal: String): String =
        SearchQueryPolicy.distil(goal).take(MAX_PURPOSE_CHARS).trim()

    /** Host of a URL (lowercase, no www.), "" when unusable. */
    fun hostOf(url: String): String {
        val host = runCatching { URI(url.trim()).host }.getOrNull()
            ?.lowercase().orEmpty()
        return host.removePrefix("www.")
    }

    private fun purposeWords(purpose: String): Set<String> =
        purpose.lowercase().split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }.toSet()

    /**
     * The tab already doing this work, if any: an exact purpose
     * match first, then a purpose with strong word overlap, then
     * the same host. A tab bound to a DIFFERENT running task
     * ([BrowserTabState.taskId] set and not [ownTaskId]) is never
     * reused — two tasks must not share one tab. Most recently
     * used wins ties.
     */
    fun findReusableTab(
        states: List<BrowserTabState>,
        purpose: String,
        host: String = "",
        ownTaskId: String? = null,
        // Foreground show reuses even a task-bound tab (the user
        // watches that task's own tab); work assignment never does.
        allowTaskBound: Boolean = false
    ): BrowserTabState? {
        val cleanPurpose = purpose.trim().lowercase()
        val cleanHost = host.trim().lowercase().removePrefix("www.")
        if (cleanPurpose.isEmpty() && cleanHost.isEmpty()) return null
        val candidates = states.filter {
            allowTaskBound || it.taskId == null || it.taskId == ownTaskId
        }.sortedByDescending { it.lastUsedMs }
        if (cleanPurpose.isNotEmpty()) {
            candidates.firstOrNull {
                it.purpose.trim().lowercase() == cleanPurpose
            }?.let { return it }
            val wanted = purposeWords(cleanPurpose)
            if (wanted.isNotEmpty()) {
                candidates.firstOrNull { state ->
                    val have = purposeWords(state.purpose)
                    have.isNotEmpty() &&
                        wanted.intersect(have).size >=
                        minOf(wanted.size, have.size).coerceAtLeast(1) &&
                        wanted.intersect(have).size * 2 >= wanted.size
                }?.let { return it }
            }
        }
        if (cleanHost.isNotEmpty()) {
            candidates.firstOrNull { hostOf(it.url) == cleanHost }
                ?.let { return it }
        }
        return null
    }

    /**
     * Eviction preference, best victim first: purpose-less idle
     * background tabs, then purpose-ful idle background tabs,
     * least-recently-used first inside each band. Foreground tabs
     * and mid-step tabs are never in the list.
     */
    fun evictionOrder(
        states: List<BrowserTabState>,
        midStepTabIds: Set<String>
    ): List<BrowserTabState> = states
        .filter {
            it.kind == BrowserTabKind.BACKGROUND && it.tabId !in midStepTabIds
        }
        .sortedWith(
            compareBy<BrowserTabState> { if (it.purpose.isBlank()) 0 else 1 }
                .thenBy { it.lastUsedMs }
        )

    enum class CloseDecision {
        /** Safe to close now. */
        ALLOW,

        /** The user's active foreground tab — ask first, every time. */
        NEEDS_CONFIRM_FOREGROUND,

        /** A task is mid-step on this tab — never close under it. */
        BLOCKED_MID_TASK
    }

    /**
     * TAB_CLOSE rule, enforced by the executor (not just the
     * prompt): a mid-task tab (mutex locked / task bound and
     * running) is blocked outright; the active foreground tab
     * needs an explicit user confirmation ([confirmed] from the
     * voice-ask); everything else (idle background, saved,
     * non-active foreground) may close — it lands in
     * recently-closed and re-opens by tap.
     */
    fun closeDecision(
        state: BrowserTabState,
        activeTabId: String?,
        midStepTabIds: Set<String>,
        confirmed: Boolean
    ): CloseDecision {
        // Mid-task = a step in flight (per-tab mutex locked) or
        // the parked need's tab — the caller supplies both. A
        // finished task's tab keeps its taskId bound, so taskId
        // alone never blocks a close.
        if (state.tabId in midStepTabIds) return CloseDecision.BLOCKED_MID_TASK
        if (state.tabId == activeTabId &&
            state.kind == BrowserTabKind.FOREGROUND && !confirmed
        ) return CloseDecision.NEEDS_CONFIRM_FOREGROUND
        return CloseDecision.ALLOW
    }

    /**
     * Resolve a planner tab reference: exact tab id, else a unique
     * purpose match (exact, then contained words), else a unique
     * host match. Null when nothing — or more than one tab —
     * matches (the executor reports that honestly).
     */
    fun resolveTabRef(
        states: List<BrowserTabState>,
        ref: String
    ): BrowserTabState? {
        val clean = ref.trim()
        if (clean.isEmpty()) return null
        states.firstOrNull { it.tabId == clean }?.let { return it }
        val lower = clean.lowercase()
        val byPurpose = states.filter {
            it.purpose.isNotBlank() &&
                it.purpose.lowercase().contains(lower)
        }
        if (byPurpose.size == 1) return byPurpose[0]
        if (byPurpose.size > 1) {
            val exact = byPurpose.filter { it.purpose.lowercase() == lower }
            if (exact.size == 1) return exact[0]
            return null
        }
        val host = lower.removePrefix("www.")
            .substringBefore('/').substringBefore(' ')
        val byHost = states.filter { hostOf(it.url) == host }
        return if (byHost.size == 1) byHost[0] else null
    }

    /**
     * Compact prompt inventory, one line per tab:
     * `id · purpose · host · active/background`. Cap
     * [MAX_INVENTORY_TABS]; a saved-tab count line follows when
     * saved tabs exist beyond the live ones. "" when no tabs.
     */
    fun inventoryText(
        states: List<BrowserTabState>,
        activeTabId: String?,
        liveTabIds: Set<String>
    ): String {
        if (states.isEmpty()) return ""
        val live = states.filter { it.tabId in liveTabIds }
        val savedCount = states.size - live.size
        val shown = (live.ifEmpty { states }).take(MAX_INVENTORY_TABS)
        return buildString {
            for (state in shown) {
                val where = when {
                    state.tabId == activeTabId -> "active"
                    state.kind == BrowserTabKind.BACKGROUND -> "background"
                    else -> "foreground"
                }
                val purpose = state.purpose.ifBlank { "(no purpose)" }
                val host = hostOf(state.url).ifBlank { "(blank)" }
                appendLine("- ${state.tabId} · $purpose · $host · $where")
            }
            if (savedCount > 0) {
                appendLine("- (+$savedCount saved tab, tap/switch par khulenge)")
            }
        }.trimEnd()
    }
}
