package com.jarvis.autonomous.data

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * 1.35.0 (chat sections + export, design
 * CHAT_SECTIONS_EXPORT_DESIGN_2026-12-07.md §1–§2): a section is a run
 * of consecutive chat turns about one topic or one task. Pure core —
 * no Android imports, so the kotlinc+JUnit harness can test it.
 * Storage lives in the Jarvis Store: `chat_sections` (one row per
 * section) and `chat_archive` (dropped turns, verbatim, bounded).
 * Chat content is never synced to the hub; export adds no sync path.
 */
data class ChatSection(
    val id: String,
    val title: String,
    val createdAtMs: Long
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("createdAtMs", createdAtMs)
    }

    companion object {
        fun fromJson(obj: JSONObject?): ChatSection? {
            if (obj == null) return null
            val id = obj.optString("id", "")
            val title = obj.optString("title", "")
            if (id.isBlank() || title.isBlank()) return null
            return ChatSection(id, title, obj.optLong("createdAtMs", 0L))
        }
    }
}

/** Encode/decode for the `chat_sections` Store section. */
object ChatSectionStore {
    const val MIGRATION_TITLE = "Purani baat-cheet"

    fun encode(sections: List<ChatSection>): JSONObject {
        val arr = JSONArray()
        sections.forEach { arr.put(it.toJson()) }
        return JSONObject().apply { put("sections", arr) }
    }

    fun decode(obj: JSONObject?): List<ChatSection> {
        val arr = obj?.optJSONArray("sections") ?: return emptyList()
        val out = ArrayList<ChatSection>()
        for (i in 0 until arr.length()) {
            ChatSection.fromJson(arr.optJSONObject(i))?.let { out.add(it) }
        }
        return out
    }

    fun newId(nowMs: Long, n: Int): String = "sec-$nowMs-$n"
}

/**
 * 1.68.0 (§5.2) — pure section operations the side panel and the
 * repository share, so the harness tests the real rules (no
 * Android imports — same as the rest of this file).
 *
 * Delete rule: deleting a section deletes its messages too. A
 * blank message sectionId counts under the FIRST section (§4.1),
 * so deleting the first section deletes those lines as well.
 * The migration section ("Purani baat-cheet") can be renamed but
 * NEVER deleted — it holds pre-section history. Unknown id →
 * nothing deleted. The repository delegates its [deleteSection]
 * here and maps the kept indices back onto the chat history.
 */
object ChatSectionOps {
    /**
     * Delete [sectionId] from [sections] and drop its messages.
     * [messageSectionIds] is the history's sectionId per entry,
     * in order. Returns the kept sections + the kept message
     * INDICES (in order), or null when nothing was deleted.
     */
    fun deleteSectionPure(
        sections: List<ChatSection>,
        messageSectionIds: List<String>,
        sectionId: String
    ): Pair<List<ChatSection>, List<Int>>? {
        val section = sections.firstOrNull { it.id == sectionId } ?: return null
        if (section.title == ChatSectionStore.MIGRATION_TITLE) return null
        val firstId = sections.firstOrNull()?.id ?: ""
        val keptIndices = messageSectionIds.indices.filter { idx ->
            messageSectionIds[idx].ifBlank { firstId } != sectionId
        }
        return sections.filter { it.id != sectionId } to keptIndices
    }

    /** Side panel order (§5.3): latest chat first. */
    fun latestFirst(sections: List<ChatSection>): List<ChatSection> =
        sections.reversed()

    /** Side panel search (§5.3): filters TITLES only, case-insensitive. */
    fun filterSectionsByTitle(
        sections: List<ChatSection>,
        query: String
    ): List<ChatSection> {
        val q = query.trim().lowercase()
        if (q.isBlank()) return sections
        return sections.filter { it.title.lowercase().contains(q) }
    }
}

/**
 * Section titles (§1.3): primary = ChatSummary of the first user turn,
 * shortened to ≤ 6 words; fallback = top 2 keywords; last resort =
 * date label — never blank, never guessed. No LLM call in v1.
 */
object ChatSectionTitles {
    const val MAX_TITLE_WORDS = 6

    fun titleFor(firstUserTurn: String, nowMs: Long): String {
        val summary = ChatSummary.summarize(firstUserTurn, "")
        val shortened = shortenToWords(summary, MAX_TITLE_WORDS)
        if (shortened.isNotBlank()) return shortened
        val keywords = MemoryKeywords.extract(firstUserTurn).take(2)
        if (keywords.isNotEmpty()) return keywords.joinToString(" ")
        return dateLabel(nowMs)
    }

