package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln

/**
 * S5 — Indexed memory recall (JarvisAgentApp 1.4.0, memory-first).
 *
 * The engine must search memory BEFORE planning, but it must not
 * full-scan all turns each time. This file is the index that makes
 * that possible: keyword -> turn ids, maintained incrementally as
 * turns are summarized.
 *
 * COMPLEXITY CLAIM (honest):
 * - indexTurn(id, summary): O(keywords in that one turn). Old
 *   keywords for the same id are removed via the stored per-turn
 *   keyword list, so re-indexing never scans the whole index.
 * - search(query): O(postings of the query's keywords). Each query
 *   keyword does one HashMap lookup into the inverted index; overlap
 *   counts are tallied only over the posting lists that were actually
 *   hit. The final sort covers MATCHED candidates only, then takes
 *   the top 5 — it never sorts all turns. So search is
 *   O(query keywords + matched postings + matched log matched),
 *   NOT O(all turns). P3.5 (1.31.0): the tally is a WEIGHTED score
 *   now (IDF per keyword + goal-phrase bonus + recency bonus) —
 *   see rankCandidates; the complexity claim is unchanged.
 * - rebuildIfNeeded(): O(total indexed keywords), and only when the
 *   integrity check finds drift (a summary without keywords, a
 *   keyword entry without a summary, or a posting pointing at a
 *   missing summary). On a healthy index it is a cheap check that
 *   returns false without rebuilding.
 *
 * Storage: a dedicated SharedPreferences file, JSON objects. Local
 * only — indexing and search work fully offline.
 */

/**
 * Pure text-rule summary of a finished turn. No LLM call.
 * Rule: first sentence of the outcome (split on . ! ? or newline);
 * if the outcome is blank, the first sentence of the user command;
 * truncated to 200 chars at a word boundary.
 */
object ChatSummary {

    const val MAX_LENGTH = 200

    fun summarize(userCommand: String, outcome: String): String {
        val source = firstSentence(outcome).ifBlank { firstSentence(userCommand) }
        if (source.isBlank()) return ""
        return truncateAtWord(source.trim(), MAX_LENGTH)
    }

    private fun firstSentence(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        var end = trimmed.length
        for (i in trimmed.indices) {
            val ch = trimmed[i]
            if (ch == '.' || ch == '!' || ch == '?' || ch == '\n') {
                end = i + 1
                break
            }
        }
        return trimmed.substring(0, end).trim()
    }

    private fun truncateAtWord(text: String, maxLength: Int): String {
        if (text.length <= maxLength) return text
        val cut = text.substring(0, maxLength)
        val lastSpace = cut.lastIndexOf(' ')
        if (lastSpace > maxLength / 2) {
            return cut.substring(0, lastSpace).trim() + "…"
        }
        return cut.trim() + "…"
    }
}

/** Keyword extraction: lowercased significant words, stopwords out. */
object MemoryKeywords {

    // English + roman Hinglish stopwords. Kept small on purpose: a
    // word dropped here can never retrieve a turn, so only true
    // filler words are listed — never content words like app names.
    private val STOPWORDS = setOf(
        "a", "an", "the", "and", "or", "but", "if", "then", "so",
        "is", "are", "was", "were", "be", "been", "do", "does",
        "did", "have", "has", "had", "will", "would", "can",
        "could", "should", "please", "pls", "bhai", "jarvis",
        "ka", "ki", "ke", "ko", "se", "par", "pe", "me", "mein",
        "hai", "hain", "tha", "thi", "ho", "hu", "hun", "karo",
        "kar", "do", "de", "lo", "ye", "yeh", "wo", "woh", "kya",
        "kab", "kaise", "kahan", "mera", "meri", "mere", "apna",
        "apni", "tum", "tu", "aap", "ek", "bhi", "hi", "to",
        "aur", "ya", "phir", "ab", "jab", "tab", "zara"
    )

