package com.jarvis.autonomous.ui.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.38.0 — pure JVM tests for the HUD stored-text view (see-once-
 * remember). No Android, no I/O.
 */
class HudMemoryPolicyTest {

    @Test
    fun shortTextPassesThroughUnchanged() {
        assertEquals("hello world", HudMemoryPolicy.snippet("hello world"))
        assertEquals("", HudMemoryPolicy.snippet(""))
        assertEquals("", HudMemoryPolicy.snippet("   "))
    }

    @Test
    fun longTextTruncatesWithEllipsis() {
        val text = "a".repeat(600)
        val snip = HudMemoryPolicy.snippet(text)
        assertEquals(501, snip.length) // 500 chars + "…"
        assertTrue(snip.endsWith("…"))
        assertEquals(500, HudMemoryPolicy.SNIPPET_CHARS)
    }

    @Test
    fun snippetTrimsWhitespace() {
        assertEquals("abc", HudMemoryPolicy.snippet("  abc  "))
        val text = "  " + "x".repeat(600) + "  "
        val snip = HudMemoryPolicy.snippet(text)
        assertTrue(snip.endsWith("…"))
        assertEquals('x', snip[0])
    }

    @Test
    fun exactLengthTextIsNotTruncated() {
        val text = "b".repeat(500)
        assertEquals(text, HudMemoryPolicy.snippet(text))
    }

    @Test
    fun savedLineMatchesTrainedTabWording() {
        assertEquals(
            "✓ mydoc.pdf — 1234 akshar padhe. Hub par bhi save ho gaya.",
            HudMemoryPolicy.formatSavedLine(
                "mydoc.pdf", 1234, "Hub par bhi save ho gaya."
            )
        )
    }
}
