package com.jarvis.autonomous.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 1.40.0 (M1) — Local semantic memory coordinator.
 *
 * Process singleton (`getInstance`). Owns the embedder + vector
 * store (built lazily, only once the model is downloaded) and the
 * backfill. Every public method is best-effort and fail-closed:
 * when the model is not downloaded / not ready, recall returns
 * empty and indexing is a no-op — keyword recall never waits on
 * it and never breaks because of it.
 *
 * Threading: the turn path runs on Main (the service's scope is
 * Dispatchers.Main) and the memory context is built synchronously
 * there, so [semanticDocHits]/[semanticTurnHits] are SYNCHRONOUS
 * with a bounded wait (250 ms, [SemanticMemoryPolicy.RECALL_TIMEOUT_MS]).
 * A bge-small encode of a short query is ~30-80 ms on-device, so
 * the typical block is ~50 ms — the same class as the existing
 * synchronous keyword recall (`documentMemory.search`) on the
 * same path, and noise against the 21.8 s LLM chain. The embed +
 * search run on Dispatchers.Default inside the bounded block;
 * the model LOAD (~200-500 ms) never happens on the turn path —
 * it happens once in the background via [ensureReadyAsync].
 *
 * The JSON stores stay the source of truth: this class never
 * reads doc/turn text itself for recall — it returns hits
 * (refId + chunkIndex + similarity) and the ENGINE resolves them
 * via DocumentMemoryStore / MemoryIndex. Indexing takes the
 * chunks/text from the caller. The backfill takes provider
 * lambdas from the engine for the same reason.
 *
 * Tests: construct with fake [Embedder]/[VectorStore]/
 * [SemanticModelDownloader] + a null context — the context is
 * only touched when building the REAL deps (which tests never do).
 */
