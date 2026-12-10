package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.46.0 (Memory M3): OssOcrPolicy — mode parsing, engine choice,
 * line-overlap similarity.
 */
class OssOcrPolicyTest {

    @Test
    fun parseModeKnownValues() {
        assertEquals(OcrMode.MLKIT, OssOcrPolicy.parseMode("mlkit"))
        assertEquals(OcrMode.TESSERACT, OssOcrPolicy.parseMode("tesseract"))
        assertEquals(OcrMode.PADDLE, OssOcrPolicy.parseMode("paddle"))
        assertEquals(OcrMode.AUTO, OssOcrPolicy.parseMode("auto"))
        assertEquals(OcrMode.AUTO, OssOcrPolicy.parseMode("  AUTO "))
    }

    @Test
    fun parseModeUnknownFallsBackToMlKit() {
        assertEquals(OcrMode.MLKIT, OssOcrPolicy.parseMode(null))
        assertEquals(OcrMode.MLKIT, OssOcrPolicy.parseMode(""))
        assertEquals(OcrMode.MLKIT, OssOcrPolicy.parseMode("paddleocr"))
        assertEquals(OcrMode.MLKIT, OssOcrPolicy.parseMode("easyocr"))
    }

    @Test
    fun chooseEngineDirectModes() {
        val all = setOf(OcrEngineKind.MLKIT, OcrEngineKind.TESSERACT, OcrEngineKind.PADDLE)
        assertEquals(OcrEngineKind.MLKIT, OssOcrPolicy.chooseEngine(OcrMode.MLKIT, emptySet()))
        assertEquals(
            OcrEngineKind.TESSERACT,
            OssOcrPolicy.chooseEngine(OcrMode.TESSERACT, all)
        )
        assertEquals(OcrEngineKind.PADDLE, OssOcrPolicy.chooseEngine(OcrMode.PADDLE, all))
        // A named OSS engine that is not ready resolves to null —
        // the caller reports the honest "model nahi hai" instead of
        // silently falling back to ML Kit.
        assertNull(OssOcrPolicy.chooseEngine(OcrMode.TESSERACT, setOf(OcrEngineKind.MLKIT)))
        assertNull(OssOcrPolicy.chooseEngine(OcrMode.PADDLE, setOf(OcrEngineKind.MLKIT)))
    }

    @Test
    fun chooseEngineAutoPrefersPaddleThenTesseractThenMlKit() {
        assertEquals(
            OcrEngineKind.PADDLE,
            OssOcrPolicy.chooseEngine(
                OcrMode.AUTO,
                setOf(OcrEngineKind.MLKIT, OcrEngineKind.TESSERACT, OcrEngineKind.PADDLE)
            )
        )
        assertEquals(
            OcrEngineKind.TESSERACT,
            OssOcrPolicy.chooseEngine(
                OcrMode.AUTO, setOf(OcrEngineKind.MLKIT, OcrEngineKind.TESSERACT)
            )
        )
        assertEquals(
            OcrEngineKind.MLKIT,
            OssOcrPolicy.chooseEngine(OcrMode.AUTO, setOf(OcrEngineKind.MLKIT))
        )
        assertEquals(
            OcrEngineKind.MLKIT,
            OssOcrPolicy.chooseEngine(OcrMode.AUTO, emptySet())
        )
    }

    @Test
    fun lineOverlapIdenticalIsOne() {
        assertEquals(1.0, OssOcrPolicy.lineOverlap("Hello\nWorld", "hello\nworld"), 0.001)
    }

    @Test
    fun lineOverlapDisjointIsZero() {
        assertEquals(0.0, OssOcrPolicy.lineOverlap("apple", "banana"), 0.001)
    }

    @Test
    fun lineOverlapPartial() {
        // 2 shared of 4 union = 0.5.
        assertEquals(
            0.5,
            OssOcrPolicy.lineOverlap("a\nb\nc", "a\nb\nd"),
            0.001
        )
    }

    @Test
    fun lineOverlapEmptyCases() {
        assertEquals(1.0, OssOcrPolicy.lineOverlap("", ""), 0.001)
        assertEquals(1.0, OssOcrPolicy.lineOverlap("  \n ", "\n"), 0.001)
        assertEquals(0.0, OssOcrPolicy.lineOverlap("text", ""), 0.001)
        assertEquals(0.0, OssOcrPolicy.lineOverlap("", "text"), 0.001)
    }

    @Test
    fun lineOverlapIgnoresCaseSpacingAndDuplicates() {
        assertEquals(
            1.0,
            OssOcrPolicy.lineOverlap("  Hello   World \nHello World", "hello world"),
            0.001
        )
    }

    @Test
    fun pinnedModelConstantsAreSane() {
        assertTrue(OssOcrPolicy.PADDLE_REC_DICT_SIZE == 6904)
        assertTrue(OssOcrPolicy.PADDLE_REC_NUM_CLASSES == 6905)
        assertTrue(OssOcrPolicy.TESSDATA_ENG_SHA256.length == 64)
        assertTrue(OssOcrPolicy.TESSDATA_HIN_SHA256.length == 64)
        assertTrue(OssOcrPolicy.PADDLE_DET_TAR_SHA256.length == 64)
        assertTrue(OssOcrPolicy.PADDLE_REC_TAR_SHA256.length == 64)
    }
}
