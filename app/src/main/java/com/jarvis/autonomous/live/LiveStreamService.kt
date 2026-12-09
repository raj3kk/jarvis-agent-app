package com.jarvis.autonomous.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.jarvis.autonomous.R
import com.jarvis.autonomous.ui.MainActivity
import com.jarvis.autonomous.voice.SwaraTtsClient
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.BufferAudioSource
import com.pedro.encoder.input.sources.video.NoVideoSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.library.generic.GenericStream

/**
 * 1.37.0 (YouTube Live v1) — the on-device live publisher.
 *
 * Architecture (per work/LIVE_STREAM_RESEARCH_2026-12-09.md §1d):
 * a browser CANNOT push RTMP, so the push is done by the native
 * layer: the Live tab shows Jarvis's browser, [MediaProjection]
 * captures the screen, MediaCodec hardware-encodes H.264, and
 * RootEncoder (Apache-2.0, v2.8.2) pushes RTMPS to YouTube. The
 * browser is the content; this service is the pipe.
 *
 * Flow (Android 14 rule: the capture intent is launched BEFORE
 * this service starts — see LiveStreamCoordinator):
 *   onStartCommand(ACTION_START) with the projection result ->
 *   startForeground(mediaProjection) -> getMediaProjection ->
 *   prepareVideo/prepareAudio -> changeVideoSource(ScreenSource)
 *   -> register the TTS live tap -> startStream(rtmps URL).
 *
 * Audio: Jarvis's voice reaches the stream as decoded PCM from
 * the TTS live tap (SwaraTtsClient, in-process only), resampled
 * 24 kHz -> 48 kHz mono and fed to RootEncoder's
 * [BufferAudioSource] (silence when Jarvis is not speaking).
 * The speaker+mic path is NEVER used — it would be echo/feedback.
 * Live-mode TTS (Gemini Live session voice) does not flow through
 * the TTS tap, so it is not in the stream (honest limit, v1).
 *
 * Reconnect: onConnectionFailed / onDisconnect re-tries with the
 * same endpoint on a backoff (2s/5s/10s/20s/30s, max 10 attempts);
 * YouTube keeps the same broadcast for a reconnect within ~1–2
 * min. onAuthError stops immediately (wrong key — retrying is
 * pointless) and tells the user to re-enter the key.
 *
 * Secrets: the stream key is read from [LiveStreamKeyStore]
 * (encrypted) at start, held in [currentEndpoint] in memory only
 * while live, and dropped on stop. The endpoint (which contains
 * the key) is NEVER logged, printed, spoken or put in a
 * diagnostic. ConnectChecker callbacks receive the URL / reason —
 * neither is ever logged.
 *
 * Going live needs the user's explicit per-session approval: the
 * Live tab shows a confirm gate before [LiveStreamCoordinator]
 * .requestGoLive launches the consent dialog. This service never
 * starts a public live on its own.
 */
class LiveStreamService : Service(), ConnectChecker {

    companion object {
        const val ACTION_START = "com.jarvis.autonomous.live.START"
        const val ACTION_STOP = "com.jarvis.autonomous.live.STOP"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_USE_1080P = "use_1080p"

        private const val CHANNEL_ID = "jarvis_live_stream"
        private const val NOTIFICATION_ID = 4201

        var INSTANCE: LiveStreamService? = null
            private set
    }

    private var genericStream: GenericStream? = null
    private var bufferAudioSource: BufferAudioSource? = null
    private var mediaProjection: MediaProjection? = null
    private var currentSettings: LiveSettings = LiveSettings()
    private var currentEndpoint: String? = null
    private var userStopped: Boolean = false
    private var reconnectAttempt: Int = 0
    private var liveStartedAtMs: Long = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var reconnectRunnable: Runnable? = null

    // TTS -> stream audio: the tap hands us 24 kHz mono PCM; the
    // resampler converts to 48 kHz mono for the AAC encoder. The
    // resampler is (re)created when the tap's rate/channels change
    // (the tap runs on one thread, so no race here).
    private var ttsResampler: PcmResampler? = null
    private var ttsResamplerRate: Int = -1
    private var ttsResamplerChannels: Int = -1

