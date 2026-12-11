package com.jarvis.autonomous.service

import android.content.Context
import android.provider.Settings
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.shizuku.ShizukuGuard

/**
 * 1.65.0-PRO (vc 130) — Mika §5.4: the app-side watchdog
 * re-apply (the part that works with Shizuku DOWN).
 *
 * Using the granted WRITE_SECURE_SETTINGS, the app itself
 * writes Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES (its
 * OWN service entry ONLY — never any other app's) +
 * ACCESSIBILITY_ENABLED = 1. Called from BootCompletedReceiver
 * and the backstop 15-min tick (the existing ShizukuGuard.decide
 * tick — decide() gains a `grantHeld` input: when the grant is
 * held, ReapplyAccessibility may execute app-side even when
 * Shizuku is not Ready).
 *
 * The two-tick rule, 1/hour cap, 24 h anti-fight pause, and the
 * visible Hinglish note on every auto-change
 * (GUARD_REENABLE_NOTE / GUARD_PAUSED_NOTE — existing wording,
 * reused verbatim) all stay. The watchdog NEVER touches another
 * app's entry and NEVER re-enables anything the user turned off
 * twice within 24 h.
 */
object WatchdogReapply {

    /** True when the app holds the WRITE_SECURE_SETTINGS grant (checked by the caller via read-back). */
    fun hasGrant(context: Context): Boolean {
        return context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    /**
     * The Accessibility component string for this app (pure —
     * the Settings write itself is device-only, tested on the
     * phone). Extracted so the merge rule is unit-tested.
     */
    fun componentFor(packageName: String): String =
        "$packageName/${JarvisAccessibilityService::class.java.canonicalName}"

    /**
     * Merge our entry into the colon-separated services list
     * (pure): add only when missing, never drop another app's
     * entry, never duplicate. Returns the list to write, or
     * null when nothing must change (already listed).
     */
    fun mergeServiceEntry(current: String, component: String): String? {
        val parts = current.split(":").filter { it.isNotBlank() }
        if (parts.any { it.equals(component, ignoreCase = true) }) return null
        return (parts + component).joinToString(":")
    }

    /**
     * 1.67.0 (S1.4, from the keep-alive slice): pure append-only
     * merge over a nullable read. Null input (the read failed)
     * returns null — the caller must write nothing, because
     * writing only Jarvis's entry would silently wipe every
     * other service from the list. A blank/`"null"` value
     * becomes just this component; an already-listed component
     * is returned unchanged.
     */
    fun mergeEnabledServices(current: String?, component: String): String? {
        if (current == null) return null
        val trimmed = current.trim()
        if (trimmed.isBlank() || trimmed == "null") return component
        if (trimmed.split(":").any { it.equals(component, ignoreCase = true) }) return trimmed
        return "$trimmed:$component"
    }

    /**
     * Re-apply Jarvis's own Accessibility entry, app-side (no
     * shell). Returns true only when the setting now lists
     * Jarvis. The caller owns the guard decision (two-tick /
     * anti-fight / rate cap) — this function only writes.
     */
    fun reapplyOwnService(context: Context): Boolean {
        val component = componentFor(context.packageName)
        return runCatching {
            val current = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: ""
            val merged = mergeServiceEntry(current, component)
            if (merged != null) {
                Settings.Secure.putString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                    merged
                )
            }
            Settings.Secure.putInt(
                context.contentResolver,
                Settings.Secure.ACCESSIBILITY_ENABLED,
                1
            )
            val after = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: ""
            val listed = after.split(":").any { it.equals(component, ignoreCase = true) }
            if (listed) {
                JarvisStateRepository.addDiagnostic(
                    "shizuku", "GUARD_REAPPLY",
                    "Watchdog ne Accessibility dobara ON kiya (app-side, grant se — Shizuku band tha)"
                )
                ShizukuGuard.postReenableNote(context)
            }
            listed
        }.getOrDefault(false)
    }
}