    fun shortenToWords(text: String, maxWords: Int): String {
        val words = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return ""
        return words.take(maxWords).joinToString(" ")
    }

    /** "7 Dec • subah" — hour bucket in the user's words. */
    fun dateLabel(nowMs: Long): String {
        val date = SimpleDateFormat("d MMM", Locale.ENGLISH).format(Date(nowMs))
        val hour = SimpleDateFormat("H", Locale.getDefault()).format(Date(nowMs)).toIntOrNull() ?: 12
        val part = when (hour) {
            in 5..11 -> "subah"
            in 12..16 -> "dopahar"
            in 17..20 -> "shaam"
            else -> "raat"
        }
        return "$date • $part"
    }
}

/**
 * Section detection (§1.2) — deterministic, zero AI call. Signals in
 * priority order: task → explicit command → day change → 4h idle gap →
 * keyword shift (zero overlap across 3 consecutive user turns).
 * System/assistant turns never start a section; they only update the
 * last-turn clock (via [noteTurn]).
 */
class SectionDetector {
    data class Decision(
        val newSection: Boolean,
        val title: String,
        val reason: String,
        /** The new section was started by an explicit command — retitle
         *  it from the NEXT user turn instead of the command itself. */
        val retitleFromNextTurn: Boolean = false,
        /** Set when the current user turn should retitle the running
         *  section (a pending explicit-command section). */
        val retitleTitle: String? = null
    )

    companion object {
        const val GAP_MS = 4L * 60 * 60 * 1000
        const val KEYWORD_STREAK_THRESHOLD = 3
        const val COMMAND_TITLE = "Naya section"
    }

    private var currentTaskId: String? = null
    private val keywordQueue: ArrayDeque<Set<String>> = ArrayDeque()
    private var zeroOverlapStreak: Int = 0
    private var lastTurnMs: Long = -1L
    private var lastDayKey: String? = null
    private var retitlePending: Boolean = false

    /** Seed from restored history: last 3 user turns + last turn clock. */
    fun seedFrom(lastUserTurns: List<Pair<String, Long>>, lastTurnMs: Long, currentTaskId: String? = null) {
        this.currentTaskId = currentTaskId
        keywordQueue.clear()
        lastUserTurns.takeLast(3).forEach { (text, _) ->
            val kws = MemoryKeywords.extract(text).toSet()
            if (kws.isNotEmpty()) keywordQueue.addLast(kws)
        }
        zeroOverlapStreak = 0
        this.lastTurnMs = lastTurnMs
        lastDayKey = if (lastTurnMs > 0) dayKey(lastTurnMs) else null
        retitlePending = false
    }

    /** Arm a retitle from the next user turn (the "+" chip: the new
     *  empty section is titled from the next turn's text). */
    fun armRetitle() {
        retitlePending = true
    }

    /** Any turn (user / Jarvis / System) — updates the idle-gap clock. */
    fun noteTurn(tsMs: Long) {
        if (tsMs > lastTurnMs) lastTurnMs = tsMs
    }