    /** Lowercased significant words of [text], de-duplicated, in order. */
    fun extract(text: String): List<String> {
        val lowered = text.lowercase()
        val parts = lowered.split(Regex("[^\\p{L}\\p{N}]+"))
        val out = ArrayList<String>()
        for (part in parts) {
            if (part.length < 2) continue
            if (part in STOPWORDS) continue
            if (!out.contains(part)) {
                out.add(part)
            }
        }
        return out
    }
}

class MemoryIndex(context: Context) {

    private val prefs: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Indexes (or re-indexes) one turn. The summary is stored so
     * rebuildIfNeeded() can repair the index from local state, and
     * the turn's own keyword list is stored so a re-index can remove
     * exactly its old postings (O(old keywords), no full scan).
     */
    /**
     * 1.81.0 (vc146, per-section partition): every summary is
     * stamped with the chat section it belongs to. Recall for a
     * section sees ONLY that section's summaries; legacy
     * (pre-1.81, unstamped) summaries are stamped once to the
     * section current at first use — the same first-section
     * migration rule as chat history — never leaked everywhere.
     */
    fun indexTurn(id: String, summaryText: String, sectionId: String = "") {
        val cleanId = id.trim()
        val summary = summaryText.trim()
        if (cleanId.isEmpty() || summary.isEmpty()) return
        if (sectionId.isNotBlank()) stampLegacySections(sectionId)
        val summaries = loadStringMap(KEY_SUMMARIES)
        val turnKeywords = loadStringListMap(KEY_TURN_KEYWORDS)
        val index = loadStringListMap(KEY_INDEX)

        val oldKeywords = turnKeywords[cleanId].orEmpty()
        for (keyword in oldKeywords) {
            val postings = index[keyword].orEmpty().filterNot { it == cleanId }
            if (postings.isEmpty()) {
                index.remove(keyword)
            } else {
                index[keyword] = postings
            }
        }

        val keywords = MemoryKeywords.extract(summary)
        for (keyword in keywords) {
            val postings = index[keyword].orEmpty()
            if (!postings.contains(cleanId)) {
                index[keyword] = postings + cleanId
            }
        }
        summaries[cleanId] = summary
        turnKeywords[cleanId] = keywords
        if (sectionId.isNotBlank()) {
            val sections = loadStringMap(KEY_TURN_SECTIONS)
            sections[cleanId] = sectionId
            saveStringMap(KEY_TURN_SECTIONS, sections)
        }

        saveStringMap(KEY_SUMMARIES, summaries)
        saveStringListMap(KEY_TURN_KEYWORDS, turnKeywords)
        saveStringListMap(KEY_INDEX, index)
        saveOrder(cleanId)
    }

    /**
     * Ranked turn ids for [query]: most distinct-query-keyword
     * overlap first, ties broken by most recently indexed. Top 5.
     * Empty query (no significant keywords) returns empty, never a
     * dump of all turns.
     *
     * P3.5 (1.31.0): the ranking is weighted, not a flat overlap
     * count — see rankCandidates. Same signature, same return type;
     * the engine call sites (buildMemoryContext, planContextBlock)
     * are unchanged.
     */
    fun search(query: String, sectionId: String? = null): List<String> {
        val queryKeywords = MemoryKeywords.extract(query)
        if (queryKeywords.isEmpty()) return emptyList()
        if (sectionId.isNullOrBlank()) {
            return rankCandidates(
                queryKeywords, loadStringListMap(KEY_INDEX),
                loadStringMap(KEY_SUMMARIES), loadOrder()
            )
        }
        // Partition BEFORE ranking, so another section's turns
        // can never crowd this section's hits out of the top-K.
        stampLegacySections(sectionId)
        val sections = loadStringMap(KEY_TURN_SECTIONS)
        val mine = sections.filterValues { it == sectionId }.keys
        val summaries = loadStringMap(KEY_SUMMARIES).filterKeys { it in mine }
        val index = loadStringListMap(KEY_INDEX)
            .mapValues { (_, ids) -> ids.filter { it in mine } }
            .filterValues { it.isNotEmpty() }
        return rankCandidates(queryKeywords, index, summaries, loadOrder())
    }

