package com.jarvis.autonomous.live

/**
 * 1.53.0 (Live L3 — multistream) — pure fan-out policy. No Android
 * imports: this file compiles in the local JVM harness.
 *
 * Architecture (research §1b, architecture A — on-device, NO relay
 * server per the user's Q7 answer): the phone encodes once per
 * picture shape and sends directly to each platform's RTMP(S)
 * ingest. Cost = upload bandwidth × destinations (720p ≈ 4 Mbps
 * per destination). If one destination disconnects, the others
 * stay live independently (per-destination reconnect).
 *
 * Aspect conflict (research §1c, honest limit): YouTube +
 * Facebook share one 16:9 encode. Instagram needs its own 9:16
 * vertical encode — and a vertical encode only makes sense from
 * the CAMERA source (a 16:9 screen stretched to 9:16 looks wrong,
 * so screen + Instagram is blocked, not silently stretched).
 * One physical camera cannot feed two RootEncoder sources, so
 * CAMERA mode allows at most ONE destination (YouTube if
 * requested, else the single requested one).
 *
 * Eligibility (research L0 steps 3–4) is ATTESTED by the user in
 * the Live tab, not guessed by code: this VM cannot see the
 * user's Facebook Page follower count or whether his Instagram
 * account shows Live Producer. A destination whose eligibility
 * the user has not confirmed can never be enabled for Go Live.
 * Facebook needs: Page (or professional-mode profile) ≥ 100
 * followers, account ≥ 60 days old, persistent stream key ON.
 * Instagram needs: Professional (Business/Creator) account,
 * Live Producer visible (Create → Live video), per-session key
 * fetched fresh before each live (SL-14: discarded after).
 *
 * Safety: endpoints CONTAIN stream keys. [buildEndpoint] results
 * must never be logged, printed, spoken or put in a diagnostic —
 * the same rule as LiveStreamConfig.buildEndpoint.
 */
object MultiStreamPolicy {

    /** Facebook RTMPS ingest (port 443, encrypted). Persistent
     *  stream key option — the key is appended at start time. */
    const val FACEBOOK_RTMPS_BASE = "rtmps://live-api-s.facebook.com:443/rtmp/"

    /** Facebook: max 8 hours per live video (research §1a). */
    const val FACEBOOK_MAX_HOURS = 8

    /** Instagram via Live Producer: max 1 hour per live. */
    const val INSTAGRAM_MAX_HOURS = 1

    /** YouTube: max 10 active streams per channel (research §1a). */
    const val YOUTUBE_MAX_ACTIVE_STREAMS = 10

    fun label(dest: LiveDestination): String = when (dest) {
        LiveDestination.YOUTUBE -> "YouTube"
        LiveDestination.FACEBOOK -> "Facebook"
        LiveDestination.INSTAGRAM -> "Instagram"
    }

    /** Human aspect line for the Live tab. */
    fun aspectLabel(dest: LiveDestination): String = when (dest) {
        LiveDestination.INSTAGRAM -> "9:16 vertical (720×1280)"
        else -> "16:9 (720p/1080p)"
    }

    /** Builds the RTMP(S) endpoint for [dest]. The result
     *  CONTAINS the stream key — never log, print or speak it.
     *  Instagram has no fixed ingest base: the server URL comes
     *  from Live Producer per session (with the key). Returns null
     *  when the key (or the Instagram server URL) is missing. */
    fun buildEndpoint(dest: LiveDestination, streamKey: String, serverUrl: String = ""): String? {
        val key = streamKey.trim()
        if (key.isEmpty()) return null
        return when (dest) {
            LiveDestination.YOUTUBE -> LiveStreamConfig.YOUTUBE_RTMPS_BASE + key
            LiveDestination.FACEBOOK -> FACEBOOK_RTMPS_BASE + key
            LiveDestination.INSTAGRAM -> {
                val base = serverUrl.trim().removeSuffix("/")
                if (base.isEmpty()) return null
                "$base/$key"
            }
        }
    }

    /**
     * Which of the [requested] destinations may actually go live
     * with [settings] + [eligible] (user-attested) — everything
     * else is dropped with a reason in [blockedReasons].
     *
     * Rules:
     * - YouTube is always allowed when requested (key checked
     *   separately by the coordinator).
     * - Facebook/Instagram need user-attested eligibility.
     * - CAMERA source feeds ONE RootEncoder source (one physical
     *   camera cannot feed two): at most ONE destination may go
     *   live from the camera — YouTube if requested, else the
     *   single requested one (Instagram alone = vertical
     *   720×1280; Facebook alone = 16:9).
     * - SCREEN source: YouTube + Facebook share the 16:9 encode.
     *   Instagram needs a vertical encode, so with SCREEN it is
     *   blocked, not stretched.
     */
    fun allowedDestinations(
        requested: Set<LiveDestination>,
        eligible: Set<LiveDestination>,
        settings: LiveSettings,
        blockedReasons: MutableMap<LiveDestination, String>? = null,
    ): Set<LiveDestination> {
        val out = mutableSetOf<LiveDestination>()
        for (dest in requested) {
            val reason: String? = when {
                dest == LiveDestination.YOUTUBE -> null
                dest !in eligible ->
                    "${label(dest)} eligibility confirm nahi hui — Live tab me check karke confirm karo."
                settings.source == LiveVideoSource.SCREEN && dest == LiveDestination.INSTAGRAM ->
                    "Instagram vertical sirf camera source se — Screen source 16:9 hai."
                else -> null
            }
            if (reason == null) out += dest
            else blockedReasons?.put(dest, reason)
        }
        if (settings.source == LiveVideoSource.CAMERA && out.size > 1) {
            // One camera, one stream: keep YouTube (MAIN) when it
            // is in the set, else the first requested destination.
            val keep = if (LiveDestination.YOUTUBE in out) LiveDestination.YOUTUBE
            else out.first()
            for (dest in out.toList()) {
                if (dest != keep) {
                    out -= dest
                    blockedReasons?.put(
                        dest,
                        "Camera se ek hi destination live ho sakta hai — ${label(keep)} chuna gaya."
                    )
                }
            }
        }
        return out
    }

    /** Sustained upload needed for [dests] at [settings] (kbps).
     *  720p ≈ 4 Mbps per destination; 1080p ≈ 6 Mbps per 16:9
     *  destination; Instagram vertical ≈ 4 Mbps. Shown in the
     *  Live tab so the user sees the bandwidth cost before Go Live
     *  (3 destinations ≈ 12 Mbps — needs Wi-Fi / strong 5G). */
    fun uploadEstimateKbps(dests: Set<LiveDestination>, settings: LiveSettings): Long {
        var total = 0L
        for (dest in dests) {
            total += when (dest) {
                LiveDestination.INSTAGRAM -> settings.verticalBitrate / 1000
                else -> settings.videoBitrate / 1000
            }
        }
        return total
    }

    /** Human upload line, e.g. "Upload ~8 Mbps (2 destinations)". */
    fun uploadEstimateLine(dests: Set<LiveDestination>, settings: LiveSettings): String {
        if (dests.isEmpty()) return "Koi destination nahi chuna."
        val mbps = uploadEstimateKbps(dests, settings) / 1000.0
        val n = dests.size
        return "Upload ~${"%.0f".format(mbps)} Mbps ($n destination${if (n > 1) "s" else ""})"
    }
}
