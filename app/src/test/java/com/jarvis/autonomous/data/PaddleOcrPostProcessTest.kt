package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.46.0 (Memory M3): PaddleOcrPostProcess — CTC decode, the
 * rec character-dict parser (incl. the tricky YAML scalars from
 * the real PP-OCRv6-tiny inference.yml), detection post-processing
 * on a synthetic prob map, reading order, warp crop, rec input.
 */
class PaddleOcrPostProcessTest {

    // ---- CTC decode ----

    private fun logitsFor(steps: List<Int>, numClasses: Int): FloatArray {
        val out = FloatArray(steps.size * numClasses) { -10f }
        for ((t, c) in steps.withIndex()) out[t * numClasses + c] = 10f
        return out
    }

    @Test
    fun ctcDecodeCollapsesRepeatsAndDropsBlank() {
        // classes: 0 blank, 1 'a', 2 'b', 3 'c'. Steps: a a blank b b -> "ab".
        val dict = listOf("a", "b", "c")
        val r = PaddleOcrPostProcess.ctcDecode(
            logitsFor(listOf(1, 1, 0, 2, 2), 4), 5, 4, dict
        )
        assertEquals("ab", r.text)
        assertTrue(r.confidence > 0.9f)
    }

    @Test
    fun ctcDecodeAllBlankIsEmptyWithZeroConfidence() {
        val r = PaddleOcrPostProcess.ctcDecode(
            logitsFor(listOf(0, 0, 0), 2), 3, 2, listOf("a")
        )
        assertEquals("", r.text)
        assertEquals(0f, r.confidence, 0.001f)
    }

    @Test
    fun ctcDecodeOutOfRangeClassIsSkippedSafely() {
        // Class 5 has no dict entry (dict size 2) — skipped, not a crash.
        val r = PaddleOcrPostProcess.ctcDecode(
            logitsFor(listOf(5, 1), 6), 2, 6, listOf("a", "b")
        )
        assertEquals("a", r.text)
    }

    // ---- character dict parser ----

    @Test
    fun parseYamlScalarTrickyCases() {
        assertEquals("!", PaddleOcrPostProcess.parseYamlScalar("'!'"))
        assertEquals("\"", PaddleOcrPostProcess.parseYamlScalar("'\"'"))
        assertEquals("'", PaddleOcrPostProcess.parseYamlScalar("''''"))
        assertEquals("\\", PaddleOcrPostProcess.parseYamlScalar("\\"))
        assertEquals("$", PaddleOcrPostProcess.parseYamlScalar("$"))
        assertEquals(".", PaddleOcrPostProcess.parseYamlScalar("."))
        assertEquals("A", PaddleOcrPostProcess.parseYamlScalar("A"))
        assertEquals("a\"b", PaddleOcrPostProcess.parseYamlScalar("\"a\\\"b\""))
    }

    @Test
    fun parseCharacterDictStopsAtNextKey() {
        val yml = """
            PostProcess:
              name: CTCLabelDecode
              character_dict:
              - '!'
              - '"'
              - ''''
              - \
              - $
              - .
              - A
              - b
              - 'a b'
            PreProcess:
              transform_ops: []
        """.trimIndent()
        val dict = PaddleOcrPostProcess.parseCharacterDict(yml)
        assertEquals(
            listOf("!", "\"", "'", "\\", "$", ".", "A", "b", "a b"),
            dict
        )
    }

    @Test
    fun parseCharacterDictMissingReturnsEmpty() {
        assertTrue(PaddleOcrPostProcess.parseCharacterDict("PostProcess:\n  name: x\n").isEmpty())
    }

    // ---- detection post-processing ----

    private fun probMapWithBlobs(): Pair<FloatArray, Pair<Int, Int>> {
        val w = 32
        val h = 24
        val prob = FloatArray(w * h) { 0f }
        // Blob 1: rows 2..5, cols 2..6 (4x5, top-left).
        for (y in 2..5) for (x in 2..6) prob[y * w + x] = 0.9f
        // Blob 2: rows 14..17, cols 20..24 (4x5, bottom-right).
        for (y in 14..17) for (x in 20..24) prob[y * w + x] = 0.8f
        return prob to (w to h)
    }

    @Test
    fun extractBoxesFindsTwoBlobsInReadingOrder() {
        val (prob, wh) = probMapWithBlobs()
        val (w, h) = wh
        val boxes = PaddleOcrPostProcess.extractBoxes(prob, w, h, w, h)
        assertEquals(2, boxes.size)
        // Top blob first (reading order).
        assertTrue(boxes[0].top() < 10f)
        assertTrue(boxes[1].top() > 10f)
        // Scores are the blob means.
        assertEquals(0.9f, boxes[0].score, 0.01f)
        assertEquals(0.8f, boxes[1].score, 0.01f)
        // Unclipped boxes cover the blobs (with margin).
        assertTrue(boxes[0].left() <= 2f && boxes[0].width() >= 5f)
    }