    fun onUserTurn(text: String, tsMs: Long, taskId: String?, taskTitle: String?): Decision {
        // Pending retitle (explicit-command section): this turn names it.
        if (retitlePending) {
            retitlePending = false
            val title = ChatSectionTitles.titleFor(text, tsMs)
            updateClock(tsMs)
            mergeKeywords(text)
            return Decision(newSection = false, title = "", reason = "retitle", retitleTitle = title)
        }
        // 1. Task signal (strongest, 1.34.0-dependent, optional).
        if (taskId != null) {
            if (taskId != currentTaskId) {
                currentTaskId = taskId
                resetKeywordState(text)
                updateClock(tsMs)
                val title = if (!taskTitle.isNullOrBlank()) {
                    ChatSectionTitles.titleFor(taskTitle, tsMs)
                } else {
                    ChatSectionTitles.titleFor(text, tsMs)
                }
                return Decision(newSection = true, title = title, reason = "task")
            }
            // Same task continues: keyword split is suppressed (the
            // task's turns stay one section), but day/gap still split.
            val daySplit = dayKey(tsMs) != lastDayKey && lastDayKey != null
            val gapSplit = lastTurnMs > 0 && tsMs - lastTurnMs > GAP_MS
            if (daySplit || gapSplit) {
                resetKeywordState(text)
                updateClock(tsMs)
                val title = if (!taskTitle.isNullOrBlank()) {
                    ChatSectionTitles.titleFor(taskTitle, tsMs)
                } else {
                    ChatSectionTitles.titleFor(text, tsMs)
                }
                return Decision(newSection = true, title = title, reason = if (daySplit) "day" else "gap")
            }
            updateClock(tsMs)
            mergeKeywords(text)
            return Decision(newSection = false, title = "", reason = "task-continue")
        }
        currentTaskId = null
        // 5. Explicit user command — new section now, title from the
        //    NEXT user turn (the command itself is a poor title).
        if (isNewSectionCommand(text)) {
            retitlePending = true
            resetKeywordState(text)
            updateClock(tsMs)
            return Decision(newSection = true, title = COMMAND_TITLE, reason = "command", retitleFromNextTurn = true)
        }
        // 4. Day change — always a new section.
        if (lastDayKey != null && dayKey(tsMs) != lastDayKey) {
            resetKeywordState(text)
            updateClock(tsMs)
            return Decision(newSection = true, title = ChatSectionTitles.titleFor(text, tsMs), reason = "day")
        }
        // 3. Idle gap > 4h — a new sitting.
        if (lastTurnMs > 0 && tsMs - lastTurnMs > GAP_MS) {
            resetKeywordState(text)
            updateClock(tsMs)
            return Decision(newSection = true, title = ChatSectionTitles.titleFor(text, tsMs), reason = "gap")
        }
        // 2. Topic shift — zero significant-keyword overlap across 3
        //    consecutive user turns. A turn with no significant
        //    keywords ("ok", "haan") is no signal either way.
        val keywords = MemoryKeywords.extract(text).toSet()
        if (keywords.isNotEmpty()) {
            val sectionKeywords = keywordQueue.flatMap { it }.toSet()
            if (sectionKeywords.isNotEmpty() && keywords.intersect(sectionKeywords).isEmpty()) {
                zeroOverlapStreak++
                if (zeroOverlapStreak >= KEYWORD_STREAK_THRESHOLD) {
                    resetKeywordState(text)
                    updateClock(tsMs)
                    return Decision(newSection = true, title = ChatSectionTitles.titleFor(text, tsMs), reason = "topic")
                }
                // Zero-overlap turn does NOT join the section's
                // keyword set — else the next turn would overlap it.
                updateClock(tsMs)
                return Decision(newSection = false, title = "", reason = "topic-drift")
            }
            zeroOverlapStreak = 0
            mergeKeywords(text)
        }
        updateClock(tsMs)
        return Decision(newSection = false, title = "", reason = "continue")
    }

    fun isNewSectionCommand(text: String): Boolean {
        val t = text.trim().lowercase()
        return t.contains("naya section") || t.contains("alag topic") || t.contains("naya chat")
    }

    private fun dayKey(tsMs: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(tsMs))

    private fun updateClock(tsMs: Long) {
        if (tsMs > lastTurnMs) lastTurnMs = tsMs
        lastDayKey = dayKey(tsMs)
    }

    private fun mergeKeywords(text: String) {
        val kws = MemoryKeywords.extract(text).toSet()
        if (kws.isEmpty()) return
        keywordQueue.addLast(kws)
        while (keywordQueue.size > 3) keywordQueue.removeFirst()
    }

    private fun resetKeywordState(text: String) {
        keywordQueue.clear()
        zeroOverlapStreak = 0
        val kws = MemoryKeywords.extract(text).toSet()
        if (kws.isNotEmpty()) keywordQueue.addLast(kws)
    }
}

/**
 * Archive bound (§2.2): 500 entries / ~1 MB, whichever hits first,
 * oldest-first prune. Pruned turns were already summarised when they
 * first dropped off the live 80 (chatTrimHook), so nothing is lost
 * silently.
 */
object ChatArchivePolicy {
    const val MAX_ENTRIES = 500
    const val MAX_BYTES = 1_000_000

    fun trim(arr: JSONArray): JSONArray {
        if (arr.length() <= MAX_ENTRIES && approxBytes(arr) <= MAX_BYTES) return arr
        val sizes = (0 until arr.length()).map { i ->
            arr.opt(i)?.toString()?.toByteArray(Charsets.UTF_8)?.size ?: 0
        }
        var total = sizes.sum()
        var drop = 0
        while (drop < arr.length() &&
            (arr.length() - drop > MAX_ENTRIES || total > MAX_BYTES)
        ) {
            total -= sizes[drop]
            drop++
        }
        val out = JSONArray()
        for (i in drop until arr.length()) out.put(arr.opt(i))
        return out
    }

    fun approxBytes(arr: JSONArray): Int =
        arr.toString().toByteArray(Charsets.UTF_8).size
}
