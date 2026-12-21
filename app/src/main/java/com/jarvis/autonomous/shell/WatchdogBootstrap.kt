package com.jarvis.autonomous.shell

import android.content.Context
import android.content.pm.PackageManager
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.shizuku.ShizukuManager
import com.jarvis.autonomous.shizuku.WatchdogGrantVerifyPolicy
import org.json.JSONObject

/**
 * 1.65.0-PRO (vc 130) — Mika §5.4 (Oktobot pattern): the
 * watchdog bootstrap.
 *
 * The one-time grant flow, run from the Phone Control wizard
 * AFTER the helper is up (the helper IS the shell — it runs
 * the grant commands; Shizuku is the fallback transport if the
 * helper path fails):
 * 1. `grant_watchdog` (helper op, allowlisted):
 *    `pm grant <pkg> android.permission.WRITE_SECURE_SETTINGS`
 *    then `appops set <pkg> ACCESS_RESTRICTED_SETTINGS allow`.
 * 2. Verify (never assume): read-back via `pm
 *    check-permission` / `appops get` output parsing + a
 *    harmless test (read the current
 *    `enabled_accessibility_services` value through the grant
 *    path). A grant that does not verify is shown as NOT
 *    granted, with the retry path (re-run the wizard step, or
 *    Shizuku transport and retry).
 *
 * Precondition: WRITE_SECURE_SETTINGS MUST be declared in
 * AndroidManifest.xml (grant-only-via-shell). The wizard
 * checks the declaration first and fails with the exact
 * reason, never a generic error.
 *
 * The grant survives reboots; the watchdog then writes
 * ENABLED_ACCESSIBILITY_SERVICES itself (WatchdogReapply, no
 * shell needed) at boot and every ~15 min. The grant does NOT
 * survive an app uninstall/reinstall — the wizard detects
 * "grant missing" on first run after an update and offers to
 * re-run the step.
 */
object WatchdogBootstrap {

    // 1.67.0 (S1.2, from the keep-alive slice): the pure
    // allowlist — exactly these two commands, in this order,
    // nothing else. The helper op and the Shizuku fallback both
    // run this same pair; the list is unit-tested so no third
    // grant can creep in.
    const val WATCHDOG_PACKAGE = "com.jarvis.autonomous"
    const val WATCHDOG_PERMISSION = "android.permission.WRITE_SECURE_SETTINGS"
    const val WATCHDOG_APPOP = "ACCESS_RESTRICTED_SETTINGS"
    const val GRANT_PERMISSION_COMMAND =
        "pm grant $WATCHDOG_PACKAGE $WATCHDOG_PERMISSION"
    const val ALLOW_RESTRICTED_SETTINGS_COMMAND =
        "cmd appops set $WATCHDOG_PACKAGE $WATCHDOG_APPOP allow"
    val GRANT_COMMANDS: List<String> =
        listOf(GRANT_PERMISSION_COMMAND, ALLOW_RESTRICTED_SETTINGS_COMMAND)

    /** Outcome of the pure two-command grant run. */
    sealed interface GrantOutcome {
        data object Granted : GrantOutcome
        data class Failed(val command: String, val reason: String) : GrantOutcome
    }

    /**
     * Runs exactly [GRANT_COMMANDS], in order, over [exec].
     * Stops at the first failure and names it. Never grants
     * anything else. (Transport wrappers above verify by
     * read-back afterwards — Granted here is not yet verified.)
     */
    suspend fun runGrant(exec: suspend (String) -> Result<String>): GrantOutcome {
        for (cmd in GRANT_COMMANDS) {
            val result = runCatching { exec(cmd) }.getOrElse {
                return GrantOutcome.Failed(cmd, it.message ?: it.javaClass.simpleName)
            }
            if (result.isFailure) {
                return GrantOutcome.Failed(
                    cmd,
                    result.exceptionOrNull()?.message ?: "shell error"
                )
            }
        }
        return GrantOutcome.Granted
    }

    /** Manifest-declaration check over a declared-permission list (pure). */
    fun isDeclared(requestedPermissions: Array<String>?): Boolean =
        requestedPermissions?.any { it == WATCHDOG_PERMISSION } == true

    /** Android wrapper for [isDeclared]. */
    @Suppress("DEPRECATION")
    fun isDeclared(context: Context): Boolean {
        return runCatching {
            val info = context.packageManager.getPackageInfo(
                context.packageName, PackageManager.GET_PERMISSIONS
            )
            isDeclared(info.requestedPermissions)
        }.getOrDefault(false)
    }