    /** The section a summary belongs to ("" = legacy/unknown). */
    fun sectionOf(id: String): String =
        loadStringMap(KEY_TURN_SECTIONS)[id.trim()] ?: ""

    /** True when [id]'s summary may be recalled inside [sectionId]. */
    fun inSection(id: String, sectionId: String): Boolean =
        sectionId.isBlank() || sectionOf(id) == sectionId

    /**
     * One-time migration: unstamped legacy summaries join
     * [sectionId] (the running section). Idempotent — stamped
     * entries never move.
     */
    fun stampLegacySections(sectionId: String) {
        if (sectionId.isBlank()) return
        val summaries = loadStringMap(KEY_SUMMARIES)
        if (summaries.isEmpty()) return
        val sections = loadStringMap(KEY_TURN_SECTIONS)
        var changed = false
        for (id in summaries.keys) {
            if (sections[id].isNullOrBlank()) {
                sections[id] = sectionId
                changed = true
            }
        }
        if (changed) saveStringMap(KEY_TURN_SECTIONS, sections)
    }

    /**
     * 1.81.0 (DPDP delete): erase one section's summaries +
     * their index postings. Returns how many were removed.
     */
    fun deleteSectionSummaries(sectionId: String): Int {
        if (sectionId.isBlank()) return 0
        val sections = loadStringMap(KEY_TURN_SECTIONS)
        val doomed = sections.filterValues { it == sectionId }.keys
        return deleteSummaries(doomed)
    }

    /** 1.81.0 (DPDP delete): erase every summary. Returns count. */
    fun deleteAllSummaries(): Int =
        deleteSummaries(loadStringMap(KEY_SUMMARIES).keys.toSet())

    private fun deleteSummaries(doomed: Set<String>): Int {
        if (doomed.isEmpty()) return 0
        val summaries = loadStringMap(KEY_SUMMARIES)
        val turnKeywords = loadStringListMap(KEY_TURN_KEYWORDS)
        val index = loadStringListMap(KEY_INDEX)
        val sections = loadStringMap(KEY_TURN_SECTIONS)
        var removed = 0
        for (id in doomed) {
            if (summaries.remove(id) != null) removed++
            for (keyword in turnKeywords.remove(id).orEmpty()) {
                val postings = index[keyword].orEmpty().filterNot { it == id }
                if (postings.isEmpty()) index.remove(keyword) else index[keyword] = postings
            }
            sections.remove(id)
        }
        if (removed > 0) {
            saveStringMap(KEY_SUMMARIES, summaries)
            saveStringListMap(KEY_TURN_KEYWORDS, turnKeywords)
            saveStringListMap(KEY_INDEX, index)
            saveStringMap(KEY_TURN_SECTIONS, sections)
        }
        return removed
    }

    fun getSummary(id: String): String? {
        val summaries = loadStringMap(KEY_SUMMARIES)
        return summaries[id.trim()]
    }

    /** 1.83.0 (vc148, Memory UI): delete ONE memory by id. True when removed. */
    fun deleteOne(id: String): Boolean =
        deleteSummaries(setOf(id.trim())) > 0

    /**
     * 1.83.0 (vc148, Memory UI): edit ONE memory's text in
     * place — same id, same section, keywords re-derived so
     * recall follows the edited words. False when the id is
     * unknown or the new text is blank.
     */
    fun editOne(id: String, newText: String): Boolean {
        val cleanId = id.trim()
        val text = newText.trim()
        if (cleanId.isEmpty() || text.isEmpty()) return false
        if (!loadStringMap(KEY_SUMMARIES).containsKey(cleanId)) return false
        indexTurn(cleanId, text, sectionOf(cleanId))
        return true
    }

    /** 1.83.0 (vc148, Memory UI): id -> section for every summary. */
    fun sectionsById(): Map<String, String> = loadStringMap(KEY_TURN_SECTIONS)

