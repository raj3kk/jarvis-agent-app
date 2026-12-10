package com.jarvis.autonomous.data

/**
 * M4 (1.47.0-PRO) — "Jarvis never forgets" caps + eviction policy.
 *
 * The old caps (50 docs / 4 MB, FIFO eviction, oldest first) contradicted
 * "never forgets": a document Jarvis saw once could be silently evicted
 * and forgotten. M4 raises the caps and makes eviction pin-aware:
 *
 * - 500 docs max (was 50), 20 MB total (was 4 MB) — storage-based.
 *   The byte cap binds first: 500 docs x 100k chars is ~50 MB worst
 *   case, so a store can never actually hold 500 full-size docs.
 * - Pinned docs are NEVER evicted. When every doc is pinned (or no
 *   unpinned doc is old enough to free), the cap goes SOFT: the new
 *   doc still saves. Losing a new memory to protect an old cap would
 *   be the same "forgetting" bug in reverse.
 * - Evicted docs are not silently lost: the store records them in the
 *   archive index ([MemoryArchiveIndex]) and hands the full records
 *   back in [SaveResult.evictedRecords] so the ingest path can push a
 *   redacted summary to the hub.
 *
 * Pure Kotlin, no Android — harness-tested. The store owns the
 * constants; this object owns the selection so the rule is testable
 * without a store instance.
 */
object MemoryCapsPolicy {

    /** Was 50. A 500-doc store is still small (see MAX_TOTAL_BYTES). */
    const val MAX_DOCUMENTS = 500

    /** Was 4 MB. Storage-based cap — this is the binding constraint. */
    const val MAX_TOTAL_BYTES = 20L * 1024L * 1024L // 20 MB

    /** Per-doc char cap, unchanged from I1. */
    const val MAX_TEXT_CHARS = 100_000

    /** One eviction candidate: the fields the policy needs, nothing more. */
    data class DocSize(
        val id: String,
        val createdAtMs: Long,
        val byteSize: Long,
        val pinned: Boolean
    )

    /**
     * Ordered ids to evict so the store fits [countCap] docs and
     * [byteCap] bytes after adding a doc of [newDocBytes]. Oldest
     * unpinned first; pinned docs are never selected. Returns empty
     * when nothing needs evicting — or when nothing CAN be evicted
     * (all pinned): the caller then saves anyway (soft cap).
     */
    fun selectEvictions(
        existing: List<DocSize>,
        newDocBytes: Long,
        countCap: Int = MAX_DOCUMENTS,
        byteCap: Long = MAX_TOTAL_BYTES
    ): List<String> {
        val candidates = existing.filter { !it.pinned }.sortedBy { it.createdAtMs }
        val evicted = ArrayList<String>()
        var count = existing.size
        var totalBytes = existing.sumOf { it.byteSize }
        var i = 0
        // Count cap first (oldest first), then the byte cap.
        while (count >= countCap && i < candidates.size) {
            evicted.add(candidates[i].id)
            count--
            totalBytes -= candidates[i].byteSize
            i++
        }
        while (totalBytes + newDocBytes > byteCap && i < candidates.size) {
            evicted.add(candidates[i].id)
            totalBytes -= candidates[i].byteSize
            i++
        }
        return evicted
    }

    /** UI label: "312/500 · 6.2 MB / 20 MB · 3 pinned". */
    fun formatCapLabel(docCount: Int, totalBytes: Long, pinnedCount: Int): String {
        val mb = totalBytes / (1024.0 * 1024.0)
        val mbText = if (mb >= 10) "%.0f".format(mb) else "%.1f".format(mb)
        return "$docCount/$MAX_DOCUMENTS · $mbText MB / 20 MB · $pinnedCount pinned"
    }
}
