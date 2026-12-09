package com.jarvis.autonomous.data

/**
 * 1.40.0 (M1) — Local semantic memory: the pure interfaces the
 * coordinator talks to. No Android, no native code, no network —
 * harness-compiled, so the coordinator and its tests run in the
 * pure-JVM harness while the real implementations
 * (KsqliteVectorStore, SentenceEmbeddingsEmbedder) stay CI-gated.
 */

/** One vector-store hit: the reference + the cosine similarity
 *  (1 - distance; 1.0 = identical, 0 = unrelated, negative = opposite). */
data class VectorHit(
    val rowid: Long,
    val refId: String,
    val kind: String,
    val chunkIndex: Int,
    val source: String,
    val similarity: Double
)

/** A vector store: embeddings in, nearest neighbours out. */
interface VectorStore {
    /** Opens (creating) the DB + schema. Returns false on failure. */
    fun open(): Boolean

    /** Inserts (replacing any existing row for the same ref/kind/
     *  chunk) one embedding. Returns false on failure. */
    fun upsert(
        refId: String,
        kind: String,
        chunkIndex: Int,
        source: String,
        embedding: FloatArray
    ): Boolean

    /** Nearest neighbours of [queryEmbedding], best-first, at most
     *  [topK]. Empty on failure or when the store is empty. */
    fun search(queryEmbedding: FloatArray, topK: Int): List<VectorHit>

    /** Deletes every vector for [refId] (doc or turn). */
    fun deleteForRef(refId: String): Boolean

    /** Number of stored vectors (0 when closed / on failure). */
    fun count(): Int

    fun close()
}

/** An embedder: text in, one 384-dim L2-normalised vector out. */
interface Embedder {
    /** True once init has succeeded and [encode] will work. */
    val isReady: Boolean

    /** One 384-dim embedding for [text], L2-normalised, or null
     *  when the model is not ready / the encode fails. Never throws. */
    suspend fun encode(text: String): FloatArray?
}
