package com.jarvis.autonomous.data

import kotlin.math.sqrt

/**
 * 1.40.0 (M1) — Local semantic memory: pure policy + math.
 *
 * Everything in this file is pure Kotlin (no Android, no native
 * code, no network) so the harness + CI unit tests cover it fully.
 * The Android pieces (LocalEmbedder, KsqliteVectorStore,
 * SemanticModelDownloader) live in their own files and are
 * CI-gated; the coordinator (SemanticMemoryCoordinator) calls
 * into them through the [Embedder] / [VectorStore] interfaces.
 *
 * Picks (MEMORY_TOOLS_PLAN_2026-12-09.md, verified 2026-12-09):
 * - Embedder: bge-small-en-v1.5 INT8 (~33 MB, 384-dim, 512 ctx,
 *   MTEB 62.11, MIT) via Sentence-Embeddings-Android v6.1
 *   (ONNX Runtime). Model files are downloaded from HuggingFace
 *   by the app (Wi-Fi-only, resumable, checksum-verified) and
 *   are NEVER bundled in the APK.
 * - Vector store: sqlite-vec 0.1.9 via ksqlite 0.1.6 AAR.
 *   Brute-force exact KNN is fine at Jarvis scale (<=50 docs +
 *   turn summaries). Do NOT use sqlite-vec 0.1.10-alpha (ANN
 *   data-leak bugs admitted) or Vec1 (pre-1.0, watch only).
 * - Hybrid recall: keyword (MemoryIndex / DocumentMemoryStore)
 *   + semantic (sqlite-vec) fused with reciprocal rank fusion
 *   (RRF, k=60), so the LLM gets semantic hits in the same
 *   memory-first context the keyword hits already use.
 * - Local 384-dim != hub Gemini 3072-dim: separate vector
 *   spaces, NO migration between them (do not try to convert).
 */
object SemanticMemoryPolicy {

    // ---- Model identity (pinned — do not change without a release) ----

    /** HuggingFace repo for the INT8 model (BAAI only has FP32). */
    const val MODEL_REPO = "Xenova/bge-small-en-v1.5"

    /** Pinned commit — the download URLs + checksums below are bound to it. */
    const val MODEL_REVISION = "ea104dacec62c0de699686887e3f920caeb4f3e3"

    const val MODEL_NAME = "bge-small-en-v1.5"

    /** Embedding dimension of bge-small-en-v1.5 (384). */
    const val MODEL_DIM = 384

    /** Model context window in tokens (512). Chunks are ~800 chars
     *  (~200 tokens), so a chunk always fits with room to spare. */
    const val MODEL_MAX_TOKENS = 512

    /** ONNX INT8 model file name inside the model dir. */
    const val MODEL_ONNX_FILE = "model_quantized.onnx"

    /** Tokenizer file name inside the model dir. */
    const val TOKENIZER_FILE = "tokenizer.json"

    /** Sub-directory of filesDir holding the downloaded model. */
    const val MODEL_DIR_NAME = "bge-small-en-v1.5"

    /** Pinned download URL for the INT8 ONNX model. */
    const val MODEL_ONNX_URL =
        "https://huggingface.co/Xenova/bge-small-en-v1.5/resolve/" +
            "ea104dacec62c0de699686887e3f920caeb4f3e3/onnx/model_quantized.onnx"

    /** Pinned download URL for the tokenizer. */
    const val TOKENIZER_URL =
        "https://huggingface.co/Xenova/bge-small-en-v1.5/resolve/" +
            "ea104dacec62c0de699686887e3f920caeb4f3e3/tokenizer.json"

    /** SHA-256 of model_quantized.onnx at the pinned revision. */
    const val MODEL_ONNX_SHA256 =
        "6c9c6101a956d62dfb5e7190c538226c0c5bb9cb27b651234b6df063ee7dbfe4"

    /** SHA-256 of tokenizer.json at the pinned revision. */
    const val TOKENIZER_SHA256 =
        "d241a60d5e8f04cc1b2b3e9ef7a4921b27bf526d9f6050ab90f9267a1f9e5c66"

    /** Expected size of model_quantized.onnx (bytes). */
    const val MODEL_ONNX_BYTES = 34_014_426L

    /** Expected size of tokenizer.json (bytes). */
    const val TOKENIZER_BYTES = 711_396L

    /** Sentence-Embeddings-Android config for bge-small-en-v1.5
     *  (from the library's README: bge models need token-type ids
     *  and the "last_hidden_state" output tensor). */
    const val EMBEDDER_USE_TOKEN_TYPE_IDS = true
    const val EMBEDDER_OUTPUT_TENSOR_NAME = "last_hidden_state"

    // ---- Vector store ----

    /** sqlite-vec table holding the embeddings (vec0 virtual table). */
    const val VEC_TABLE = "memory_vectors"

    /** Companion metadata table (rowid-joined to the vec0 table).
     *  The JSON stores stay the source of truth — this table only
     *  maps a vector row back to a doc / turn. */
    const val META_TABLE = "memory_items"

    /** Vector kind stored in the metadata table. */
    const val KIND_DOC = "doc"
    const val KIND_TURN = "turn"

    /** Max chunks embedded per document (first ~40k chars). A doc is
     *  still FULLY keyword-searchable; semantic recall covers the
     *  first 50 chunks. Bounds backfill work (50 docs x 50 chunks). */
    const val MAX_EMBED_CHUNKS_PER_DOC = 50

