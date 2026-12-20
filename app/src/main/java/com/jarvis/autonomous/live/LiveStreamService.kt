package com.jarvis.autonomous.live

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.R
import com.jarvis.autonomous.ui.MainActivity
import com.jarvis.autonomous.voice.MicArbiterHolder
import com.jarvis.autonomous.voice.MicOwner
import com.jarvis.autonomous.voice.AwaazTap240
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.sources.audio.BufferAudioSource
import com.pedro.encoder.input.sources.video.Camera2Source
import com.pedro.encoder.input.sources.video.NoVideoSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.library.generic.GenericStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * 1.37.0 (YouTube Live v1) + 1.53.0 (Live L2 + multistream +
 * camera + SL-17) — the on-device live publisher.
 *
 * Architecture (per work/LIVE_STREAM_RESEARCH_2026-12-09.md §1d):
 * a browser CANNOT push RTMP, so the push is done by the native
 * layer: the Live tab shows Jarvis's browser, [MediaProjection]
 * captures the screen (or [Camera2Source] captures the camera),
 * MediaCodec hardware-encodes H.264, and RootEncoder
 * (Apache-2.0, v2.8.2) pushes RTMPS to YouTube. The browser is
 * the content; this service is the pipe.
 *
 * 1.53.0 — one [GenericStream] per destination (multistream,
 * research §1b architecture A: on-device, NO relay server):
 * YouTube + Facebook share the 16:9 encode; Instagram gets its
 * own 9:16 vertical encode (camera source only). Each
 * destination connects, fails and reconnects independently — a
 * dead Facebook does not kill YouTube. Camera mode allows at
 * most ONE destination (one physical camera cannot feed two
 * RootEncoder sources — see MultiStreamPolicy).
 *
 * Audio: Jarvis's voice reaches the stream as decoded PCM from
 * the TTS live tap (AwaazTap240, in-process only), resampled
 * 24 kHz -> 48 kHz mono and fed to every destination's
 * [BufferAudioSource] (silence when Jarvis is not speaking).
 * When the mic is on (camera mode always; screen mode only with
 * the mic toggle), [LiveMicCapture] feeds the mic and the two
 * are mixed half-duplex ([LiveAudioMixer]: mic ducked while
 * Jarvis speaks — no echo loop). The speaker+mic re-capture
 * path is NEVER used. Gemini Live session ki awaaz bhi
 * [LiveVoiceTap] se wahi resampler/mixer raste stream me jati
 * hai (2.3.6; echo phone-proof baki).
 *
 * L2 chat: while LIVE, [LiveChatCoordinator] polls YouTube Live
 * Chat and speaks voice replies into the stream (same TTS tap).
 * Text replies to the chat need the user's per-message approval
 * (SL-13) and are posted from the Live tab, never from here.
 *
 * SL-17 privacy: [LivePrivacyWatch] reads the screen every 5 s
 * (screen mode only — in camera mode the screen is not
 * streamed) and [pauseForPrivacy] stops the stream(s) when
 * private content appears. Resume is a fresh tap in the Live
 * tab, never automatic. The streams stay alive during a pause
 * (same endpoints, same projection); resuming within ~1–2 min
 * continues the same broadcast.
 *
 * Reconnect: per destination, same backoff as v1 (2s/5s/10s/
 * 20s/30s, max 10 attempts). onAuthError stops that destination
 * immediately (wrong key — retrying is pointless).
 *
 * Secrets: stream keys are read from [LiveStreamKeyStore]
 * (encrypted) at start, held in [DestStream.endpoint] in memory
 * only while live, and dropped on stop. Endpoints are NEVER
 * logged, printed, spoken or put in a diagnostic. ConnectChecker
 * callbacks receive the URL / reason — neither is ever logged.
 *
 * Going live needs the user's explicit per-session approval: the
 * Live tab shows a confirm gate before [LiveStreamCoordinator]
 * .requestGoLive launches the consent dialog (screen mode) or
 * starts this service directly (camera mode — no screen capture
 * consent exists for a camera live). This service never starts
 * a public live on its own.
 */
class LiveStreamService : Service() {

    companion object {
        const val ACTION_START = "com.jarvis.autonomous.live.START"
        const val ACTION_STOP = "com.jarvis.autonomous.live.STOP"
        const val ACTION_PRIVACY_PAUSE = "com.jarvis.autonomous.live.PRIVACY_PAUSE"
        const val ACTION_RESUME = "com.jarvis.autonomous.live.RESUME"
        const val ACTION_SWITCH_CAMERA = "com.jarvis.autonomous.live.SWITCH_CAMERA"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_USE_1080P = "use_1080p"
        const val EXTRA_SOURCE = "source"
        const val EXTRA_FRONT_CAMERA = "front_camera"
        const val EXTRA_MIC_IN_STREAM = "mic_in_stream"
        const val EXTRA_DESTINATIONS = "destinations"
        const val EXTRA_CHAT_ID = "chat_id"
        const val EXTRA_AUTO_REPLY = "auto_reply"
        const val EXTRA_INSTAGRAM_URL = "instagram_url"
        const val EXTRA_PRIVACY_KIND = "privacy_kind"

        private const val CHANNEL_ID = "jarvis_live_stream"
        private const val NOTIFICATION_ID = 4201

        var INSTANCE: LiveStreamService? = null
            private set
    }

