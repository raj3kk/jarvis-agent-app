package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 1.40.0 (M1) — unit tests for SemanticMemoryPolicy: the pure
 * math + fusion + context builders the hybrid recall runs on.
 * No Android, no native code, no network — runs in the harness
 * and in CI's testDebugUnitTest.
 */
class SemanticMemoryPolicyTest {

    private fun close(expected: Double, actual: Double, eps: Double = 1e-6) {
        assertTrue("expected $expected, got $actual", abs(expected - actual) < eps)
    }

    // ---- cosine similarity ----

    @Test
    fun cosineIdenticalIsOne() {
        val v = floatArrayOf(1f, 2f, 3f)
        close(1.0, SemanticMemoryPolicy.cosineSimilarity(v, v))
    }

    @Test
    fun cosineOrthogonalIsZero() {
        close(
            0.0,
            SemanticMemoryPolicy.cosineSimilarity(
                floatArrayOf(1f, 0f), floatArrayOf(0f, 1f)
            )
        )
    }

    @Test
    fun cosineOppositeIsMinusOne() {
        close(
            -1.0,
            SemanticMemoryPolicy.cosineSimilarity(
                floatArrayOf(1f, 0f), floatArrayOf(-1f, 0f)
            )
        )
    }

    @Test
    fun cosineMismatchedLengthIsZero() {
        close(
            0.0,
            SemanticMemoryPolicy.cosineSimilarity(
                floatArrayOf(1f, 2f), floatArrayOf(1f)
            )
        )
    }

    @Test
    fun cosineEmptyIsZero() {
        close(0.0, SemanticMemoryPolicy.cosineSimilarity(floatArrayOf(), floatArrayOf()))
    }

    @Test
    fun cosineZeroVectorIsZero() {
        close(
            0.0,
            SemanticMemoryPolicy.cosineSimilarity(
                floatArrayOf(0f, 0f), floatArrayOf(1f, 2f)
            )
        )
    }

    @Test
    fun cosineScaleInvariant() {
        // [1,1] vs [2,2] is the same direction — similarity 1.
        close(
            1.0,
            SemanticMemoryPolicy.cosineSimilarity(
                floatArrayOf(1f, 1f), floatArrayOf(2f, 2f)
            )
        )
    }

    // ---- normalize ----

    @Test
    fun normalizeMakesUnitLength() {
        val out = SemanticMemoryPolicy.normalize(floatArrayOf(3f, 4f))
        close(0.6, out[0].toDouble())
        close(0.8, out[1].toDouble())
        close(1.0, SemanticMemoryPolicy.cosineSimilarity(out, out))
    }

    @Test
    fun normalizeZeroStaysZero() {
        val out = SemanticMemoryPolicy.normalize(floatArrayOf(0f, 0f))
        assertEquals(0f, out[0])
        assertEquals(0f, out[1])
    }

    // ---- reciprocal rank fusion ----

    @Test
    fun rrfBothEmptyIsEmpty() {
        assertEquals(
            emptyList<String>(),
            SemanticMemoryPolicy.reciprocalRankFusion(emptyList(), emptyList())
        )
    }

    @Test
    fun rrfKeywordOnlyKeepsOrder() {
        assertEquals(
            listOf("a", "b", "c"),
            SemanticMemoryPolicy.reciprocalRankFusion(listOf("a", "b", "c"), emptyList())
        )
    }

    @Test
    fun rrfSemanticOnlyKeepsOrder() {
        assertEquals(
            listOf("x", "y"),
            SemanticMemoryPolicy.reciprocalRankFusion(emptyList(), listOf("x", "y"))
        )
    }

    @Test
    fun rrfSharedTopRanksFirst() {
        // "b" is rank 2 in keyword and rank 1 in semantic; "a" is
        // rank 1 in keyword only; "c" is rank 1 in semantic only.
        // b's fused score (1/62 + 1/61) beats a's (1/61) and c's (1/61).
        val fused = SemanticMemoryPolicy.reciprocalRankFusion(
            listOf("a", "b"), listOf("c", "b")
        )
        assertEquals("b", fused[0])
        assertEquals(3, fused.size)
    }

    @Test
    fun rrfDuplicatesCollapse() {
        val fused = SemanticMemoryPolicy.reciprocalRankFusion(
            listOf("a", "a", "b"), listOf("a")
        )
        assertEquals(listOf("a", "b"), fused)
    }

    @Test
    fun rrfSingleListIdStillRanks() {
        // An id in only one list still appears (by its single score).
        val fused = SemanticMemoryPolicy.reciprocalRankFusion(
            listOf("a"), listOf("b")
        )
        assertEquals(listOf("a", "b"), fused)
    }

    // ---- context builders ----

