package com.jarvis.autonomous.shizuku

/**
 * 1.36.15 — PURE verify + fallback policy for the two Shizuku
 * "Extra grants" (P-08 Usage access, P-09 Modify system settings).
 * No Android API, no Shizuku API — every input is a plain value,
 * so the local kotlinc+JUnit harness can test it.
 *
 * WHY THIS EXISTS (root cause, user phone report 2026-12-08
 * ~19:55 IST, Permissions tab, 1.36.10): both Extra grants showed
 * ✗ with the shell `cmd appops set ... allow` exiting 0 but the
 * read-back staying "default" (usage: `appop=[GET_USAGE_STATS:
 * default] usageEntries=0`; write-settings: `verify failed: appop
 * ya canWrite() ne allow nahi dikhaya`). The app never declared
 * `PACKAGE_USAGE_STATS` or `WRITE_SETTINGS` in the manifest, so
 * the grants could never land or verify:
 *  - `UsageStatsManager.queryUsageStats()` enforces
 *    PACKAGE_USAGE_STATS — without the declaration it throws
 *    (swallowed → 0 entries), so the old `usageCount > 0` gate
 *    could NEVER pass.
 *  - `cmd appops set` for a permission-backed op does not stick
 *    for an app that never declared the backing permission — the
 *    stored mode stays "default" even though the command exits 0.
 * The manifest fix (1.36.15) is the precondition; this policy
 * fixes the verify side so a real grant can no longer
 * false-negative:
 *  - Usage access passes on the appop read-back alone. The usage
 *    count is a DIAGNOSTIC (reported in the detail), not a gate:
 *    UsageStatsService aggregates asynchronously, so a fresh
 *    grant can legitimately show 0 entries for a while.
 *  - Write-settings still needs BOTH the appop read-back AND
 *    `Settings.System.canWrite()` (canWrite is the real API the
 *    app will use) — but the failure detail now names the exact
 *    read-back AND the Settings fallback.
 *  - When a step fails, [fallbackFor] names the official Settings
 *    screen that grants it for real (the shell path is not the
 *    only path, and on Vivo it is not guaranteed).
 */
object ExtraGrantVerifyPolicy {

    /** Step title used by ShizukuManager for the usage step. */
    const val USAGE_ACCESS_TITLE = "Usage access"

    /** Step title used by ShizukuManager for the write-settings step. */
    const val WRITE_SETTINGS_TITLE = "Modify system settings"

    /** The Settings screen that grants one of the two grants. */
    enum class FallbackAction {
        /** Settings → Usage access list (no per-app deep link exists). */
        USAGE_ACCESS_SETTINGS,

        /** Settings → Modify system settings, deep-linked to this app. */
        MANAGE_WRITE_SETTINGS
    }

    /** True when a `cmd appops get` output shows the op allowed. */
    fun appopAllows(appopOut: String): Boolean =
        appopOut.contains("allow", ignoreCase = true)

    /**
     * Usage access passes when the appop read-back says allow.
     * [usageEntries] is deliberately NOT a gate — see the class
     * KDoc (aggregation lag after a fresh grant).
     */
    fun usageAccessPassed(appopOut: String): Boolean = appopAllows(appopOut)

    /** Detail line for the usage step (success and failure). */
    fun usageAccessDetail(appopOut: String, usageEntries: Int): String {
        return if (usageAccessPassed(appopOut)) {
            if (usageEntries > 0) {
                "GET_USAGE_STATS allow — usage stats: $usageEntries entries " +
                    "(foreground app pehchanne ke liye)"
            } else {
                "GET_USAGE_STATS allow — usage data abhi 0 hai " +
                    "(grant lag gaya hai, data thodi der me aayega)"
            }
        } else {
            "verify: appop=[$appopOut] usageEntries=$usageEntries"
        }
    }

    /** Write-settings passes only when the appop AND canWrite() agree. */
    fun writeSettingsPassed(appopOut: String, canWrite: Boolean): Boolean =
        appopAllows(appopOut) && canWrite

    /** Detail line for the write-settings step (success and failure). */
    fun writeSettingsDetail(appopOut: String, canWrite: Boolean): String {
        return if (writeSettingsPassed(appopOut, canWrite)) {
            "WRITE_SETTINGS allow — Settings.System.canWrite = true"
        } else {
            "verify failed: appop=[$appopOut] canWrite=$canWrite — " +
                "Settings se ek baar allow karo (neeche wala button)"
        }
    }

    /**
     * The Settings fallback for a failed Extra-grant step, or null
     * when the step passed (or is not an Extra grant). The caller
     * (ShizukuCard) renders a button for the returned action.
     */
    fun fallbackFor(stepTitle: String, ok: Boolean): FallbackAction? {
        if (ok) return null
        return when (stepTitle) {
            USAGE_ACCESS_TITLE -> FallbackAction.USAGE_ACCESS_SETTINGS
            WRITE_SETTINGS_TITLE -> FallbackAction.MANAGE_WRITE_SETTINGS
            else -> null
        }
    }
}