    /** One live destination: its own encoder + RTMP client. */
    private class DestStream(
        val dest: LiveDestination,
        val stream: GenericStream,
        val audioSource: BufferAudioSource,
        /** CONTAINS the stream key — never log, print or speak. */
        val endpoint: String,
        var reconnectAttempt: Int = 0,
        var startedAtMs: Long = 0L,
        var state: LiveState = LiveState.IDLE,
        var lastError: String = "",
        var bitrateKbps: Long = 0L,
    )

    /** Per-destination connection callbacks (RootEncoder). The
     *  url / reason params are NEVER logged — the URL contains
     *  the stream key. */
    private inner class DestChecker(val dest: LiveDestination) : ConnectChecker {
        override fun onConnectionStarted(url: String) {
            updateDestState(dest, LiveState.PREPARING)
        }

        override fun onConnectionSuccess() {
            val ds = destStreams.firstOrNull { it.dest == dest } ?: return
            if (ds.startedAtMs == 0L) ds.startedAtMs = System.currentTimeMillis()
            if (liveStartedAtMs == 0L) liveStartedAtMs = System.currentTimeMillis()
            ds.reconnectAttempt = 0
            ds.state = LiveState.LIVE
            publishStatus()
            refreshNotification()
            // 2.3.7 L1: PREPARING -> live asal caller. RTMP jud
            // gaya; taiyaar broadcast ho to stream active hote
            // hi transition "live" (driver poll karta hai).
            if (dest == LiveDestination.YOUTUBE) {
                maybeTransitionBroadcastLive()
            }
        }

        override fun onNewBitrate(bitrate: Long) {
            val ds = destStreams.firstOrNull { it.dest == dest } ?: return
            if (ds.state == LiveState.LIVE) {
                ds.bitrateKbps = bitrate / 1000
                publishStatus()
            }
        }

        override fun onConnectionFailed(reason: String) {
            if (!userStopped && !pausedForPrivacy) scheduleReconnect(dest)
        }

        override fun onDisconnect() {
            if (!userStopped && !pausedForPrivacy) scheduleReconnect(dest)
        }

        override fun onAuthError() {
            // Wrong key — retrying is pointless. This destination
            // stops; the others keep going. Never log the reason
            // (it may carry the endpoint).
            val ds = destStreams.firstOrNull { it.dest == dest } ?: return
            ds.state = LiveState.ERROR
            ds.lastError = "Stream key galat hai — Live tab me sahi key daalo."
            runCatching { ds.stream.stopStream() }
            publishStatus()
            refreshNotification()
            if (destStreams.none { it.state == LiveState.LIVE || it.state == LiveState.RECONNECTING }) {
                failLive("Stream key galat hai — Live tab me sahi key daalo.")
            }
        }

        override fun onAuthSuccess() {
            // No-op: success is reported by onConnectionSuccess.
        }
    }

    private val destStreams = mutableListOf<DestStream>()
    private val reconnectRunnables = mutableMapOf<LiveDestination, Runnable>()
    private var mediaProjection: MediaProjection? = null
    private var cameraSource: Camera2Source? = null
    private var currentSettings: LiveSettings = LiveSettings()
    private var currentDestinations: Set<LiveDestination> = setOf(LiveDestination.YOUTUBE)
    private var currentChatId: String = ""
    private var currentAutoReply: Boolean = true
    private var userStopped: Boolean = false
    private var pausedForPrivacy: Boolean = false
    private var privacyKind: String = ""
    private var liveStartedAtMs: Long = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var privacyWatch: LivePrivacyWatch? = null

    // 2.3.7 L1 broadcast transition: service band hone ke baad
    // bhi "complete" ja sake, isiliye alag scope (onDestroy
    // serviceScope cancel karta hai, ye nahi). Process zinda
    // rehta hai aam taur; sach-line Live tab par dikhti hai.
    private val broadcastScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var broadcastTransitionStarted = false
    @Volatile private var broadcastLiveConfirmed = false
    @Volatile private var broadcastCompleteStarted = false
    // M7: har startLive par generation badhta hai — purane
    // session ka background outcome naye session ke flag/
    // record/sach par kabhi nahi lagega.
    private val broadcastGeneration =
        java.util.concurrent.atomic.AtomicInteger(0)