    private val ttsListener = SwaraTtsClient.FarEndListener { pcm, rate, channels ->
        runCatching {
            if (ttsResampler == null || ttsResamplerRate != rate || ttsResamplerChannels != channels) {
                ttsResampler = PcmResampler(rate, channels)
                ttsResamplerRate = rate
                ttsResamplerChannels = channels
            }
            val resampled = ttsResampler?.feed(pcm) ?: return@runCatching
            if (resampled.isNotEmpty()) {
                bufferAudioSource?.setBuffer(resampled)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        INSTANCE = this
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopLive(error = null)
                return START_NOT_STICKY
            }
            ACTION_START -> {
                startLive(intent)
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun startLive(intent: Intent) {
        if (genericStream?.isStreaming == true) return
        userStopped = false
        reconnectAttempt = 0
        currentSettings = LiveSettings(use1080p = intent.getBooleanExtra(EXTRA_USE_1080P, false))

        val streamKey = LiveStreamKeyStore.get(this)
        if (streamKey.isBlank()) {
            failLive("Stream key nahi mila — Live tab me key daalo.")
            return
        }
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultData == null) {
            failLive("Screen capture ka result nahi mila — dobara Go Live dabao.")
            return
        }

        // Foreground FIRST (mediaProjection type), then the
        // projection: on SDK 34+ startForeground with this type
        // without the manifest permission throws SecurityException.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification("Live taiyaar ho raha hai…"),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIFICATION_ID, buildNotification("Live taiyaar ho raha hai…"))
            }
        } catch (e: Exception) {
            failLive("Live service start nahi hua (${e.javaClass.simpleName}) — dobara try karo.")
            return
        }

        val projectionManager =
            getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = runCatching { projectionManager.getMediaProjection(resultCode, resultData) }
            .getOrNull()
        if (projection == null) {
            failLive("Screen capture start nahi hua — dobara Go Live dabao.")
            return
        }
        mediaProjection = projection

        // The endpoint holds the key in memory only while live.
        // It is passed ONLY to startStream() — never logged.
        currentEndpoint = LiveStreamConfig.buildEndpoint(streamKey)

        val stream = GenericStream(
            this, this, NoVideoSource(), BufferAudioSource()
        )
        bufferAudioSource = stream.audioSource as? BufferAudioSource
        genericStream = stream
        // MediaProjection only produces frames when the screen
        // changes — force a constant fps so the stream never
        // stalls on a static screen.
        runCatching { stream.getGlInterface().setForceRender(true, 15) }

        val videoOk = runCatching {
            stream.prepareVideo(
                currentSettings.width,
                currentSettings.height,
                currentSettings.videoBitrate,
                LiveStreamConfig.VIDEO_FPS,
                LiveStreamConfig.VIDEO_IFRAME_INTERVAL_S,
                0
            )
        }.getOrDefault(false)
        val audioOk = runCatching {
            stream.prepareAudio(
                LiveStreamConfig.AUDIO_SAMPLE_RATE_HZ,
                false,
                LiveStreamConfig.AUDIO_BITRATE
            )
        }.getOrDefault(false)
        if (!videoOk || !audioOk) {
            failLive("Video/audio taiyaar nahi hua — phone par dobara try karo.")
            return
        }

        runCatching { stream.changeVideoSource(ScreenSource(this, projection)) }
            .onFailure {
                failLive("Screen capture source nahi bana — dobara Go Live dabao.")
                return
            }

        // TTS voice -> stream audio (in-process PCM tap; the AEC
        // far-end tap is a separate slot and is untouched).
        SwaraTtsClient.setLiveStreamListener(ttsListener, this)

        LiveStreamCoordinator.updateStatus(
            LiveStatus(LiveState.PREPARING, settings = currentSettings)
        )
        val endpoint = currentEndpoint ?: run {
            failLive("Stream endpoint nahi bana — dobara Go Live dabao.")
            return
        }
        runCatching { stream.startStream(endpoint) }.onFailure {
            failLive("YouTube se jud nahi paya — network/key check karo.")
            return
        }
        refreshNotification()
    }

