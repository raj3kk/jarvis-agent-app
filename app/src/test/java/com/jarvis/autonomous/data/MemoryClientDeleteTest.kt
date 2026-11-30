package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * F3 (1.28.0) — unit tests for the hub-delete id lookup: the phone
 * never persists the hub memory_id for a doc, so deleteDocumentMemory
 * resolves it by matching the "[Doc: title]" document row in a pull
 * result. No network, no pairing — the signed DELETE itself is covered
 * by the hub route once the server ships it.
 */
class MemoryClientDeleteTest {

    private fun pull(vararg mems: MemoryClient.HubMemory) =
        MemoryClient.PullResult(mems.toList(), emptyList(), 0L)

    @Test
    fun findDocumentMemoryIdMatchesDocRowByTitle() {
        val result = pull(
            MemoryClient.HubMemory(4L, "User ko subah chai pasand hai", "fact", 1L),
            MemoryClient.HubMemory(5L, "[Doc: test]\npehla hissa", "document", 2L)
        )
        assertEquals(5L, MemoryClient.findDocumentMemoryId(result, "test"))
    }

    @Test
    fun findDocumentMemoryIdIgnoresNonDocumentKind() {
        val result = pull(
            MemoryClient.HubMemory(9L, "[Doc: test]\npehla hissa", "fact", 1L)
        )
        assertNull(MemoryClient.findDocumentMemoryId(result, "test"))
    }

    @Test
    fun findDocumentMemoryIdReturnsNullWhenAbsent() {
        val result = pull(
            MemoryClient.HubMemory(5L, "[Doc: doosra]\npehla hissa", "document", 2L)
        )
        assertNull(MemoryClient.findDocumentMemoryId(result, "test"))
        assertNull(MemoryClient.findDocumentMemoryId(pull(), "test"))
    }

    @Test
    fun findDocumentMemoryIdNeedsExactTitle() {
        val result = pull(
            MemoryClient.HubMemory(5L, "[Doc: test doc]\npehla hissa", "document", 2L)
        )
        assertNull(MemoryClient.findDocumentMemoryId(result, "test"))
        assertEquals(5L, MemoryClient.findDocumentMemoryId(result, "test doc"))
    }
}