class SemanticMemoryCoordinator(
    private val context: Context?,
    embedder: Embedder? = null,
    vectorStore: VectorStore? = null,
    downloader: ModelDownloader? = null,
    backfillStateFile: File? = null
) {

    /** One semantic hit: the reference + where it matched. */
    data class SemanticHit(
        val refId: String,
        val kind: String,
        val chunkIndex: Int,
        val similarity: Double,
        val source: String
    )

    /** One doc to embed during backfill (chunks pre-computed by
     *  the store — the same chunks the keyword index uses). */
    data class DocToEmbed(
        val id: String,
        val title: String,
        val source: String,
        val chunks: List<String>
    )

    companion object {
        @Volatile
        private var instance: SemanticMemoryCoordinator? = null

        fun getInstance(context: Context): SemanticMemoryCoordinator {
            return instance ?: synchronized(this) {
                instance ?: SemanticMemoryCoordinator(context.applicationContext)
                    .also { instance = it }
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var embedderRef: Embedder? = embedder

    @Volatile
    private var storeRef: VectorStore? = vectorStore

    @Volatile
    private var downloaderRef: ModelDownloader? = downloader

    private val backfillState = BackfillState(
        backfillStateFile ?: context?.let { File(it.filesDir, "semantic-backfill.json") }
    )

    init {
        // Load the persisted skip-set once, up front: live indexing
        // (indexDocumentAsync / indexTurnSummaryAsync) adds to the
        // set and saves it, so the set must start from the file —
        // otherwise a live index before the first backfill would
        // overwrite the file with a single id and the next backfill
        // would re-embed everything (wasted work, not corruption —
        // upsert is idempotent — but the skip-set would be useless).
        backfillState.load()
    }

    /** True once the embedder is initialised and the store is open. */
    val isReady: Boolean
        get() = (embedderRef?.isReady == true) && storeRef != null

    private val readyWorkRunning = AtomicBoolean(false)

    private var getDocsFn: () -> List<DocToEmbed> = { emptyList() }
    private var getTurnsFn: () -> List<Pair<String, String>> = { emptyList() }

    // ---- Readiness + backfill ----

    /**
     * Starts (once, in the background) the model download
     * (Wi-Fi-only) -> embedder init -> store open -> backfill of
     * existing docs + turn summaries. Idempotent: a run already in
     * progress is not started twice; a failed run can be retried
     * (the flag clears on failure). Re-runs are cheap — the
     * backfill skip-set makes already-embedded ids a no-op.
     * The lambdas are stored so an internal retry (from a recall
     * that found the embedder not ready) reuses them.
     */
    fun ensureReadyAsync(
        getDocs: () -> List<DocToEmbed> = { emptyList() },
        getTurns: () -> List<Pair<String, String>> = { emptyList() },
        onProgress: (String) -> Unit = {}
    ) {
        getDocsFn = getDocs
        getTurnsFn = getTurns
        if (!readyWorkRunning.compareAndSet(false, true)) return
        scope.launch {
            try {
                // 1. Download (Wi-Fi-only, resumable, verified).
                val dl = downloaderRef ?: context?.let { SemanticModelDownloader(it) }
                    ?.also { downloaderRef = it }
                if (dl == null) return@launch
                val result = dl.downloadIfNeeded { done, total ->
                    onProgress("Semantic model download: $done / $total bytes")
                }
                if (result !is SemanticModelDownloader.ModelDownloadResult.Ready) return@launch
                // 2. Init the embedder (model load, ~200-500 ms).
                // The readBytes is inside runCatching: if the model
                // file vanished between the download check and the
                // init (or is corrupt), the run ends gracefully
                // (flag clears, a later retry can try again) instead
                // of an uncaught exception in the coroutine.
                if (embedderRef?.isReady != true) {
                    val emb = runCatching {
                        SentenceEmbeddingsEmbedder(
                            dl.modelFile().absolutePath,
                            dl.tokenizerFile().readBytes()
                        )
                    }.getOrNull() ?: return@launch
                    if (!emb.init()) return@launch
                    embedderRef = emb
                }
                // 3. Open the vector store.
                if (storeRef == null) {
                    val store = context?.let { KsqliteVectorStore(it) } ?: return@launch
                    if (!store.open()) return@launch
                    storeRef = store
                }
                // 4. Backfill (resumable, skip-set).
                backfill()
            } finally {
                readyWorkRunning.set(false)
            }
        }
    }

    /** Embeds existing docs + turn summaries once (in batches,
     *  resumable via the persisted skip-set). Background only. */
    private suspend fun backfill() {
        val emb = embedderRef ?: return
        val store = storeRef ?: return
        if (!emb.isReady) return
        var sinceCheckpoint = 0
        val docs = runCatching { getDocsFn() }.getOrDefault(emptyList())
        for (doc in docs) {
            val key = "doc:${doc.id}"
            if (backfillState.contains(key)) continue
            for ((i, chunk) in doc.chunks
                .take(SemanticMemoryPolicy.MAX_EMBED_CHUNKS_PER_DOC).withIndex()) {
                val vec = emb.encode(chunk) ?: continue
                store.upsert(doc.id, SemanticMemoryPolicy.KIND_DOC, i, doc.source, vec)
                sinceCheckpoint++
                if (sinceCheckpoint >= SemanticMemoryPolicy.BACKFILL_CHECKPOINT_EVERY) {
                    backfillState.add(key)
                    backfillState.save()
                    sinceCheckpoint = 0
                }
            }
            backfillState.add(key)
        }
        val turns = runCatching { getTurnsFn() }.getOrDefault(emptyList())
        for ((turnId, summary) in turns) {
            val key = "turn:$turnId"
            if (backfillState.contains(key)) continue
            val vec = emb.encode(summary) ?: continue
            store.upsert(turnId, SemanticMemoryPolicy.KIND_TURN, 0, "turn", vec)
            backfillState.add(key)
            sinceCheckpoint++
            if (sinceCheckpoint >= SemanticMemoryPolicy.BACKFILL_CHECKPOINT_EVERY) {
                backfillState.save()
                sinceCheckpoint = 0
            }
        }
        backfillState.save()
    }

    // ---- Recall (synchronous, bounded) ----

    /** Semantic doc hits for [goal], best-first, at most [topK].
     *  Empty when the model is not ready, the query is empty, the
     *  search fails, or the bounded wait expires. Never throws. */
    fun semanticDocHits(
        goal: String,
        topK: Int = SemanticMemoryPolicy.MAX_SEMANTIC_HITS
    ): List<SemanticHit> =
        semanticHits(goal, SemanticMemoryPolicy.KIND_DOC, topK)

    /**
     * 1.56.0 (superpowers Phase 3): one bounded synchronous
     * encode for the skill pre-filter — the goal text in, a
     * 384-dim L2-normalised vector out, or null when the model
     * is not ready / the text is empty / the encode fails / the
     * bounded wait (250 ms, [SemanticMemoryPolicy.RECALL_TIMEOUT_MS])
     * expires. Never throws. Same fail-closed contract as
     * [semanticHits]: the caller falls back to keyword-only when
     * this returns null, and a not-ready embedder kicks a
     * background retry so the next turn may have it.
     */
    fun encodeQuery(text: String): FloatArray? {
        val emb = embedderRef
        if (emb == null || !emb.isReady) {
            // Not ready yet — kick a background retry so the next
            // turn may have it (best-effort, no-op when already running).
            maybeRetryReady()
            return null
        }
        val query = text.trim()
        if (query.isEmpty()) return null
        return runCatching {
            runBlocking(Dispatchers.Default) {
                withTimeoutOrNull(SemanticMemoryPolicy.RECALL_TIMEOUT_MS) {
                    emb.encode(query)
                }
            }
        }.getOrDefault(null)
    }

    /** Semantic turn-summary hits for [goal], best-first. Same
     *  fail-closed contract as [semanticDocHits]. */
    fun semanticTurnHits(
        goal: String,
        topK: Int = SemanticMemoryPolicy.MAX_SEMANTIC_HITS
    ): List<SemanticHit> =
        semanticHits(goal, SemanticMemoryPolicy.KIND_TURN, topK)

    private fun semanticHits(goal: String, kind: String, topK: Int): List<SemanticHit> {
        val emb = embedderRef
        val store = storeRef
        if (emb == null || store == null || !emb.isReady) {
            // Not ready yet — kick a background retry so the next
            // turn may have it (best-effort, no-op when already running).
            maybeRetryReady()
            return emptyList()
        }
        val query = goal.trim()
        if (query.isEmpty()) return emptyList()
        return runCatching {
            runBlocking(Dispatchers.Default) {
                withTimeoutOrNull(SemanticMemoryPolicy.RECALL_TIMEOUT_MS) {
                    val vec = emb.encode(query) ?: return@withTimeoutOrNull emptyList()
                    store.search(vec, topK)
                        .filter {
                            it.kind == kind &&
                                it.similarity >= SemanticMemoryPolicy.MIN_COSINE_SIMILARITY
                        }
                        .map {
                            SemanticHit(
                                refId = it.refId,
                                kind = it.kind,
                                chunkIndex = it.chunkIndex,
                                similarity = it.similarity,
                                source = it.source
                            )
                        }
                } ?: emptyList()
            }
        }.getOrDefault(emptyList())
    }

    private fun maybeRetryReady() {
        if (readyWorkRunning.get()) return
        ensureReadyAsync(getDocsFn, getTurnsFn)
    }

    // ---- Indexing (background, fire-and-forget) ----

    /** Embeds a document's chunks and upserts them. [chunks] are
     *  the store's pre-computed chunks (the same chunks the
     *  keyword index and the backfill use) — the coordinator never
     *  re-chunks, so a doc's live indexing and its backfill can
     *  never disagree on chunk boundaries. No-op when not ready —
     *  the backfill picks the doc up later. */
    fun indexDocumentAsync(docId: String, chunks: List<String>, source: String) {
        scope.launch {
            val emb = embedderRef ?: return@launch
            val store = storeRef ?: return@launch
            if (!emb.isReady) return@launch
            for ((i, chunk) in chunks
                .take(SemanticMemoryPolicy.MAX_EMBED_CHUNKS_PER_DOC).withIndex()) {
                val vec = emb.encode(chunk) ?: continue
                store.upsert(docId, SemanticMemoryPolicy.KIND_DOC, i, source, vec)
            }
            backfillState.add("doc:$docId")
            backfillState.save()
        }
    }

    /** Embeds one turn summary and upserts it. No-op when not ready
     *  — the backfill picks the turn up later. */
    fun indexTurnSummaryAsync(turnId: String, summary: String) {
        scope.launch {
            val emb = embedderRef ?: return@launch
            val store = storeRef ?: return@launch
            if (!emb.isReady) return@launch
            val vec = emb.encode(summary) ?: return@launch
            store.upsert(turnId, SemanticMemoryPolicy.KIND_TURN, 0, "turn", vec)
            backfillState.add("turn:$turnId")
            backfillState.save()
        }
    }

    /** Deletes every vector for [refId] (doc or turn). Background. */
    fun deleteForRefAsync(refId: String) {
        scope.launch {
            storeRef?.deleteForRef(refId)
        }
    }

    /** Deletes the downloaded model files and resets the embedder
     *  so a later [ensureReadyAsync] re-downloads (the "delete
     *  downloaded models" safety line). The vectors stay — the
     *  re-downloaded model is the same pinned revision, so the
     *  stored embeddings remain valid. */
    fun deleteDownloadedModels(): Boolean {
        val dl = downloaderRef ?: context?.let { SemanticModelDownloader(it) }
            ?: return false
        val ok = dl.deleteModels()
        if (ok) {
            embedderRef = null
            downloaderRef = null
        }
        return ok
    }

    /** Number of stored vectors (0 when the store is not open). */
    fun vectorCount(): Int = storeRef?.count() ?: 0

    // ---- Backfill skip-set (persisted) ----

    /**
     * The set of already-embedded ref ids ("doc:<id>" / "turn:<id>"),
     * persisted as a JSON array in filesDir/semantic-backfill.json.
     * In-memory only when no file is available (tests). A crash
     * mid-backfill loses at most the last few embeds — they are
     * re-embedded idempotently on the next run (upsert replaces).
     */
    internal class BackfillState(private val file: File?) {
        private val ids = LinkedHashSet<String>()

        fun load() {
            val f = file ?: return
            runCatching {
                if (!f.exists()) return
                val arr = JSONArray(f.readText())
                for (i in 0 until arr.length()) {
                    ids.add(arr.optString(i))
                }
            }
        }

        fun contains(key: String): Boolean = key in ids

        fun add(key: String) {
            ids.add(key)
        }

        fun save() {
            val f = file ?: return
            runCatching {
                val arr = JSONArray()
                for (id in ids) arr.put(id)
                f.writeText(arr.toString())
            }
        }
    }
}