    /**
     * Integrity check + repair. Returns true only when a rebuild
     * actually happened. Healthy index: returns false, no rewrite.
     * Drift triggers: a summary with no keyword entry, a keyword
     * entry with no summary, or a posting naming a missing summary.
     * The rebuild re-derives the inverted index from the stored
     * per-turn keyword lists (local, offline, no re-extraction).
     */
    fun rebuildIfNeeded(): Boolean {
        val summaries = loadStringMap(KEY_SUMMARIES)
        val turnKeywords = loadStringListMap(KEY_TURN_KEYWORDS)
        val index = loadStringListMap(KEY_INDEX)
        var drifted = false
        if (turnKeywords.keys != summaries.keys) {
            drifted = true
        }
        if (!drifted) {
            for (postings in index.values) {
                for (turnId in postings) {
                    if (!summaries.containsKey(turnId)) {
                        drifted = true
                        break
                    }
                }
                if (drifted) break
            }
        }
        if (!drifted) return false

        val rebuilt = HashMap<String, List<String>>()
        for (entry in turnKeywords.entries) {
            val turnId = entry.key
            if (!summaries.containsKey(turnId)) continue
            for (keyword in entry.value) {
                val postings = rebuilt[keyword].orEmpty()
                if (!postings.contains(turnId)) {
                    rebuilt[keyword] = postings + turnId
                }
            }
        }
        val cleanTurnKeywords = HashMap<String, List<String>>()
        for (entry in turnKeywords.entries) {
            if (summaries.containsKey(entry.key)) {
                cleanTurnKeywords[entry.key] = entry.value
            }
        }
        saveStringListMap(KEY_INDEX, rebuilt)
        saveStringListMap(KEY_TURN_KEYWORDS, cleanTurnKeywords)
        return true
    }

    // ------------------------------------------------------------------
    // JSON persistence helpers (dedicated file, local only)
    // ------------------------------------------------------------------

    // R2.6 (1.17.0-PRO): once migrated, the three maps live in the
    // Jarvis Store section SEC_MEMORY_INDEX ({summaries, turnKeywords,
    // index}) instead of jarvis_memory_index prefs. The prefs key
    // maps to its section field name.
    private fun sectionFieldFor(key: String): String? = when (key) {
        KEY_SUMMARIES -> "summaries"
        KEY_TURN_KEYWORDS -> "turnKeywords"
        KEY_INDEX -> "index"
        KEY_TURN_SECTIONS -> "turnSections"
        else -> null
    }

    private fun loadSectionObject(): JSONObject? =
        JarvisStore.getSection(JarvisStore.SEC_MEMORY_INDEX) as? JSONObject

    private fun saveSectionObject(obj: JSONObject) {
        JarvisStore.setSection(JarvisStore.SEC_MEMORY_INDEX, obj)
    }

    /** 1.35.0 (export appendix): the pre-80 one-line summaries —
     *  appendix only, never presented as full text. */
    fun summaries(): Map<String, String> = loadStringMap(KEY_SUMMARIES)

    /** 1.81.0: only [sectionId]'s summaries (export scope). */
    fun summariesInSection(sectionId: String): Map<String, String> {
        if (sectionId.isBlank()) return summaries()
        stampLegacySections(sectionId)
        val sections = loadStringMap(KEY_TURN_SECTIONS)
        return loadStringMap(KEY_SUMMARIES)
            .filterKeys { sections[it] == sectionId }
    }

    private fun loadStringMap(key: String): MutableMap<String, String> {
        if (JarvisStore.isMigrated()) {
            val field = sectionFieldFor(key) ?: return HashMap()
            val out = HashMap<String, String>()
            runCatching {
                val obj = loadSectionObject()?.optJSONObject(field) ?: return@runCatching
                val names = obj.names() ?: return@runCatching
                for (i in 0 until names.length()) {
                    val name = names.getString(i)
                    out[name] = obj.optString(name, "")
                }
            }
            return out
        }
        val raw = prefs.getString(key, "{}") ?: "{}"
        val out = HashMap<String, String>()
        runCatching {
            val obj = JSONObject(raw)
            val names = obj.names() ?: return@runCatching
            for (i in 0 until names.length()) {
                val name = names.getString(i)
                out[name] = obj.optString(name, "")
            }
        }
        return out
    }