    @Test
    fun semanticDocContextEmptyIsEmpty() {
        assertEquals("", SemanticMemoryPolicy.buildSemanticDocContext(emptyList()))
    }

    @Test
    fun semanticDocContextHasMiltaJultaLine() {
        val ctx = SemanticMemoryPolicy.buildSemanticDocContext(
            listOf(
                SemanticMemoryPolicy.ResolvedDocHit(
                    "d1", "Daant ka bill", "daant ke doctor ka bill 500 rupaye", 0.8
                )
            )
        )
        assertTrue(ctx.startsWith("Milta-julta yaad"))
        assertTrue(ctx.contains("Daant ka bill"))
        assertTrue(ctx.contains("500 rupaye"))
    }

    @Test
    fun semanticDocContextTruncatesLongSnippet() {
        val long = "x".repeat(500)
        val ctx = SemanticMemoryPolicy.buildSemanticDocContext(
            listOf(
                SemanticMemoryPolicy.ResolvedDocHit("d1", "T", long, 0.9)
            )
        )
        assertTrue(ctx.length < 500)
    }

    @Test
    fun semanticTurnContextEmptyIsEmpty() {
        assertEquals("", SemanticMemoryPolicy.buildSemanticTurnContext(emptyList()))
    }

    @Test
    fun semanticTurnContextJoinsSummaries() {
        val ctx = SemanticMemoryPolicy.buildSemanticTurnContext(
            listOf(
                SemanticMemoryPolicy.ResolvedTurnHit("t1", "flipify ka kaam", 0.8),
                SemanticMemoryPolicy.ResolvedTurnHit("t2", "daant ka bill", 0.7)
            )
        )
        assertTrue(ctx.startsWith("Milta-julta yaad: "))
        assertTrue(ctx.contains("flipify ka kaam"))
        assertTrue(ctx.contains("daant ka bill"))
    }

    // ---- download state ----

    @Test
    fun downloadStateVerifiedBecomesReady() {
        assertEquals(
            SemanticMemoryPolicy.DownloadState.READY,
            SemanticMemoryPolicy.nextStateAfterDownload(
                SemanticMemoryPolicy.DownloadState.DOWNLOADING, true
            )
        )
        assertEquals(
            SemanticMemoryPolicy.DownloadState.READY,
            SemanticMemoryPolicy.nextStateAfterDownload(
                SemanticMemoryPolicy.DownloadState.VERIFYING, true
            )
        )
    }

    @Test
    fun downloadStateUnverifiedBecomesFailed() {
        assertEquals(
            SemanticMemoryPolicy.DownloadState.FAILED,
            SemanticMemoryPolicy.nextStateAfterDownload(
                SemanticMemoryPolicy.DownloadState.DOWNLOADING, false
            )
        )
    }

    @Test
    fun downloadStateTerminalStatesUnchanged() {
        assertEquals(
            SemanticMemoryPolicy.DownloadState.READY,
            SemanticMemoryPolicy.nextStateAfterDownload(
                SemanticMemoryPolicy.DownloadState.READY, true
            )
        )
        assertEquals(
            SemanticMemoryPolicy.DownloadState.FAILED,
            SemanticMemoryPolicy.nextStateAfterDownload(
                SemanticMemoryPolicy.DownloadState.FAILED, true
            )
        )
    }

    @Test
    fun canStartDownloadOnlyFromNotDownloadedOrFailed() {
        assertTrue(
            SemanticMemoryPolicy.canStartDownload(
                SemanticMemoryPolicy.DownloadState.NOT_DOWNLOADED
            )
        )
        assertTrue(
            SemanticMemoryPolicy.canStartDownload(
                SemanticMemoryPolicy.DownloadState.FAILED
            )
        )
        assertFalse(
            SemanticMemoryPolicy.canStartDownload(
                SemanticMemoryPolicy.DownloadState.DOWNLOADING
            )
        )
        assertFalse(
            SemanticMemoryPolicy.canStartDownload(
                SemanticMemoryPolicy.DownloadState.READY
            )
        )
    }

    // ---- pinned constants ----

    @Test
    fun modelDimIs384() {
        assertEquals(384, SemanticMemoryPolicy.MODEL_DIM)
    }

    @Test
    fun modelUrlsArePinnedToRevision() {
        assertTrue(SemanticMemoryPolicy.MODEL_ONNX_URL.contains(SemanticMemoryPolicy.MODEL_REVISION))
        assertTrue(SemanticMemoryPolicy.TOKENIZER_URL.contains(SemanticMemoryPolicy.MODEL_REVISION))
        assertTrue(SemanticMemoryPolicy.MODEL_ONNX_URL.contains("Xenova/bge-small-en-v1.5"))
    }
}
