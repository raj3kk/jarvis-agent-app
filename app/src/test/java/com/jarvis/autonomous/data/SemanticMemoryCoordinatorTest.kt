package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 1.40.0 (M1) — unit tests for SemanticMemoryCoordinator: the
 * recall / indexing / backfill orchestration, with fake embedder +
 * fake vector store + fake downloader (no native code, no network,
 * no Android Context — runs in the harness and in CI).
 *
 * What this does NOT prove (phone-proven only): that the real
 * bge-small model gives good embeddings, that ksqlite loads on
 * the phone, or that the model download works. Those are CI
 * compile + phone proof (recall "that thing about teeth").
 */
class SemanticMemoryCoordinatorTest {

    /** Fake embedder: a 384-dim vector with a 1.0 at the index of
     *  each keyword the text contains (case-insensitive), then
     *  L2-normalised. Texts sharing keywords get similar vectors;
     *  texts sharing none get similarity 0. Returns null when no
     *  keyword matches (nothing to embed). */
    private class KeywordEmbedder(private val keywords: List<String>) : Embedder {
        var encodeCalls = 0
        override val isReady: Boolean = true
        override suspend fun encode(text: String): FloatArray? {
            encodeCalls++
            val lower = text.lowercase()
            val v = FloatArray(SemanticMemoryPolicy.MODEL_DIM)
            var any = false
            for ((i, kw) in keywords.withIndex()) {
                if (lower.contains(kw)) {
                    v[i] = 1f
                    any = true
                }
            }
            if (!any) return null
            return SemanticMemoryPolicy.normalize(v)
        }
    }

    /** Fake embedder that is never ready (model not downloaded). */
    private class NotReadyEmbedder : Embedder {
        override val isReady: Boolean = false
        override suspend fun encode(text: String): FloatArray? = null
    }

    /** In-memory vector store: cosine similarity via the policy,
     *  best-first, topK. Mirrors the real store's contract (the
     *  coordinator applies the MIN_COSINE threshold, not the store). */
    private class InMemoryVectorStore : VectorStore {
        private data class Row(
            val refId: String,
            val kind: String,
            val chunkIndex: Int,
            val source: String,
            val embedding: FloatArray
        )

        private val rows = LinkedHashMap<Long, Row>()
        private var nextRowId = 1L

        override fun open(): Boolean = true

        override fun upsert(
            refId: String,
            kind: String,
            chunkIndex: Int,
            source: String,
            embedding: FloatArray
        ): Boolean {
            val existing = rows.entries.firstOrNull {
                it.value.refId == refId && it.value.kind == kind &&
                    it.value.chunkIndex == chunkIndex
            }
            val row = Row(refId, kind, chunkIndex, source, embedding.copyOf())
            if (existing != null) rows[existing.key] = row
            else rows[nextRowId++] = row
            return true
        }

        override fun search(queryEmbedding: FloatArray, topK: Int): List<VectorHit> {
            return rows.entries.map { (rowid, row) ->
                VectorHit(
                    rowid = rowid,
                    refId = row.refId,
                    kind = row.kind,
                    chunkIndex = row.chunkIndex,
                    source = row.source,
                    similarity = SemanticMemoryPolicy.cosineSimilarity(
                        queryEmbedding, row.embedding
                    )
                )
            }.sortedByDescending { it.similarity }.take(topK.coerceAtLeast(1))
        }

        override fun deleteForRef(refId: String): Boolean {
            rows.entries.removeIf { it.value.refId == refId }
            return true
        }

        override fun count(): Int = rows.size
        override fun close() {}
    }

    /** Fake downloader: already downloaded (Ready immediately). */
    private class ReadyDownloader : ModelDownloader {
        override fun isReady(): Boolean = true
        override fun modelFile(): File = File("model_quantized.onnx")
        override fun tokenizerFile(): File = File("tokenizer.json")
        override suspend fun downloadIfNeeded(
            onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
        ): SemanticModelDownloader.ModelDownloadResult =
            SemanticModelDownloader.ModelDownloadResult.Ready

        override fun deleteModels(): Boolean = true
    }