    private fun saveStringMap(key: String, map: Map<String, String>) {
        if (JarvisStore.isMigrated()) {
            val field = sectionFieldFor(key) ?: return
            val section = loadSectionObject() ?: JSONObject()
            val obj = JSONObject()
            for (entry in map.entries) {
                obj.put(entry.key, entry.value)
            }
            section.put(field, obj)
            saveSectionObject(section)
            return
        }
        val obj = JSONObject()
        for (entry in map.entries) {
            obj.put(entry.key, entry.value)
        }
        // F28 (1.28.0): commit(), not apply() — this legacy path
        // runs only pre-migration, and the write must be on disk
        // before the caller continues, so a force-kill cannot lose
        // the index. Store path untouched (already fsync-backed).
        prefs.edit().putString(key, obj.toString()).commit()
    }

    private fun loadStringListMap(key: String): MutableMap<String, List<String>> {
        if (JarvisStore.isMigrated()) {
            val field = sectionFieldFor(key) ?: return HashMap()
            val out = HashMap<String, List<String>>()
            runCatching {
                val obj = loadSectionObject()?.optJSONObject(field) ?: return@runCatching
                val names = obj.names() ?: return@runCatching
                for (i in 0 until names.length()) {
                    val name = names.getString(i)
                    val arr = obj.optJSONArray(name)
                    val list = ArrayList<String>()
                    if (arr != null) {
                        for (j in 0 until arr.length()) {
                            val value = arr.optString(j, "")
                            if (value.isNotBlank()) {
                                list.add(value)
                            }
                        }
                    }
                    out[name] = list
                }
            }
            return out
        }
        val raw = prefs.getString(key, "{}") ?: "{}"
        val out = HashMap<String, List<String>>()
        runCatching {
            val obj = JSONObject(raw)
            val names = obj.names() ?: return@runCatching
            for (i in 0 until names.length()) {
                val name = names.getString(i)
                val arr = obj.optJSONArray(name)
                val list = ArrayList<String>()
                if (arr != null) {
                    for (j in 0 until arr.length()) {
                        val value = arr.optString(j, "")
                        if (value.isNotBlank()) {
                            list.add(value)
                        }
                    }
                }
                out[name] = list
            }
        }
        return out
    }

    private fun saveStringListMap(key: String, map: Map<String, List<String>>) {
        if (JarvisStore.isMigrated()) {
            val field = sectionFieldFor(key) ?: return
            val section = loadSectionObject() ?: JSONObject()
            val obj = JSONObject()
            for (entry in map.entries) {
                val arr = JSONArray()
                for (value in entry.value) {
                    arr.put(value)
                }
                obj.put(entry.key, arr)
            }
            section.put(field, obj)
            saveSectionObject(section)
            return
        }
        val obj = JSONObject()
        for (entry in map.entries) {
            val arr = JSONArray()
            for (value in entry.value) {
                arr.put(value)
            }
            obj.put(entry.key, arr)
        }
        // F28 (1.28.0): commit(), not apply() — same reason as
        // saveStringMap above (legacy pre-migration path only).
        prefs.edit().putString(key, obj.toString()).commit()
    }