    private fun broadcastDriver(): BroadcastLifecycleDriver =
        BroadcastLifecycleDriver(YouTubeBroadcastClient {
            YouTubeTokenStore.getValid(applicationContext)
        })

    /** Taiyaar broadcast ko LIVE karo (ek session me ek baar;
     * reconnect par dobara nahi). Taiyaar na ho / purana ho /
     * key haath se badli ho to chhuo mat — sach bol do. */
    private fun maybeTransitionBroadcastLive() {
        if (broadcastTransitionStarted || userStopped) return
        val gen = broadcastGeneration.get()
        val prep = BroadcastStore.load(this) ?: return
        if (!BroadcastTransitionPolicy.shouldAutoTransition(
                prep.state, prep.preparedAtMs, System.currentTimeMillis())
        ) {
            if (prep.state == BroadcastTransitionPolicy.STATE_PREPARED) {
                LiveStreamCoordinator.setBroadcastSach(
                    "Taiyaar broadcast purana hai — auto-LIVE nahi kiya. " +
                        "YouTube Studio se LIVE karo ya naya broadcast banao.")
            }
            return
        }
        broadcastTransitionStarted = true
        LiveStreamCoordinator.setBroadcastSach(
            "Taiyaar broadcast ko LIVE kiya ja raha hai…")
        broadcastScope.launch {
            // M7: outcome sirf apni generation par lage.
            val apnaSession = { broadcastGeneration.get() == gen }
            when (val out = broadcastDriver().awaitStreamAndGoLive(
                prep.broadcastId, prep.streamId,
                isCancelled = { userStopped },
            )) {
                is BroadcastLifecycleDriver.Outcome.Live,
                is BroadcastLifecycleDriver.Outcome.AlreadyLive -> {
                    if (apnaSession()) {
                        broadcastLiveConfirmed = true
                        // Record wahi broadcast ka ho tabhi mark.
                        if (BroadcastStore.load(applicationContext)
                                ?.broadcastId == prep.broadcastId) {
                            BroadcastStore.markLive(applicationContext)
                        }
                        LiveStreamCoordinator.setBroadcastSach(
                            "Taiyaar broadcast YouTube par LIVE ho gaya bhai.")
                        // Stop transition ke beech me aa gaya tha
                        // to ab complete bhi bhejo — LIVE latka
                        // na rahe.
                        if (userStopped) completeBroadcast(prep, gen)
                    } else if (BroadcastStore.load(applicationContext)
                            ?.broadcastId != prep.broadcastId) {
                        // Naya session dusre broadcast par hai —
                        // purana LIVE latka na rahe, use complete
                        // karo (naye record ko chhuo mat).
                        completeBroadcast(prep, gen)
                    }
                }
                is BroadcastLifecycleDriver.Outcome.Cancelled ->
                    if (apnaSession()) LiveStreamCoordinator.setBroadcastSach(
                        "Broadcast LIVE nahi kiya gaya (live band ho gaya) — " +
                            "taiyaar broadcast YouTube par pada hai.")
                is BroadcastLifecycleDriver.Outcome.NoToken ->
                    if (apnaSession()) LiveStreamCoordinator.setBroadcastSach(
                        "YouTube token nahi hai — broadcast LIVE nahi hua. " +
                            "Live tab me Connect karo ya Studio se LIVE karo.")
                is BroadcastLifecycleDriver.Outcome.Failed ->
                    if (apnaSession())
                        LiveStreamCoordinator.setBroadcastSach(out.sach)
                is BroadcastLifecycleDriver.Outcome.Skipped ->
                    if (apnaSession())
                        LiveStreamCoordinator.setBroadcastSach(out.sach)
                else -> Unit
            }
        }
    }