    /** Max semantic hits surfaced per recall (docs and turns each). */
    const val MAX_SEMANTIC_HITS = 3

    /** Minimum cosine similarity for a semantic hit to surface.
     *  bge-small scores related text ~0.6-0.9; 0.55 keeps clearly
     *  related hits and drops the noise. Tunable from phone feedback. */
    const val MIN_COSINE_SIMILARITY = 0.55

    /** Reciprocal rank fusion constant (k=60, the standard). */
    const val RRF_K = 60.0

    /** Bounded wait for a synchronous semantic recall (the turn path
     *  runs on Main; see SemanticMemoryCoordinator). */
    const val RECALL_TIMEOUT_MS = 250L

    /** How often the backfill persists its progress (every N embeds). */
    const val BACKFILL_CHECKPOINT_EVERY = 10

    // ---- Model download state (pure transitions) ----

    enum class DownloadState {
        NOT_DOWNLOADED,
        DOWNLOADING,
        VERIFYING,
        READY,
        FAILED
    }

    /** Pure: the next state after a download attempt finishes.
     *  [verified] = the SHA-256 matched after the bytes landed. */
    fun nextStateAfterDownload(state: DownloadState, verified: Boolean): DownloadState {
        if (state != DownloadState.DOWNLOADING && state != DownloadState.VERIFYING) return state
        return if (verified) DownloadState.READY else DownloadState.FAILED
    }

    /** Pure: can a download start from [state]? (Only from NOT_DOWNLOADED or FAILED.) */
    fun canStartDownload(state: DownloadState): Boolean =
        state == DownloadState.NOT_DOWNLOADED || state == DownloadState.FAILED

    // ---- Pure math ----

    /** Cosine similarity of two same-length vectors. Returns 0.0
     *  for mismatched lengths, empty vectors, or a zero norm —
     *  never NaN, never throws. */
    fun cosineSimilarity(a: FloatArray, b: FloatArray): Double {
        if (a.size != b.size || a.isEmpty()) return 0.0
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in a.indices) {
            val x = a[i].toDouble()
            val y = b[i].toDouble()
            dot += x * y
            normA += x * x
            normB += y * y
        }
        if (normA <= 0.0 || normB <= 0.0) return 0.0
        return dot / (sqrt(normA) * sqrt(normB))
    }

    /** L2-normalise a vector (unit length). Returns the input
     *  unchanged when its norm is 0 (a zero vector stays zero). */
    fun normalize(v: FloatArray): FloatArray {
        var normSq = 0.0
        for (x in v) normSq += x.toDouble() * x.toDouble()
        if (normSq <= 0.0) return v.copyOf()
        val norm = sqrt(normSq)
        val out = FloatArray(v.size)
        for (i in v.indices) out[i] = (v[i] / norm).toFloat()
        return out
    }

    /**
     * Reciprocal rank fusion over two ranked id lists (keyword and
     * semantic). Each list is best-first; a rank is 1-based. Score =
     * sum over lists of 1 / (k + rank). Duplicates collapse to one
     * entry (the fused score). Returns ids best-first. Empty inputs
     * return empty; an id present in only one list still ranks
     * (by its single-list score).
     */
    fun reciprocalRankFusion(
        keywordRanked: List<String>,
        semanticRanked: List<String>,
        k: Double = RRF_K
    ): List<String> {
        if (keywordRanked.isEmpty() && semanticRanked.isEmpty()) return emptyList()
        val scores = LinkedHashMap<String, Double>()
        fun add(list: List<String>) {
            for ((index, id) in list.withIndex()) {
                val rank = (index + 1).toDouble()
                scores[id] = (scores[id] ?: 0.0) + 1.0 / (k + rank)
            }
        }
        add(keywordRanked)
        add(semanticRanked)
        return scores.entries.sortedByDescending { it.value }.map { it.key }
    }

    /** One resolved semantic doc hit: the chunk text + where it came from. */
    data class ResolvedDocHit(
        val docId: String,
        val title: String,
        val chunkText: String,
        val similarity: Double
    )

    /** One resolved semantic turn hit: the turn summary + where it came from. */
    data class ResolvedTurnHit(
        val turnId: String,
        val summary: String,
        val similarity: Double
    )

    /**
     * Pure: the "milta-julta" line for the DOC card / doc context.
     * Empty when there are no hits. Each hit is one short line
     * (title + snippet), so the LLM sees WHY the doc matched by
     * meaning, not just by keyword.
     */
    fun buildSemanticDocContext(hits: List<ResolvedDocHit>): String {
        if (hits.isEmpty()) return ""
        val lines = StringBuilder()
        lines.append("Milta-julta yaad (matlab se mila, keyword se nahi):")
        for (hit in hits.take(MAX_SEMANTIC_HITS)) {
            val snippet = hit.chunkText.replace(Regex("\\s+"), " ").trim().take(200)
            lines.append("\n- [${hit.title.take(60)}] $snippet")
        }
        return lines.toString()
    }

    /**
     * Pure: the "milta-julta" line for the turn-memory context.
     * Empty when there are no hits.
     */
    fun buildSemanticTurnContext(hits: List<ResolvedTurnHit>): String {
        if (hits.isEmpty()) return ""
        val joined = hits.take(MAX_SEMANTIC_HITS).joinToString(" | ") {
            it.summary.replace(Regex("\\s+"), " ").trim().take(120)
        }
        return "Milta-julta yaad: $joined"
    }
}
