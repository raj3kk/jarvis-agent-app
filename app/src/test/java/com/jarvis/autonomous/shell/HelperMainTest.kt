package com.jarvis.autonomous.shell

import android.content.Context
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.65.0 — HelperMain (§5.1): the helper entry point.
 *
 * JVM-runnable surface: the IPC dispatch guard rails in
 * [HelperMain.handle] — bad frame, non-allowlisted op, bad
 * token, and the two ops that never touch the ShellService
 * (ping, status). The ShellService itself is constructed with
 * an uninitialised Application (its constructor only stores
 * it), so no Android runtime is faked. The process entry
 * (main/run/serve — UID + cert verification + the socket
 * loop) runs only as the shell-UID helper on the device —
 * CI / phone only.
 *
 * There is no Android runtime on the JVM, so the Context is an
 * UNINITIALISED Application obtained via Unsafe.allocateInstance
 * (constructors are bypassed — every Android constructor would
 * throw the platform Stub!). It is a genuine non-null reference,
 * so Kotlin's parameter checks pass; any method called on it
 * throws the platform stub (RuntimeException "Stub!"). Nothing
 * here fakes an Android behaviour.
 */
class HelperMainTest {

    /** A non-null Context with no runtime behind it (see the class doc). */
    private fun jvmContext(): Context {
        // sun.misc.Unsafe is reached by name only: the Android
        // unit-test compile does not expose the sun package
        // (CI: "Unresolved reference 'sun'"), but the class is
        // present at runtime on the test JVM (jdk.unsupported).
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe")
        field.isAccessible = true
        val unsafe = field.get(null)
        val allocate = unsafeClass.getMethod("allocateInstance", Class::class.java)
        return allocate.invoke(unsafe, android.app.Application::class.java) as Context
    }

    private fun service() = ShellService(jvmContext())

    private fun request(op: String, token: String): JSONObject =
        JSONObject().apply {
            put("op", op)
            put("params", JSONObject().put("_token", token))
        }

    @Test fun `the helper must run as shell uid 2000`() {
        assertEquals(2000, HelperMain.SHELL_UID)
    }

    @Test fun `a null request is a bad IPC frame`() {
        val response = HelperMain.handle(service(), "token", null)
        assertFalse(response.ok)
        assertEquals("bad IPC frame", response.error)
    }

    @Test fun `an op outside the allowlist is refused before any work`() {
        val response = HelperMain.handle(service(), "token", request("exec", "token"))
        assertFalse(response.ok)
        assertTrue(response.error.contains("not allowlisted"))
    }

    @Test fun `a raw shell op is refused even with the right token`() {
        val response = HelperMain.handle(service(), "token", request("shell", "token"))
        assertFalse(response.ok)
        assertTrue(response.error.contains("not allowlisted"))
    }

    @Test fun `a wrong token is refused before the op runs`() {
        val response = HelperMain.handle(service(), "real-token", request("ping", "wrong-token"))
        assertFalse(response.ok)
        assertEquals("bad token", response.error)
    }

    @Test fun `ping answers pong with the right token`() {
        val response = HelperMain.handle(service(), "tok123", request("ping", "tok123"))
        assertTrue(response.ok)
        assertEquals("ok", response.data.optString("pong"))
    }

    @Test fun `status reports alive with no display yet`() {
        val response = HelperMain.handle(service(), "tok123", request("status", "tok123"))
        assertTrue(response.ok)
        assertTrue(response.data.optBoolean("alive"))
        assertEquals(-1, response.data.optInt("displayId"))
        assertFalse(response.data.optBoolean("trusted"))
    }

    @Test fun `blank input text is refused without touching the service`() {
        val response = HelperMain.handle(service(), "tok123", request("input_text", "tok123"))
        assertFalse(response.ok)
        assertEquals("text blank", response.error)
    }

    @Test fun `blank grant package is refused without touching the service`() {
        val response = HelperMain.handle(service(), "tok123", request("grant_watchdog", "tok123"))
        assertFalse(response.ok)
        assertEquals("package blank", response.error)
    }

    @Test fun `the release cert read fails safe without a runtime`() {
        assertNull(HelperMain.releaseCertSha256(jvmContext(), "com.jarvis.autonomous"))
    }
}
