package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M4 (1.47.0-PRO) — pure tests for the archive index (eviction record).
 */
class MemoryArchiveIndexTest {

    private fun entry(id: String, archivedAtMs: Long, hubPushed: Boolean = false) =
        ArchivedDoc(id, "Title $id", "pasted", 1000L, archivedAtMs, 50, hubPushed)

    @Test
    fun roundTripPreservesEntries() {
        val entries = listOf(entry("a", 3000L), entry("b", 2000L, true))
        val parsed = MemoryArchiveIndex.fromJson(MemoryArchiveIndex.toJson(entries))
        assertEquals(2, parsed.size)
        assertEquals("a", parsed[0].id) // newest first
        assertEquals("b", parsed[1].id)
        assertTrue(parsed[1].hubPushed)
        assertFalse(parsed[0].hubPushed)
    }

    @Test
    fun fromJsonIsFailClosed() {
        assertTrue(MemoryArchiveIndex.fromJson(null).isEmpty())
        assertTrue(MemoryArchiveIndex.fromJson("").isEmpty())
        assertTrue(MemoryArchiveIndex.fromJson("not json {{{").isEmpty())
        assertTrue(MemoryArchiveIndex.fromJson("{\"schemaVersion\":99,\"entries\":[]}").isEmpty())
    }

    @Test
    fun fromJsonSkipsCorruptEntries() {
        val raw = "{\"schemaVersion\":1,\"entries\":[" +
            "{\"id\":\"a\",\"title\":\"Ok\"}," +
            "{\"id\":\"\",\"title\":\"No id\"}," +
            "{\"title\":\"No id either\"}," +
            "not-an-object" +
            "]}"
        val parsed = MemoryArchiveIndex.fromJson(raw)
        assertEquals(1, parsed.size)
        assertEquals("a", parsed[0].id)
    }

    @Test
    fun addDedupesByIdKeepingFirst() {
        val first = MemoryArchiveIndex.add(emptyList(), listOf(entry("a", 1000L)))
        val again = MemoryArchiveIndex.add(first, listOf(entry("a", 2000L)))
        assertEquals(1, again.size)
        assertEquals(1000L, again[0].archivedAtMs) // the first entry wins
    }

    @Test
    fun addSortsNewestFirst() {
        val merged = MemoryArchiveIndex.add(
            listOf(entry("a", 1000L)),
            listOf(entry("b", 3000L), entry("c", 2000L))
        )
        assertEquals(listOf("b", "c", "a"), merged.map { it.id })
    }

    @Test
    fun markPushedFlipsOnlyListedIds() {
        val entries = listOf(entry("a", 1000L), entry("b", 2000L))
        val marked = MemoryArchiveIndex.markPushed(entries, setOf("b"))
        assertFalse(marked.first { it.id == "a" }.hubPushed)
        assertTrue(marked.first { it.id == "b" }.hubPushed)
    }

    @Test
    fun markPushedEmptyIdsIsNoop() {
        val entries = listOf(entry("a", 1000L))
        assertEquals(entries, MemoryArchiveIndex.markPushed(entries, emptySet()))
    }
}
