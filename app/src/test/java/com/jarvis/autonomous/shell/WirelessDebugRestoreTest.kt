package com.jarvis.autonomous.shell

import android.content.Context
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.65.0 — WirelessDebugRestore (§5.4): wireless-debugging restore.
 *
 * JVM-runnable surface: the guard order in attempt() (the two
 * Waiting branches never touch the Context), the runCatching
 * reads, and the result shapes. The Wi-Fi-on + grant + helper
 * restart path needs a device (ConnectivityManager + Settings +
 * a live helper) — CI / phone only.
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
class WirelessDebugRestoreTest {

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

    @Test fun `setting names are the hidden Global keys`() {
        assertEquals("adb_wifi_enabled", WirelessDebugRestore.SETTING_ADB_WIFI_ENABLED)
        assertEquals("adb_wifi_port", WirelessDebugRestore.SETTING_ADB_WIFI_PORT)
    }

    @Test fun `not paired waits with the wizard reason`() = runBlocking {
        val result = WirelessDebugRestore.attempt(
            jvmContext(),
            paired = false, restoreAllowed = true, grantHeld = true,
            startHelper = { error("must not be called") }
        )
        assertTrue(result is WirelessDebugRestore.RestoreResult.Waiting)
        assertTrue((result as WirelessDebugRestore.RestoreResult.Waiting).reason.contains("not paired"))
    }

    @Test fun `restore not allowed waits with the toggle reason`() = runBlocking {
        val result = WirelessDebugRestore.attempt(
            jvmContext(),
            paired = true, restoreAllowed = false, grantHeld = true,
            startHelper = { error("must not be called") }
        )
        assertTrue(result is WirelessDebugRestore.RestoreResult.Waiting)
        assertTrue((result as WirelessDebugRestore.RestoreResult.Waiting).reason.contains("auto-restore OFF"))
    }

    @Test fun `the guard order is paired first, then the toggle`() = runBlocking {
        // Both off: the pairing reason wins — the user is told the
        // first thing to fix, not the second.
        val result = WirelessDebugRestore.attempt(
            jvmContext(),
            paired = false, restoreAllowed = false, grantHeld = false,
            startHelper = { error("must not be called") }
        )
        assertTrue((result as WirelessDebugRestore.RestoreResult.Waiting).reason.contains("not paired"))
    }

    @Test fun `wireless debugging reads false without a runtime`() {
        assertFalse(WirelessDebugRestore.isWirelessDebuggingOn(jvmContext()))
    }

    @Test fun `reported port is unknown without a runtime`() {
        assertEquals(-1, WirelessDebugRestore.reportedPort(jvmContext()))
    }

    @Test fun `wifi check fails loudly, never a silent false`() {
        try {
            WirelessDebugRestore.isOnWifi(jvmContext())
            error("isOnWifi must not return a value without a ConnectivityManager")
        } catch (e: RuntimeException) {
            // DIAGNOSTIC (temporary — one CI run to identify the
            // exception CI actually throws; the console + XML show
            // only the assertTrue failure, not what was caught).
            println("WIFI-DIAG caught ${e::class.java.name}: ${e.message}")
            println("WIFI-DIAG frames: " + e.stackTrace.take(5).joinToString(" | ") {
                "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}"
            })
            // Expected on the JVM: the function does not swallow
            // the missing runtime into a false "no Wi-Fi". Which
            // RuntimeException surfaces depends on the android.jar
            // the tests compile against: API-34's stub throws
            // "Stub!" from getSystemService, while the API-36 jar
            // (compileSdk 36, CI) keeps ContextWrapper's delegation
            // and the uninitialised Application dereferences its
            // null base (NullPointerException). Either way the call
            // must not return normally. (The API-36 stub behaviour
            // could not be verified locally — sdkmanager cannot
            // fetch the platform manifest from this VM — so both
            // known mechanisms are accepted here, not just one.)
            assertTrue(
                e.message?.contains("Stub!") == true ||
                    e is NullPointerException
            )
        }
    }

    @Test fun `result shapes carry their reasons`() {
        val waiting = WirelessDebugRestore.RestoreResult.Waiting("Wi-Fi OFF hai")
        assertEquals("Wi-Fi OFF hai", waiting.reason)
        val failed = WirelessDebugRestore.RestoreResult.Failed("helper restart nahi hua")
        assertEquals("helper restart nahi hua", failed.reason)
        assertEquals(WirelessDebugRestore.RestoreResult.Ready, WirelessDebugRestore.RestoreResult.Ready)
        assertEquals(WirelessDebugRestore.RestoreResult.Restored, WirelessDebugRestore.RestoreResult.Restored)
    }
}
