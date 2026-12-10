package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.46.0 (Memory M3): OssOcrAbRecord JSON round-trip + display text.
 */
class OssOcrAbRecordTest {

    private fun sample() = OssOcrAbRecord(
        createdAtMs = 123L,
        imageLabel = "receipt.jpg",
        results = listOf(
            OssOcrAbEngineResult(OcrEngineKind.MLKIT, "Total 500", 120L),
            OssOcrAbEngineResult(
                OcrEngineKind.TESSERACT, "Total 500", 900L,
                overlapVsMlKit = 1.0
            ),
            OssOcrAbEngineResult(
                OcrEngineKind.PADDLE, "", 0L, ready = false,
                error = "PaddleOCR model nahi hai"
            )
        )
    )

    @Test
    fun jsonRoundTrip() {
        val record = sample()
        val parsed = OssOcrAbRecord.fromJson(record.toJson())
        assertNotNull(parsed)
        assertEquals(123L, parsed!!.createdAtMs)
        assertEquals("receipt.jpg", parsed.imageLabel)
        assertEquals(3, parsed.results.size)
        assertEquals("Total 500", parsed.results[0].text)
        assertEquals(1.0, parsed.results[1].overlapVsMlKit, 0.001)
        assertEquals(false, parsed.results[2].ready)
        assertEquals("PaddleOCR model nahi hai", parsed.results[2].error)
    }

    @Test
    fun formatForDisplayNamesEnginesAndOverlap() {
        val text = sample().formatForDisplay()
        assertTrue(text.contains("ML Kit"))
        assertTrue(text.contains("Tesseract"))
        assertTrue(text.contains("PaddleOCR"))
        assertTrue(text.contains("100%"))
        assertTrue(text.contains("Total 500"))
        assertTrue(text.contains("model nahi hai"))
    }

    @Test
    fun fromJsonGarbageIsNull() {
        assertEquals(null, OssOcrAbRecord.fromJson(org.json.JSONObject("{}")))
    }
}
