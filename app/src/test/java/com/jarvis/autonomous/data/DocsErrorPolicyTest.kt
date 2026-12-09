package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.43.0 (HUB-12) — DocsErrorPolicy tests: the hub's distinct
 * `stale_timestamp` error maps to the phone-clock line (app-side only).
 */
class DocsErrorPolicyTest {

    @Test
    fun `stale_timestamp maps to the phone clock line`() {
        val line = DocsErrorPolicy.userLineFor("stale_timestamp")
        assertTrue(line!!.contains("ghadi"))
        assertTrue(line.contains("Automatic"))
        assertEquals(line, DocsErrorPolicy.extractErrorLine("stale_timestamp"))
        assertEquals(line, DocsErrorPolicy.confirmErrorLine("stale_timestamp"))
    }

    @Test
    fun `bad_signature maps to the pairing line`() {
        assertTrue(DocsErrorPolicy.userLineFor("bad_signature")!!.contains("Pairing"))
    }

    @Test
    fun `unknown errors keep the existing fail shape`() {
        assertNull(DocsErrorPolicy.userLineFor("something_else"))
        assertEquals("Extract fail: something_else", DocsErrorPolicy.extractErrorLine("something_else"))
        assertEquals("Confirm fail: something_else", DocsErrorPolicy.confirmErrorLine("something_else"))
    }

    @Test
    fun `missing_fields is not remapped`() {
        assertNull(DocsErrorPolicy.userLineFor("missing_fields"))
    }
}
