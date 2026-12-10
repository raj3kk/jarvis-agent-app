package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * M4 (1.47.0-PRO) — store-level tests: pinning, pin-aware eviction,
 * soft cap, archive index. Plain JUnit4 (no Robolectric) so it runs
 * in the local harness; the store is exercised through an in-memory
 * [DocumentStorage] (the file-backed path is covered by
 * DocumentMemoryTest's Robolectric tests).
 */
class DocumentMemoryM4Test {

    /** In-memory [DocumentStorage] WITH the M4 archive-index methods. */
    private class InMemoryDocumentStorage : DocumentStorage {
        private val docs = HashMap<String, String>()
        private var index: String? = null
        private var archiveIndex: String? = null

        override fun listDocIds(): List<String> = docs.keys.sorted()
        override fun readDoc(id: String): String? = docs[id]
        override fun writeDoc(id: String, json: String): Boolean {
            docs[id] = json
            return true
        }

        override fun deleteDoc(id: String): Boolean = docs.remove(id) != null
        override fun readIndex(): String? = index
        override fun writeIndex(json: String): Boolean {
            index = json
            return true
        }

        override fun deleteAll() {
            docs.clear()
            index = null
            archiveIndex = null
        }

        override fun readArchiveIndex(): String? = archiveIndex
        override fun writeArchiveIndex(json: String): Boolean {
            archiveIndex = json
            return true
        }
    }

    private fun newStore(maxDocs: Int = 3, maxBytes: Long = 1_000_000L) =
        DocumentMemoryStore(InMemoryDocumentStorage(), maxDocs, maxBytes)

    private fun save(store: DocumentMemoryStore, title: String, text: String): SaveResult {
        val result = store.saveDocument(title, text, "pasted")
        assertTrue("save must succeed: ${result.reason}", result.ok)
        assertNotNull(result.id)
        return result
    }

    @Test
    fun pinRoundTripAndListPinned() {
        val store = newStore()
        val a = save(store, "A", "Pehla document alpha text.")
        save(store, "B", "Doosra document beta text.")
        assertTrue(store.pinDocument(a.id!!))
        assertEquals(listOf("A"), store.listPinned().map { it.title })
        assertTrue(store.getDocument(a.id!!)!!.pinned)
        assertTrue(store.unpinDocument(a.id!!))
        assertTrue(store.listPinned().isEmpty())
        assertFalse(store.getDocument(a.id!!)!!.pinned)
    }

    @Test
    fun pinSurvivesSecondStoreInstance() {
        val storage = InMemoryDocumentStorage()
        val storeA = DocumentMemoryStore(storage)
        val a = save(storeA, "A", "Pehla document alpha text.")
        assertTrue(storeA.pinDocument(a.id!!))
        // A second instance over the same storage (engine + UI shape):
        // the pin must survive — it lives in the record file AND the index.
        val storeB = DocumentMemoryStore(storage)
        assertEquals(listOf("A"), storeB.listPinned().map { it.title })
        assertTrue(storeB.getDocument(a.id!!)!!.pinned)
    }

    @Test
    fun pinUnknownIdReturnsFalse() {
        val store = newStore()
        assertFalse(store.pinDocument("doc-1-deadbeef"))
        assertFalse(store.unpinDocument("doc-1-deadbeef"))
    }

    @Test
    fun evictionSkipsPinnedOldest() {
        val store = newStore(maxDocs = 3)
        val a = save(store, "A", "Pehla document alpha text.")
        Thread.sleep(5)
        val b = save(store, "B", "Doosra document beta text.")
        Thread.sleep(5)
        save(store, "C", "Teesra document gamma text.")
        Thread.sleep(5)
        assertTrue(store.pinDocument(a.id!!))
        // Cap is 3; saving D must evict B (oldest UNPINNED), not A.
        val d = store.saveDocument("D", "Chautha document delta text.", "pasted")
        assertTrue(d.ok)
        assertEquals(listOf(b.id), d.evictedIds)
        assertEquals(1, d.evictedRecords.size)
        assertEquals("B", d.evictedRecords[0].title)
        assertTrue(d.evictedRecords[0].text.contains("Doosra"))
        assertNotNull(store.getDocument(a.id!!))
        assertNull(store.getDocument(b.id!!))
        assertNotNull(store.getDocument(d.id!!))
        assertEquals(3, store.stats().docCount)
    }

    @Test
    fun allPinnedSoftCapNewDocStillSaves() {
        val store = newStore(maxDocs = 3)
        val a = save(store, "A", "Pehla document alpha text.")
        Thread.sleep(5)
        val b = save(store, "B", "Doosra document beta text.")
        Thread.sleep(5)
        val c = save(store, "C", "Teesra document gamma text.")
        assertTrue(store.pinDocument(a.id!!))
        assertTrue(store.pinDocument(b.id!!))
        assertTrue(store.pinDocument(c.id!!))
        val d = store.saveDocument("D", "Chautha document delta text.", "pasted")
        assertTrue("all-pinned must not refuse the new doc", d.ok)
        assertTrue(d.evictedIds.isEmpty())
        assertEquals(4, store.stats().docCount)
    }

    @Test
    fun evictionWritesArchiveIndexAndMarkPushed() {
        val store = newStore(maxDocs = 2)
        val a = save(store, "A", "Pehla document alpha text.")
        Thread.sleep(5)
        save(store, "B", "Doosra document beta text.")
        Thread.sleep(5)
        store.saveDocument("C", "Teesra document gamma text.", "pasted")
        val archived = store.listArchived()
        assertEquals(1, archived.size)
        assertEquals(a.id, archived[0].id)
        assertEquals("A", archived[0].title)
        assertFalse(archived[0].hubPushed)
        assertTrue(store.markArchivedPushed(listOf(a.id!!)))
        assertTrue(store.listArchived()[0].hubPushed)
    }

    @Test
    fun byteCapEvictionSkipsPinned() {
        // ~200-byte docs; byte cap 450 forces an eviction on the 3rd save.
        val store = DocumentMemoryStore(InMemoryDocumentStorage(), 500, 450L)
        val text = "x".repeat(150)
        val a = save(store, "A", text)
        Thread.sleep(5)
        val b = save(store, "B", text)
        Thread.sleep(5)
        assertTrue(store.pinDocument(a.id!!))
        val c = store.saveDocument("C", text, "pasted")
        assertTrue(c.ok)
        assertEquals(listOf(b.id), c.evictedIds)
        assertNotNull(store.getDocument(a.id!!))
    }

    @Test
    fun capsConstantsAreM4Values() {
        assertEquals(500, DocumentMemoryStore.MAX_DOCUMENTS)
        assertEquals(20L * 1024L * 1024L, DocumentMemoryStore.MAX_TOTAL_BYTES)
    }
}