    @Test
    fun extractBoxesEmptyMapIsEmpty() {
        val boxes = PaddleOcrPostProcess.extractBoxes(FloatArray(32 * 24), 32, 24, 32, 24)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun extractBoxesLowScoreComponentIsDropped() {
        val w = 32
        val h = 24
        val prob = FloatArray(w * h) { 0f }
        for (y in 2..5) for (x in 2..6) prob[y * w + x] = 0.25f // above thresh, below boxThresh
        val boxes = PaddleOcrPostProcess.extractBoxes(prob, w, h, w, h)
        assertTrue(boxes.isEmpty())
    }

    @Test
    fun minAreaRectOfAxisAlignedRect() {
        val hull = listOf(
            Pair(10f, 20f), Pair(30f, 20f), Pair(30f, 40f), Pair(10f, 40f)
        )
        val rect = PaddleOcrPostProcess.minAreaRect(hull)
        assertNotNull(rect)
        val xs = listOf(rect!![0], rect[2], rect[4], rect[6])
        val ys = listOf(rect[1], rect[3], rect[5], rect[7])
        assertEquals(10f, xs.min(), 0.01f)
        assertEquals(30f, xs.max(), 0.01f)
        assertEquals(20f, ys.min(), 0.01f)
        assertEquals(40f, ys.max(), 0.01f)
    }

    @Test
    fun unclipRectExpandsSquare() {
        val rect = floatArrayOf(0f, 0f, 10f, 0f, 10f, 10f, 0f, 10f)
        val out = PaddleOcrPostProcess.unclipRect(rect, 1.4f)
        // offset = 100*1.4/40 = 3.5 per corner (diagonal); side ~14.9.
        val w = maxOf(out[0], out[2], out[4], out[6]) - minOf(out[0], out[2], out[4], out[6])
        assertTrue("width $w", w > 14f && w < 16f)
    }

    @Test
    fun sortBoxesReadingOrderBands() {
        fun box(left: Float, top: Float, w: Float = 10f, h: Float = 10f) =
            PaddleOcrPostProcess.DetBox(
                floatArrayOf(left, top, left + w, top, left + w, top + h, left, top + h),
                0.9f
            )
        val sorted = PaddleOcrPostProcess.sortBoxesReadingOrder(
            listOf(box(50f, 0f), box(0f, 0f), box(0f, 30f))
        )
        assertEquals(0f, sorted[0].left(), 0.01f)
        assertEquals(50f, sorted[1].left(), 0.01f)
        assertEquals(30f, sorted[2].top(), 0.01f)
    }

    // ---- warp + rec input ----

    @Test
    fun warpCropAxisAlignedMatchesRegion() {
        val w = 20
        val h = 10
        val pixels = IntArray(w * h) { i -> 0xFF000000.toInt() or (i and 0xFFFFFF) }
        val box = PaddleOcrPostProcess.DetBox(
            floatArrayOf(2f, 2f, 8f, 2f, 8f, 6f, 2f, 6f), 0.9f
        )
        val (crop, size) = PaddleOcrPostProcess.warpCrop(pixels, w, h, box)
        assertEquals(6, size.first)
        assertEquals(4, size.second)
        // Quad corners map exactly (PaddleOCR-style perspective
        // crop): first dest pixel = P0, last dest pixel = P2.
        assertEquals(pixels[2 * w + 2], crop[0])
        assertEquals(pixels[6 * w + 8], crop[crop.size - 1])
    }

    @Test
    fun normalizeRecInputShapeAndWidthClamp() {
        val crop = IntArray(100 * 20) { 0xFF808080.toInt() }
        val (data, rw) = PaddleOcrPostProcess.normalizeRecInput(crop, 100, 20)
        // 48 * 100/20 = 240 <= 320.
        assertEquals(240, rw)
        assertEquals(3 * 48 * 240, data.size)
        // Grey 0x80 -> (128/255 - 0.5)/0.5 ~= 0.004.
        assertEquals(0.004f, data[0], 0.01f)
        // Very wide crop clamps to 320.
        val (_, rw2) = PaddleOcrPostProcess.normalizeRecInput(IntArray(1000 * 10) { 0 }, 1000, 10)
        assertEquals(320, rw2)
    }

    @Test
    fun normalizeDetInputIsMultipleOf32() {
        val pixels = IntArray(100 * 80) { 0xFF000000.toInt() }
        val (data, tw, th) = PaddleOcrPostProcess.normalizeDetInput(pixels, 100, 80, 96)
        assertEquals(0, tw % 32)
        assertEquals(0, th % 32)
        assertEquals(3 * tw * th, data.size)
    }

    @Test
    fun resizeBilinearIdentity() {
        val pixels = IntArray(4 * 3) { it }
        val out = PaddleOcrPostProcess.resizeBilinear(pixels, 4, 3, 4, 3)
        assertEquals(pixels.toList(), out.toList())
    }
}
