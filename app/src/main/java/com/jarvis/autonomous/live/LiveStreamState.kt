package com.jarvis.autonomous.live

/**
 * 1.37.0 (YouTube Live v1) + 1.53.0 (Live L2 + multistream +
 * camera) — pure live-stream state, config and reconnect policy.
 * No Android imports: this file compiles in the local JVM harness.
 *
 * Safety: NOTHING in this file ever holds a stream key or an RTMP
 * URL. [LiveStatus] carries only destination labels ("YouTube")
 * and counters; the endpoint (base + key) is built inside
 * [LiveStreamService] at start time and passed only to
 * GenericStream.startStream(). Never log, print or speak a key.
 *
 * 1.53.0 additions (SL-13 / SL-14 / SL-17 stay untouched):
 * - [LiveState.PRIVACY_PAUSED]: the stream stopped itself because
 *   private content (OTP / banking / password / health / private
 *   message) appeared on screen (SL-17). Resume needs a fresh
 *   tap in the Live tab (a new public act — SL-13).
 * - [LiveVideoSource]: SCREEN (MediaProjection, v1) or CAMERA
 *   (Camera2Source, 1.53.0). Camera mode allows at most one
 *   destination: one physical camera cannot feed two RootEncoder
 *   sources, so multistream needs the screen source (see
 *   MultiStreamPolicy).
 * - [LiveDestination]: the fan-out set. YouTube + Facebook share
 *   one 16:9 encode; Instagram needs its own 9:16 vertical encode
 *   (camera source only) and a per-session key (SL-14).
 */
enum class LiveState {
    IDLE,
    PREPARING,
    LIVE,
    RECONNECTING,
    PRIVACY_PAUSED,
    ERROR
}

/** What the stream shows: the phone screen or the phone camera. */
enum class LiveVideoSource {
    SCREEN,
    CAMERA
}

/** A live destination. YouTube is MAIN; Facebook second;
 *  Instagram optional (account-gated, research §1a). */
enum class LiveDestination {
    YOUTUBE,
    FACEBOOK,
    INSTAGRAM
}

/** Stream picture. 720p is the default (battery/thermal sane);
 *  1080p is a setting, not the default (YouTube-only). */
data class LiveSettings(
    val use1080p: Boolean = false,
    val source: LiveVideoSource = LiveVideoSource.SCREEN,
    /** Camera mode only: true = front (selfie), false = back. */
    val frontCamera: Boolean = true,
    /** Screen mode only: also send the mic into the stream.
     *  Camera mode always sends the mic (the user talks on
     *  camera); see LiveStreamService. */
    val micInStream: Boolean = false,
) {
    val width: Int get() = if (use1080p) 1920 else 1280
    val height: Int get() = if (use1080p) 1080 else 720
    val videoBitrate: Int get() = if (use1080p) 6_000_000 else 4_000_000
    val label: String get() = if (use1080p) "1080p" else "720p"

    /** Instagram's vertical picture (camera source only). */
    val verticalWidth: Int get() = 720
    val verticalHeight: Int get() = 1280
    val verticalBitrate: Int get() = 4_000_000
}

/** Per-destination live state (multistream: each destination
 *  connects, fails and reconnects independently). */
data class DestStatus(
    val state: LiveState = LiveState.IDLE,
    val bitrateKbps: Long = 0L,
    val reconnectAttempt: Int = 0,
    val lastError: String = "",
)

data class LiveStatus(
    val state: LiveState,
    val startedAtMs: Long = 0L,
    val bitrateKbps: Long = 0L,
    val reconnectAttempt: Int = 0,
    val lastError: String = "",
    val settings: LiveSettings = LiveSettings(),
    /** Per-destination states; empty = YouTube-only (v1 shape).
     *  The top-level [state]/[bitrateKbps] still track YouTube so
     *  v1 callers keep working. */
    val destinations: Map<LiveDestination, DestStatus> = emptyMap(),
    /** SL-17: which kind of private content paused the stream
     *  ("otp" | "banking" | "password" | "payment" | "health" |
     *  "private-message"), "" when not privacy-paused. */
    val privacyKind: String = "",
    /** Camera/screen mic is actually feeding the stream. */
    val micActive: Boolean = false,
    /** The SL-17 privacy watch is running (Accessibility on). */
    val privacyWatchOn: Boolean = false,
) {
    companion object {
        val IDLE = LiveStatus(LiveState.IDLE)
    }
}

object LiveStreamConfig {
    /** YouTube RTMPS ingest (port 443, encrypted). The stream key
     *  is appended at start time only — never stored in a URL. */
    const val YOUTUBE_RTMPS_BASE = "rtmps://a.rtmps.youtube.com/live2/"

    /** Human label only — what the UI shows, never a URL. */
    const val YOUTUBE_HOST_LABEL = "YouTube"

    const val VIDEO_FPS = 30
    const val VIDEO_IFRAME_INTERVAL_S = 2
    const val AUDIO_SAMPLE_RATE_HZ = 48000
    const val AUDIO_BITRATE = 128_000
    const val MAX_RECONNECT_ATTEMPTS = 10

    /** Builds the RTMP endpoint. The result CONTAINS the stream
     *  key — callers must never log, print or speak it. */
    fun buildEndpoint(streamKey: String): String =
        YOUTUBE_RTMPS_BASE + streamKey.trim()

    /** Reconnect backoff (attempt is 0-based): 2s, 5s, 10s, 20s,
     *  then 30s flat. YouTube tolerates a reconnect with the same
     *  key within ~1–2 min; the same broadcast continues. */
    fun reconnectDelayMs(attempt: Int): Long = when {
        attempt <= 0 -> 2_000L
        attempt == 1 -> 5_000L
        attempt == 2 -> 10_000L
        attempt == 3 -> 20_000L
        else -> 30_000L
    }

    /** One human line for the Live tab. Never contains a key or
     *  a URL — only destination labels, picture and counters. */
    fun describe(status: LiveStatus, nowMs: Long): String = when (status.state) {
        LiveState.IDLE ->
            "Live band hai — stream key daalo aur Go Live dabao."
        LiveState.PREPARING ->
            "Live taiyaar ho raha hai…"
        LiveState.LIVE -> {
            val elapsedSec = maxOf(0L, (nowMs - status.startedAtMs) / 1000L)
            val mm = elapsedSec / 60
            val ss = elapsedSec % 60
            val bitrate = if (status.bitrateKbps > 0) " • ${status.bitrateKbps} kbps" else ""
            val extra = status.destinations.entries
                .filter { it.key != LiveDestination.YOUTUBE && it.value.state == LiveState.LIVE }
                .joinToString("") { " + ${MultiStreamPolicy.label(it.key)}" }
            "LIVE — $YOUTUBE_HOST_LABEL$extra • ${status.settings.label} • ${"%02d:%02d".format(mm, ss)}$bitrate"
        }
        LiveState.RECONNECTING ->
            "Dobara jud raha hai… (koshish ${status.reconnectAttempt + 1}/$MAX_RECONNECT_ATTEMPTS)"
        LiveState.PRIVACY_PAUSED -> {
            if (status.privacyKind == "manual") {
                "Tumne stream pause kiya — Resume dabao."
            } else {
                val kind = if (status.privacyKind.isBlank()) "private content"
                else "private content (${status.privacyKind})"
                "Stream pause hai — $kind screen par dikha. Dobara live karne ke liye Resume dabao."
            }
        }
        LiveState.ERROR ->
            if (status.lastError.isBlank()) "Live ruk gaya."
            else "Live ruk gaya: ${status.lastError}"
    }
}
