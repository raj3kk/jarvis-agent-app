package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.46.0 (Memory M3): PdfTextPolicy thresholds + cleanup.
 */
class PdfTextPolicyTest {

    @Test
    fun isSufficientUsesHundredCharBar() {
        assertTrue(!PdfTextPolicy.isSufficient("x".repeat(99)))
        assertTrue(PdfTextPolicy.isSufficient("x".repeat(100)))
        assertTrue(PdfTextPolicy.isSufficient("  " + "x".repeat(100) + "  "))
        assertTrue(!PdfTextPolicy.isSufficient("   "))
    }

    @Test
    fun cleanTextCollapsesBlankLinesAndTrims() {
        assertEquals(
            "a\n\nb",
            PdfTextPolicy.cleanText("  a\n\n\n\n\nb  ")
        )
    }

    @Test
    fun cleanTextCapsAtMaxChars() {
        val long = "x".repeat(PdfTextPolicy.MAX_CHARS + 500)
        assertEquals(PdfTextPolicy.MAX_CHARS, PdfTextPolicy.cleanText(long).length)
    }
}
