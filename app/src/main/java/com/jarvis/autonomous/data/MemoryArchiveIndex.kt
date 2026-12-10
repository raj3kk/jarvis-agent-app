package com.jarvis.autonomous.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * M4 (1.47.0-PRO) — archive index: the durable record of every
 * document the store evicted, so nothing is ever silently lost.
 *
 * An eviction writes one entry here (local file
 * `device-memory/archive-index.json`, via the [DocumentStorage] seam)
 * BEFORE the hub push is attempted; the ingest path then marks
 * `hubPushed = true` once the redacted summary lands on the hub
 * ([TrainedIngestion] archive path). An entry with hubPushed=false
 * means "archived locally, hub push failed or never ran" — the
 * content survives in the hub only when hubPushed is true, and the
 * local entry is the proof of what was evicted, when, and from where.
 *
 * The index itself is capped ([MAX_ENTRIES], oldest first) so it can
 * never grow without bound; dropping an old index entry does not
 * delete the hub copy. Full doc text is NEVER stored here — title +
 * source + timestamps only (the hub holds the redacted summary).
 *
 * Pure Kotlin (org.json only), no Android — harness-tested.
 */
data class ArchivedDoc(
    val id: String,
    val title: String,
    val source: String,
    val createdAtMs: Long,
    val archivedAtMs: Long,
    val charCount: Int,
    val hubPushed: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("source", source)
        put("createdAtMs", createdAtMs)
        put("archivedAtMs", archivedAtMs)
        put("charCount", charCount)
        put("hubPushed", hubPushed)
    }

    companion object {
        fun fromJson(obj: JSONObject): ArchivedDoc? {
            return try {
                val id = obj.optString("id", "")
                val title = obj.optString("title", "")
                if (id.isBlank() || title.isBlank()) return null
                ArchivedDoc(
                    id = id,
                    title = title,
                    source = obj.optString("source", "pasted").ifBlank { "pasted" },
                    createdAtMs = obj.optLong("createdAtMs", 0L),
                    archivedAtMs = obj.optLong("archivedAtMs", 0L),
                    charCount = obj.optInt("charCount", 0),
                    hubPushed = obj.optBoolean("hubPushed", false)
                )
            } catch (e: Exception) {
                null
            }
        }
    }
}

object MemoryArchiveIndex {

    /** The index is metadata-only; 1000 entries is far above any
     *  realistic eviction count at the 500-doc / 20 MB caps. */
    const val MAX_ENTRIES = 1000

    fun toJson(entries: List<ArchivedDoc>): String {
        val arr = JSONArray()
        for (entry in entries) arr.put(entry.toJson())
        return JSONObject().apply {
            put("schemaVersion", 1)
            put("entries", arr)
        }.toString()
    }

    /** Fail-closed: corrupt / wrong-version / null input -> empty list,
     *  never a crash, never a partial index. */
    fun fromJson(raw: String?): List<ArchivedDoc> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val obj = JSONObject(raw)
            if (obj.optInt("schemaVersion", -1) != 1) return emptyList()
            val arr = obj.optJSONArray("entries") ?: return emptyList()
            val out = ArrayList<ArchivedDoc>()
            for (i in 0 until arr.length()) {
                val entryObj = arr.optJSONObject(i) ?: continue
                ArchivedDoc.fromJson(entryObj)?.let { out.add(it) }
            }
            out.sortedByDescending { it.archivedAtMs }
        }.getOrDefault(emptyList())
    }

    /**
     * Adds [newEntries], newest first, deduped by id (an id already
     * present keeps its FIRST entry — an eviction is recorded once).
     * Capped at [MAX_ENTRIES] (oldest entries drop; the hub copy
     * survives).
     */
    fun add(entries: List<ArchivedDoc>, newEntries: List<ArchivedDoc>): List<ArchivedDoc> {
        val seen = entries.map { it.id }.toHashSet()
        val merged = ArrayList(entries)
        for (entry in newEntries) {
            if (seen.add(entry.id)) merged.add(entry)
        }
        return merged.sortedByDescending { it.archivedAtMs }.take(MAX_ENTRIES)
    }

    /** Marks [ids] as hub-pushed; entries not in [ids] are untouched. */
    fun markPushed(entries: List<ArchivedDoc>, ids: Set<String>): List<ArchivedDoc> {
        if (ids.isEmpty()) return entries
        return entries.map {
            if (it.id in ids) it.copy(hubPushed = true) else it
        }
    }
}
