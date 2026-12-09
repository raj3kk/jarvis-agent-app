package com.jarvis.autonomous.browser

import com.jarvis.autonomous.data.CaptchaAssistState
import org.json.JSONObject

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (d, half 2): captcha HUD
 * surfacing (SL-4 stands — surfacing is human-assist, never
 * auto-solve).
 *
 * When a captcha appears, the user must solve it ONCE, in place,
 * without leaving what he is doing — and the session must persist
 * after, so the same site does not challenge again. This policy is
 * the surfacing half: it decides WHEN to surface, builds the
 * payload the HUD shows, and dedupes (one surface per challenge).
 *
 * The payload maps 1:1 onto the 1.38.0 HUD's permission request
 * (HudPermissionRequest kind/key/title/detail, carried on
 * JarvisStateRepository.pendingHudPermission) — at the rebase onto
 * 1.38.0 the HUD reads [CaptchaHudPayload] and shows the captcha
 * card with the Browser tab's solve canvas. Until then the payload
 * rides on JarvisStateRepository.captchaHudNudge (the seam this
 * release adds) and the existing channels carry the user: the
 * Browser tab's CaptchaAssistCard, the chat line, the voice line,
 * and the hub WS notification. The old pill does NOT get a
 * captcha line in this release — its 5-flow combine is fragile
 * (the WAVE-2 comment in FloatingJarvisOverlay: a 6-flow combine
 * does not resolve on this toolchain), and the 1.38.0 redesign
 * owns the pill. That is a recorded deferred item, not a silent
 * drop (see BUILD_NOTES D2).
 *
 * Surfacing rules ([shouldSurface]):
 * - the challenge is ACTIVE (SOLVED / ABORTED / TIMED_OUT never
 *   surface — a timed-out card re-shows through the browse
 *   short-circuit's own re-show path, not through here).
 * - not already surfaced for this taskId (one surface per
 *   challenge — the user is interrupted once, never spammed).
 * - assistCount ≤ 3 (the 3-assist budget — a 4th surface is a
 *   loop, not help).
 * - ANY challenge type surfaces (grids, text, sliders, GeeTest,
 *   Turnstile, v3 — surfacing is human-assist, so the NEVER-auto
 *   types surface exactly like the auto-scoped ones).
 */
object CaptchaHudSurfacePolicy {

    /** Max surfaces per task (the 3-assist budget). */
    const val MAX_SURFACES_PER_TASK = 3

    /** The HUD payload for one challenge (the 1.38.0 HUD's request shape). */
    data class CaptchaHudPayload(
        val taskId: String,
        val site: String,
        val url: String,
        val challengeType: String,
        val assistCount: Int,
        val receivedAtMs: Long
    ) {
        /** The HUD permission-request key (stable per challenge). */
        val hudKey: String get() = "captcha:$taskId"

        /** The HUD kind (the 1.38.0 redesign routes on this). */
        val hudKind: String get() = "captcha"

        /** The HUD title line. */
        val hudTitle: String get() = "Captcha — $site"

        /** The HUD detail line (plain words, no mechanics). */
        val hudDetail: String get() =
            "Captcha aaya hai — ek baar solve karo, phir main aage badhunga. Session save rahega."
    }

    /** Build the payload from a live assist state (null when the state has no task/site). */
    fun build(state: CaptchaAssistState): CaptchaHudPayload? {
        if (state.taskId.isBlank() || state.site.isBlank()) return null
        return CaptchaHudPayload(
            taskId = state.taskId,
            site = state.site,
            url = state.url,
            challengeType = state.challengeType,
            assistCount = state.assistCount,
            receivedAtMs = state.receivedAtMs
        )
    }

    /** True when this challenge should be surfaced to the HUD now (see the file doc). */
    fun shouldSurface(state: CaptchaAssistState, alreadySurfacedTaskIds: Set<String>): Boolean {
        if (state.status != com.jarvis.autonomous.data.CaptchaStatus.ACTIVE) return false
        if (state.taskId.isBlank() || state.taskId in alreadySurfacedTaskIds) return false
        if (state.assistCount < 1 || state.assistCount > MAX_SURFACES_PER_TASK) return false
        return true
    }

    /** The one-line pill/status text for a surfaced challenge (the 1.38.0 pill reads this). */
    fun pillLine(payload: CaptchaHudPayload): String =
        "Captcha — ${payload.site} par madad chahiye"

    /** Encode a payload to JSON (the nudge flow + diagnostics carry this shape). Pure. */
    fun toJson(payload: CaptchaHudPayload): String = JSONObject().apply {
        put("kind", payload.hudKind)
        put("key", payload.hudKey)
        put("taskId", payload.taskId)
        put("site", payload.site)
        put("url", payload.url)
        put("challengeType", payload.challengeType)
        put("assistCount", payload.assistCount)
        put("title", payload.hudTitle)
        put("detail", payload.hudDetail)
        put("receivedAtMs", payload.receivedAtMs)
    }.toString()

    /** Decode a payload back (null on blank/malformed — never throws). Pure. */
    fun fromJson(json: String?): CaptchaHudPayload? {
        if (json.isNullOrBlank()) return null
        return runCatching {
            val o = JSONObject(json)
            val taskId = o.optString("taskId", "")
            val site = o.optString("site", "")
            if (taskId.isBlank() || site.isBlank()) return null
            CaptchaHudPayload(
                taskId = taskId,
                site = site,
                url = o.optString("url", ""),
                challengeType = o.optString("challengeType", ""),
                assistCount = o.optInt("assistCount", 0),
                receivedAtMs = o.optLong("receivedAtMs", 0L)
            )
        }.getOrNull()
    }
}
