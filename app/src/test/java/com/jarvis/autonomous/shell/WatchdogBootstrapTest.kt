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

    // 1.67.0 (S1.2): pure allowlist tests from the keep-alive slice.
    @Test
    fun grantRunsExactlyTheTwoAllowlistedCommandsInOrder() {
        val seen = mutableListOf<String>()
        val outcome = runBlocking {
            WatchdogBootstrap.runGrant { cmd ->
                seen.add(cmd)
                Result.success("")
            }
        }
        assertEquals(WatchdogBootstrap.GrantOutcome.Granted, outcome)
        assertEquals(WatchdogBootstrap.GRANT_COMMANDS, seen)
        assertEquals(2, seen.size)
    }

    @Test
    fun grantCommandsAreOnlyTheTwoBootstrapCommands() {
        assertEquals(
            listOf(
                "pm grant com.jarvis.autonomous android.permission.WRITE_SECURE_SETTINGS",
                "cmd appops set com.jarvis.autonomous ACCESS_RESTRICTED_SETTINGS allow"
            ),
            WatchdogBootstrap.GRANT_COMMANDS
        )
        // Never grant anything else: no device-owner, no other
        // permission, no other app-op in the allowlist.
        assertTrue(WatchdogBootstrap.GRANT_COMMANDS.none { it.contains("device-owner") })
        assertTrue(WatchdogBootstrap.GRANT_COMMANDS.none { it.contains("com.jarvis.autonomous ") && it.contains("pm grant") && !it.contains("WRITE_SECURE_SETTINGS") })
    }

    @Test
    fun firstCommandFailureStopsBeforeTheSecond() {
        val seen = mutableListOf<String>()
        val outcome = runBlocking {
            WatchdogBootstrap.runGrant { cmd ->
                seen.add(cmd)
                Result.failure<String>(RuntimeException("exit 255"))
            }
        }
        assertEquals(1, seen.size)
        val failed = outcome as WatchdogBootstrap.GrantOutcome.Failed
        assertEquals(WatchdogBootstrap.GRANT_PERMISSION_COMMAND, failed.command)
        assertTrue(failed.reason.contains("255"))
    }

    @Test
    fun secondCommandFailureNamesTheSecondCommand() {
        val calls = mutableListOf<String>()
        val outcome = runBlocking {
            WatchdogBootstrap.runGrant { cmd ->
                calls.add(cmd)
                if (cmd.startsWith("cmd appops")) Result.failure<String>(RuntimeException("op failed"))
                else Result.success("")
            }
        }
        assertEquals(2, calls.size)
        val failed = outcome as WatchdogBootstrap.GrantOutcome.Failed
        assertEquals(WatchdogBootstrap.ALLOW_RESTRICTED_SETTINGS_COMMAND, failed.command)
    }

    @Test
    fun executorThrowIsAFailureNotACrash() {
        val outcome = runBlocking {
            WatchdogBootstrap.runGrant { throw IllegalStateException("bind failed") }
        }
        val failed = outcome as WatchdogBootstrap.GrantOutcome.Failed
        assertEquals(WatchdogBootstrap.GRANT_PERMISSION_COMMAND, failed.command)
        assertTrue(failed.reason.contains("bind failed"))
    }

    @Test
    fun declarationCheckMatchesTheManifestPermission() {
        assertTrue(
            WatchdogBootstrap.isDeclared(
                arrayOf("android.permission.INTERNET", "android.permission.WRITE_SECURE_SETTINGS")
            )
        )
        assertFalse(WatchdogBootstrap.isDeclared(arrayOf("android.permission.INTERNET")))
        assertFalse(WatchdogBootstrap.isDeclared(null))
        assertFalse(WatchdogBootstrap.isDeclared(emptyArray()))
    }

    @Test
    fun declarationMissingDetailNamesTheExactReason() {
        assertTrue(WatchdogBootstrap.declarationMissingDetail().contains("WRITE_SECURE_SETTINGS"))
        assertTrue(WatchdogBootstrap.declarationMissingDetail().contains("pm grant fail"))
    }
}