    /** The exact reason shown when the declaration is missing. */
    fun declarationMissingDetail(): String =
        "WRITE_SECURE_SETTINGS manifest me declare nahi hai — pm grant fail hoga. " +
            "(1.67.0 bug: declaration missing.)"

    enum class Transport { HELPER, SHIZUKU }

    data class GrantResult(
        val granted: Boolean,
        val verified: Boolean,
        val transport: Transport?,
        /** The exact failing command / reason on failure — never a generic error. */
        val reason: String
    )

    /** True when WRITE_SECURE_SETTINGS is declared in the manifest (the wizard checks first). */
    fun isGrantDeclared(context: Context): Boolean {
        return runCatching {
            val info = context.packageManager.getPackageInfo(
                context.packageName,
                android.content.pm.PackageManager.GET_PERMISSIONS
            )
            info.requestedPermissions?.contains("android.permission.WRITE_SECURE_SETTINGS") == true
        }.getOrDefault(false)
    }

    /**
     * Run the grant. Tries the helper first (it IS the shell),
     * then Shizuku. Verifies by read-back before reporting
     * success. [verifyOutput] runs the read-back commands and
     * returns their raw output (the caller supplies the
     * transport — helper IPC or Shizuku exec).
     */
    suspend fun runGrant(
        context: Context,
        verifyOutput: suspend (String) -> String?
    ): GrantResult {
        if (!isGrantDeclared(context)) {
            return GrantResult(
                granted = false, verified = false, transport = null,
                reason = "WRITE_SECURE_SETTINGS manifest mein declared nahi hai — pm grant fail hoga; pehle manifest theek karo"
            )
        }
        // Transport 1: the helper's allowlisted grant_watchdog op.
        val helperData = HelperProcess.call(
            "grant_watchdog",
            JSONObject().put("package", context.packageName)
        )
        if (helperData != null) {
            val verified = verifyGrant(context, verifyOutput)
            if (verified) {
                JarvisStateRepository.addDiagnostic(
                    "phone-control", "WATCHDOG_GRANT",
                    "Watchdog grant verified (helper transport)"
                )
                return GrantResult(true, true, Transport.HELPER, "")
            }
            return GrantResult(
                granted = true, verified = false, transport = Transport.HELPER,
                reason = "grant command chala, lekin read-back verify nahi hua — dobara try karo ya Shizuku transport use karo"
            )
        }
        // Transport 2: Shizuku fallback (the two shell commands, used ONLY by the bootstrap wizard).
        val shizukuResult = ShizukuManager.grantWatchdog()
        if (!shizukuResult.ok) {
            return GrantResult(
                granted = false, verified = false, transport = Transport.SHIZUKU,
                reason = "helper aur Shizuku dono se grant nahi hua (${shizukuResult.detail}) — Shizuku app kholo aur Start dabao, phir 'Grant karo' dobara dabao"
            )
        }
        // 2.4.8: Shizuku read-back bhi asal jaanch me —
        // verifyWatchdogGrant pehle dead tha, grant daava
        // bina us jaanch ke hota tha.
        val verified = verifyGrant(context, verifyOutput) &&
            runCatching { ShizukuManager.verifyWatchdogGrant().granted }
                .getOrDefault(false)
        if (verified) {
            JarvisStateRepository.addDiagnostic(
                "phone-control", "WATCHDOG_GRANT",
                "Watchdog grant verified (Shizuku transport)"
            )
            return GrantResult(true, true, Transport.SHIZUKU, "")
        }
        return GrantResult(
            granted = true, verified = false, transport = Transport.SHIZUKU,
            reason = "grant command chala (Shizuku), lekin read-back verify nahi hua — dobara try karo"
        )
    }

    /** Read-back verification: pm check-permission + appops get + the harmless settings read. */
    suspend fun verifyGrant(
        context: Context,
        runCommand: suspend (String) -> String?
    ): Boolean {
        val pmOut = runCommand("pm check-permission android.permission.WRITE_SECURE_SETTINGS ${context.packageName}")
        val appOpsOut = runCommand("appops get ${context.packageName} ACCESS_RESTRICTED_SETTINGS")
        val parsed = WatchdogGrantVerifyPolicy.verify(pmOut ?: "", appOpsOut ?: "")
        if (!parsed.granted) return false
        // Harmless test: read the current enabled_accessibility_services value through the grant path.
        val settingsOut = runCommand("settings get secure enabled_accessibility_services")
        return settingsOut != null
    }
}
