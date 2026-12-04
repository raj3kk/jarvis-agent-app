package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G10 (1.30.0) — rolling-summary input tests (plain JVM).
 * The trim hook in JarvisStateRepository hands dropped turns to
 * ChatSummary.summarize; these tests pin what that summary is:
 * first sentence of the outcome, falling back to the user line,
 * capped at 200 chars. The hook wiring itself (MemoryIndex write,
 * on-device only) is verified by code review + phone proof — the
 * repository object needs the Android runtime for its diagnostics
 * file, so it is not constructed on the plain JVM.
 */
class RollingSummaryTest {

    @Test
    fun `summary is the first sentence of the outcome`() {
        val summary = ChatSummary.summarize(
            "website banao",
            "Website ban gayi. Deploy ho gaya, link bhej diya."
        )
        assertEquals("Website ban gayi.", summary)
    }

    @Test
    fun `blank outcome falls back to the user line`() {
        val summary = ChatSummary.summarize("kal subah 8 baje yaad dilao", "")
        assertEquals("kal subah 8 baje yaad dilao", summary)
    }

    @Test
    fun `blank everything summarises to blank and is skipped`() {
        assertEquals("", ChatSummary.summarize("", ""))
        assertEquals("", ChatSummary.summarize("   ", "  "))
    }

    @Test
    fun `long lines truncate at 200 chars on a word boundary`() {
        val long = "word ".repeat(100).trim()
        val summary = ChatSummary.summarize(long, "")
        assertTrue(summary.length <= ChatSummary.MAX_LENGTH + 1)
        assertTrue(summary.endsWith("…"))
    }

    @Test
    fun `trim drop arithmetic - oldest 20 of 100 go first`() {
        // The hook contract: takeLast(80) keeps the newest 80, so
        // the dropped head is the FIRST 20 — take, never drop
        // (drop(20) returns the kept tail 21..100).
        val combined = (1..100).toList()
        val dropped = combined.take(combined.size - 80)
        assertEquals((1..20).toList(), dropped)
        assertEquals((21..100).toList(), combined.takeLast(80))
    }
}
