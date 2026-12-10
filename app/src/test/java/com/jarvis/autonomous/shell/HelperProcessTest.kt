package com.jarvis.autonomous.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.65.0 — HelperProcess (§5.1): the helper lifecycle.
 *
 * JVM-runnable surface: the token minting, the constants, the
 * state shape, and the no-token IPC guard. Everything that
 * needs a Context or a live helper (launchLine, startViaShizuku,
 * startViaAdb, discoverAdbPort, ping, status, stop) runs on the
 * device / in CI — this file says so instead of faking it.
 */
class HelperProcessTest {

    /** Reset the in-memory IPC token (private var) so the no-token guard is deterministic. */
    private fun resetIpcToken() {
        val field = HelperProcess::class.java.getDeclaredField("ipcToken")
        field.isAccessible = true
        field.set(HelperProcess, "")
    }

    @Test fun `mintToken is a 32-char lowercase hex token`() {
        val token = HelperProcess.mintToken()
        assertEquals(32, token.length)
        assertTrue(token.matches(Regex("[0-9a-f]{32}")))
        // Leave the token cleared so other tests see the no-token state.
        resetIpcToken()
    }

    @Test fun `mintToken rotates on every start`() {
        val first = HelperProcess.mintToken()
        val second = HelperProcess.mintToken()
        assertNotEquals(first, second)
        resetIpcToken()
    }

    @Test fun `minted token is the live token`() {
        val token = HelperProcess.mintToken()
        val field = HelperProcess::class.java.getDeclaredField("ipcToken")
        field.isAccessible = true
        assertEquals(token, field.get(HelperProcess) as String)
        resetIpcToken()
    }

    @Test fun `helper listens on the documented loopback port`() {
        assertEquals(18791, HelperProcess.HELPER_PORT)
        assertEquals(10_000, HelperProcess.IPC_TIMEOUT_MS)
        assertEquals("jarvis-adb", HelperProcess.ADB_KEY_ALIAS)
    }

    @Test fun `helper states cover the full lifecycle`() {
        val states = HelperProcess.HelperState.values().map { it.name }
        assertEquals(listOf("NOT_PAIRED", "PAIRED_DOWN", "ALIVE", "DOWN"), states)
    }

    @Test fun `status defaults are down with no display`() {
        val status = HelperProcess.Status(HelperProcess.HelperState.DOWN)
        assertEquals(-1, status.displayId)
        assertEquals(false, status.trusted)
        assertEquals("", status.transport)
        assertEquals("", status.reason)
    }

    @Test fun `call without a minted token returns null, never a fake ok`() {
        resetIpcToken()
        assertNull(HelperProcess.call("ping"))
    }

    @Test fun `call with an unknown op and no token still returns null`() {
        resetIpcToken()
        assertNull(HelperProcess.call("exec"))
    }
}