    private fun waitUntil(timeoutMs: Long = 5000L, condition: () -> Boolean): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (condition()) return true
            Thread.sleep(50)
        }
        return condition()
    }

    private fun coordinator(
        keywords: List<String> = listOf("daant", "bill", "flipify", "kaam"),
        backfillFile: File? = null
    ): Triple<SemanticMemoryCoordinator, KeywordEmbedder, InMemoryVectorStore> {
        val embedder = KeywordEmbedder(keywords)
        val store = InMemoryVectorStore()
        val coord = SemanticMemoryCoordinator(
            context = null,
            embedder = embedder,
            vectorStore = store,
            downloader = ReadyDownloader(),
            backfillStateFile = backfillFile
        )
        return Triple(coord, embedder, store)
    }

    // ---- recall ----

    @Test
    fun recallFindsDocByMeaningNotKeyword() {
        val (coord, _, store) = coordinator()
        coord.indexDocumentAsync(
            "doc-daant", listOf("daant ke doctor ka bill 500 rupaye"), "pasted"
        )
        coord.indexDocumentAsync(
            "doc-bill", listOf("bijli ka bill 1200 rupaye"), "pasted"
        )
        assertTrue(waitUntil { store.count() == 2 })
        // Query shares "daant" with doc-daant only. doc-bill's
        // vector is orthogonal (similarity 0) — below the threshold.
        val hits = coord.semanticDocHits("daant me dard hai")
        assertEquals(listOf("doc-daant"), hits.map { it.refId })
        assertTrue(hits[0].similarity >= SemanticMemoryPolicy.MIN_COSINE_SIMILARITY)
    }

    @Test
    fun recallEmptyWhenEmbedderNotReady() {
        val store = InMemoryVectorStore()
        val coord = SemanticMemoryCoordinator(
            context = null,
            embedder = NotReadyEmbedder(),
            vectorStore = store,
            downloader = ReadyDownloader()
        )
        assertEquals(emptyList<SemanticMemoryCoordinator.SemanticHit>(), coord.semanticDocHits("daant"))
        assertEquals(emptyList<SemanticMemoryCoordinator.SemanticHit>(), coord.semanticTurnHits("daant"))
    }

    @Test
    fun recallEmptyForEmptyQuery() {
        val (coord, _, _) = coordinator()
        assertEquals(emptyList<SemanticMemoryCoordinator.SemanticHit>(), coord.semanticDocHits("   "))
    }

    @Test
    fun turnRecallFindsTurnSummary() {
        val (coord, _, store) = coordinator()
        coord.indexTurnSummaryAsync("t1", "flipify ka kaam ho gaya")
        assertTrue(waitUntil { store.count() == 1 })
        val hits = coord.semanticTurnHits("flipify ka kaam")
        assertEquals(listOf("t1"), hits.map { it.refId })
        // A turn hit never leaks into the doc recall (kind filter).
        assertEquals(emptyList<SemanticMemoryCoordinator.SemanticHit>(), coord.semanticDocHits("flipify ka kaam"))
    }

    // ---- delete ----

    @Test
    fun deleteForRefRemovesVectors() {
        val (coord, _, store) = coordinator()
        coord.indexDocumentAsync("doc1", listOf("daant ka bill"), "pasted")
        assertTrue(waitUntil { store.count() == 1 })
        coord.deleteForRefAsync("doc1")
        assertTrue(waitUntil { store.count() == 0 })
        assertEquals(emptyList<SemanticMemoryCoordinator.SemanticHit>(), coord.semanticDocHits("daant ka bill"))
    }

    // ---- backfill ----

    @Test
    fun backfillEmbedsDocsAndTurnsThenSkipsOnSecondRun() {
        val backfillFile = File.createTempFile("semantic-backfill", ".json")
        backfillFile.deleteOnExit()
        val (coord, embedder, store) = coordinator(backfillFile = backfillFile)
        val docs = listOf(
            SemanticMemoryCoordinator.DocToEmbed(
                "d1", "Daant bill", "pasted", listOf("daant ke doctor ka bill")
            ),
            SemanticMemoryCoordinator.DocToEmbed(
                "d2", "Flipify", "pasted", listOf("flipify ka kaam")
            )
        )
        val turns = listOf("t1" to "flipify ka kaam ho gaya")
        coord.ensureReadyAsync(getDocs = { docs }, getTurns = { turns })
        assertTrue(waitUntil { store.count() == 3 })
        val callsAfterFirst = embedder.encodeCalls
        assertEquals(3, callsAfterFirst)
        // Second run: the skip-set makes it a no-op (no re-embed).
        coord.ensureReadyAsync(getDocs = { docs }, getTurns = { turns })
        Thread.sleep(500)
        assertEquals(callsAfterFirst, embedder.encodeCalls)
        assertEquals(3, store.count())
    }

    @Test
    fun backfillStatePersistsAcrossInstances() {
        val backfillFile = File.createTempFile("semantic-backfill", ".json")
        backfillFile.deleteOnExit()
        val docs = listOf(
            SemanticMemoryCoordinator.DocToEmbed(
                "d1", "Daant bill", "pasted", listOf("daant ke doctor ka bill")
            )
        )
        val (coord1, embedder1, store1) = coordinator(backfillFile = backfillFile)
        coord1.ensureReadyAsync(getDocs = { docs }, getTurns = { emptyList() })
        assertTrue(waitUntil { store1.count() == 1 })
        assertEquals(1, embedder1.encodeCalls)
        // A fresh coordinator over the same state file must NOT
        // re-embed (the skip-set survived the restart).
        val (coord2, embedder2, store2) = coordinator(backfillFile = backfillFile)
        coord2.ensureReadyAsync(getDocs = { docs }, getTurns = { emptyList() })
        Thread.sleep(500)
        assertEquals(0, embedder2.encodeCalls)
        assertEquals(0, store2.count())
    }

    @Test
    fun backfillSkipsAlreadyIndexedDoc() {
        // A doc indexed live (indexDocumentAsync) is in the
        // skip-set, so the backfill does not re-embed it.
        val (coord, embedder, store) = coordinator()
        coord.indexDocumentAsync("d1", listOf("daant ka bill"), "pasted")
        assertTrue(waitUntil { store.count() == 1 })
        val callsAfterLive = embedder.encodeCalls
        val docs = listOf(
            SemanticMemoryCoordinator.DocToEmbed(
                "d1", "Daant bill", "pasted", listOf("daant ka bill")
            )
        )
        coord.ensureReadyAsync(getDocs = { docs }, getTurns = { emptyList() })
        assertTrue(waitUntil { store.count() == 1 })
        Thread.sleep(300)
        assertEquals(callsAfterLive, embedder.encodeCalls)
    }
}