    /** STOP -> complete (ek baar). Local stream pehle band
     * hota hai; ye background me jata hai, STOP kabhi rukta nahi. */
    private fun completeBroadcast(
        prep: BroadcastStore.Prepared,
        gen: Int = broadcastGeneration.get(),
    ) {
        val apnaSession = gen == broadcastGeneration.get()
        // M7: complete-started flag sirf apni generation ka;
        // purani generation ka complete naye session ka flag
        // na khaye, na uske record par lage.
        if (apnaSession && broadcastCompleteStarted) return
        if (!BroadcastTransitionPolicy.shouldComplete(
                // Record wahi broadcast ka ho to uski state,
                // warna prep ki apni state (naye ka nahi).
                BroadcastStore.load(this)
                    ?.takeIf { it.broadcastId == prep.broadcastId }
                    ?.state ?: prep.state,
                // Purani generation: transition outcome ne LIVE
                // pakka kiya tha, isiliye yahan aaya hai.
                broadcastLiveConfirmed || !apnaSession)
        ) return
        if (apnaSession) broadcastCompleteStarted = true
        broadcastScope.launch {
            when (val out = broadcastDriver().completeOnStop(prep.broadcastId)) {
                is BroadcastLifecycleDriver.Outcome.Completed,
                is BroadcastLifecycleDriver.Outcome.AlreadyCompleted -> {
                    if (BroadcastStore.load(applicationContext)
                            ?.broadcastId == prep.broadcastId) {
                        BroadcastStore.markCompleted(applicationContext)
                    }
                    if (gen == broadcastGeneration.get()) {
                        LiveStreamCoordinator.setBroadcastSach(
                            "Broadcast YouTube par band (complete) ho gaya bhai.")
                    }
                }
                is BroadcastLifecycleDriver.Outcome.NoToken ->
                    if (gen == broadcastGeneration.get())
                        LiveStreamCoordinator.setBroadcastSach(
                            "YouTube token nahi hai — broadcast band nahi hua. " +
                                "YouTube Studio se End karo.")
                is BroadcastLifecycleDriver.Outcome.Failed ->
                    if (gen == broadcastGeneration.get())
                        LiveStreamCoordinator.setBroadcastSach(out.sach)
                is BroadcastLifecycleDriver.Outcome.Skipped ->
                    if (gen == broadcastGeneration.get())
                        LiveStreamCoordinator.setBroadcastSach(out.sach)
                else -> Unit
            }
        }
    }

    // ---- Audio: TTS tap + mic mixer ----
    // The TTS tap runs on the TTS drain thread; the mic runs on
    // its own thread. When the mic is OFF, the tap feeds the
    // destinations directly (v1 path). When the mic is ON, the tap
    // only stores the latest 48 kHz chunk and the mic thread does
    // the mixing (one feeder thread, no double-feed).
    private val audioLock = Any()
    private var latestTtsChunk: ByteArray? = null
    private var lastTtsAtMs: Long = 0L
    private var micCapture: LiveMicCapture? = null

    /**
     * 1.68.0 (§7.3, F9): the stream mic goes through the
     * MicArbiter — no SpeechRecognizer + AudioRecord pair is
     * ever alive at once. The arbiter pauses the always-on loop
     * for the capture and restores it on release. When the FGS
     * is not running there is no loop to conflict with, so the
     * capture proceeds unarbitrated (the arbiter is null only
     * when its owner is not alive).
     */
    private fun acquireLiveMic(): Boolean {
        val arbiter = MicArbiterHolder.arbiter ?: return true
        return arbiter.acquire(MicOwner.LIVE_CAPTURE)
    }

    private fun releaseLiveMic() {
        MicArbiterHolder.arbiter?.release(MicOwner.LIVE_CAPTURE)
    }
    @Volatile
    private var micActive: Boolean = false

    private var ttsResampler: PcmResampler? = null
    private var ttsResamplerRate: Int = -1
    private var ttsResamplerChannels: Int = -1

    private val ttsListener = AwaazTap240.PcmListener { pcm, rate, channels ->
        runCatching {
            if (ttsResampler == null || ttsResamplerRate != rate || ttsResamplerChannels != channels) {
                ttsResampler = PcmResampler(rate, channels)
                ttsResamplerRate = rate
                ttsResamplerChannels = channels
            }
            val resampled = ttsResampler?.feed(pcm) ?: return@runCatching
            if (resampled.isEmpty()) return@runCatching
            if (micActive) {
                synchronized(audioLock) {
                    latestTtsChunk = resampled
                    lastTtsAtMs = System.currentTimeMillis()
                }
            } else {
                synchronized(audioLock) {
                    lastTtsAtMs = System.currentTimeMillis()
                }
                feedToAll(resampled)
            }
        }
    }

    private fun feedToAll(pcm: ByteArray) {
        for (ds in destStreams) {
            runCatching { ds.audioSource.setBuffer(pcm) }
        }
    }

