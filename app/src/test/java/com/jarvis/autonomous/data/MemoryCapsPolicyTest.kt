package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M4 (1.47.0-PRO) — pure tests for the cap / eviction policy.
 * No Android, no store — the rule is tested on its own.
 */
class MemoryCapsPolicyTest {

    private fun doc(id: String, createdAtMs: Long, bytes: Long, pinned: Boolean) =
        MemoryCapsPolicy.DocSize(id, createdAtMs, bytes, pinned)

    @Test
    fun caps_areRaised() {
        assertEquals(500, MemoryCapsPolicy.MAX_DOCUMENTS)
        assertEquals(20L * 1024L * 1024L, MemoryCapsPolicy.MAX_TOTAL_BYTES)
    }

    @Test
    fun noEvictionWhenUnderBothCaps() {
        val docs = listOf(doc("a", 1L, 100L, false), doc("b", 2L, 100L, false))
        assertTrue(MemoryCapsPolicy.selectEvictions(docs, 100L).isEmpty())
    }

    @Test
    fun countCapEvictsOldestFirst() {
        val docs = listOf(
            doc("a", 1L, 100L, false),
            doc("b", 2L, 100L, false),
            doc("c", 3L, 100L, false)
        )
        // 3 docs, cap 3, adding a 4th -> evict oldest (a).
        assertEquals(listOf("a"), MemoryCapsPolicy.selectEvictions(docs, 100L, 3, 1_000_000L))
    }

    @Test
    fun countCapEvictsEnoughForSeveral() {
        val docs = (1..5).map { doc("d$it", it.toLong(), 100L, false) }
        // 5 docs, cap 3, adding one -> evict 3 oldest (d1, d2, d3).
        assertEquals(
            listOf("d1", "d2", "d3"),
            MemoryCapsPolicy.selectEvictions(docs, 100L, 3, 1_000_000L)
        )
    }

    @Test
    fun pinnedDocsAreNeverEvicted() {
        val docs = listOf(
            doc("a", 1L, 100L, true), // oldest — but pinned
            doc("b", 2L, 100L, false),
            doc("c", 3L, 100L, false)
        )
        assertEquals(listOf("b"), MemoryCapsPolicy.selectEvictions(docs, 100L, 3, 1_000_000L))
    }

    @Test
    fun allPinnedMeansNoEviction_softCap() {
        val docs = listOf(
            doc("a", 1L, 100L, true),
            doc("b", 2L, 100L, true),
            doc("c", 3L, 100L, true)
        )
        // Cap exceeded and nothing can be evicted -> empty (the new
        // doc still saves; losing it would be the same bug again).
        assertTrue(MemoryCapsPolicy.selectEvictions(docs, 100L, 3, 1_000_000L).isEmpty())
    }

    @Test
    fun byteCapEvictsOldestUnpinned() {
        val docs = listOf(
            doc("a", 1L, 400L, false),
            doc("b", 2L, 400L, false)
        )
        // 800 bytes stored, cap 1000, new doc 300 -> 1100 > 1000 -> evict a.
        assertEquals(listOf("a"), MemoryCapsPolicy.selectEvictions(docs, 300L, 500, 1000L))
    }

    @Test
    fun byteCapSkipsPinnedEvenWhenItIsOldest() {
        val docs = listOf(
            doc("a", 1L, 400L, true),
            doc("b", 2L, 400L, false)
        )
        // a is pinned, so b goes even though a is older.
        assertEquals(listOf("b"), MemoryCapsPolicy.selectEvictions(docs, 300L, 500, 1000L))
    }

    @Test
    fun byteCapStopsAsSoonAsItFits() {
        val docs = listOf(
            doc("a", 1L, 100L, false),
            doc("b", 2L, 100L, false),
            doc("c", 3L, 100L, false)
        )
        // 300 stored, cap 350, new 100 -> 400 > 350 -> evict a only (300 fits).
        assertEquals(listOf("a"), MemoryCapsPolicy.selectEvictions(docs, 100L, 500, 350L))
    }

    @Test
    fun formatCapLabel() {
        assertEquals(
            "312/500 · 6.2 MB / 20 MB · 3 pinned",
            MemoryCapsPolicy.formatCapLabel(312, 6_500_000L, 3)
        )
        assertEquals(
            "0/500 · 0.0 MB / 20 MB · 0 pinned",
            MemoryCapsPolicy.formatCapLabel(0, 0L, 0)
        )
    }
}
