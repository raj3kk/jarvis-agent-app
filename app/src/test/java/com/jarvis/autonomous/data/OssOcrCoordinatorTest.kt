package com.jarvis.autonomous.data

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.46.0 (Memory M3): OssOcrCoordinator routing + A/B record with
 * fake engines (no native code, no models).
 */
class OssOcrCoordinatorTest {

    private class FakeEngine(
        override val kind: OcrEngineKind,
        private val ready: Boolean,
        private val text: String = "",
        private val fail: String? = null,
        private val ms: Long = 12L
    ) : OcrEngine {
        override fun isReady(): Boolean = ready
        override fun readyNote(): String =
            if (ready) "${kind.displayName}: taiyaar" else "${kind.displayName} model nahi hai"
        override fun recognize(pixels: IntArray, width: Int, height: Int): OcrEngineResult {
            if (fail != null) throw IllegalStateException(fail)
            return OcrEngineResult(kind, text, ms)
        }
    }

    private fun coordinator(dir: File, vararg engines: OcrEngine): OssOcrCoordinator =
        OssOcrCoordinator(engines.associateBy { it.kind }, dir)

    private fun tmpDir(): File =
        File(System.getProperty("java.io.tmpdir"), "oss-ab-test-${System.nanoTime()}")

    private val pixels = IntArray(4 * 4) { 0xFFFFFFFF.toInt() }

    @Test
    fun recognizeMlKitAlwaysWorks() {
        val c = coordinator(
            tmpDir(),
            FakeEngine(OcrEngineKind.MLKIT, true, "hello")
        )
        val r = c.recognize(pixels, 4, 4, OcrMode.MLKIT)
        assertEquals("hello", r.text)
        assertEquals(OcrEngineKind.MLKIT, r.engine)
    }

    @Test
    fun recognizeNamedOssEngineWhenNotReadyFailsHonestly() {
        val c = coordinator(
            tmpDir(),
            FakeEngine(OcrEngineKind.MLKIT, true, "hello"),
            FakeEngine(OcrEngineKind.TESSERACT, false)
        )
        val r = c.recognize(pixels, 4, 4, OcrMode.TESSERACT)
        assertTrue(r.error != null)
        assertTrue(r.error!!.contains("model nahi hai"))
        assertEquals("", r.text)
        // No silent fallback: the engine field still names Tesseract.
        assertEquals(OcrEngineKind.TESSERACT, r.engine)
    }

    @Test
    fun recognizeAutoFallsBackThroughReadyEngines() {
        val c = coordinator(
            tmpDir(),
            FakeEngine(OcrEngineKind.MLKIT, true, "mlkit"),
            FakeEngine(OcrEngineKind.TESSERACT, true, "tess"),
            FakeEngine(OcrEngineKind.PADDLE, false)
        )
        val r = c.recognize(pixels, 4, 4, OcrMode.AUTO)
        assertEquals(OcrEngineKind.TESSERACT, r.engine)
        assertEquals("tess", r.text)
    }

    @Test
    fun recognizeAutoPrefersPaddle() {
        val c = coordinator(
            tmpDir(),
            FakeEngine(OcrEngineKind.MLKIT, true, "mlkit"),
            FakeEngine(OcrEngineKind.TESSERACT, true, "tess"),
            FakeEngine(OcrEngineKind.PADDLE, true, "paddle")
        )
        assertEquals(OcrEngineKind.PADDLE, c.recognize(pixels, 4, 4, OcrMode.AUTO).engine)
    }

    @Test
    fun abCompareRecordsOverlapAndPersists() {
        val dir = tmpDir()
        val c = coordinator(
            dir,
            FakeEngine(OcrEngineKind.MLKIT, true, "hello\nworld"),
            FakeEngine(OcrEngineKind.TESSERACT, true, "hello\nworld"),
            FakeEngine(OcrEngineKind.PADDLE, true, "hello\nmars")
        )
        val record = c.abCompare(pixels, 4, 4, "test-photo")
        assertEquals(3, record.results.size)
        val tess = record.results.first { it.engine == OcrEngineKind.TESSERACT }
        val paddle = record.results.first { it.engine == OcrEngineKind.PADDLE }
        assertEquals(1.0, tess.overlapVsMlKit, 0.001)
        // hello shared of {hello, world, mars} = 1/3.
        assertEquals(1.0 / 3.0, paddle.overlapVsMlKit, 0.001)
        // ML Kit itself carries no overlap.
        assertEquals(-1.0, record.results.first { it.engine == OcrEngineKind.MLKIT }.overlapVsMlKit, 0.001)
        // Persisted + listable.
        val listed = c.listAbRecords()
        assertEquals(1, listed.size)
        assertEquals("test-photo", listed[0].imageLabel)
        assertEquals(record.createdAtMs, listed[0].createdAtMs)
    }

    @Test
    fun abCompareNotReadyEngineStaysInRecord() {
        val c = coordinator(
            tmpDir(),
            FakeEngine(OcrEngineKind.MLKIT, true, "hello"),
            FakeEngine(OcrEngineKind.TESSERACT, false),
            FakeEngine(OcrEngineKind.PADDLE, false)
        )
        val record = c.abCompare(pixels, 4, 4, "x")
        assertEquals(3, record.results.size)
        val tess = record.results.first { it.engine == OcrEngineKind.TESSERACT }
        assertTrue(!tess.ready)
        assertTrue(tess.error != null)
    }

    @Test
    fun abCompareThrowingEngineIsRecordedNotLost() {
        val c = coordinator(
            tmpDir(),
            FakeEngine(OcrEngineKind.MLKIT, true, "hello"),
            FakeEngine(OcrEngineKind.TESSERACT, true, fail = "boom"),
            FakeEngine(OcrEngineKind.PADDLE, false)
        )
        val record = c.abCompare(pixels, 4, 4, "x")
        val tess = record.results.first { it.engine == OcrEngineKind.TESSERACT }
        assertTrue(tess.ready)
        assertEquals("IllegalStateException", tess.error)
    }

    @Test
    fun engineStatusLines() {
        val c = coordinator(
            tmpDir(),
            FakeEngine(OcrEngineKind.MLKIT, true),
            FakeEngine(OcrEngineKind.TESSERACT, false)
        )
        val status = c.engineStatus()
        assertTrue(status[OcrEngineKind.MLKIT]!!.contains("taiyaar"))
        assertTrue(status[OcrEngineKind.TESSERACT]!!.contains("model nahi hai"))
    }
}
