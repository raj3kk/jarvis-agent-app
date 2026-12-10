package com.jarvis.autonomous.skills.flow

import java.io.File

/**
 * 1.52.0 (Automation + Flow→post — LIVE_3D_PLAN Phase 3 P3-3):
 * the pure policy for Google Flow / Veo video generation.
 *
 * Pure Kotlin — zero Android imports — so it unit-tests on a
 * plain JVM. The Android side (session check + the browser
 * driver) lives in the engine; this file only decides WHAT is
 * valid and WHAT the browser agent is asked to do.
 *
 * ACCESS (checked at build time, 2026-12-09 — see BUILD_NOTES
 * §Flow/Veo access): Google Flow is a WEB app
 * (flow.google.com, Google Labs) — there is NO public Flow API.
 * Access needs: 18+ with verified age, a supported region
 * (India IS supported), and a Google AI plan for the full
 * experience (Plus / Pro / Ultra; no subscription still gets
 * basic generation + 50 Flow credits a day, with peak-hour
 * limits). Generation is metered in Flow credits — it is NOT
 * a payment, but it spends the user's credit pool, so the
 * engine says so before generating. The automation therefore
 * drives the Flow WEB UI in Jarvis's own browser (the
 * [buildGoal] text), on the user's logged-in Google session —
 * it cannot conjure access, and when the session is missing
 * the run fails honestly with [sessionMissingLine] instead of
 * inventing a login. The programmatic alternative (Gemini API
 * Veo `generateVideos`, long-running operation, tenant's own
 * Gemini key) is NOT built here — the model IDs retire
 * frequently (Veo 3.1 Fast/Quality retired 2026-12-05) and the
 * key scope is unverified; it is a deferred item, not a silent
 * drop (BUILD_NOTES D-Flow-2).
 *
 * The generated clip is 4 / 6 / 8 seconds (Veo 3.1 clips);
 * Flow downloads land in Downloads/Jarvis/ (the engine
 * WebView's DownloadListener — same FileHost as the visible
 * tab), so [newestMp4] finds the clip the generation produced.
 * A clip that takes longer than the browser agent's 12-step /
 * 12-min cap ends the step honestly (BUILD_NOTES L-Flow-1) —
 * the 1.36.19 continuation machinery (unmerged) is the fix
 * path, not a second cap here.
 */
object FlowVideoPolicy {

    /** The Flow web app (login + generation happen here, in the browser). */
    const val FLOW_URL = "https://flow.google.com"

    /** Host whose session cookies prove the user is logged in to Flow. */
    const val FLOW_HOST_URL = "https://flow.google.com/"

    /** Clip lengths Flow / Veo offers (seconds). */
    val VALID_DURATIONS_SEC: Set<Int> = setOf(4, 6, 8)

    const val DEFAULT_DURATION_SEC = 8

    /** Downloads from the engine WebView land here (DownloadManager → Downloads/Jarvis/). */
    const val DOWNLOAD_DIR_NAME = "Jarvis"

    /** The Flow→post chain's aspect: landscape for YouTube/Facebook, vertical for Instagram reels. */
    fun aspectForPlatforms(platforms: List<String>): String =
        if (platforms.map { it.lowercase() }.toSet() == setOf("instagram")) "9:16" else "16:9"

    /** True when the prompt can be sent to Flow (non-blank only — Flow has no documented prompt cap). */
    fun validatePrompt(prompt: String): String? =
        if (prompt.isBlank()) "Video ka prompt khaali hai." else null

    /** True when the clip length is one Flow offers. */
    fun validateDurationSec(durationSec: Int): String? =
        if (durationSec in VALID_DURATIONS_SEC) null
        else "Video 4, 6 ya 8 second ki ho sakti hai."

    /**
     * The browser-agent goal for one generation: open Flow, start
     * a project, type the prompt, pick the clip length, generate,
     * wait for the clip to finish, download the MP4. The agent
     * must NOT invent a login (the engine session-checks first),
     * must stop at an OTP / captcha / paywall and say so, and
     * must report the downloaded file name — the chain finds the
     * file in Downloads/Jarvis/ from that name.
     */
    fun buildGoal(prompt: String, durationSec: Int, aspect: String): String {
        val clean = prompt.trim()
        return "Google Flow (flow.google.com) par ek video banao. " +
            "Prompt: \"$clean\". " +
            "Clip $durationSec second ki ho, aspect $aspect. " +
            "Steps: Flow kholo, naya project shuru karo, prompt likho, $durationSec second ka clip generate karo, " +
            "clip poora banne tak ruko, phir Download dabakar MP4 download karo. " +
            "Agar login maanga, OTP / captcha / payment aaya, ya credits khatm hon — to wahin ruko aur batao, " +
            "kuch invent mat karo. Aakhir me downloaded file ka naam batao."
    }

    /** The honest line when there is no Flow session (the user must log in first, in the Browser tab). */
    fun sessionMissingLine(): String =
        "Flow par login nahi hai — Browser tab me flow.google.com kholo aur Google se login karo, " +
            "phir dobara bolo. (Flow ke liye Google AI plan + 18+ age chahiye; Jarvis login invent nahi karta.)"

    /** The honest line about Flow credits (metered, not a payment — but the user's pool spends). */
    fun creditsLine(): String =
        "Flow video se credits kharch hote hain (Google AI plan ke Flow credits) — paise nahi katte, par credit pool kam hota hai."

    /**
     * Pure: the newest .mp4 in [dir] modified at/after [sinceMs]
     * (the clip this generation downloaded), or null. The caller
     * passes the Downloads/Jarvis dir; a null means "download
     * nahi mila" — fail honestly, never guess a file.
     */
    fun newestMp4(dir: File, sinceMs: Long): File? {
        if (!dir.isDirectory) return null
        return dir.listFiles()
            ?.filter { it.isFile && it.name.lowercase().endsWith(".mp4") && it.lastModified() >= sinceMs }
            ?.maxByOrNull { it.lastModified() }
    }

    /** The file name (no path) shown in chat lines — never a full path in speech. */
    fun displayName(file: File): String = file.name
}
