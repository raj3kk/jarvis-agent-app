package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.45.0 (M2) — unit tests for FieldStore: save/get round-trip,
 * alias + fallback lookup, confirmed-beats-extracted precedence,
 * secret refusal, delete, and fail-closed parsing. Runs against an
 * in-memory FieldStorage (no Android).
 */
class FieldStoreTest {

    private class MemStorage : FieldStorage {
        var raw: String? = null
        override fun readRaw(): String? = raw
        override fun writeRaw(json: String): Boolean {
            raw = json
            return true
        }
    }

    private fun store(): Pair<FieldStore, MemStorage> {
        val storage = MemStorage()
        return FieldStore(storage) to storage
    }

    @Test
    fun saveAndGetRoundTrip() {
        val (store, _) = store()
        assertTrue(store.saveField("phone", "98765 43210", "pdf", "doc-1", 42, false))
        val rec = store.getField("phone")
        assertEquals("98765 43210", rec?.value)
        assertEquals("pdf", rec?.source)
        assertEquals("doc-1", rec?.sourceDocId)
        assertEquals(42, rec?.sourceOffset)
        assertFalse(rec?.confirmed ?: true)
        assertEquals(1, store.count())
    }

    @Test
    fun lookupFoldsAliases() {
        val (store, _) = store()
        store.saveField("phone", "98765 43210", "pdf", "doc-1", 0, false)
        assertEquals("98765 43210", store.lookup("mobile number")?.value)
        assertEquals("98765 43210", store.lookup("Mobile No")?.value)
        assertEquals("98765 43210", store.lookup("PHONE")?.value)
    }

    @Test
    fun lookupFallsBackToContainedName() {
        val (store, _) = store()
        store.saveField("email", "a@b.c", "pdf", "doc-1", 0, false)
        assertEquals("a@b.c", store.lookup("Enter your email address")?.value)
        assertNull(store.lookup("Favourite colour"))
    }

    @Test
    fun saveDetailFieldIsConfirmedHudDetail() {
        val (store, _) = store()
        assertTrue(store.saveDetailField("Phone", "98765 43210"))
        val rec = store.getField("phone")
        assertTrue(rec?.confirmed ?: false)
        assertEquals("hud-detail", rec?.source)
        assertEquals("", rec?.sourceDocId)
    }

    @Test
    fun confirmedBeatsExtracted() {
        val (store, _) = store()
        // User typed the detail once (confirmed)...
        assertTrue(store.saveDetailField("phone", "98765 43210"))
        // ...a later doc re-extraction must NOT overwrite it.
        assertFalse(store.saveField("phone", "98111 22222", "pdf", "doc-2", 0, false))
        assertEquals("98765 43210", store.getField("phone")?.value)
        // ...but the user correcting it again DOES overwrite.
        assertTrue(store.saveDetailField("phone", "98111 22222"))
        assertEquals("98111 22222", store.getField("phone")?.value)
    }

    @Test
    fun extractedOverwritesExtracted() {
        val (store, _) = store()
        assertTrue(store.saveField("email", "old@b.c", "pdf", "doc-1", 0, false))
        assertTrue(store.saveField("email", "new@b.c", "image", "doc-2", 5, false))
        assertEquals("new@b.c", store.getField("email")?.value)
        assertEquals("image", store.getField("email")?.source)
    }

    @Test
    fun secretsAndBlanksAreRefused() {
        val (store, _) = store()
        assertFalse(store.saveField("OTP", "123456", "pasted"))
        assertFalse(store.saveField("password", "hunter2", "pasted"))
        assertFalse(store.saveDetailField("ATM PIN", "1234"))
        assertFalse(store.saveDetailField("CVV", "999"))
        assertFalse(store.saveField("", "x", "pasted"))
        assertFalse(store.saveField("phone", "", "pasted"))
        assertFalse(store.saveField("phone", "   ", "pasted"))
        assertEquals(0, store.count())
        // PIN code (postal) is fine.
        assertTrue(store.saveDetailField("PIN code", "800001"))
        assertEquals("800001", store.getField("pincode")?.value)
    }

    @Test
    fun saveExtractedCountsLandings() {
        val (store, _) = store()
        store.saveDetailField("phone", "98765 43210")
        val fields = listOf(
            FieldExtractor.ExtractedField("phone", "98111 22222", "doc-2", 0, "structured"),
            FieldExtractor.ExtractedField("email", "a@b.c", "doc-2", 10, "structured"),
            FieldExtractor.ExtractedField("city", "Patna", "doc-2", 20, "labeled")
        )
        // phone is confirmed — the extracted save skips it; 2 land.
        assertEquals(2, store.saveExtracted(fields, "pdf"))
        assertEquals("98765 43210", store.getField("phone")?.value)
        assertEquals("a@b.c", store.getField("email")?.value)
    }

    @Test
    fun deleteAndList() {
        val (store, _) = store()
        store.saveField("phone", "98765 43210", "pdf", "doc-1", 0, false)
        store.saveField("email", "a@b.c", "pdf", "doc-1", 0, false)
        assertEquals(2, store.listFields().size)
        assertTrue(store.deleteField("Phone"))
        assertNull(store.getField("phone"))
        assertFalse(store.deleteField("phone"))
        assertEquals(1, store.count())
    }

    @Test
    fun survivesAcrossInstances() {
        val (_, storage) = store()
        val first = FieldStore(storage)
        first.saveDetailField("email", "a@b.c")
        val second = FieldStore(storage)
        assertEquals("a@b.c", second.getField("email")?.value)
        assertEquals(1, second.count())
    }

    @Test
    fun corruptJsonFailsClosed() {
        val storage = MemStorage()
        storage.raw = "{not json"
        val store = FieldStore(storage)
        assertEquals(0, store.count())
        assertTrue(store.listFields().isEmpty())
        assertNull(store.getField("phone"))
        // ...and the store still works afterwards.
        assertTrue(store.saveDetailField("phone", "98765 43210"))
        assertEquals("98765 43210", store.getField("phone")?.value)
    }

    @Test
    fun sameValueIsANoop() {
        val (store, storage) = store()
        assertTrue(store.saveDetailField("phone", "98765 43210"))
        val firstRaw = storage.raw
        assertTrue(store.saveDetailField("phone", "98765 43210"))
        assertEquals(firstRaw, storage.raw)
    }
}