    /** Stops the stream and the service. [error] (if given) is a
     *  human line shown on the Live tab — never a key or a URL. */
    private fun stopLive(error: String?) {
        userStopped = true
        reconnectRunnable?.let { handler.removeCallbacks(it) }
        reconnectRunnable = null
        SwaraTtsClient.clearLiveStreamListener(this)
        runCatching { genericStream?.stopStream() }
        runCatching { genericStream?.release() }
        genericStream = null
        bufferAudioSource = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        currentEndpoint = null
        liveStartedAtMs = 0L
        reconnectAttempt = 0
        ttsResampler = null
        ttsResamplerRate = -1
        ttsResamplerChannels = -1
        LiveStreamCoordinator.updateStatus(
            if (error.isNullOrBlank()) LiveStatus.IDLE
            else LiveStatus(LiveState.ERROR, lastError = error)
        )
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    private fun failLive(error: String) {
        stopLive(error = error)
    }

    private fun scheduleReconnect() {
        if (userStopped) return
        if (reconnectAttempt >= LiveStreamConfig.MAX_RECONNECT_ATTEMPTS) {
            failLive(
                "10 koshish ke baad bhi live nahi judaa — network aur stream key check karo."
            )
            return
        }
        val delayMs = LiveStreamConfig.reconnectDelayMs(reconnectAttempt)
        LiveStreamCoordinator.updateStatus(
            LiveStatus(
                LiveState.RECONNECTING,
                startedAtMs = liveStartedAtMs,
                reconnectAttempt = reconnectAttempt,
                settings = currentSettings
            )
        )
        refreshNotification()
        val attempt = reconnectAttempt
        reconnectAttempt++
        val runnable = Runnable {
            if (userStopped) return@Runnable
            val endpoint = currentEndpoint ?: run {
                failLive("Stream endpoint nahi mila — dobara Go Live dabao.")
                return@Runnable
            }
            val stream = genericStream ?: run {
                failLive("Stream band ho gaya — dobara Go Live dabao.")
                return@Runnable
            }
            // A disconnect leaves isStreaming true — stop first,
            // then start again on the same endpoint (same YouTube
            // broadcast continues).
            runCatching { stream.stopStream() }
            LiveStreamCoordinator.updateStatus(
                LiveStatus(LiveState.PREPARING, settings = currentSettings)
            )
            runCatching { stream.startStream(endpoint) }.onFailure {
                // The next failure callback schedules the next
                // attempt; if startStream throws synchronously,
                // schedule it here instead of dying silently.
                if (attempt + 1 < LiveStreamConfig.MAX_RECONNECT_ATTEMPTS) {
                    scheduleReconnect()
                } else {
                    failLive("10 koshish ke baad bhi live nahi judaa — network aur stream key check karo.")
                }
            }
        }
        reconnectRunnable = runnable
        handler.postDelayed(runnable, delayMs)
    }

    private fun refreshNotification() {
        runCatching {
            val status = LiveStreamCoordinator.status.value
            val nm = getSystemService(NotificationManager::class.java)
            nm.notify(
                NOTIFICATION_ID,
                buildNotification(LiveStreamConfig.describe(status, System.currentTimeMillis()))
            )
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Jarvis LIVE",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "YouTube live stream chal raha hai"
            }
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, LiveStreamService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_core)
            .setContentTitle("JARVIS LIVE — YouTube")
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Stop Live", stopIntent)
            .build()
    }

    override fun onDestroy() {
        stopLive(error = null)
        runCatching { genericStream?.release() }
        genericStream = null
        INSTANCE = null
        super.onDestroy()
    }

    // ---- ConnectChecker (RootEncoder). The url / reason params
    // are NEVER logged — the URL contains the stream key. ----

    override fun onConnectionStarted(url: String) {
        LiveStreamCoordinator.updateStatus(
            LiveStatus(LiveState.PREPARING, settings = currentSettings)
        )
        refreshNotification()
    }

    override fun onConnectionSuccess() {
        if (liveStartedAtMs == 0L) liveStartedAtMs = System.currentTimeMillis()
        reconnectAttempt = 0
        LiveStreamCoordinator.updateStatus(
            LiveStatus(
                LiveState.LIVE,
                startedAtMs = liveStartedAtMs,
                settings = currentSettings
            )
        )
        refreshNotification()
    }

    override fun onNewBitrate(bitrate: Long) {
        val current = LiveStreamCoordinator.status.value
        if (current.state == LiveState.LIVE) {
            LiveStreamCoordinator.updateStatus(current.copy(bitrateKbps = bitrate / 1000))
        }
    }

    override fun onConnectionFailed(reason: String) {
        if (!userStopped) scheduleReconnect()
    }

    override fun onDisconnect() {
        if (!userStopped) scheduleReconnect()
    }

    override fun onAuthError() {
        // Wrong key — retrying is pointless. Stop and tell the
        // user to re-enter the key. Never log the reason (it may
        // carry the endpoint).
        failLive("Stream key galat hai — Live tab me sahi key daalo.")
    }

    override fun onAuthSuccess() {
        // No-op: success is reported by onConnectionSuccess.
    }
}
