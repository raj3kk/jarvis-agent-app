package com.jarvis.autonomous.data

/**
 * M4 (1.47.0-PRO) — memory search screen policy: the provider seams
 * + result merging for "search karke yaad dilao".
 *
 * The screen searches four legs and shows them as separate sections:
 *  1. Keyword hits — [DocumentMemoryStore.search] (always available,
 *     exact-match leg, unchanged from I1).
 *  2. Semantic hits — M1's [SemanticMemoryCoordinator] (local
 *     sqlite-vec + bge-small, 1.40.0, PR #48). M1 is NOT merged yet,
 *     so this branch cannot reference its classes: the screen takes a
 *     [SemanticSearchProvider] (default [NoopSemanticSearchProvider]).
 *     At M1-merge time the adapter is one line —
 *     `SemanticMemoryCoordinator.getInstance(ctx).semanticDocHits(q, topK)`
 *     mapped to [SemanticDocHit] (refId -> docId, chunkIndex,
 *     similarity, source; see 1.47.0 BUILD_NOTES for the exact
 *     wiring). Until then the section is honestly empty, never faked.
 *  3. Field hits — M2's FieldStore (1.45.0, not built yet). Same
 *     seam: [FieldSearchProvider] (default [NoopFieldSearchProvider]).
 *     At M2-merge time the adapter queries the field store by
 *     name/label; see BUILD_NOTES.
 *  4. Archived docs — [MemoryArchiveIndex] entries whose title
 *     matches the query (local only, no text — the hub holds the
 *     redacted summary).
 *
 * Pure Kotlin, no Android — harness-tested. The screen resolves
 * semantic hits to titles/snippets through the lambdas it passes in
 * (the policy never touches the store, so it stays pure).
 */
data class SemanticDocHit(
    val docId: String,
    val chunkIndex: Int,
    val similarity: Double,
    val source: String
)

/** M1 adapter seam. Mirrors SemanticMemoryCoordinator.semanticDocHits
 *  (goal, topK) -> List<SemanticHit{refId, kind, chunkIndex,
 *  similarity, source}>; kind is always "doc" for this leg. */
interface SemanticSearchProvider {
    fun semanticDocHits(query: String, topK: Int): List<SemanticDocHit>
}

object NoopSemanticSearchProvider : SemanticSearchProvider {
    override fun semanticDocHits(query: String, topK: Int): List<SemanticDocHit> =
        emptyList()
}

/** One structured field (M2 FieldStore shape: name, value,
 *  sourceDocId, updatedAtMs, confirmed). The search leg only needs
 *  name + value + a human source label. */
data class FieldHit(
    val name: String,
    val value: String,
    val sourceLabel: String
)

/** M2 adapter seam. At M2-merge time: FieldStore lookup by
 *  name/label, returning matching fields. */
interface FieldSearchProvider {
    fun searchFields(query: String): List<FieldHit>
}

object NoopFieldSearchProvider : FieldSearchProvider {
    override fun searchFields(query: String): List<FieldHit> = emptyList()
}

data class MemorySearchResults(
    val keywordHits: List<DocumentHit>,
    val semanticHits: List<SemanticDocHit>,
    val fieldHits: List<FieldHit>,
    val archivedHits: List<ArchivedDoc>
)

object MemorySearchPolicy {

    /** The search screen asks for more than recall's TOP_K=5. */
    const val SEARCH_TOP_K = 20

    /** Semantic leg size on the screen (M1's default is 3; the screen
     *  shows a few more because the user is browsing, not recalling). */
    const val SEARCH_SEMANTIC_TOP_K = 5

    /**
     * Merges the four legs. A semantic hit whose doc already matched
     * by keyword is dropped (keyword wins — the user already sees
     * that doc with its snippet). Field + archived legs are never
     * deduped against docs (different kinds of answers).
     */
    fun merge(
        keywordHits: List<DocumentHit>,
        semanticHits: List<SemanticDocHit>,
        fieldHits: List<FieldHit>,
        archivedHits: List<ArchivedDoc>
    ): MemorySearchResults {
        val keywordIds = keywordHits.map { it.docId }.toSet()
        val dedupedSemantic = semanticHits.filter { it.docId !in keywordIds }
        return MemorySearchResults(
            keywordHits = keywordHits,
            semanticHits = dedupedSemantic,
            fieldHits = fieldHits,
            archivedHits = archivedHits
        )
    }

    /** Archived entries whose title contains [query]
     *  (case-insensitive). Blank query -> empty, never a dump. */
    fun filterArchived(entries: List<ArchivedDoc>, query: String): List<ArchivedDoc> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        return entries.filter { it.title.contains(q, ignoreCase = true) }
    }

    /** Similarity as a whole percent for the "milta-julta 87%" label. */
    fun similarityPercent(similarity: Double): Int =
        (similarity.coerceIn(0.0, 1.0) * 100).toInt()
}
