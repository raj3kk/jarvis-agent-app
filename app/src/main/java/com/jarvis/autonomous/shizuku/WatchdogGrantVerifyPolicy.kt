package com.jarvis.autonomous.shizuku

/**
 * 1.65.0-PRO (vc 130) — Mika §5.4: watchdog-grant read-back
 * verification (pure, copying the ExtraGrantVerifyPolicy
 * pattern).
 *
 * A grant is NEVER assumed: the wizard reads it back via `pm
 * check-permission` / `appops get` output parsing. A grant
 * that does not verify is shown as NOT granted.
 *
 * Pure Kotlin — no Android imports.
 */
object WatchdogGrantVerifyPolicy {

    data class Verification(
        /** WRITE_SECURE_SETTINGS is granted (pm check-permission says so). */
        val writeSecureSettingsGranted: Boolean,
        /** ACCESS_RESTRICTED_SETTINGS app-op is allowed. */
        val restrictedSettingsAllowed: Boolean,
        /** The exact failing check (for the wizard's honest error line). */
        val failureReason: String
    ) {
        val granted: Boolean get() = writeSecureSettingsGranted && restrictedSettingsAllowed
        /** Human detail line (1.67.0 S1.3): success line, or the exact failing check. */
        val detail: String
            get() = if (granted) {
                "WRITE_SECURE_SETTINGS granted + ACCESS_RESTRICTED_SETTINGS allow — watchdog grant verified"
            } else failureReason
    }

    const val WATCHDOG_PERMISSION = "android.permission.WRITE_SECURE_SETTINGS"
    const val WATCHDOG_APPOP = "ACCESS_RESTRICTED_SETTINGS"

    /** What to do when the grant does not verify (1.67.0 S1.3). */
    enum class Fallback { RE_RUN_WIZARD, RETRY_OTHER_TRANSPORT }

    fun fallbackFor(granted: Boolean): Fallback? =
        if (granted) null else Fallback.RE_RUN_WIZARD

    /** True when an `appops get` output shows the op allowed. */
    fun appopAllowed(appopOut: String): Boolean =
        ExtraGrantVerifyPolicy.appopAllows(appopOut)

    /**
     * 1.67.0 (S1.3) three-read-back form: permission + app-op +
     * the harmless settings read must ALL pass.
     */
    fun verify(
        pmCheckOut: String,
        appopOut: String,
        settingsReadOk: Boolean
    ): Verification {
        val base = verify(pmCheckOut, appopOut)
        if (base.granted && !settingsReadOk) {
            return Verification(
                writeSecureSettingsGranted = base.writeSecureSettingsGranted,
                restrictedSettingsAllowed = false,
                failureReason = "verify failed: pm check=[$pmCheckOut] appop=[$appopOut] settingsRead=false"
            )
        }
        if (!base.granted) {
            return base.copy(
                failureReason = "verify failed: pm check=[$pmCheckOut] appop=[$appopOut] settingsRead=$settingsReadOk"
            )
        }
        return base
    }

    /**
     * Parse the two read-back outputs.
     * - `pm check-permission <perm> <pkg>` prints
     *   "Package <pkg> has <perm>" when granted, or an error /
     *   "does not have" line when not.
     * - `appops get <pkg> ACCESS_RESTRICTED_SETTINGS` prints a
     *   line containing "allow" when allowed ("ignore"/"deny"/
     *   "default" when not).
     * Anything unparseable = NOT granted (never assume).
     */
    fun verify(pmCheckOutput: String, appOpsOutput: String): Verification {
        val pm = pmCheckOutput.trim()
        val pmGranted = pm.contains("granted=true", ignoreCase = true) ||
            pm.contains("has android.permission.WRITE_SECURE_SETTINGS") ||
            (pm.contains("Package") && pm.contains("WRITE_SECURE_SETTINGS") &&
                !pm.contains("does not have", ignoreCase = true) &&
                !pm.contains("not granted", ignoreCase = true))
        val ops = appOpsOutput.trim().lowercase()
        val opsAllowed = ops.contains("allow") &&
            !ops.contains("disallow") &&
            !ops.contains("deny")
        val reason = when {
            !pmGranted && !opsAllowed -> "WRITE_SECURE_SETTINGS grant + restricted-settings app-op, dono verify nahi hue"
            !pmGranted -> "WRITE_SECURE_SETTINGS grant verify nahi hua (pm check-permission)"
            !opsAllowed -> "ACCESS_RESTRICTED_SETTINGS app-op allow nahi hai (appops get)"
            else -> ""
        }
        return Verification(pmGranted, opsAllowed, reason)
    }

    /** The Settings fallback line (manual `appops` is impossible without shell — the fallback is re-run or Shizuku). */
    fun fallbackLine(): String =
        "Grant verify nahi hua — wizard ka step dobara chalao, ya Shizuku transport se retry karo. " +
            "Manual appops shell ke bina possible nahi hai."
}