    private fun loadOrder(): List<String> {
        val raw = prefs.getString(KEY_ORDER, "[]") ?: "[]"
        val out = ArrayList<String>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val value = arr.optString(i, "")
                if (value.isNotBlank()) {
                    out.add(value)
                }
            }
        }
        return out
    }

    private fun saveOrder(latestId: String) {
        val order = loadOrder().filterNot { it == latestId }.toMutableList()
        order.add(latestId)
        val arr = JSONArray()
        for (id in order) {
            arr.put(id)
        }
        // F28 (1.28.0): commit(), not apply() — the turn order is
        // part of the same legacy index persistence (prefs-only,
        // no Store branch), so it gets the same synchronous write.
        prefs.edit().putString(KEY_ORDER, arr.toString()).commit()
    }

    companion object {
        private const val PREFS_NAME = "jarvis_memory_index"
        private const val KEY_SUMMARIES = "turn_summaries_json"
        private const val KEY_TURN_KEYWORDS = "turn_keywords_json"
        private const val KEY_INDEX = "keyword_index_json"
        private const val KEY_TURN_SECTIONS = "turn_sections_json"
        private const val KEY_ORDER = "turn_order_json"
        private const val TOP_K = 5

        /**
         * P3.5 (1.31.0) — weighted ranking over the existing
         * turn-keyword index. Pure (no Context, no I/O), so the
         * JVM harness tests it directly; search() is the thin
         * storage wrapper around it.
         *
         * Score for a turn = sum over its matched query keywords of
         * an IDF weight + a goal-phrase bonus + a recency bonus:
         * - Keyword weight: 1 + ln(totalTurns / postingCount).
         *   A rare keyword (one turn carries "flipify") outweighs
         *   a common one (every turn carries "kaam") — the posting
         *   lists already in the index give the document frequency
         *   for free. A keyword every turn carries weighs exactly
         *   1.0; a keyword one turn in fifty carries weighs ~4.9.
         * - Goal-phrase bonus (+0.75): two consecutive goal
         *   keywords appear in order in the turn summary ("flipify
         *   dealer" as a phrase beats the same two words scattered
         *   in a long summary).
         * - Recency bonus (max +0.5): linear in the turn's position
         *   in [order] (oldest 0, newest 0.5). It is deliberately
         *   smaller than the weakest keyword weight (1.0), so
         *   recency breaks ties and nudges — it never outweighs a
         *   real keyword match. A turn with no keyword match still
         *   never ranks (no score entry is created for it).
         * Ties after scoring break by recency, then deterministically.
         * Complexity: O(query keywords + matched postings + matched
         * log matched + matched * summary length) — the summary scan
         * is bounded (summaries are ≤200 chars), and the final sort
         * still covers MATCHED candidates only, never all turns.
         */
        const val RECENCY_MAX_BONUS = 0.5
        const val PHRASE_BONUS = 0.75

        fun rankCandidates(
            queryKeywords: List<String>,
            postings: Map<String, List<String>>,
            summaries: Map<String, String>,
            order: List<String>
        ): List<String> {
            if (queryKeywords.isEmpty()) return emptyList()
            val totalTurns = maxOf(order.size, summaries.size).coerceAtLeast(1)
            val scores = HashMap<String, Double>()
            for (keyword in queryKeywords) {
                val postingList = postings[keyword].orEmpty()
                if (postingList.isEmpty()) continue
                val weight = 1.0 + ln(totalTurns.toDouble() / postingList.size)
                for (turnId in postingList) {
                    scores[turnId] = (scores[turnId] ?: 0.0) + weight
                }
            }
            if (scores.isEmpty()) return emptyList()
            val recency = HashMap<String, Int>()
            for (i in order.indices) {
                recency[order[i]] = i
            }
            val recencyDenom = maxOf(1, order.size - 1)
            val phrases = queryKeywords.zipWithNext { a, b -> "$a $b" }
            for (turnId in scores.keys) {
                var bonus = 0.0
                if (phrases.isNotEmpty()) {
                    val summary = summaries[turnId]?.lowercase().orEmpty()
                    for (phrase in phrases) {
                        if (summary.contains(phrase)) {
                            bonus = PHRASE_BONUS
                            break
                        }
                    }
                }
                val pos = recency[turnId] ?: -1
                val recencyBonus =
                    if (pos >= 0) RECENCY_MAX_BONUS * (pos.toDouble() / recencyDenom) else 0.0
                scores[turnId] = (scores[turnId] ?: 0.0) + bonus + recencyBonus
            }
            val ranked = scores.keys.sortedWith(
                compareByDescending<String> { scores[it] ?: 0.0 }
                    .thenByDescending { recency[it] ?: -1 }
            )
            return ranked.take(TOP_K)
        }
    }
}
