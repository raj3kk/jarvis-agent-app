package com.jarvis.autonomous.agent

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.43.0 (F-2) — PartialPrefetchPolicy tests: step 1 reuses the
 * prefetched decision only when the final words did not change it.
 */
class PartialPrefetchPolicyTest {

    private fun reuse(
        prefetchText: String = "whatsapp kholo",
        finalText: String = "whatsapp kholo",
        prefetchKind: WorkKind = WorkKind.CHAT,
        finalKind: WorkKind = WorkKind.CHAT,
        prefetchAtMs: Long = 1_000L,
        nowMs: Long = 5_000L,
        hasMemoryHint: Boolean = false
    ) = PartialPrefetchPolicy.shouldReuse(
        prefetchText, finalText, prefetchKind, finalKind, prefetchAtMs, nowMs, hasMemoryHint
    )

    @Test
    fun `identical text and kind within 10 seconds reuses`() {
        assertTrue(reuse())
    }

    @Test
    fun `corrected final words never reuse the prefetch`() {
        assertFalse(reuse(finalText = "whatsapp nahi telegram kholo"))
    }

    @Test
    fun `a changed workKind never reuses the prefetch`() {
        assertFalse(reuse(finalKind = WorkKind.BROWSER_PLAN))
    }

    @Test
    fun `a prefetch older than 10 seconds never reuses`() {
        assertFalse(reuse(nowMs = 11_001L))
    }

    @Test
    fun `a turn with a memory hint never reuses the prefetch`() {
        assertFalse(reuse(hasMemoryHint = true))
    }
}
