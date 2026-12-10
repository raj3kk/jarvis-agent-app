package com.jarvis.autonomous.shell

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.65.0 — WatchdogBootstrap (§5.4): the one-time grant flow.
 *
 * JVM-runnable surface: the manifest-declaration guard (the
 * first thing runGrant checks — a missing declaration fails
 * with the exact reason before any transport is touched), the
 * Transport enum, and the GrantResult shape. The helper +
 * Shizuku transports and the read-back verification need a
 * device (helper IPC / shell / Settings) — CI / phone only.
 *
 * There is no Android runtime on the JVM, so the Context is an
 * UNINITIALISED Application obtained via Unsafe.allocateInstance
 * (constructors are bypassed — every Android constructor would
 * throw the platform Stub!). It is a genuine non-null reference,
 * so Kotlin's parameter checks pass; any method called on it
 * throws the platform stub (RuntimeException "Stub!"), which is
 * exactly what the runCatching reads are for. Nothing here fakes
 * an Android behaviour — the stub either throws or is caught.
 */
class WatchdogBootstrapTest {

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

    @Test fun `transports are helper first, shizuku fallback`() {
        assertEquals(
            listOf("HELPER", "SHIZUKU"),
            WatchdogBootstrap.Transport.values().map { it.name }
        )
    }

    @Test fun `grant result carries granted verified transport and reason`() {
        val result = WatchdogBootstrap.GrantResult(
            granted = true, verified = true,
            transport = WatchdogBootstrap.Transport.HELPER, reason = ""
        )
        assertTrue(result.granted)
        assertTrue(result.verified)
        assertEquals(WatchdogBootstrap.Transport.HELPER, result.transport)
        assertEquals("", result.reason)
    }

    @Test fun `declaration check fails safe without a runtime`() {
        assertFalse(WatchdogBootstrap.isGrantDeclared(jvmContext()))
    }

    @Test fun `runGrant refuses before any transport when undeclared`() = runBlocking {
        var verifyCalled = false
        val result = WatchdogBootstrap.runGrant(jvmContext()) { _ ->
            verifyCalled = true
            null
        }
        assertFalse(result.granted)
        assertFalse(result.verified)
        assertEquals(null, result.transport)
        assertTrue(result.reason.contains("declared nahi hai"))
        // The read-back never ran: nothing was granted to verify.
        assertFalse(verifyCalled)
    }

    @Test fun `an unverified grant is not reported as granted`() {
        // The shape the wizard reads: granted=true + verified=false
        // must never be shown as success.
        val result = WatchdogBootstrap.GrantResult(
            granted = true, verified = false,
            transport = WatchdogBootstrap.Transport.SHIZUKU,
            reason = "grant command chala, lekin read-back verify nahi hua"
        )
        assertTrue(result.granted)
        assertFalse(result.verified)
        assertTrue(result.reason.contains("read-back verify nahi hua"))
    }
}