    private fun onMicPcm(micPcm: ByteArray) {
        val ttsChunk: ByteArray?
        val lastTts: Long
        synchronized(audioLock) {
            ttsChunk = latestTtsChunk
            latestTtsChunk = null
            lastTts = lastTtsAtMs
        }
        val now = System.currentTimeMillis()
        val ttsSpeaking = ttsChunk != null ||
            LiveAudioMixer.isMicDucked(lastTts, now)
        val mixed = LiveAudioMixer.mix(ttsChunk, micPcm, ttsSpeaking)
        if (mixed.isNotEmpty()) feedToAll(mixed)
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
            ACTION_PRIVACY_PAUSE -> {
                pauseForPrivacy(intent.getStringExtra(EXTRA_PRIVACY_KIND) ?: "")
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                resumeLive()
                return START_NOT_STICKY
            }
            ACTION_SWITCH_CAMERA -> {
                switchCamera()
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun startLive(intent: Intent) {
        if (destStreams.any { it.stream.isStreaming }) return
        // M7: naya session = nayi generation, purane background
        // outcome ab is session par nahi lagenge.
        broadcastGeneration.incrementAndGet()
        userStopped = false
        broadcastTransitionStarted = false
        broadcastLiveConfirmed = false
        broadcastCompleteStarted = false
        pausedForPrivacy = false
        privacyKind = ""
        liveStartedAtMs = 0L
        val use1080p = intent.getBooleanExtra(EXTRA_USE_1080P, false)
        val source = runCatching {
            LiveVideoSource.valueOf(
                intent.getStringExtra(EXTRA_SOURCE) ?: LiveVideoSource.SCREEN.name
            )
        }.getOrDefault(LiveVideoSource.SCREEN)
        currentSettings = LiveSettings(
            use1080p = use1080p,
            source = source,
            frontCamera = intent.getBooleanExtra(EXTRA_FRONT_CAMERA, true),
            micInStream = intent.getBooleanExtra(EXTRA_MIC_IN_STREAM, false),
        )
        currentDestinations = parseDestinations(
            intent.getStringExtra(EXTRA_DESTINATIONS) ?: "YOUTUBE"
        ).ifEmpty { setOf(LiveDestination.YOUTUBE) }
        currentChatId = intent.getStringExtra(EXTRA_CHAT_ID) ?: ""
        currentAutoReply = intent.getBooleanExtra(EXTRA_AUTO_REPLY, true)
        val instagramUrl = intent.getStringExtra(EXTRA_INSTAGRAM_URL) ?: ""

        // Camera mode needs the CAMERA runtime permission; screen
        // mode needs the projection result from the consent dialog.
        if (source == LiveVideoSource.CAMERA &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            failLive("Camera permission nahi mili — Permissions tab me Camera on karo.")
            return
        }

        // Foreground FIRST, then the video source. Screen mode:
        // mediaProjection type (Android 14 rule — the consent
        // intent was launched BEFORE this service started).
        // Camera mode: camera type on SDK 34+ (the user's phone
        // is Android 15); mediaProjection below 34 as a
        // best-effort fallback (old devices are not the target).
        val fgType = if (source == LiveVideoSource.CAMERA &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
        } else {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    buildNotification("Live taiyaar ho raha hai…"),
                    fgType
                )
            } else {
                startForeground(NOTIFICATION_ID, buildNotification("Live taiyaar ho raha hai…"))
            }
        } catch (e: Exception) {
            failLive("Live service start nahi hua (${e.javaClass.simpleName}) — dobara try karo.")
            return
        }

        var projection: MediaProjection? = null
        if (source == LiveVideoSource.SCREEN) {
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
            val projectionManager =
                getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = runCatching {
                projectionManager.getMediaProjection(resultCode, resultData)
            }.getOrNull()
            if (projection == null) {
                failLive("Screen capture start nahi hua — dobara Go Live dabao.")
                return
            }
            mediaProjection = projection
        }

        // One GenericStream per destination. Endpoints hold the
        // keys in memory only while live — passed ONLY to
        // startStream(), never logged.
        val prepared = ArrayList<DestStream>()
        // A failure mid-loop must release the streams prepared
        // so far (they are not in destStreams yet, so stopLive
        // would not see them).
        fun releasePrepared() {
            for (p in prepared) runCatching { p.stream.release() }
            prepared.clear()
        }
        for (dest in currentDestinations) {
            val key = LiveStreamKeyStore.getFor(this, dest)
            val endpoint = MultiStreamPolicy.buildEndpoint(dest, key, instagramUrl)
            if (endpoint == null) {
                releasePrepared()
                failLive(
                    "${MultiStreamPolicy.label(dest)} ki stream key nahi mili — " +
                        "Live tab me key daalo."
                )
                return
            }
            val isVertical = dest == LiveDestination.INSTAGRAM
            val width = if (isVertical) currentSettings.verticalWidth else currentSettings.width
            val height = if (isVertical) currentSettings.verticalHeight else currentSettings.height
            val bitrate = if (isVertical) currentSettings.verticalBitrate else currentSettings.videoBitrate
            val audioSource = BufferAudioSource()
            val stream = GenericStream(this, DestChecker(dest), NoVideoSource(), audioSource)
            runCatching { stream.getGlInterface().setForceRender(true, 15) }
            val videoOk = runCatching {
                stream.prepareVideo(
                    width, height, bitrate,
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
                runCatching { stream.release() }
                releasePrepared()
                failLive("Video/audio taiyaar nahi hua — phone par dobara try karo.")
                return
            }
            // Video source: screen → one ScreenSource per
            // destination off the same projection; camera → the
            // single Camera2Source (camera mode has exactly one
            // destination — see MultiStreamPolicy).
            val sourceOk = runCatching {
                if (source == LiveVideoSource.SCREEN) {
                    stream.changeVideoSource(ScreenSource(this, projection!!))
                } else {
                    val cam = cameraSource ?: Camera2Source(this).also { cameraSource = it }
                    if (currentSettings.frontCamera && cam.getCameraFacing() !=
                        com.pedro.encoder.input.video.CameraHelper.Facing.FRONT
                    ) {
                        cam.switchCamera()
                    }
                    stream.changeVideoSource(cam)
                }
            }.isSuccess
            if (!sourceOk) {
                runCatching { stream.release() }
                releasePrepared()
                failLive(
                    if (source == LiveVideoSource.CAMERA) {
                        "Camera source nahi bana — camera permission / resolution check karo."
                    } else {
                        "Screen capture source nahi bana — dobara Go Live dabao."
                    }
                )
                return
            }
            prepared += DestStream(dest, stream, audioSource, endpoint)
        }

        // TTS voice -> stream audio (in-process PCM tap; the AEC
        // far-end tap is a separate slot and is untouched).
        AwaazTap240.lagao(AwaazTap240.Tap.LIVE_STREAM, ttsListener, this)
        // 2.3.6 L1: Gemini Live awaaz bhi wahi resampler/mixer raste
        LiveVoiceTap.set(LiveVoiceTap.Listener { pcm, rate, ch ->
            ttsListener.onPcm(pcm, rate, ch)
        }, this)

        // Mic: camera mode always (the user talks on camera);
        // screen mode only with the mic toggle. A mic that cannot
        // start degrades to TTS-only, honestly.
        val wantMic = source == LiveVideoSource.CAMERA || currentSettings.micInStream
        micActive = false
        if (wantMic) {
            micActive = runCatching {
                // 1.68.0 (§7.3): arbitrate first — a refused
                // acquire (a call owns the mic) degrades to
                // TTS-only, honestly (same rule as a mic that
                // cannot start).
                if (!acquireLiveMic()) return@runCatching false
                val capture = LiveMicCapture(::onMicPcm)
                val ok = capture.start()
                if (ok) micCapture = capture else releaseLiveMic()
                ok
            }.getOrDefault(false)
        }

        destStreams.addAll(prepared)
        LiveStreamCoordinator.updateStatus(
            LiveStatus(
                LiveState.PREPARING,
                settings = currentSettings,
                destinations = destStates(),
                micActive = micActive,
                privacyWatchOn = false,
            )
        )
        var anyStarted = false
        for (ds in destStreams) {
            val ok = runCatching { ds.stream.startStream(ds.endpoint) }.isSuccess
            if (ok) {
                ds.state = LiveState.PREPARING
                anyStarted = true
            } else {
                ds.state = LiveState.ERROR
                ds.lastError = "Jud nahi paya — network/key check karo."
            }
        }
        if (!anyStarted) {
            failLive("Kisi destination se jud nahi paya — network/key check karo.")
            return
        }
        publishStatus()
        refreshNotification()

        // SL-17 privacy watch: screen mode only (in camera mode
        // the screen is not streamed). If Accessibility is off,
        // the watch is unavailable and the Live tab says so.
        if (source == LiveVideoSource.SCREEN) {
            val watch = LivePrivacyWatch(serviceScope)
            val watchOn = watch.start()
            privacyWatch = watch
            publishStatus(privacyWatchOn = watchOn)
        }

        // L2 chat: poll while live (needs a chat ID + the YouTube
        // API token; without them the coordinator reports
        // NOT_CONFIGURED honestly and nothing is polled).
        // 2.3.6: chatId khaali ho tab bhi auto-resolve chalega
        // (manual diya ho to wahi jeet-ta hai); token na ho to
        // NOT_CONFIGURED sach, network call nahi.
        LiveChatCoordinator.startPollingAuto(currentChatId, currentAutoReply, this) { resolved ->
            currentChatId = resolved
            LiveStreamCoordinator.saveChatConfig(
                this, resolved, currentAutoReply,
                LiveStreamCoordinator.loadInstagramUrl(this))
        }
    }

    /** SL-17: stops the stream(s) because private content
     *  appeared. Streams + projection stay alive so [resumeLive]
     *  can restart on the same endpoints. The mic stops; chat
     *  polling continues (the chat is still live on YouTube's
     *  side until the broadcast ends). */
    fun pauseForPrivacy(kind: String) {
        if (pausedForPrivacy) return
        pausedForPrivacy = true
        privacyKind = kind
        // Cancel pending reconnects too: a pause during a
        // reconnect must stick, not be undone by the retry.
        for ((_, runnable) in reconnectRunnables) {
            handler.removeCallbacks(runnable)
        }
        reconnectRunnables.clear()
        micCapture?.stop()
        micCapture = null
        micActive = false
        // 1.68.0 (§7.3): give the mic back — the arbiter
        // restores the always-on loop if it was on before.
        releaseLiveMic()
        for (ds in destStreams) {
            runCatching { ds.stream.stopStream() }
            ds.state = LiveState.PRIVACY_PAUSED
        }
        publishStatus(privacyKind = kind)
        refreshNotification()
    }

    /** SL-13: resumes a privacy-paused stream (Live tab tap +
     *  confirm gate). Same endpoints — the same broadcast
     *  continues if the pause was short (~1–2 min). */
    private fun resumeLive() {
        if (!pausedForPrivacy) return
        pausedForPrivacy = false
        privacyKind = ""
        var anyStarted = false
        for (ds in destStreams) {
            val ok = runCatching { ds.stream.startStream(ds.endpoint) }.isSuccess
            if (ok) {
                ds.state = LiveState.PREPARING
                anyStarted = true
            } else {
                ds.state = LiveState.ERROR
                ds.lastError = "Dobara jud nahi paya — network/key check karo."
            }
        }
        if (!anyStarted) {
            failLive("Dobara jud nahi paya — network/key check karo.")
            return
        }
        // Mic back on (same rule as start).
        val wantMic = currentSettings.source == LiveVideoSource.CAMERA ||
            currentSettings.micInStream
        micActive = false
        if (wantMic) {
            micActive = runCatching {
                if (!acquireLiveMic()) return@runCatching false
                val capture = LiveMicCapture(::onMicPcm)
                val ok = capture.start()
                if (ok) micCapture = capture else releaseLiveMic()
                ok
            }.getOrDefault(false)
        }
        publishStatus()
        refreshNotification()
    }

    /** Camera mode only: front/back switch while live. */
    private fun switchCamera() {
        val cam = cameraSource ?: return
        runCatching { cam.switchCamera() }
    }

    /** Stops the stream(s) and the service. [error] (if given)
     *  is a human line shown on the Live tab — never a key or a
     *  URL. */
    private fun stopLive(error: String?) {
        // 2.3.7 L1: STOP complete transition ka caller. Record
        // pehle pakdo; local band turant hota hai, complete
        // background me jata hai (STOP kabhi intezaar nahi karta).
        // Privacy-pause yahan aata hi nahi — wahi broadcast
        // resume hota hai, complete wahan galat hota.
        val prepForComplete = BroadcastStore.load(this)
        userStopped = true
        pausedForPrivacy = false
        for ((_, runnable) in reconnectRunnables) {
            handler.removeCallbacks(runnable)
        }
        reconnectRunnables.clear()
        privacyWatch?.stop()
        privacyWatch = null
        LiveChatCoordinator.stopPolling()
        micCapture?.stop()
        micCapture = null
        micActive = false
        // 1.68.0 (§7.3): give the mic back — the arbiter
        // restores the always-on loop if it was on before.
        releaseLiveMic()
        AwaazTap240.hatao(AwaazTap240.Tap.LIVE_STREAM, this)
        LiveVoiceTap.clear(this)
        for (ds in destStreams) {
            runCatching { ds.stream.stopStream() }
            runCatching { ds.stream.release() }
        }
        destStreams.clear()
        cameraSource = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
        liveStartedAtMs = 0L
        ttsResampler = null
        ttsResamplerRate = -1
        ttsResamplerChannels = -1
        synchronized(audioLock) {
            latestTtsChunk = null
            lastTtsAtMs = 0L
        }
        LiveStreamCoordinator.updateStatus(
            if (error.isNullOrBlank()) LiveStatus.IDLE
            else LiveStatus(LiveState.ERROR, lastError = error)
        )
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        // Broadcast asal LIVE hua tha to YouTube par complete
        // bhejo; transition abhi chal raha ho to uske Live
        // outcome par complete chalega (maybeTransition...).
        if (prepForComplete != null && broadcastLiveConfirmed) {
            completeBroadcast(prepForComplete)
        }
        stopSelf()
    }

    private fun failLive(error: String) {
        stopLive(error = error)
    }

    private fun scheduleReconnect(dest: LiveDestination) {
        if (userStopped || pausedForPrivacy) return
        val ds = destStreams.firstOrNull { it.dest == dest } ?: return
        if (ds.reconnectAttempt >= LiveStreamConfig.MAX_RECONNECT_ATTEMPTS) {
            ds.state = LiveState.ERROR
            ds.lastError = "10 koshish ke baad bhi live nahi judaa — network aur stream key check karo."
            publishStatus()
            refreshNotification()
            if (destStreams.none { it.state == LiveState.LIVE || it.state == LiveState.RECONNECTING }) {
                failLive("10 koshish ke baad bhi live nahi judaa — network aur stream key check karo.")
            }
            return
        }
        val delayMs = LiveStreamConfig.reconnectDelayMs(ds.reconnectAttempt)
        ds.state = LiveState.RECONNECTING
        publishStatus()
        refreshNotification()
        val attempt = ds.reconnectAttempt
        ds.reconnectAttempt++
        val runnable = Runnable {
            if (userStopped || pausedForPrivacy) return@Runnable
            val stream = destStreams.firstOrNull { it.dest == dest } ?: return@Runnable
            // A disconnect leaves isStreaming true — stop first,
            // then start again on the same endpoint (same YouTube
            // broadcast continues).
            runCatching { stream.stream.stopStream() }
            stream.state = LiveState.PREPARING
            publishStatus()
            runCatching { stream.stream.startStream(stream.endpoint) }.onFailure {
                // The next failure callback schedules the next
                // attempt; if startStream throws synchronously,
                // schedule it here instead of dying silently.
                if (attempt + 1 < LiveStreamConfig.MAX_RECONNECT_ATTEMPTS) {
                    scheduleReconnect(dest)
                } else {
                    stream.state = LiveState.ERROR
                    stream.lastError =
                        "10 koshish ke baad bhi live nahi judaa — network aur stream key check karo."
                    publishStatus()
                    if (destStreams.none {
                            it.state == LiveState.LIVE || it.state == LiveState.RECONNECTING
                        }
                    ) {
                        failLive("10 koshish ke baad bhi live nahi judaa — network aur stream key check karo.")
                    }
                }
            }
        }
        reconnectRunnables[dest]?.let { handler.removeCallbacks(it) }
        reconnectRunnables[dest] = runnable
        handler.postDelayed(runnable, delayMs)
    }

    private fun destStates(): Map<LiveDestination, DestStatus> =
        destStreams.associate { ds ->
            ds.dest to DestStatus(ds.state, bitrateKbps = 0L, ds.reconnectAttempt, ds.lastError)
        }

    private fun updateDestState(dest: LiveDestination, state: LiveState) {
        val ds = destStreams.firstOrNull { it.dest == dest } ?: return
        ds.state = state
        publishStatus()
    }

    /** Recomputes the overall [LiveStatus] from the per-destination
     *  states. Top-level state/bitrate still track YouTube (v1
     *  shape); the destinations map carries the full picture. */
    private fun publishStatus(
        privacyKind: String = this.privacyKind,
        privacyWatchOn: Boolean = LiveStreamCoordinator.status.value.privacyWatchOn,
    ) {
        val current = LiveStreamCoordinator.status.value
        if (current.state == LiveState.IDLE && destStreams.isEmpty()) return
        val yt = destStreams.firstOrNull { it.dest == LiveDestination.YOUTUBE }
        val overall: LiveState = when {
            pausedForPrivacy -> LiveState.PRIVACY_PAUSED
            destStreams.any { it.state == LiveState.LIVE } -> LiveState.LIVE
            destStreams.any { it.state == LiveState.RECONNECTING } -> LiveState.RECONNECTING
            destStreams.any { it.state == LiveState.PREPARING } -> LiveState.PREPARING
            destStreams.isNotEmpty() && destStreams.all { it.state == LiveState.ERROR } -> LiveState.ERROR
            else -> current.state
        }
        val error = destStreams.firstOrNull { it.state == LiveState.ERROR }?.lastError ?: ""
        val states = destStreams.associate { ds ->
            ds.dest to DestStatus(ds.state, ds.bitrateKbps, ds.reconnectAttempt, ds.lastError)
        }
        LiveStreamCoordinator.updateStatus(
            LiveStatus(
                state = overall,
                startedAtMs = liveStartedAtMs,
                bitrateKbps = yt?.bitrateKbps ?: 0L,
                reconnectAttempt = yt?.reconnectAttempt ?: 0,
                lastError = if (overall == LiveState.ERROR) error else current.lastError,
                settings = currentSettings,
                destinations = states,
                privacyKind = if (overall == LiveState.PRIVACY_PAUSED) privacyKind else "",
                micActive = micActive,
                privacyWatchOn = privacyWatchOn,
            )
        )
    }

    private fun parseDestinations(csv: String): Set<LiveDestination> {
        return csv.split(",").mapNotNull { token ->
            runCatching { LiveDestination.valueOf(token.trim()) }.getOrNull()
        }.toSet()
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
                description = "Live stream chal raha hai"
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
        val pauseIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, LiveStreamService::class.java).apply {
                action = ACTION_PRIVACY_PAUSE
                putExtra(EXTRA_PRIVACY_KIND, "manual")
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val destLabel = currentDestinations
            .joinToString(" + ") { MultiStreamPolicy.label(it) }
            .ifBlank { "YouTube" }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_core)
            .setContentTitle("JARVIS LIVE — $destLabel")
            .setContentText(statusText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Pause", pauseIntent)
            .addAction(0, "Stop Live", stopIntent)
            .build()
    }

    override fun onDestroy() {
        stopLive(error = null)
        serviceScope.cancel()
        INSTANCE = null
        super.onDestroy()
    }
}
