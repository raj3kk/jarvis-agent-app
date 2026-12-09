package com.jarvis.autonomous.data

/**
 * 1.38.0 — HUD permission channel model (pure).
 *
 * When Jarvis needs a permission, the HUD shows the request with THREE
 * tappable options: Allow, Allow all time, Deny. "Allow all time"
 * persists a grant keyed by the permission/action — Jarvis must NOT ask
 * again for that permission/action (the user's rule: "koi approval nhi
 * jb user ek baar m Allow all time kr de"). A Deny is session-only
 * suppression: it is never persisted, so a later turn can ask again.
 *
 * Lives in `data` (not `ui.overlay`) so `JarvisStateRepository` can
 * hold the pending request without a data->ui dependency; the
 * key-building + request-building policy is `HudPermissionPolicy`
 * (ui.overlay), which imports these types.
 */
enum class HudPermissionKind { BROWSER_OPEN, ANDROID }

/** The three HUD options. */
enum class HudPermissionAnswer { ALLOW_ONCE, ALLOW_ALL_TIME, DENY }

/** One pending permission request, shown as a card in the HUD. */
data class HudPermissionRequest(
    val kind: HudPermissionKind,
    val key: String,
    val title: String,
    val detail: String
)
