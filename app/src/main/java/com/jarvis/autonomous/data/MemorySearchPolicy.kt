package com.jarvis.autonomous.data

/**
 * M4 (1.47.0-PRO) — memory search screen policy: the provider seams
 * + result merging for "search karke yaad dilao".
 *
 * The screen searches four legs and shows them as separate sections:
 *  1. Keyword hits — [DocumentMemoryStore.search] (always available,
 *     exact-match leg, unchanged from I1).
 *  2. Semantic hits — M1's [SemanticMemoryCoordinator] (local
 *     sqlite-vec + bge-small, 1.40.0, PR #48). M1 is merged: the
 *     screen's default [SemanticSearchProvider] IS the real M1
 *     adapter — `SemanticMemoryCoordinator.getInstance(ctx)
 *     .semanticDocHits(q, topK)` mapped to [SemanticDocHit]
 *     (refId -> docId, chunkIndex, similarity, source). The
 *     [NoopSemanticSearchProvider] remains for tests (and for a
 *     call site that passes it explicitly) — the section is
 *     honestly empty only then, never faked.
 *  3. Field hits — M2's FieldStore (landed in 1.45.0). Same
 *     seam: the screen's default [FieldSearchProvider] queries
 *     the field store by name/label; [NoopFieldSearchProvider]
 *     remains for tests.
 *  4. Archived docs — [MemoryArchiveIndex] entries whose title
 *     matches the query (local only, no text — the hub holds the
 *     redacted summary).
 *
 * 1.67.0 (S9): the two stale comments above ("M1 is NOT merged
 * yet", "FieldStore (1.45.0, not built yet)") are fixed — both
 * merged long ago. The screen defaults are the real adapters
 * now (see MemorySearchScreen); the call-site overrides in
 * TrainedJarvisScreen stay untouched.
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
     * 1.67.0 (S9): default-provider resolution for
     * [MemorySearchScreen]. The screen's provider parameters
     * default to null ("no explicit provider") and resolve to
     * the real M1/M2 adapters the screen builds from
     * `LocalContext`. An explicit provider — including an
     * explicit Noop in a test — always wins over the real one.
     * Pure, so the harness tests it on a plain JVM; the
     * Android-bound adapter construction itself is covered by
     * the CI compile + phone check C19-1.
     */
    fun resolveSemanticProvider(
        provided: SemanticSearchProvider?,
        real: SemanticSearchProvider
    ): SemanticSearchProvider = provided ?: real

    /** Same as [resolveSemanticProvider], for the fields leg. */
    fun resolveFieldProvider(
        provided: FieldSearchProvider?,
        real: FieldSearchProvider
    ): FieldSearchProvider = provided ?: real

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
