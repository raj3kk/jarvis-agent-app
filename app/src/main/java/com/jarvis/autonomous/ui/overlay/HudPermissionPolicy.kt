package com.jarvis.autonomous.ui.overlay

import com.jarvis.autonomous.data.HudPermissionAnswer
import com.jarvis.autonomous.data.HudPermissionKind
import com.jarvis.autonomous.data.HudPermissionRequest

/**
 * 1.38.0 — HUD permission channel (pure policy).
 *
 * When Jarvis needs a permission, the HUD shows the request with THREE
 * tappable options: Allow, Allow all time, Deny. "Allow all time"
 * persists a grant keyed by the permission/action — Jarvis must NOT ask
 * again for that permission/action (the user's rule: "koi approval nhi
 * jb user ek baar m Allow all time kr de"). A Deny is session-only
 * suppression: it is never persisted, so a later turn can ask again.
 *
 * Grant keys (plain prefs, NOT secrets — they name a permission/action,
 * they carry no credential):
 * - browser open: `browser.open:<host>` (host without `www.`, lowercased,
 *   port stripped) — one grant covers the host, not one URL.
 * - Android runtime permission: `android:<PERMISSION>` (e.g.
 *   `android:android.permission.RECORD_AUDIO`).
 *
 * Wired kinds in this release: BROWSER_OPEN (engine browser approval)
 * and ANDROID (runtime permission needed, concretely RECORD_AUDIO
 * revoked at mic-loop restore). SENSITIVE_ACTION confirms are NOT
 * rewired here (they go through voice askUserVoice + task-scoped
 * confirmedSensitiveKeys; a loop confirm-request hook is a bigger
 * refactor) — the model supports the kind for later.
 *
 * Pure so the harness can test it: no Android imports.
 */
object HudPermissionPolicy {

    /** Grant key for opening a browser URL — one key per host. */
    fun browserOpenKey(url: String): String {
        val host = url.substringAfter("://", url)
            .substringBefore("/")
            .substringBefore(":")
            .lowercase()
            .removePrefix("www.")
        return "browser.open:$host"
    }

    /** Grant key for an Android runtime permission. */
    fun androidKey(permission: String): String = "android:$permission"

    /** Build the HUD request for a browser-open approval. */
    fun browserOpenRequest(url: String): HudPermissionRequest = HudPermissionRequest(
        kind = HudPermissionKind.BROWSER_OPEN,
        key = browserOpenKey(url),
        title = "Ye page kholun?",
        detail = url
    )

    /** Build the HUD request for an Android runtime permission. */
    fun androidRequest(permission: String, label: String): HudPermissionRequest =
        HudPermissionRequest(
            kind = HudPermissionKind.ANDROID,
            key = androidKey(permission),
            title = "$label permission chahiye",
            detail = permission
        )
}
