package com.jarvis.autonomous.live

/**
 * 1.37.0 (YouTube Live v1) — pure live-stream state, config and
 * reconnect policy. No Android imports: this file compiles in the
 * local JVM harness.
 *
 * Safety: NOTHING in this file ever holds a stream key or an RTMP
 * URL. [LiveStatus] carries only the destination label ("YouTube")
 * and counters; the endpoint (base + key) is built inside
 * [LiveStreamService] at start time and passed only to
 * GenericStream.startStream(). Never log, print or speak a key.
 */
enum class LiveState {
    IDLE,
    PREPARING,
    LIVE,
    RECONNECTING,
    ERROR
}

/** Stream picture. 720p is the default (battery/thermal sane);
 *  1080p is a setting, not the default (YouTube-only). */
data class LiveSettings(val use1080p: Boolean = false) {
    val width: Int get() = if (use1080p) 1920 else 1280
    val height: Int get() = if (use1080p) 1080 else 720
    val videoBitrate: Int get() = if (use1080p) 6_000_000 else 4_000_000
    val label: String get() = if (use1080p) "1080p" else "720p"
}

data class LiveStatus(
    val state: LiveState,
    val startedAtMs: Long = 0L,
    val bitrateKbps: Long = 0L,
    val reconnectAttempt: Int = 0,
    val lastError: String = "",
    val settings: LiveSettings = LiveSettings(),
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
     *  a URL — only the destination label, picture and counters. */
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
            "LIVE — $YOUTUBE_HOST_LABEL • ${status.settings.label} • ${"%02d:%02d".format(mm, ss)}$bitrate"
        }
        LiveState.RECONNECTING ->
            "Dobara jud raha hai… (koshish ${status.reconnectAttempt + 1}/$MAX_RECONNECT_ATTEMPTS)"
        LiveState.ERROR ->
            if (status.lastError.isBlank()) "Live ruk gaya."
            else "Live ruk gaya: ${status.lastError}"
    }
}
