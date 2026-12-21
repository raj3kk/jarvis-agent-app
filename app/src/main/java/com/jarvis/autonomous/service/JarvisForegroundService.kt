package com.jarvis.autonomous.service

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
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.jarvis.autonomous.R
import com.jarvis.autonomous.agent.GeminiBaat242
import com.jarvis.autonomous.agent.JarvisBrain
import com.jarvis.autonomous.agent.JarvisAgentEngine
import com.jarvis.autonomous.agent.LlmClient
import com.jarvis.autonomous.agent.SeeAskEngine
import com.jarvis.autonomous.agent.SeeAskPolicy
import com.jarvis.autonomous.agent.SeeAskResult
import com.jarvis.autonomous.agent.TalkerReplyPolicy
import com.jarvis.autonomous.agent.mlKitSeeAskOcr
import com.jarvis.autonomous.agent.seeAskChatLine
import com.jarvis.autonomous.data.AiProvider
import com.jarvis.autonomous.data.HubWsClient
import com.jarvis.autonomous.data.HudPermissionAnswer
import com.jarvis.autonomous.data.HudPermissionKind
import com.jarvis.autonomous.data.JarvisEventLog
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.ChatSummary
import com.jarvis.autonomous.data.EventSyncClient
import com.jarvis.autonomous.data.ExportTurn
import com.jarvis.autonomous.data.InstalledSkills
import com.jarvis.autonomous.data.MemoryIndex
import com.jarvis.autonomous.data.SkillsClient
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.JarvisStore
import com.jarvis.autonomous.data.PhoneTest242
import com.jarvis.autonomous.data.PlanState
import com.jarvis.autonomous.data.TestVoiceStageTracker
import com.jarvis.autonomous.data.LaunchSession
import com.jarvis.autonomous.data.clearStaleBounceReport
import com.jarvis.autonomous.data.bounceShareFile
import com.jarvis.autonomous.data.buildBounceReportText
import com.jarvis.autonomous.data.detectPreviousBounce
import com.jarvis.autonomous.data.wasLastDeathDuringGreetingSpeak
import com.jarvis.autonomous.data.writeBounceReportFile
import com.jarvis.autonomous.ui.JarvisBrowserHost
import com.jarvis.autonomous.ui.MainActivity
import com.jarvis.autonomous.ui.overlay.FloatingJarvisOverlay
import com.jarvis.autonomous.ui.overlay.HudPermissionPolicy
import com.jarvis.autonomous.voice.AlwaysOnMicListener
import com.jarvis.autonomous.voice.AlwaysOnMicManager
import com.jarvis.autonomous.voice.GeminiLiveSession
import com.jarvis.autonomous.voice.MicArbiter
import com.jarvis.autonomous.voice.MicArbiterHolder
import com.jarvis.autonomous.voice.MicControl
import com.jarvis.autonomous.voice.MicOwner
import com.jarvis.autonomous.voice.VoiceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 2.4.5 pure faisle (Lane A): STOP hadWork aur bounce
 * double-bol. Engine ka hasWorkToStop live tool job aur
 * fallback bolna nahi ginata tha — sirf wahi chal raha ho
 * to hadWork jhootha false, STOP tick/rok-diya line gayab.
 * Bounce dedupe sirf hashCode par tha — alag line, wahi
 * hash, 2s ke andar = asal line chupke drop.
 */
internal object Stop245 {
    fun hadWork245(
        engineWork: Boolean,
        liveToolActive: Boolean,
        fallbackBolRaha: Boolean
    ): Boolean = engineWork || liveToolActive || fallbackBolRaha
}

internal object Bounce245 {
    fun isDuplicate245(
        lastAction: String?, lastText: String?, lastAtMs: Long,
        action: String, text: String, nowMs: Long,
        windowMs: Long = 2_000L
    ): Boolean =
        lastAction == action && lastText != null &&
            lastText == text && lastAtMs > 0L &&
            nowMs - lastAtMs in 0..windowMs
}

class JarvisForegroundService : Service() {

    companion object {
        // 2.3.7 L2: bahar ke hook (VideoPump237 consent UI) ke
        // liye zinda Gemini Live session provider. Session bante
        // hi set, band hote hi null — purana session frame/chat
        // kabhi nahi lega.
        @Volatile
        var currentLiveSession: GeminiLiveSession? = null
            private set

        /** 2.4.6: aakhri STOP-drop ka samay — Engine retry
         * isse jaanchta hai, STOP ke baad purani line nahi. */
        @Volatile
        var speakStopDroppedAtMs246: Long = 0L

        /** 2.4.7: STOP-drop marker ki line identity (text
         * hash) — global timestamp akela doosri line rokta tha. */
        @Volatile
        var speakStopLineId247: String = ""

        fun liveSessionProvider(): GeminiLiveSession? =
            currentLiveSession

        const val CHANNEL_ID = "jarvis_autonomous_channel"
        const val NOTIFICATION_ID = 1001

        const val ACTION_START_LISTENING = "com.jarvis.autonomous.ACTION_START_LISTENING"
        // 1.4.8 (G8 F4): standalone voice test — speaks a sample
        // line through the normal speak path.
        const val ACTION_SPEAK_TEST = "com.jarvis.autonomous.ACTION_SPEAK_TEST"
        const val ACTION_STOP_LISTENING = "com.jarvis.autonomous.ACTION_STOP_LISTENING"
        // 1.68.0 (§7.3): hold-to-talk — press-and-hold the mic
        // button on the Command tab. START arbitrates CHAT_HOLD
        // (loop paused, one-shot with live partials); STOP ends
        // the session and publishes the final transcript for the
        // UI to send as a text turn.
        const val ACTION_HOLD_START = "com.jarvis.autonomous.ACTION_HOLD_START"
        const val ACTION_HOLD_STOP = "com.jarvis.autonomous.ACTION_HOLD_STOP"
        // 1.28.0 (F8c): sent with ACTION_STOP_LISTENING by the call
        // companion — a call-initiated stop pauses the loop without
        // clearing the persisted mic flag. A user mic-off sends the
        // action WITHOUT this extra.
        const val EXTRA_CALL_INITIATED = "extra_call_initiated"
        // 1.4.17: Live mode (Gemini real-time conversation).
        // Sent by the AI Brain Save button only; the overlay
        // pill tap stops Live by calling stopLiveInternal
        // directly (same service instance, no intent needed).
        const val ACTION_START_LIVE = "com.jarvis.autonomous.ACTION_START_LIVE"
        const val ACTION_STOP_LIVE = "com.jarvis.autonomous.ACTION_STOP_LIVE"
        const val ACTION_RETRY_MIC = "com.jarvis.autonomous.ACTION_RETRY_MIC"
        const val ACTION_STOP_TASK = "com.jarvis.autonomous.ACTION_STOP_TASK"
        const val ACTION_TEXT_COMMAND = "com.jarvis.autonomous.ACTION_TEXT_COMMAND"
        const val EXTRA_COMMAND_TEXT = "extra_command_text"
        // See & Ask (demand-audit top slice, D7): photo Uri +
        // question from the Command tab sheet. Same pattern as
        // ACTION_TEXT_COMMAND (a direct service action, never
        // chat text) — the photo Uri is only valid in-process,
        // so it rides as a String extra, never through the chat
        // history or any store.
        const val ACTION_SEE_ASK = "com.jarvis.autonomous.ACTION_SEE_ASK"
        const val EXTRA_SEE_ASK_URI = "extra_see_ask_uri"
        const val EXTRA_SEE_ASK_QUESTION = "extra_see_ask_question"
        // 1.36.7 (Work tab §1.1): the tab's per-task buttons —
        // Resume / Discard / Restart — arrive as direct service
        // actions (same pattern as ACTION_STOP_TASK), NOT as chat
        // text, so a tap never depends on substring matching.
        // RESTART carries the goal (a fresh task with the same
        // goal); RESUME / DISCARD carry the task id.
        const val ACTION_WORK_RESUME = "com.jarvis.autonomous.ACTION_WORK_RESUME"
        const val ACTION_WORK_DISCARD = "com.jarvis.autonomous.ACTION_WORK_DISCARD"
        const val ACTION_WORK_RESTART = "com.jarvis.autonomous.ACTION_WORK_RESTART"
        const val EXTRA_TASK_ID = "extra_task_id"
        const val EXTRA_TASK_GOAL = "extra_task_goal"
        // R3.3: speak a plain line (overlay "Bolo" button) through
        // the NORMAL speak path — no command execution, no task.
        const val ACTION_SPEAK_TEXT = "com.jarvis.autonomous.ACTION_SPEAK_TEXT"
        const val EXTRA_SPEAK_TEXT = "extra_speak_text"
        // R3.9: FCM tap → Talker speaks the push (kind + text from
        // the notification's tap intent, via MainActivity).
        const val ACTION_SPEAK_FCM_PUSH = "com.jarvis.autonomous.ACTION_SPEAK_FCM_PUSH"
        const val EXTRA_FCM_KIND = "extra_fcm_kind"
        const val EXTRA_FCM_TEXT = "extra_fcm_text"
        // R3.10: Talker-card Approve / Reject tap → the engine's
        // browser-approval answer (the U8 phone-side record).
        const val ACTION_ANSWER_BROWSER_APPROVAL = "com.jarvis.autonomous.ACTION_ANSWER_BROWSER_APPROVAL"
        const val EXTRA_APPROVAL_GRANTED = "extra_approval_granted"
        // 1.38.0: the HUD's "Allow all time" option on the same
        // approval — persists the grant for the host.
        const val EXTRA_APPROVAL_ALLOW_ALL_TIME = "extra_approval_allow_all_time"
        // 1.38.0: HUD permission answer (the ANDROID kind — the
        // BROWSER_OPEN kind reuses ACTION_ANSWER_BROWSER_APPROVAL
        // above). Carries the request key + kind + answer names.
        const val ACTION_ANSWER_HUD_PERMISSION = "com.jarvis.autonomous.ACTION_ANSWER_HUD_PERMISSION"
        const val EXTRA_HUD_PERMISSION_KEY = "extra_hud_permission_key"
        const val EXTRA_HUD_PERMISSION_KIND = "extra_hud_permission_kind"
        const val EXTRA_HUD_PERMISSION_ANSWER = "extra_hud_permission_answer"
        // 1.38.0: bring the HUD back (notification "HUD dikhao"
        // action) — re-enables it and shows it expanded.
        const val ACTION_SHOW_HUD = "com.jarvis.autonomous.ACTION_SHOW_HUD"
        // 1.65.0 (§3.10): the "needs your OK" notification answers.
        const val ACTION_CONFIRM_APPROVE = "com.jarvis.autonomous.ACTION_CONFIRM_APPROVE"
        const val ACTION_CONFIRM_DENY = "com.jarvis.autonomous.ACTION_CONFIRM_DENY"
        const val NEEDS_OK_NOTIFICATION_ID = 4001
        const val ACTION_REFRESH_OVERLAY = "com.jarvis.autonomous.ACTION_REFRESH_OVERLAY"
        /** WAVE-2 (§A): foreground-entry re-qualification — MainActivity
         * onResume sends this so a background-downgraded service
         * re-upgrades to the microphone type when the user returns
         * to foreground (no mic start needed). */
        const val ACTION_REFRESH_FGS_TYPES = "com.jarvis.autonomous.ACTION_REFRESH_FGS_TYPES"
        const val ACTION_ANNOUNCE_NOTIFICATION = "com.jarvis.autonomous.ACTION_ANNOUNCE_NOTIFICATION"
        const val EXTRA_NOTIF_SENDER = "extra_notif_sender"
        const val EXTRA_NOTIF_TEXT = "extra_notif_text"
        const val ACTION_ANNOUNCE_CALL = "com.jarvis.autonomous.ACTION_ANNOUNCE_CALL"
        const val EXTRA_CALL_DISPLAY = "extra_call_display"

        /** A-M8: wake-lock timeout + renewal before expiry. */
        const val WAKE_LOCK_TIMEOUT_MS: Long = 4 * 60 * 60 * 1000L
        const val WAKE_LOCK_RENEWAL_MS: Long = 3 * 60 * 60 * 1000L
        /** 1.36.16 (Audit 1 D4 / Audit 3 S3-6): proactive stall
         *  check cadence — the engine warns once per 5-minute
         *  stall episode; 60 s keeps the warning prompt without
         *  waking the device for it (the FGS is already awake). */
        const val STALL_CHECK_INTERVAL_MS: Long = 60_000L
        /** A-M8: SharedPreferences key for the mic-enabled flag. */
        const val KEY_MIC_LOOP_PERSISTED: String = "mic_loop_enabled_persisted"

        // 2.0.2 (vc167): process-scoped mic consent. True ONLY after
        // the user explicitly starts mic/wake in THIS process.
        // Fresh process = false = persisted intent is HELD visible,
        // never auto-started (mic never auto-starts rule).
        @Volatile var micUserStartedThisProcess: Boolean = false
        @Volatile var wakeUserStartedThisProcess: Boolean = false
        // 2.0.2: duplicate speak-intent guard (launch bounce).
        @Volatile var lastSpeakIntentAction: String? = null
        // 2.4.5: pura text bhi — hash takraav par alag line
        // duplicate keh ke drop na ho (Bounce245).
        @Volatile var lastSpeakIntentText: String? = null
        @Volatile var lastSpeakIntentAtMs: Long = 0L
    }

    private lateinit var prefs: JarvisPreferences
    private lateinit var voiceManager: VoiceManager
    private lateinit var agentEngine: JarvisAgentEngine
    // 1.68.0 (§7.3): the ONE mic owner-arbitrator for the whole
    // app. Every mic path — loop, hold-to-talk, one-shot, Live,
    // call — goes through it; there is no second path to the mic.
    private lateinit var micArbiter: MicArbiter
    // 2b-2: control-plane WS client (FGS-managed). Created in onCreate
    // after the engine, stopped in onDestroy. Single-use instance.
    private var hubWsClient: HubWsClient? = null
    private lateinit var micManager: AlwaysOnMicManager
    private var floatingOverlay: FloatingJarvisOverlay? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val wakeLockHandler = Handler(Looper.getMainLooper())
    // A-M8 wake-lock renewal: re-acquires before the timeout
    // expires, so the lock never silently lapses mid-session.
    // 2.4.7: renewal shart-wala — idle par renew nahi,
    // release; kaam shuru ho to stall tick (60s) dobara
    // acquire karega. Bina-shart 4h+renewal idle battery
    // khata tha.
    @Volatile private var lastWakeKaamAtMs: Long = 0L
    private fun wakeKaam248(): Boolean {
        val mic = ::micManager.isInitialized
        val asal = com.jarvis.autonomous.agent.Cycle248Policy
            .wakeLockChahiye248(
                live = liveActive,
                engineKaam = ::agentEngine.isInitialized &&
                    agentEngine.hasWorkToStop(),
                micLoop = mic && micManager.isEnabled(),
                wakeWord = mic && micManager.isWakeActive(),
                oneShot = mic && micManager.isOneShotActive(),
                ttsBolRaha = (mic && micManager.isSpeaking) ||
                    JarvisStateRepository.playbackState.value ==
                    com.jarvis.autonomous.data.PlaybackState.SPEAKING,
                graceBachaMs = 0L)
        val now = android.os.SystemClock.elapsedRealtime()
        if (asal) lastWakeKaamAtMs = now
        return asal || com.jarvis.autonomous.agent.Cycle248Policy
            .graceBacha248(lastWakeKaamAtMs, now) > 0L
    }
    /** 2.4.8 idempotent refresh: kaam hai to acquire (ek hi
     *  object, renewal ek chain), nahi to release. */
    private fun refreshWakeLock248() {
        runCatching {
            val kaam = wakeKaam248()
            val held = wakeLock?.isHeld == true
            when {
                kaam && !held -> acquirePartialWakeLock()
                !kaam && held -> {
                    wakeLockHandler.removeCallbacks(
                        wakeLockRenewalRunnable)
                    wakeLock?.release()
                }
                else -> Unit
            }
        }
    }
    /** Checker B-W1 kaam-shuru darwaza: kaam shuru hote
     *  hi stamp + turant refresh. 60s stall tick ke beech
     *  shuru-khatm chhota kaam (TTS boli, chat command,
     *  housekeeping) bhi lock+grace payega — pehle grace
     *  stamp sirf tick-jaanch par lagta tha, beech wala
     *  kaam miss ho jata tha. Idle par ye bulta hi nahi,
     *  isliye idle-zero nahi tootta: stamp ke 2min grace
     *  baad stall/renewal release kar deta hai. */
    private fun kaamShuruWake248() {
        lastWakeKaamAtMs =
            android.os.SystemClock.elapsedRealtime()
        refreshWakeLock248()
    }
    private val wakeLockRenewalRunnable: Runnable = Runnable {
        runCatching {
            when (com.jarvis.autonomous.agent.Cycle247Policy
                .wakeKadam247(
                    held = wakeLock?.isHeld == true,
                    kaam = wakeKaam248())) {
                com.jarvis.autonomous.agent.Cycle247Policy
                    .WakeKadam247.RENEW -> {
                    wakeLock?.acquire(WAKE_LOCK_TIMEOUT_MS)
                    wakeLockHandler.postDelayed(
                        wakeLockRenewalRunnable,
                        WAKE_LOCK_RENEWAL_MS)
                }
                com.jarvis.autonomous.agent.Cycle247Policy
                    .WakeKadam247.RELEASE ->
                    wakeLock?.release()
                com.jarvis.autonomous.agent.Cycle247Policy
                    .WakeKadam247.ACQUIRE ->
                    acquirePartialWakeLock()
                else -> Unit
            }
        }
    }
    // 1.36.16 (Audit 1 D4 / Audit 3 S3-6): proactive stall speak —
    // every 60 s the engine checks pending commands for a 5-minute
    // stall and speaks the warning once per stall episode. Started
    // in finishServiceInit (after the engine exists), stopped in
    // onDestroy. Self-rescheduling like the wake-lock renewal
    // above; the engine call is a suspend fun, so it runs in the
    // service scope (never on the main thread).
    private val stallCheckRunnable: Runnable = Runnable {
        // 2.4.5 Battery240.pollChale asal caller: idle +
        // user screen nahi dekh raha = poll kaam band
        // (checkStalledJobs launch hi nahi). Asal signal:
        // kaam = live/engine work, dekh = AppDekh241
        // (MainActivity onResume/onPause), hardcode nahi.
        // Reschedule kayam taaki kaam shuru hote hi agla
        // tick poll dobara chalaye (band = kaam, ghadi nahi).
        val kaamChalRaha = liveActive ||
            (::agentEngine.isInitialized &&
                agentEngine.hasWorkToStop())
        // 2.4.7 wake kadam har tick: kaam hai + lock nahi =
        // acquire; idle + lock hai = release (renewal ka
        // 3h intezaar nahi, idle turant chhute).
        runCatching {
            when (com.jarvis.autonomous.agent.Cycle247Policy
                .wakeKadam247(
                    held = wakeLock?.isHeld == true,
                    kaam = wakeKaam248())) {
                com.jarvis.autonomous.agent.Cycle247Policy
                    .WakeKadam247.ACQUIRE ->
                    acquirePartialWakeLock()
                com.jarvis.autonomous.agent.Cycle247Policy
                    .WakeKadam247.RELEASE -> {
                    wakeLockHandler.removeCallbacks(
                        wakeLockRenewalRunnable)
                    wakeLock?.release()
                }
                else -> Unit
            }
        }
        if (::agentEngine.isInitialized &&
            com.jarvis.autonomous.agent.Battery240.pollChale(
                kaamChalRaha = kaamChalRaha,
                userDekhRaha =
                    com.jarvis.autonomous.agent.AppDekh241
                        .screenParHai)
        ) {
            serviceScope.launch {
                runCatching { agentEngine.checkStalledJobs() }
            }
        }
        wakeLockHandler.postDelayed(stallCheckRunnable, STALL_CHECK_INTERVAL_MS)
    }
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** 1.4.10: last FGS type set applied via refreshForegroundTypes
     * (change-only marker — see there). */
    private var lastFgsTypes: Int? = null
    private var pendingVoiceReply: CompletableDeferred<String?>? = null
    // 1.65.0 (§3.10): a notification Approve/Deny tap that lands
    // in the gap between the gate publishing its question and the
    // voice wait starting. Kept for 5 s only — an answer older
    // than that belongs to a question that already timed out, and
    // must never answer a later, different question.
    private var pendingConfirmAnswer: String? = null
    private var pendingConfirmAnswerAtMs: Long = 0L
    // 1.4.18: the startup greeting is REMOVED (no greeting speak,
    // no greeting chat line). 1.4.23-PRO: no VAD auto-init any
    // more (the VAD monitor was deleted with the Deepgram
    // removal); the loop restores without it.
    // 1.4.4: true once the persistent notification has been
    // re-issued WITH the "Share bounce report" action, so later
    // service starts don't re-issue it pointlessly.
    private var bounceShareActionAdded: Boolean = false
    /** B-M13: serialises speakWrapped so setSpeaking(true/false)
     * pairs never interleave across concurrent speaks. */
    private val speakMutex = kotlinx.coroutines.sync.Mutex()
    /**
     * 1.4.13 (F-E6): FGS-layer stop epoch, mirroring the VM
     * queue epoch. Bumped on every VoiceManager stop (via the
     * onStop wiring below); a speak still waiting on the FGS
     * mutex at stop time sees the change after acquiring and
     * drops instead of speaking after the stop. @Volatile
     * because stops arrive from mic/UI threads while speaks
     * run on the service scope.
     */
    @Volatile
    private var fgsSpeakEpoch: Long = 0L

    // ---- 1.4.17 Live mode state (service-owned) ----
    // The session owns ONLY the WebSocket; this service owns
    // the Live AudioRecord (capture) and AudioTrack (playback).
    // Every Live end path runs stopLiveInternal, whose finally
    // resumes the mic loop from the pause snapshot.
    @Volatile
    private var liveActive: Boolean = false
    private var liveSession: GeminiLiveSession? = null
    // 2.3.0: Live / Translate mode + target bhasha.
    @Volatile private var liveVoiceMode:
        com.jarvis.autonomous.voice.GeminiLivePolicy.Mode =
        com.jarvis.autonomous.voice.GeminiLivePolicy.Mode.LIVE
    @Volatile private var liveTargetLanguage: String = "en"
    private var liveSnapshot: AlwaysOnMicManager.LivePauseSnapshot? = null
    private var liveRecord: AudioRecord? = null
    @Volatile
    private var liveCaptureRunning: Boolean = false
    private var liveCaptureThread: Thread? = null
    private var liveTrack: AudioTrack? = null
    // 1.4.17: model-PCM queue. A LinkedBlockingQueue (NOT a
    // synchronized list + wait/notify): Kotlin's Any hides
    // wait/notify/notifyAll, so that shape does not compile —
    // the queue's poll timeout is the wake mechanism instead.
    private val livePlaybackQueue: java.util.concurrent.LinkedBlockingQueue<ByteArray> =
        java.util.concurrent.LinkedBlockingQueue()
    @Volatile
    private var livePlaybackRunning: Boolean = false
    private var livePlaybackThread: Thread? = null
    @Volatile
    private var liveModelSpeaking: Boolean = false
    private var liveCapRunnable: Runnable? = null
    // 9-minute wall-clock cap, measured from setupComplete.
    private val liveCapMs: Long = 9 * 60 * 1000L
    // Cooldown anchor: set ONLY on fallback ends (cap/error),
    // never on manual ends — a re-toggle within
    // GeminiBaat242.LIVE_COOLDOWN_MS (15s, P2 sach) of a
    // fallback is refused with the cooldown string.
    private var lastLiveFallbackMs: Long = 0L
    // 2.4.4 Lane B k1/P1/G2/P3: chal rahe session ki
    // pehchan — token (event guard), setup token
    // (duplicate setupComplete rok), start par bandhi
    // validated awaaz (achernar tick), aur session
    // settings se chala ya mic-tap se (STOP tick sach).
    // Band/abort par sab saaf; token 0 = koi session nahi.
    @Volatile private var liveSessionToken: Long = 0L
    private var liveSessionTokenAgla: Long = 0L
    @Volatile private var liveSetupToken: Long = 0L
    @Volatile private var liveSessionVoiceName: String? = null
    @Volatile private var liveSessionSettingsSe: Boolean = false
    // m4/P4: asal fallback speak chal raha hai ya nahi —
    // playbackState andaza nahi, speakWrapped ke andar
    // voiceManager.speakAndWait ke aas-paas ginti hai.
    private val fallbackSpeakChalRaha =
        java.util.concurrent.atomic.AtomicInteger(0)
    // 2.3.1 Live default: session-band != default-band.
    @Volatile private var liveStartGen: Long = 0L
    @Volatile private var lastLiveActivityMs: Long = 0L
    @Volatile private var liveFreeTierShown: Boolean = false
    private val liveToolJobs =
        java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    private val liveTranscriptBuf = mutableMapOf<Boolean, String>()
    // 2.3.5 shown=spoken: is turn me Live audio aaya ya nahi.
    @Volatile private var liveAudioBytesTurn: Long = 0L
    // 2.4.2 P0: key save par greeting pending — setupComplete
    // par Gemini salaam bolegi; refusal/stop par saaf.
    // 2.4.3 L1: har refusal/abort par saaf (jad fix).
    // Checker M3: pending Boolean nahi, generation token
    // hai — jis start-gen ke liye set hua wahi bandha.
    // Refusal/abort sirf apni generation saaf kare, taaki
    // STOP-ke-baad-turant-START par purana coroutine nayi
    // greeting na saaf kare. Faisla
    // GeminiBaat242.pendingGreetingGenAfter, ye helper
    // uska ek caller-funnel hai taaki koi return-path
    // purani greeting baad me achanak na bole.
    // -1 (PENDING_GREETING_NONE) = pending hai hi nahi.
    @Volatile private var pendingKeyGreetingGen: Long =
        GeminiBaat242.PENDING_GREETING_NONE

    // Checker M2: chal rahe async Live start ki generation
    // (-1 = koi start chal nahi raha). liveActive/session
    // abhi bane nahi hote is window me, isliye nayi key
    // restart aur double-start guard dono isi se pehchane
    // jate hain. Gen peeche reh gaya = purana start abort
    // hone wala hai, chal raha nahi (liveStartChalRaha).
    @Volatile private var liveStartInFlightGen: Long =
        GeminiBaat242.PENDING_GREETING_NONE

    private fun pendingGreetingEvent(
        event: GeminiBaat242.PendingGreetingEvent,
        eventGen: Long = liveStartGen,
    ) {
        pendingKeyGreetingGen = GeminiBaat242
            .pendingGreetingGenAfter(
                pendingKeyGreetingGen, eventGen, event)
    }
    // 2.4.2 P0: pehla Live audio frame signal ek hi baar.
    @Volatile private var liveAwaazSignalHua: Boolean = false

    private fun isLiveActive(): Boolean = liveActive

    /**
     * See & Ask (demand-audit top slice, D7): delete ONLY our own
     * camera cache file (cacheDir/seeask-photo-*.jpg, shared via
     * our FileProvider — created by MainActivity for the TakePicture
     * contract). A gallery Uri (any other authority/scheme) is
     * never touched: that file is not ours to delete, and the
     * engine only ever read it. The name comes from the Uri, so
     * separators are rejected defensively — the delete can never
     * escape cacheDir.
     */
    private fun deleteSeeAskCacheFile(uri: Uri) {
        if (uri.scheme != "content") return
        if (uri.authority != "${packageName}.fileprovider") return
        val name = uri.lastPathSegment ?: return
        if (name.contains("/") || name.contains("..")) return
        if (!name.startsWith("seeask-photo-") || !name.endsWith(".jpg")) return
        runCatching { java.io.File(cacheDir, name).delete() }
    }

    /**
     * 1.4.0 echo gate: EVERY speak goes through here so the
     * mic manager quarantines Jarvis's own voice (setSpeaking
     * true/false around playback), except the barge-in keywords
     * "ruk"/"bas" which still stop speech via the callback below.
     */
    private suspend fun speakWrapped(text: String, origin: String = "reply", priority: Boolean = false): Boolean {
        // Checker B-W1: boli shuru = kaam shuru, turant
        // lock (mutex queue me khadi boli bhi kaam hai).
        kaamShuruWake248()
        // 1.4.3 SPEAKING->HOME shield + decisive speak window:
        // EVERY speak logs SPK_START then SPK_END (unconditional
        // — no throttle, so a first-step repro is decidable).
        // A speak-TIME throw used to propagate and kill the app
        // right after the UI showed "speaking" (onCreate's
        // runCatching cannot catch it — it fires later, per
        // utterance). Now Java throws are recorded (tts/SPK_START,
        // exact class + message, never the spoken text) and
        // degrade to "not spoken" (chat fallback) instead of a
        // crash. What this CANNOT catch: a system battery-kill
        // — that leaves NO Java crash entry, which is itself the
        // diagnostic signal (SPK_START present + no SPK_END +
        // no crash entry = system kill during speak). Swara runs
        // in-process with bounded timeouts, so a hung speak
        // returns (SPK_END is always written) instead of hanging
        // the breaker detector.
        val startMs = System.currentTimeMillis()
        // WAVE-2 (§D-8): PREPARING from request time — the
        // indicator must NOT show "speaking" during the
        // SPK_START→first-audio gap. Swara first-audio /
        // streaming (or fallback onStart) upgrades this to
        // SPEAKING; the finally below clears it to IDLE on
        // every return path (done, failed, cancelled). Applies
        // to ALL origins through here, including greeting.
        JarvisStateRepository.setPlaybackState(
            com.jarvis.autonomous.data.PlaybackState.PREPARING
        )
        JarvisStateRepository.addDiagnostic(
            "tts", "SPK_START",
            "Speak started (origin=$origin, chars=${text.length})."
        )
        // 1.4.13 (F-E6): capture the stop epoch BEFORE waiting
        // — a stop during the wait must drop this speak.
        val epochAtEntry = fgsSpeakEpoch
        val ok = speakMutex.withLock {
            // 1.4.13 (F-L3): POST-mutex speak marker. SPK_START
            // above is pre-mutex and therefore misleading as a
            // speak duration (it includes queue waiting behind
            // a running speak); this marker fires only once the
            // mutex is actually held, so SPK_END total minus
            // this wait = real playback time, and
            // SWARA_CONNECT -> SWARA_FIRST_AUDIO stays readable
            // against it. No Swara-path change, markers only.
            JarvisStateRepository.addDiagnostic(
                "tts", "SPK_ACQUIRED",
                "Speak acquired the FGS mutex after " +
                    "${System.currentTimeMillis() - startMs}ms queue wait (origin=$origin)."
            )
            // WAVE-2 (§D-8): re-assert PREPARING on acquire —
            // a predecessor speak's finally may have cleared
            // the state to IDLE while this speak was queued.
            JarvisStateRepository.setPlaybackState(
                com.jarvis.autonomous.data.PlaybackState.PREPARING
            )
            // 1.4.13 (F-E6): stopped while waiting — drop
            // instead of speaking after the stop. SPK_END below
            // still logs (ok=false), so the drop is visible.
            if (fgsSpeakEpoch != epochAtEntry) {
                speakStopDroppedAtMs246 =
                    System.currentTimeMillis()
                speakStopLineId247 =
                    text.hashCode().toString()
                JarvisStateRepository.addDiagnostic(
                    "tts", "SPK_DROPPED",
                    "Speak dropped: stop arrived while waiting for the FGS speak mutex (origin=$origin)."
                )
                return@withLock false
            }
            // 1.4.11: Test Voice stage arming — POST-mutex, so
            // a test queued behind a running speak arms only
            // when its OWN speak actually starts. SPK_START is
            // pre-mutex and would arm too early, letting the
            // running speak's SPK_END terminalize the test
            // with the wrong outcome. Additive only: no speak
            // logic, threshold, or gate changes.
            if (origin == "test") TestVoiceStageTracker.onSpeakStarted()
            // 2.4.2 P0 kram sach: Live chal raha ho to chat
            // ki baat bhi Gemini bole (sendText), purani
            // fallback awaaz skip — shown=spoken transcript
            // se. Gate allowlist hai (liveSpeakOrigin:
            // sirf reply/speak_text) — suraksha/status
            // linein fallback awaaz se, Live prompt me
            // nahi. Send fail ho
            // to wajah chat me + neeche fallback awaaz —
            // chup kabhi nahi.
            val liveSess = liveSession
            if (liveActive && liveSess != null &&
                GeminiBaat242.liveSpeakOrigin(origin)
            ) {
                val sent = runCatching {
                    liveSess.sendText(
                        GeminiBaat242.liveSpeakPrompt(text))
                }.getOrDefault(false)
                if (GeminiBaat242.speakPath(
                        liveActive = true, liveSendOk = sent,
                    ) == GeminiBaat242.SpeakPath.GEMINI_LIVE
                ) {
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_SPEAK",
                        "Chat baat Gemini Live ko bheji " +
                            "(origin=$origin, chars=${text.length})."
                    )
                    JarvisStateRepository.setPlaybackState(
                        com.jarvis.autonomous.data
                            .PlaybackState.IDLE
                    )
                    return@withLock true
                }
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    GeminiBaat242.fallbackWajahLine(
                        GeminiBaat242.FallbackWajah
                            .LIVE_SEND_FAIL)
                )
            }
            if (::micManager.isInitialized) {
                micManager.setSpeaking(true, text)
                // m4/P4: asal fallback bolna yahi hai —
                // STOP_TASK bol-roka isi ginti par sach.
                fallbackSpeakChalRaha.incrementAndGet()
                try {
                    val bola246 = runCatching { voiceManager.speakAndWait(text, priority) }.getOrElse { t ->
                        JarvisStateRepository.addDiagnostic(
                            "tts", "SPK_START",
                            "Speak failed at start: ${t.javaClass.simpleName}: ${t.message ?: ""}"
                        )
                        false
                    }
                    // 2.4.6 checker: playback/drain ke beech STOP
                    // aaya aur awaaz nahi gayi to marker — retry
                    // STOP ke baad purani line na bole.
                    if (!bola246 &&
                        fgsSpeakEpoch != epochAtEntry) {
                        speakStopDroppedAtMs246 =
                            System.currentTimeMillis()
                        speakStopLineId247 =
                            text.hashCode().toString()
                    }
                    bola246
                } finally {
                    fallbackSpeakChalRaha.decrementAndGet()
                    micManager.setSpeaking(false)
                    // WAVE-2 (§D-8): cleared in speakWrapped's
                    // finally — runs before the mutex releases,
                    // so a queued successor cannot interleave
                    // between playback end and this clear.
                    JarvisStateRepository.setPlaybackState(
                        com.jarvis.autonomous.data.PlaybackState.IDLE
                    )
                }
            } else {
                fallbackSpeakChalRaha.incrementAndGet()
                val result = try {
                    val bola246 = runCatching { voiceManager.speakAndWait(text, priority) }.getOrElse { t ->
                        JarvisStateRepository.addDiagnostic(
                            "tts", "SPK_START",
                            "Speak failed at start: ${t.javaClass.simpleName}: ${t.message ?: ""}"
                        )
                        false
                    }
                    if (!bola246 &&
                        fgsSpeakEpoch != epochAtEntry) {
                        speakStopDroppedAtMs246 =
                            System.currentTimeMillis()
                        speakStopLineId247 =
                            text.hashCode().toString()
                    }
                    bola246
                } finally {
                    fallbackSpeakChalRaha.decrementAndGet()
                }
                // WAVE-2 (§D-8): same in-mutex clear as the
                // mic branch's finally (no mic manager here).
                JarvisStateRepository.setPlaybackState(
                    com.jarvis.autonomous.data.PlaybackState.IDLE
                )
                result
            }
        }
        JarvisStateRepository.addDiagnostic(
            "tts", "SPK_END",
            // 2.0.2: cause rides the line — ok=false ms=654 alone
            // was undecidable in the phone report.
            "Speak finished: ok=$ok, ms=${System.currentTimeMillis() - startMs}, " +
                "swaraFailure=${com.jarvis.autonomous.voice.AwaazTap240.fallbackFailure()}, " +
                "fallbackStage=${com.jarvis.autonomous.voice.SystemTtsFallbackSpeaker.lastFailureStage}, " +
                "fallbackStarted=${com.jarvis.autonomous.voice.SystemTtsFallbackSpeaker.lastUtteranceStarted}."
        )
        // WAVE-2 (§D-8): cleared-on-return — marker/done/
        // cancel all land here (SPK_END is unconditional), so
        // the indicator can never stay stuck on SPEAKING or
        // PREPARING after a speak returns. A queued successor
        // re-asserts PREPARING at its own SPK_ACQUIRED.
        JarvisStateRepository.setPlaybackState(
            com.jarvis.autonomous.data.PlaybackState.IDLE
        )
        return ok
    }

    /**
     * 1.4.23-PRO: code-based mic-error speech. The manager passes
     * the real SpeechRecognizer error code (see
     * AlwaysOnMicListener.onMicError); the mapping reads the code
     * first and falls back to the reason string when no code
     * applies (-1). No key branch exists any more (no Deepgram
     * key in the app).
     */
    private fun micErrorSpeech(reason: String, recognizerErrorCode: Int = -1): String {
        val lower = reason.lowercase()
        return when (recognizerErrorCode) {
            SpeechRecognizer.ERROR_NETWORK,
            SpeechRecognizer.ERROR_SERVER,
            SpeechRecognizer.ERROR_SERVER_DISCONNECTED ->
                "Mic band ho gaya — internet ya server se jawab nahi mila. " +
                    "Network aate hi mic dobara connect hoga, ya Retry dabao."
            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                "Mic band ho gaya — microphone permission nahi mili. " +
                    "Permissions tab se mic permission do, phir Retry dabao."
            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                "Mic band ho gaya — system mic is phone par Hindi ya English nahi samajhta. " +
                    "Retry dabao."
            SpeechRecognizer.ERROR_AUDIO,
            SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                "Mic band ho gaya — mic busy ya audio nahi mila. Retry dabao."
            else -> when {
                lower.contains("network") || lower.contains("unable to resolve") ||
                    lower.contains("internet") || lower.contains("no network") ->
                    "Mic band ho gaya — internet nahi mil raha. " +
                        "Network aate hi mic dobara connect hoga, ya Retry dabao."
                lower.contains("permission") || lower.contains("record_audio") ||
                    lower.contains("not granted") ->
                    "Mic band ho gaya — microphone permission nahi mili. " +
                        "Permissions tab se mic permission do, phir Retry dabao."
                else -> "Mic band ho gaya — ${reason.take(120)} Retry dabao."
            }
        }
    }

    /**
     * A-H8: cancel a pending mid-task voice reply (complete with
     * null) so a stale reply never swallows the next command.
     */
    private fun cancelPendingVoiceReply() {
        val pending = pendingVoiceReply
        pendingVoiceReply = null
        if (pending != null && !pending.isCompleted) {
            pending.complete(null)
        }
    }

    /** A-M8: persisted mic-loop flag (same prefs file, own key). */
    private fun isMicLoopPersisted(): Boolean {
        return getSharedPreferences("jarvis_agent_prefs", Context.MODE_PRIVATE)
            .getBoolean(KEY_MIC_LOOP_PERSISTED, false)
    }

    private fun setMicLoopPersisted(value: Boolean) {
        getSharedPreferences("jarvis_agent_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_MIC_LOOP_PERSISTED, value).apply()
    }

    // 1.4.23-PRO step 2c: the VAD monitor is fully removed —
    // the VAD engine dep, the model asset, the workflow VAD
    // steps/gate and the manager's VAD enable function are all
    // gone. The recognizer turn timer is the only live path.

    /**
     * Mid-task voice replies (1.4.0): while the always-on mic
     * loop owns the mic, the NEXT completed turn IS the reply —
     * no second recognizer is started (two recognizers would
     * fight over the mic and reintroduce the pause bug). When
     * the mic loop is not running, the old single-shot listen
     * is the fallback.
     */
    private suspend fun awaitMicReply(): String? {
        // 1.65.0 (§3.10): a notification tap that landed just
        // before this wait started answers it directly.
        pendingConfirmAnswer?.let { answer ->
            if (System.currentTimeMillis() - pendingConfirmAnswerAtMs <= 5_000L) {
                pendingConfirmAnswer = null
                pendingConfirmAnswerAtMs = 0L
                return answer
            }
            pendingConfirmAnswer = null
            pendingConfirmAnswerAtMs = 0L
        }
        if (::micManager.isInitialized && micManager.isEnabled()) {
            val deferred = CompletableDeferred<String?>()
            pendingVoiceReply = deferred
            try {
                return withTimeoutOrNull(30_000L) { deferred.await() }
            } finally {
                if (pendingVoiceReply === deferred) pendingVoiceReply = null
            }
        }
        // 1.4.23-PRO: loop OFF — the system-mic one-shot path.
        // VoiceManager.listenForSingleReply runs the manager's
        // SpeechRecognizer one-shot session (hi-IN); speaking
        // stays Swara either way.
        return voiceManager.listenForSingleReply()
    }

    override fun onCreate() {
        super.onCreate()
        // 2.0.5: Brain SDK init — service pehle chale tab bhi Brain taiyaar.
        JarvisBrain.init(this)
        // F24 (1.30.0): the Jarvis Store load is OFF the main thread
        // now — the old code loaded it synchronously here
        // (first-launch-after-upgrade ANR risk on a large history).
        // The load runs on a background thread below; service init
        // that depends on it (the engine picks its pattern storage
        // from isMigrated()) is deferred to finishServiceInit(),
        // posted back to the main thread so every Android object is
        // still constructed on the main thread, just later. The
        // foreground promotion + wake lock below run FIRST (the FGS
        // start timeout), so the service is foregrounded before the
        // load finishes. onStartCommand drops commands until the
        // engine exists (see the guard there).
        // G10 (1.30.0): wire the rolling-summary hook early — chat
        // can be added before init finishes, and the hook is what
        // summarises turns that fall off the 80-turn cap
        // (MemoryIndex + ChatSummary.summarize, ON-DEVICE only).
        JarvisStateRepository.chatTrimHook = { dropped ->
            serviceScope.launch(Dispatchers.IO) {
                runCatching {
                    // 1.35.0 (§2.2): dropped turns go to the archive
                    // verbatim FIRST (bounded 500 / ~1 MB, oldest-first
                    // prune) — this is what makes "pura chat" honest
                    // — then the existing summary/index step runs as
                    // today. The archive is read-only history, never
                    // re-injected into the live 80.
                    runCatching {
                        JarvisPreferences(this@JarvisForegroundService).appendChatArchive(
                            dropped.map {
                                ExportTurn(it.sender, it.message, it.tsMs, it.sectionId)
                            }
                        )
                    }
                    val index = MemoryIndex(this@JarvisForegroundService)
                    var indexed = 0
                    for ((i, entry) in dropped.withIndex()) {
                        val summary = ChatSummary.summarize(entry.message, "")
                        if (summary.isNotBlank()) {
                            index.indexTurn("chat-${entry.id}-$i", summary, entry.sectionId)
                            indexed++
                        }
                    }
                    if (indexed > 0) {
                        JarvisStateRepository.addDiagnostic(
                            "memory", "CHAT_TRIM_SUMMARISED",
                            "purane $indexed chat turns ka summary on-device save hua"
                        )
                    }
                }
            }
        }
        // 1.4.2: a startup crash used to die silently (no record of
        // WHICH init step failed — the likely "home redirect" cause).
        // Record the failure to the persisted diagnostics file first,
        // then rethrow so crash behaviour itself is unchanged.
        try {
        prefs = JarvisPreferences(this)
        // 2.1.3 G5/G6: prefs se runtime mode load (restart ke baad bhi wahi).
        runCatching {
            com.jarvis.autonomous.agent.SessionModes213.speedMode =
                com.jarvis.autonomous.agent.Skydive213Policy.SpeedMode.valueOf(prefs.speedMode213)
            com.jarvis.autonomous.agent.SessionModes213.noStore = prefs.noStoreSession
        }
        // 1.4.23-PRO fix (G8 MINOR): one-time wipe of the stored Deepgram key
        // left over from 1.4.22 — Deepgram is fully removed, so the stale
        // entry must not survive on disk on upgrade. Runs once, guarded by
        // the wipe flag. Key name is built at runtime via format() because
        // kotlinc/R8 folds constant concatenation, so no full key literal
        // lands in dex.
        val wipePrefs = getSharedPreferences("jarvis_agent_prefs", Context.MODE_PRIVATE)
        if (!wipePrefs.getBoolean("deepgram_key_wiped_1_4_23", false)) {
            wipePrefs.edit().remove("%s%s".format("deepgram_", "api_key"))
                .putBoolean("deepgram_key_wiped_1_4_23", true).apply()
        }
        createNotificationChannel()
        // 1.83.0 (vc148): context-trigger events (screen/power/Wi-Fi/BT/battery) — event-based, no polling.
        runCatching { com.jarvis.autonomous.data.ContextTriggerEngine.registerRuntimeReceiver(this) }
        // 1.4.9 (Step 1g): NEVER the raw 2-arg startForeground
        // here — it applies all manifest types
        // (microphone|specialUse) and crashes on SDK 34+ when
        // RECORD_AUDIO is absent (phone crash 23:13:31).
        startForegroundSafe(buildNotification("JARVIS Active — Listening in background"))

        // 2.4.8: onCreate bina-shart acquire HATA — us samay
        // engine/mic bane hi nahi, signal hamesha "kaam nahi"
        // hota. Asal acquire refreshWakeLock248 se kaam par.

        JarvisEventLog.init(this)
        // F24 (1.30.0): Store load on a background thread (see the
        // header comment). The F1 chat restore runs here too — it
        // reads getSavedChatHistory(), which depends on
        // isMigrated(), so it must run AFTER the load, not
        // concurrently with it as before. finishServiceInit() is
        // posted to the main thread after the load completes.
        Thread {
            val storeLoadStartMs = System.currentTimeMillis()
            JarvisStore.load(this)
            runCatching {
                JarvisStateRepository.addDiagnostic(
                    "store", "STORE_LOAD_MS",
                    "ms=${System.currentTimeMillis() - storeLoadStartMs}"
                )
            }
            runCatching {
                val prefs = JarvisPreferences(this)
                val saved = prefs.getSavedChatHistory()
                JarvisStateRepository.restoreChatHistory(saved)
                // 1.35.0: sections + detector seeding, right after the
                // history restore (same background thread).
                JarvisStateRepository.restoreChatSections(prefs.getChatSections())
            }
            Handler(Looper.getMainLooper()).post { finishServiceInit() }
        }.start()
        } catch (e: Exception) {
            handleServiceCreateFailure(e)
        }
    }

    /**
     * 1.22.0 (shared by onCreate + finishServiceInit): a
     * foreground-service type error must NOT bounce the launch
     * loop — the service survives without foreground state and the
     * mic restore retries on the next open. Every other exception
     * keeps the 1.4.2 behaviour (record + rethrow).
     */
    private fun handleServiceCreateFailure(e: Exception) {
            // 1.22.0: a foreground-service type error must NOT bounce
            // the launch loop. The 2026-11-25 report shows the app
            // crashing 4 times in 9 seconds because onCreate rethrew
            // this exact error on every START_STICKY restart. Record
            // it as FGS_START_FAILED (naming this service) and return
            // normally — the service survives without foreground state
            // and the mic restore retries on the next open. It is
            // deliberately NOT written to the crash file: it is a
            // survived failure, not a crash, so the next launch must
            // not read it as a previous-session bounce. Every other
            // exception keeps the 1.4.2 behaviour (record + rethrow).
            if (isForegroundServiceTypeError(e)) {
                JarvisStateRepository.addDiagnostic(
                    "nav", "FGS_START_FAILED",
                    "JarvisForegroundService onCreate: foreground start failed " +
                        "(${e.javaClass.simpleName}: ${e.message ?: ""}) — " +
                        "continuing without foreground state."
                )
                // 1.28.5 (NS-6): same once-per-day surfacing as the
                // startForegroundSafe path (deduped by kind + day).
                ChainFailureSurfacer.surface(
                    this,
                    ChainFailureSurfacer.KIND_FGS_START_FAILED,
                    "Jarvis foreground start fail",
                    "Jarvis foreground me start nahi ho pa raha — battery exemption allow karo " +
                        "(Settings → Battery → Jarvis → Unrestricted), warna mic aur notification band ho jayenge."
                )
            } else {
                runCatching {
                    com.jarvis.autonomous.data.JarvisDiagnosticsFile.appendCrash("main", e)
                }
                JarvisStateRepository.addDiagnostic(
                    "nav", "STARTUP_CRASH",
                    "Foreground service onCreate failed: ${e.javaClass.simpleName}: ${e.message ?: ""}"
                )
                throw e
            }
    }

    /**
     * F24 (1.30.0): the Store-dependent half of onCreate — runs on
     * the main thread AFTER the background Store load completes
     * (posted from the load thread). Everything the engine, voice
     * and mic managers need from the Store is ready here.
     */
    private fun finishServiceInit() {
        try {
        // 2.3.5 shown=spoken hook: signin sach line boli jaye.
        com.jarvis.autonomous.agent.BrainSigninGate.onSpeakLine =
            { line ->
                serviceScope.launch {
                    runCatching { speakWrapped(line, "signin-gate") }
                }
            }
        agentEngine = JarvisAgentEngine(
            context = this,
            prefs = prefs,
            onSpeakAndAwait = { text, origin -> speakWrapped(text, origin) },
            // 1.36.18 (S-C): the TTS priority lane — the engine's
            // early ack + per-step replies speak here (bypasses
            // the queue capacity, 30 s acquisition timeout).
            onSpeakPriority = { text, origin -> speakWrapped(text, origin, priority = true) },
            // 1.36.18 (S-B): one warm Swara socket per turn —
            // pre-connected while the LLM streams, so the first
            // speak skips the connect wait. Fire-and-forget on
            // IO (warmUp blocks up to 10 s on the connect wait).
            onWarmTts = {
                serviceScope.launch(Dispatchers.IO) {
                    runCatching { voiceManager.warmUp() }
                }
            },
            onRequestUserVoiceReply = { awaitMicReply() },
            // 1.4.5 (item 5): voice "stop" commands actually stop
            // speech now (the engine branch previously only
            // cancelled the task — speech kept playing).
            onStopSpeaking = { voiceManager.stopSpeaking("voice stop command") },
            onShowBrowserPage = { url -> JarvisBrowserHost.current?.showLoadedPage(url) },
            // B-M3: engine background-browse guard reads live tab
            // visibility via the shared browser host (null-safe:
            // false when the Activity/host does not exist yet).
            isBrowserTabVisible = { JarvisBrowserHost.current?.isBrowserTabVisible == true }
        )

        // 2b-2: control-plane WS client — created after the engine
        // (it needs the engine for EXECUTE_STEP), started at once.
        // start() is a no-op display-wise when not paired (status
        // NOT_PAIRED); the socket opens only for paired devices.
        hubWsClient = HubWsClient(this, agentEngine, prefs).also {
            HubWsClient.setInstance(it)
            it.start()
        }

        // 1.36.16 (Audit 1 D4 / Audit 3 S3-6): start the proactive
        // stall check — every 60 s from now on.
        wakeLockHandler.postDelayed(stallCheckRunnable, STALL_CHECK_INTERVAL_MS)
        // Checker B-W1: yahan refresh "ant" nahi tha (mic/
        // voice init se pehle, signal hamesha false) —
        // asal ant wala refresh finishServiceInit ke
        // aakhir me hai, mic init ke baad.

        // 1.68.0 (§7.3): MicArbiter — created BEFORE VoiceManager
        // (its lambdas reference the arbiter; they run later, so
        // the construction order is safe — same pattern as the
        // isMicLoopEnabled gate below). The control is the FGS's
        // hardware side of the handover: LOOP stops/restores
        // through the manager; CHAT_HOLD/ONE_SHOT cancel the
        // one-shot; GEMINI_LIVE stops through the Live session;
        // LIVE_CAPTURE and CALL can never be stopped from here
        // (they live in another service / the call companion).
        micArbiter = MicArbiter(object : MicControl {
            override fun stopOwner(owner: MicOwner): Boolean {
                return when (owner) {
                    MicOwner.LOOP -> {
                        if (!::micManager.isInitialized) return false
                        micManager.stop()
                        JarvisStateRepository.setMicLoopEnabled(false)
                        refreshForegroundTypes()
                        true
                    }
                    MicOwner.CHAT_HOLD, MicOwner.ONE_SHOT -> {
                        if (!::micManager.isInitialized) return false
                        micManager.cancelListenOnce()
                        JarvisStateRepository.setHoldPartial("")
                        refreshForegroundTypes()
                        true
                    }
                    MicOwner.GEMINI_LIVE -> {
                        stopLiveInternal(
                            GeminiLiveSession.EndKind.MANUAL, fallback = false
                        )
                        true
                    }
                    MicOwner.LIVE_CAPTURE, MicOwner.CALL -> false
                }
            }

            override fun restoreOwner(owner: MicOwner): Boolean {
                if (owner != MicOwner.LOOP) return false
                if (!::micManager.isInitialized) return false
                // RC-C: wake stops synchronously before the loop
                // starts, so two recognizers never fight over the
                // mic; a dead-while-enabled loop is stopped first.
                voiceManager.stopListeningNow()
                if (micManager.isEnabled() && !micManager.isLoopHealthy()) {
                    micManager.stop()
                }
                val ok = micManager.start()
                if (ok) {
                    JarvisStateRepository.setMicLoopEnabled(true)
                    refreshForegroundTypes()
                }
                return ok
            }
        }) { _, code, detail ->
            JarvisStateRepository.addDiagnostic("mic", code, detail)
        }
        MicArbiterHolder.arbiter = micArbiter

        voiceManager = VoiceManager(
            context = this,
            prefs = prefs,
            onWakeCommandDetected = { spokenCommand ->
                // 1.4.18: wake-trigger match is fresh user
                // direction — the next turn is never media-gated.
                if (::micManager.isInitialized) micManager.markUserDirectedTurn()
                kaamShuruWake248()
                agentEngine.handleUserCommand(spokenCommand)
            },
            // A-H3 single-owner gate: the wake-word recognizer
            // checks the mic loop before every start. The lambda
            // is evaluated at start time (micManager is created
            // below), so the construction order here is safe.
            isMicLoopEnabled = {
                if (::micManager.isInitialized) micManager.isEnabled() else false
            },
            // 1.4.23-PRO: system-mic sessions, wired to the
            // manager (service constructs VoiceManager before
            // micManager, but these lambdas run later, so the
            // construction order is safe — same pattern as the
            // isMicLoopEnabled gate above).
            // 1.4.10 (Step 5): every mic transition refreshes
            // the FGS type set (level-triggered: the final state
            // is always recomputed, so a transient ordering —
            // e.g. refresh before an async wake start lands —
            // self-corrects on the next transition).
            startWakeSession = { cb ->
                if (::micManager.isInitialized) {
                    micManager.startWakeListening(cb)
                    refreshForegroundTypes()
                }
            },
            stopWakeSession = {
                if (::micManager.isInitialized) {
                    micManager.stopWakeListening()
                    refreshForegroundTypes()
                }
            },
            listenOnceSession = { cb ->
                if (::micManager.isInitialized) {
                    // 1.68.0 (§7.3): the engine's single-reply listen
                    // is an arbiter owner (ONE_SHOT). The A-H3 gate
                    // still applies upstream (VoiceManager returns
                    // null while the loop is enabled), so this only
                    // runs with the loop off; the release restores
                    // whatever was on before (usually nothing).
                    if (micArbiter.acquire(MicOwner.ONE_SHOT)) {
                        micManager.listenOnceAsync(12_000L) { text ->
                            micArbiter.release(MicOwner.ONE_SHOT)
                            cb(text)
                        }
                    } else {
                        JarvisStateRepository.addChatMessage(
                            "Jarvis",
                            "Mic abhi ${micArbiter.currentOwner()} ke paas hai, isliye sun nahi paya — thodi der me dobara bolo."
                        )
                        cb(null)
                    }
                    refreshForegroundTypes()
                } else {
                    cb(null)
                }
            },
            cancelListenOnceSession = {
                if (::micManager.isInitialized) {
                    micManager.cancelListenOnce()
                    micArbiter.release(MicOwner.ONE_SHOT)
                    refreshForegroundTypes()
                }
            },
            // 1.4.13 (F-E6): every VM stop bumps the FGS epoch
            // so FGS-mutex waiters drop (see speakWrapped).
            onStop = { fgsSpeakEpoch++ }
        )

        // 1.4.0 always-on mic (service-owned, never Activity-owned):
        // started by the user's mic tap (ACTION_START_LISTENING),
        // then stays on across tasks AND app backgrounding while
        // this service lives. The ONLY off switches are the user's
        // "mic band karo" transcript (handled inside the manager,
        // never forwarded to the engine) and service destruction.
        // A task stop never stops the mic. The mic is NOT
        // auto-started here: listening starts on user action.
        micManager = AlwaysOnMicManager(this, object : AlwaysOnMicListener {
            override fun onTurnComplete(text: String) {
                JarvisStateRepository.setLoopPartial("")
                val pending = pendingVoiceReply
                if (pending != null && !pending.isCompleted) {
                    pending.complete(text)
                    return
                }
                kaamShuruWake248()
                agentEngine.handleUserCommand(text)
            }

            override fun onTurnIncomplete(text: String, reason: String) {
                // 1.4.18: filler speak REMOVED — incomplete turns
                // continue SILENTLY with the existing listening
                // indicator only (overlay pill / header mic line /
                // persona ring; no new widget, no agentState churn).
                // continueAfterIncompletePrompt() is MANDATORY and
                // stays: without it the incompleteEmitted &&
                // !promptSent branch stalls to the 5 s long-silence
                // path instead of the proper continuation window.
                micManager.continueAfterIncompletePrompt()
                // 1.43.0 (F-2): run the read-only prefix early while
                // the user is still speaking (snapshot + one
                // decideNextStep). Skipped while a voice reply is
                // awaited — the partial is an answer to a question,
                // not a new command — and inside the engine while a
                // task is already running.
                val pending = pendingVoiceReply
                if (pending == null || pending.isCompleted) {
                    runCatching { agentEngine.prefetchPartialTurn(text) }
                }
            }

            override fun onMicStoppedByUser() {
                micArbiter.abandon(MicOwner.LOOP)
                JarvisStateRepository.addLog("Mic stopped by user (mic band karo) — task untouched.")
                // 1.43.0 (F-2): a mic stop cancels any pending prefetch.
                runCatching { agentEngine.cancelPartialPrefetch() }
                // 1.4.2: a user stop clears any fatal banner too.
                JarvisStateRepository.setMicFatal(null)
                JarvisStateRepository.setMicLoopEnabled(false)
                JarvisStateRepository.setMicListening(false)
                // A-H8: a pending reply dies with the mic; A-M8:
                // an explicit user stop clears the persisted flag
                // (service recreation must NOT revive a stopped mic).
                cancelPendingVoiceReply()
                setMicLoopPersisted(false)
                if (prefs.wakeWordEnabled) {
                    voiceManager.startWakeWordListening()
                }
                // 1.4.10 (Step 5): user stop — re-apply the type
                // set (downgrade unless wake restarted above;
                // level-triggered, so ordering self-corrects).
                refreshForegroundTypes()
            }

            override fun onPartialTranscript(text: String) {
                // 1.76.0 (vc141 point 5): loop partials live in
                // the Command chat bubble, transcript visible
                // before action. Still no engine action here.
                JarvisStateRepository.setLoopPartial(text)
            }

            override fun onListeningStateChanged(listening: Boolean) {
                // HUD mic dot only — plus the 1.4.2 diagnostics
                // mirror so the bug report can state live state.
                JarvisStateRepository.setMicListening(listening)
            }

            override fun onSttPathChanged(path: String, reason: String) {
                // 1.4.23-PRO: system-mic path line (no Deepgram
                // branch exists any more).
                JarvisStateRepository.setSttPath(path, reason)
                // 1.33.2 (J4): the mic status line NEVER reaches
                // chat — it is a system status line, not a Jarvis
                // reply, and it appeared mid-conversation as if
                // Jarvis had answered. The policy helper returns
                // null (the null IS the policy); the PATH_SYSTEM
                // diagnostic above still records the state.
                TalkerReplyPolicy.micStatusChatLine(path, reason)?.let { line ->
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                }
            }

            override fun onMicReconnecting(reason: String) {
                // 1.4.5 (item 4): the loop stays ENABLED while
                // reconnecting (banner, not a stop) — so the
                // repository loop flag stays true; only the
                // reconnecting reason is published for the banner.
                JarvisStateRepository.setMicReconnecting(reason)
                JarvisStateRepository.addLog("Mic reconnecting: $reason")
            }

            override fun onMicRecovered() {
                // 1.4.5 (item 4): recovery chat line on the FIRST
                // reconnect only (the manager fires this once per
                // reconnect episode, not per attempt — no spam).
                JarvisStateRepository.setMicReconnecting(null)
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    "System mic se phir sun raha hoon."
                )
            }

            override fun onMicError(reason: String, recognizerErrorCode: Int) {
                micArbiter.abandon(MicOwner.LOOP)
                // 1.36.12 (E2): code 9 = RECORD_AUDIO revoked — and
                // the user may have turned the mic off HIMSELF (his
                // word, 2026-12-08 19:13 IST). A user-disabled mic
                // is NOT an error to fix and must never be nagged:
                // go QUIET — log + diagnostic only, mic loop off,
                // NO spoken line, NO MicFatalState banner. The
                // in-app Permissions screen stays the ONLY re-grant
                // surface, user-initiated, never pushed. A SYSTEM
                // revoke without user action is indistinguishable
                // in the permission state, so no guidance is added
                // for either. Other codes keep the existing path.
                JarvisStateRepository.addLog("Mic error: $reason")
                JarvisStateRepository.addDiagnostic("mic", "MIC_ERROR", "$reason (code=$recognizerErrorCode)")
                if (recognizerErrorCode == 9) {
                    JarvisStateRepository.setMicLoopEnabled(false)
                    JarvisStateRepository.setMicListening(false)
                    refreshForegroundTypes()
                    return
                }
                // 1.4.23-PRO: onMicError means PERMANENT only
                // (permission revoked / recognition unavailable /
                // language unsupported) — transient recognizer
                // failures go through onMicReconnecting instead and
                // never reach this banner. Visible on three
                // channels: (1) diagnostics entry, (2) a
                // command-tab banner with Retry, (3) a spoken
                // reason. The code is the real SpeechRecognizer
                // error code (-1 when none applies); the banner
                // hides the code line when < 0.
                val spoken = micErrorSpeech(reason, recognizerErrorCode)
                JarvisStateRepository.setMicFatal(
                    com.jarvis.autonomous.data.MicFatalState(spoken, recognizerErrorCode)
                )
                JarvisStateRepository.setMicLoopEnabled(false)
                JarvisStateRepository.setMicListening(false)
                // 1.4.10 (Step 5): permanent mic error — the loop
                // is dead; downgrade unless wake/one-shot is live.
                refreshForegroundTypes()
                serviceScope.launch {
                    runCatching { speakWrapped(spoken, "mic-error") }
                }
            }
        })
        // Checker B-W1: mic init ke turant baad wake
        // faisla (mic signal ab asal padha ja sakta hai).
        refreshWakeLock248()
        micManager.setStopSpeakingCallback { voiceManager.stopSpeaking("barge-in keyword") }
        // 1.4.18 (SCREEN/MEDIA GATING): directed-path bypasses,
        // evaluated live at transcript arrival — a pending
        // mid-task voice reply, or a running engine task.
        micManager.mediaGateBypass = {
            pendingVoiceReply != null || agentEngine.isTaskRunning()
        }
        // WAVE-2 (§A): recognizer session restarts after a
        // reconnect have no service call site to refresh from —
        // so the manager fires this callback when a session
        // opens after a reconnect and the service re-qualifies
        // here. Covers the last refresh gap alongside the
        // existing mic-start refreshes.
        micManager.onMicResumed = { refreshForegroundTypes() }

        floatingOverlay = FloatingJarvisOverlay(
            context = this,
            // 1.38.0: the circle tap no longer toggles the mic —
            // it EXPANDS the HUD to the square (user spec). The mic
            // ON/OFF toggle lives in the square panel and still
            // calls onMicTap below (same intent path as the
            // Command-tab mic button; loop OFF -> start, loop ON +
            // live -> stop Live and resume the loop, loop ON
            // otherwise -> stop). The old 1.4.8 "pill orb = mic
            // toggle" comment is superseded by this.
            onMicTap = {
                // 1.4.17: pill tap during Live = stop Live +
                // resume loop (new FIRST branch — the loop
                // below would otherwise mic-off entirely).
                if (isLiveActive()) {
                    stopLiveInternal(
                        GeminiLiveSession.EndKind.MANUAL, fallback = false
                    )
                } else if (!JarvisStateRepository.micLoopEnabled.value) {
                    startService(
                        Intent(this, JarvisForegroundService::class.java).apply {
                            action = ACTION_START_LISTENING
                        }
                    )
                } else {
                    startService(
                        Intent(this, JarvisForegroundService::class.java).apply {
                            action = ACTION_STOP_LISTENING
                        }
                    )
                }
            },
            // 1.4.5 (item 5): HUD stop actually stops SPEECH too —
            // the old path only cancelled the task, so speech kept
            // playing after the user hit stop.
            onStopTap = {
                // 2.4.5: hadWork SAB rokne se PEHLE pakdo —
                // purana kram liveToolJobs cancel ke BAAD
                // ginata tha aur engine live-tool/fallback-
                // bolna ginata hi nahi, to sirf wahi chal
                // raha ho to "rok diya" line gayab (jhootha
                // hadWork=false).
                val hadWork = Stop245.hadWork245(
                    engineWork = agentEngine.hasWorkToStop(),
                    liveToolActive =
                        liveToolJobs.values.any { it.isActive },
                    fallbackBolRaha =
                        fallbackSpeakChalRaha.get() > 0)
                voiceManager.stopSpeaking("HUD stop")
                // 2.3.5: HUD STOP Live ke chalte tool job bhi
                // asal cancel kare (sirf task nahi).
                liveToolJobs.values.forEach { it.cancel() }
                liveToolJobs.clear()
                // 1.36.12 (C1): a plain (non-Executor) task stops in
                // silence — the user hears no confirmation. Capture
                // hasWorkToStop BEFORE the cancel: when work was
                // stopped but no Executor command ran (so the bus
                // speaks no CANCELLED line), speak "rok diya".
                val hadExecutor = agentEngine.cancelActiveTask("Stopped from Floating HUD.")
                if (hadWork && !hadExecutor) {
                    // 2.1.3 G3 stop summary + takeover-resume ask.
                    val modes = com.jarvis.autonomous.agent.SessionModes213
                    val summary = com.jarvis.autonomous.agent.Skydive213Policy.stopSummary(
                        modes.lastDoneSteps, modes.parkedGoal)
                    val line = if (modes.parkedGoal.isNotBlank())
                        summary + " " + com.jarvis.autonomous.agent.Skydive213Policy.takeoverAsk(modes.parkedGoal)
                    else summary
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    serviceScope.launch {
                        runCatching { speakWrapped(line, "stop-confirm") }
                    }
                }
            },
            // R3.3: overlay panel callbacks. Text → the SAME
            // text-command path as the Command-tab input (Live
            // rejects it there). Speak → the plain speak path.
            // Add doc/image/link → MainActivity on the Trained tab
            // (the pickers run there, not in the overlay).
            onTextSend = { text ->
                startService(
                    Intent(this, JarvisForegroundService::class.java).apply {
                        action = ACTION_TEXT_COMMAND
                        putExtra(EXTRA_COMMAND_TEXT, text)
                    }
                )
            },
            onSpeakText = { text ->
                startService(
                    Intent(this, JarvisForegroundService::class.java).apply {
                        action = ACTION_SPEAK_TEXT
                        putExtra(EXTRA_SPEAK_TEXT, text)
                    }
                )
            },
            onAddDoc = { openTrainedTab("add_doc") },
            onAddImage = { openTrainedTab("add_image") },
            onAddLink = { openTrainedTab("add_link") },
            // 1.38.0: HUD permission answer / hide / stored-doc /
            // transparency. A BROWSER_OPEN answer reuses the
            // existing browser-approval intent path (with the
            // allow-all-time extra); an ANDROID answer goes through
            // the new HUD-permission action below. Hiding persists
            // the HUD off — the user brings it back from Settings
            // or the notification's "HUD dikhao" action.
            onPermissionAnswer = { request, answer ->
                when (request.kind) {
                    HudPermissionKind.BROWSER_OPEN -> {
                        startService(
                            Intent(this, JarvisForegroundService::class.java).apply {
                                action = ACTION_ANSWER_BROWSER_APPROVAL
                                putExtra(EXTRA_APPROVAL_GRANTED, answer != HudPermissionAnswer.DENY)
                                putExtra(
                                    EXTRA_APPROVAL_ALLOW_ALL_TIME,
                                    answer == HudPermissionAnswer.ALLOW_ALL_TIME
                                )
                            }
                        )
                    }
                    HudPermissionKind.ANDROID -> {
                        startService(
                            Intent(this, JarvisForegroundService::class.java).apply {
                                action = ACTION_ANSWER_HUD_PERMISSION
                                putExtra(EXTRA_HUD_PERMISSION_KEY, request.key)
                                putExtra(EXTRA_HUD_PERMISSION_KIND, request.kind.name)
                                putExtra(EXTRA_HUD_PERMISSION_ANSWER, answer.name)
                            }
                        )
                    }
                }
            },
            onHide = {
                prefs.floatingOverlayEnabled = false
                floatingOverlay?.hide()
                serviceScope.launch {
                    runCatching {
                        speakWrapped(
                            "HUD chhupa diya — notification se wapas la sakte ho.",
                            "hud-hide"
                        )
                    }
                }
            },
            onViewStoredDoc = { openAppTab(9) },
            onAlphaChanged = { alpha -> prefs.hudAlpha = alpha },
            initialAlpha = prefs.hudAlpha
        )

        if (prefs.floatingOverlayEnabled) {
            floatingOverlay?.show()
        }

        // 1.38.0: drive the floating HUD from the repository flows
        // the engine publishes (permission / detail / mini-screen /
        // stored doc / show request). The overlay is a plain class —
        // the service collects and forwards to it.
        serviceScope.launch {
            JarvisStateRepository.pendingHudPermission.collect { request ->
                val overlay = floatingOverlay ?: return@collect
                if (request == null) {
                    overlay.setPendingPermission(null)
                } else {
                    overlay.show(expanded = true)
                    overlay.setPendingPermission(request)
                }
            }
        }
        serviceScope.launch {
            JarvisStateRepository.miniScreenUrl.collect { url ->
                floatingOverlay?.setMiniScreenUrl(url)
            }
        }
        serviceScope.launch {
            JarvisStateRepository.hiddenRunLine.collect { line ->
                floatingOverlay?.setHiddenRun(line)
            }
        }
        serviceScope.launch {
            JarvisStateRepository.hiddenRunFrame.collect { frame ->
                floatingOverlay?.setHiddenRunFrame(frame)
            }
        }
        serviceScope.launch {
            // 1.65.0 (§3.10): the "needs your OK" notification —
            // posted while a confirm question is open, cancelled
            // the moment it is answered (or the wait times out).
            JarvisStateRepository.needsOk.collect { request ->
                if (request == null) {
                    cancelNeedsOkNotification()
                } else {
                    postNeedsOkNotification(request)
                }
            }
        }
        serviceScope.launch {
            JarvisStateRepository.pendingDetailQuestion.collect { question ->
                floatingOverlay?.setDetailQuestion(question)
            }
        }
        serviceScope.launch {
            JarvisStateRepository.lastIngestedDoc.collect { view ->
                floatingOverlay?.setLastIngestedDoc(view)
            }
        }
        serviceScope.launch {
            // A timestamp trigger — guard against re-emission on
            // service recreation (the flow keeps its last value in
            // this process); only a NEW request shows the HUD.
            var lastHudShowAt: Long? = null
            JarvisStateRepository.hudShowRequest.collect { atMs ->
                if (atMs == null || atMs == lastHudShowAt) return@collect
                lastHudShowAt = atMs
                floatingOverlay?.show(expanded = true)
            }
        }

        if (prefs.wakeWordEnabled && wakeUserStartedThisProcess) {
            JarvisStateRepository.addDiagnostic(
                "mic", "WAKE_START",
                "Wake-word listening restoring (same process, user started it)."
            )
            voiceManager.startWakeWordListening()
        } else if (prefs.wakeWordEnabled) {
            // 2.0.2: wake intent held at fresh-process launch —
            // listening never auto-starts; visible pending state.
            JarvisStateRepository.addDiagnostic(
                "mic", "WAKE_HELD",
                "Wake-word ON hai par sunna khud shuru nahi kiya (fresh process) — mic dabao."
            )
            JarvisStateRepository.setMicResumePending(true)
        }

        // A-M8: restore the mic loop across service recreation
        // ONLY when the user-enabled flag persisted — a service
        // restart alone never auto-starts the mic without it.
        // Permission is re-checked here; a revoked grant clears
        // the flag instead of erroring on every recreation.
        if (isMicLoopPersisted()) {
            val granted = ContextCompat.checkSelfPermission(
                this, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val restoreDecision = com.jarvis.autonomous.agent.PhoneReport2020Policy
                .micRestoreDecision(true, micUserStartedThisProcess, granted)
            if (restoreDecision ==
                com.jarvis.autonomous.agent.PhoneReport2020Policy.MicRestore.HELD_PENDING_USER
            ) {
                // 2.0.2 ROOT FIX: persisted loop intent is an
                // explicit setting, kept + VISIBLE, but listening
                // does NOT auto-start in a fresh process.
                JarvisStateRepository.setMicLoopEnabled(false)
                JarvisStateRepository.setMicListening(false)
                JarvisStateRepository.setMicResumePending(true)
                JarvisStateRepository.addDiagnostic(
                    "mic", "MIC_RESTORE_HELD",
                    com.jarvis.autonomous.agent.PhoneReport2020Policy.MIC_HELD_LINE
                )
                JarvisStateRepository.addLog(
                    com.jarvis.autonomous.agent.PhoneReport2020Policy.MIC_HELD_LINE
                )
            } else if (!granted) {
                setMicLoopPersisted(false)
                JarvisStateRepository.addLog(
                    "Mic not restored: RECORD_AUDIO revoked since last run."
                )
                // 1.38.0: the HUD asks for the mic permission — Allow
                // opens the Permissions tab, Allow all time remembers
                // it (a later restore then goes straight to the
                // Permissions tab with no HUD question), Deny is
                // session-only. The HUD auto-shows with the options.
                if (prefs.isHudPermissionGranted(
                        HudPermissionPolicy.androidKey(Manifest.permission.RECORD_AUDIO)
                    )
                ) {
                    openPermissionsTab()
                } else {
                    JarvisStateRepository.requestHudPermission(
                        HudPermissionPolicy.androidRequest(
                            Manifest.permission.RECORD_AUDIO, "Mic"
                        )
                    )
                    JarvisStateRepository.requestShowHud()
                }
            } else {
                // 1.4.24-PRO step 2 (RC-C): stop wake
                // synchronously — the async post would only run
                // after this call stack returns, i.e. after the
                // loop below already started listening.
                voiceManager.stopListeningNow()
                // 1.4.18: MIC_RESTORE marker — greeting is removed.
                // 1.4.23-PRO: restore starts the loop only (no VAD
                // init any more). Restore does NOT set
                // user-directed turn state (restore is not a fresh
                // user direction).
                JarvisStateRepository.addDiagnostic(
                    "mic", "MIC_RESTORE",
                    "Persisted mic loop restoring (service onCreate) — system mic only, no VAD init (1.4.23-PRO)."
                )
                // 1.75.0 (VOICE_FIX V2): restore goes through
                // the arbiter — starting the loop without
                // acquire(LOOP) desynced arbiter/manager after
                // every install/recreation and wedged the mic.
                // 2.0.2: bounce duplicate guard — already-running
                // healthy loop is published, never re-started.
                if (micManager.isEnabled() && micManager.isLoopHealthy()) {
                    JarvisStateRepository.setMicLoopEnabled(true)
                    JarvisStateRepository.setMicResumePending(false)
                    JarvisStateRepository.addLog("Mic loop already running — duplicate restore skip.")
                } else {
                micArbiter.acquire(MicOwner.LOOP)
                if (micArbiter.currentOwner() == MicOwner.LOOP && micManager.start()) {
                    // 1.4.13 (Part A 4c): restore MUST publish
                    // the loop flag, like a tap start does. The
                    // old restore never called
                    // setMicLoopEnabled(true), so after every
                    // service recreation the manager loop ran
                    // (SR_OPEN, listening YES) while the
                    // header, the Command-tab button and the
                    // overlay pill all read loop=OFF / mode=off
                    // — the 2026-11-04 report's self-contradiction
                    // (listening YES + mode off). This publishes
                    // what restore already did; it changes NO
                    // policy (restore still runs only when the
                    // user-enabled flag persisted).
                    JarvisStateRepository.setMicLoopEnabled(true)
                    JarvisStateRepository.setMicFatal(null)
                    JarvisStateRepository.addLog("Mic loop restored after service recreation.")
                    // 1.4.9 (Step 1g): restore is a mic start —
                    // re-apply the qualified type set (onCreate
                    // may have started specialUse-only if the
                    // grant arrived after it).
                    refreshForegroundTypes()
                } else {
                    micArbiter.abandon(MicOwner.LOOP)
                    JarvisStateRepository.addLog("Mic loop restore failed — arbiter released.")
                }
                }
            }
        }

        // 1.4.21 Agent Mode: resume a persisted plan after service
        // recreation / app kill (verify-before-re-run lives in the
        // executor; this is one call, after the mic restore and
        // before setForegroundRunning). Silent when nothing is
        // resumable; never throws.
        // Checker B-W1: housekeeping/resume chhota async
        // kaam tick-beech miss na ho — stamp pehle.
        kaamShuruWake248()
        agentEngine.resumePersistedPlanIfAny()

        JarvisStateRepository.setForegroundRunning(true)
        JarvisStateRepository.addLog("Jarvis Foreground Service started.")
        // 1.4.3 home-redirect gate: service lifecycle marker
        // (persisted — survives process death like all markers).
        JarvisStateRepository.addDiagnostic("nav", "SVC_CREATE", "Foreground service created.")
        triggerEventSync()
        triggerSkillsSync()
        // 1.65.0 (Phone Control): re-attach the helper when paired
        // — the service outlives the helper across process kills,
        // so every service (re)create re-pings it and restarts it
        // when the pairing exists. Best-effort, never blocking:
        // a down helper is reported honestly on the Phone Control
        // tab; a foreground-only phone keeps working.
        reattachHelperIfPaired()
        // Checker B-W1 asal ant: mic/voice/engine sab ban
        // chuke, restore/resume ho chuka — ab refresh
        // asal signal par turant acquire karega.
        refreshWakeLock248()
        } catch (e: Exception) {
            handleServiceCreateFailure(e)
        }
    }

    /**
     * 1.65.0 (Phone Control): ping the helper; when it is down
     * and the phone is paired, restart it on the user's chosen
     * transport (auto = Shizuku first, then direct ADB). The
     * Phone Control store is updated with the live state either
     * way — the tab never shows a stale "alive".
     */
    private fun reattachHelperIfPaired() {
        serviceScope.launch(Dispatchers.IO) {
            runCatching {
                val ctx = this@JarvisForegroundService
                val phoneState = com.jarvis.autonomous.data.PhoneControlStore.load(ctx)
                if (!phoneState.paired) return@launch
                val live = com.jarvis.autonomous.shell.HelperProcess.status()
                if (live.state == com.jarvis.autonomous.shell.HelperProcess.HelperState.ALIVE) {
                    com.jarvis.autonomous.data.PhoneControlStore.save(
                        ctx,
                        phoneState.copy(
                            helperAlive = true,
                            helperDisplayId = live.displayId,
                            helperTrusted = live.trusted
                        )
                    )
                    return@launch
                }
                val cert = com.jarvis.autonomous.shell.HelperMain.releaseCertSha256(ctx, ctx.packageName)
                    ?: phoneState.certSha256
                if (cert.isBlank()) {
                    JarvisStateRepository.addDiagnostic(
                        "phone-control", "HELPER_REATTACH",
                        "Helper down hai, cert fingerprint nahi mila — Phone Control se dobara start karo."
                    )
                    return@launch
                }
                val transport = com.jarvis.autonomous.data.JarvisPreferences(ctx).helperTransport
                val started = when (transport) {
                    "wireless" -> {
                        val port = com.jarvis.autonomous.shell.HelperProcess.discoverAdbPort(
                            ctx, phoneState.lastAdbPort
                        )
                        if (port == null) {
                            com.jarvis.autonomous.shell.HelperProcess.Status(
                                com.jarvis.autonomous.shell.HelperProcess.HelperState.DOWN,
                                reason = "adbd port nahi mila (Wi-Fi check karo)"
                            )
                        } else {
                            com.jarvis.autonomous.shell.HelperProcess.startViaAdb(ctx, cert, "127.0.0.1", port)
                        }
                    }
                    else -> com.jarvis.autonomous.shell.HelperProcess.startViaShizuku(ctx, cert)
                }
                val liveAfter = if (started.state == com.jarvis.autonomous.shell.HelperProcess.HelperState.ALIVE) {
                    com.jarvis.autonomous.shell.HelperProcess.status()
                } else started
                com.jarvis.autonomous.data.PhoneControlStore.save(
                    ctx,
                    phoneState.copy(
                        certSha256 = cert,
                        helperAlive = liveAfter.state == com.jarvis.autonomous.shell.HelperProcess.HelperState.ALIVE,
                        helperDisplayId = liveAfter.displayId,
                        helperTrusted = liveAfter.trusted
                    )
                )
                JarvisStateRepository.addDiagnostic(
                    "phone-control", "HELPER_REATTACH",
                    if (liveAfter.state == com.jarvis.autonomous.shell.HelperProcess.HelperState.ALIVE) {
                        "Helper dobara attach ho gaya (display ${liveAfter.displayId}, ${if (liveAfter.trusted) "trusted" else "DEGRADED"})."
                    } else {
                        "Helper re-attach fail: ${started.reason}"
                    }
                )
            }
        }
    }

    /**
     * S1 (1.30.0): installed-skills sync trigger — the planner
     * reads the local InstalledSkills snapshot (offline-safe), so
     * the sync runs on every service start. Same best-effort
     * shape as triggerEventSync: a failed sync leaves the last
     * good local copy in place and never blocks service start.
     */
    private fun triggerSkillsSync() {
        if (!isNetworkAvailable()) return
        serviceScope.launch {
            runCatching {
                when (val result = SkillsClient.syncInstalledOnServiceStart(applicationContext)) {
                    is SkillsClient.SyncOutcome.Ok -> {
                        // Zero-install A6: post-seed count + full
                        // honest outcome (embedding warm-up now
                        // lives inside syncInstalled itself).
                        JarvisStateRepository.addDiagnostic(
                            "skills", "SKILLS_SYNC",
                            "installed=${result.installed.size}/${result.catalogTotal}" +
                                " seeded=${result.seeded.size}" +
                                " updated=${result.updated.size}" +
                                " remaining=${result.remaining}" +
                                " refused=${result.refused.size}" +
                                (result.stoppedEarly?.let { " stoppedEarly=$it" } ?: "") +
                                if (result.dropped.isNotEmpty()) {
                                    " dropped=${result.dropped.size}"
                                } else {
                                    ""
                                }
                        )
                    }
                    is SkillsClient.SyncOutcome.Err ->
                        JarvisStateRepository.addDiagnostic(
                            "skills", "SKILLS_SYNC_FAIL", result.message.take(80)
                        )
                }
            }
        }
    }

    /**
     * F16 (1.30.0): event-sync trigger — the sender
     * (EventSyncClient.syncPendingEvents) existed with zero callers.
     * This is the service-start trigger; the backstop tick is the
     * second trigger. Best-effort, counts only in diagnostics.
     */
    private fun triggerEventSync() {
        if (!isNetworkAvailable()) return
        serviceScope.launch {
            runCatching {
                when (val result = EventSyncClient(applicationContext).syncPendingEvents()) {
                    is EventSyncClient.SyncOutcome.Ok ->
                        JarvisStateRepository.addDiagnostic(
                            "sync", "EVENT_SYNC", "sent=${result.sent}"
                        )
                    is EventSyncClient.SyncOutcome.Err ->
                        JarvisStateRepository.addDiagnostic(
                            "sync", "EVENT_SYNC_FAIL", result.reason.take(80)
                        )
                    is EventSyncClient.SyncOutcome.NothingPending -> Unit
                }
            }
        }
    }

    /** F16 (1.30.0): true when an active network with internet capability exists. */
    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 1.28.5 (NS-1 — zombie-service re-promotion): a service
        // running WITHOUT foreground state (onCreate's
        // startForegroundSafe failed, e.g. battery exemption
        // revoked) has lastFgsTypes == null. Any intent delivery
        // — the backstop's bare intent, the boot receiver's, a
        // re-pair — is a chance to re-promote: retry here, before
        // the action dispatch, so the service cannot stay a
        // zombie while intents keep arriving. When foreground
        // state is healthy (lastFgsTypes != null) this is a
        // no-op. The retry is best-effort: a still-denied start
        // just re-records FGS_START_FAILED and the next tick
        // retries (NS-6 surfaces it once per day).
        if (lastFgsTypes == null) {
            refreshForegroundTypes()
        }
        // F24 (1.30.0): service init is deferred until the
        // background Store load completes — a command arriving
        // before finishServiceInit() ran would hit uninitialized
        // lateinits. START_STICKY redelivers nothing, but the
        // caller (Activity onResume / backstop / user tap) re-sends
        // on the next interaction; dropping here is strictly safer
        // than crashing the service.
        if (!::agentEngine.isInitialized) return START_STICKY
        // 1.4.4 SERVICE-side bounce report (UI-independent — this
        // is the path that works when NO launch ever reaches UI):
        // every service start re-runs previous-bounce detection on
        // a background thread and writes the report file, then
        // refreshes the persistent notification WITH the Share
        // action. The Activity's own onCreate thread does the same
        // write; whichever runs first wins, the other rewrites the
        // identical file (idempotent). Fully best-effort: any
        // failure is swallowed, the service command continues.
        // 1.4.12: UI + this service share the MAIN process, and
        // Swara TTS now runs in the main process too (no :tts
        // process any more). So LaunchSession flags are shared
        // with the Activity (same process).
        // 1.4.5 (item 6): ATOMIC bounce detection — the old
        // plain-Boolean check-then-set raced across three threads
        // (Activity onCreate, this service thread, Command-tab
        // card). claimBounceCheck() lets exactly ONE thread detect
        // + publish; losers read the result from repository flows
        // (so the card recomposes when detection lands). A null
        // detection (clean launch) deletes stale report copies so
        // an old report can never be served for a new session.
        Thread {
            runCatching {
                if (LaunchSession.claimBounceCheck()) {
                    val found = detectPreviousBounce()
                    if (found != null) {
                        val path = writeBounceReportFile(
                            this, buildBounceReportText(found)
                        )
                        LaunchSession.bounce = found
                        LaunchSession.bounceFilePath = path
                        JarvisStateRepository.setBounceReport(found, path)
                        refreshBounceNotification()
                    } else {
                        LaunchSession.bounce = null
                        JarvisStateRepository.setBounceReport(null, "")
                        clearStaleBounceReport(this)
                    }
                } else if (LaunchSession.bounce != null && !bounceShareActionAdded) {
                    // File was written by the Activity thread, but
                    // this notification was built before it existed.
                    refreshBounceNotification()
                }
            }
        }.start()
        // 2.0.2: launch-bounce duplicate speak-intent guard —
        // same action+text re-delivered within 2s speaks once.
        val speakIntentText = when (intent?.action) {
            // 2.4.3 L1: origin bhi dedupe key me — wahi line
            // speak_text ke baad live-start-fail origin se
            // aaye to duplicate keh ke chup na ho.
            ACTION_SPEAK_TEXT ->
                GeminiBaat242.speakTextOriginSach(
                    intent.getStringExtra(
                        GeminiBaat242.EXTRA_SPEAK_ORIGIN)) +
                    "|" +
                    (intent.getStringExtra(EXTRA_SPEAK_TEXT) ?: "")
            ACTION_SPEAK_FCM_PUSH ->
                (intent.getStringExtra(EXTRA_FCM_KIND) ?: "") +
                    (intent.getStringExtra(EXTRA_FCM_TEXT) ?: "")
            ACTION_SPEAK_TEST -> "speak_test"
            else -> null
        }
        // m6/P5: live-start-fail line dedupe se nahi
        // rukegi — 2s me dusra asal fail bhi bolega.
        // Aam speak_text/FCM/test par dedupe kayam.
        val dedupeChale = intent?.action != ACTION_SPEAK_TEXT ||
            GeminiBaat242.speakDedupeChale(
                intent.getStringExtra(
                    GeminiBaat242.EXTRA_SPEAK_ORIGIN))
        if (speakIntentText != null && dedupeChale) {
            val nowMs = System.currentTimeMillis()
            if (Bounce245.isDuplicate245(
                    lastSpeakIntentAction, lastSpeakIntentText,
                    lastSpeakIntentAtMs,
                    intent?.action ?: "", speakIntentText, nowMs
                )
            ) {
                JarvisStateRepository.addDiagnostic(
                    "tts", "SPK_DUP_DROPPED",
                    "Duplicate speak intent dropped (launch bounce, action=${intent?.action})."
                )
                return START_STICKY
            }
            lastSpeakIntentAction = intent?.action
            lastSpeakIntentText = speakIntentText
            lastSpeakIntentAtMs = nowMs
        }
        when (intent?.action) {
            // 1.4.8 (G8 F4): standalone voice test — speaks a
            // sample line through the NORMAL speak path (the
            // same speakWrapped as greetings/replies), so it
            // exercises greeting/reply speech exactly, including
            // breaker behavior. Swara OFF never refuses: the test
            // speaks via the system voice instead, and the button
            // stays enabled in AI Brain.
            ACTION_SPEAK_TEST -> {
                serviceScope.launch {
                    runCatching {
                        speakWrapped("Namaste, main Jarvis hoon. Awaaz test safal raha.", "test")
                    }
                }
            }
            ACTION_SPEAK_TEXT -> {
                // R3.3: overlay "Bolo" — speak only, never a
                // command. Suppressed during Live (same as announces).
                // 2.4.3 L1 liveStartFail awaaz: origin
                // allowlist (GeminiBaat242.EXTRA_SPEAK_ORIGIN)
                // — live-start-fail origin par Live-suppress
                // bypass, speakWrapped origin wahi rahega
                // isliye line Live prompt me nahi jayegi,
                // fallback awaaz bolegi (shown=spoken).
                // Chat yahan dobara add NAHI — caller pehle
                // hi add kar chuka hai, duplicate nahi.
                val origin = GeminiBaat242.speakTextOriginSach(
                    intent.getStringExtra(
                        GeminiBaat242.EXTRA_SPEAK_ORIGIN))
                if (isLiveActive() &&
                    !GeminiBaat242.liveStartFailBypass(origin)
                ) {
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_SPEAK_SUPPRESSED",
                        "Speak-text suppressed during Live."
                    )
                    return START_STICKY
                }
                val text = intent.getStringExtra(EXTRA_SPEAK_TEXT) ?: ""
                if (text.isNotBlank()) {
                    serviceScope.launch {
                        runCatching { speakWrapped(text, origin) }
                    }
                }
            }
            ACTION_SPEAK_FCM_PUSH -> {
                // R3.9: FCM tap → Talker speaks what arrived
                // ("<kind> aaya: <text>"). Suppressed during Live.
                if (isLiveActive()) {
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_FCM_SPEAK_SUPPRESSED",
                        "FCM push speak suppressed during Live."
                    )
                    return START_STICKY
                }
                val kind = intent.getStringExtra(EXTRA_FCM_KIND).orEmpty()
                val text = intent.getStringExtra(EXTRA_FCM_TEXT).orEmpty()
                if (text.isNotBlank()) {
                    val line = if (kind.isNotBlank()) "$kind aaya: $text" else text
                    JarvisStateRepository.addChatMessage("Jarvis", "📩 $line")
                    serviceScope.launch {
                        runCatching { speakWrapped(line, "fcm_push") }
                    }
                }
            }
            ACTION_ANSWER_BROWSER_APPROVAL -> {
                // R3.10: Talker-card tap answer — the engine mirrors
                // the voice-answer branch exactly (record + open, or
                // decline). No-op when nothing is pending.
                // 1.38.0: the HUD's Allow / Allow all time / Deny
                // arrives on this same path (with the allow-all-time
                // extra). A transient show (the user hid the HUD)
                // returns to hidden once answered — unless the
                // answer asked to show a page, in which case the
                // engine's requestShowHud re-shows it right after
                // (the collector runs after this handler).
                val granted = intent.getBooleanExtra(EXTRA_APPROVAL_GRANTED, false)
                val allowAllTime = intent.getBooleanExtra(EXTRA_APPROVAL_ALLOW_ALL_TIME, false)
                agentEngine?.answerBrowserApproval(granted, allowAllTime)
                if (!prefs.floatingOverlayEnabled) {
                    floatingOverlay?.hide()
                }
            }
            ACTION_CONFIRM_APPROVE -> {
                // 1.65.0 (§3.10): the notification Approve tap
                // answers the gate's voice wait with "haan" — the
                // same string the voice path returns, so the gate's
                // affirmative check runs unchanged. A stale tap (no
                // wait in progress yet) is stored for 5 s instead.
                answerConfirmFromNotification("haan")
            }
            ACTION_CONFIRM_DENY -> {
                answerConfirmFromNotification("nahi")
            }
            ACTION_ANSWER_HUD_PERMISSION -> {
                // 1.38.0: HUD answer for the ANDROID kind (the mic
                // permission). Only the currently pending request
                // can be answered — a stale tap is a no-op. Allow /
                // Allow all time open the Permissions tab (the user
                // grants the permission in the system UI there);
                // Allow all time also persists the grant, so a later
                // need goes straight to the tab with no HUD question.
                // Deny is session-only suppression, never persisted.
                val key = intent.getStringExtra(EXTRA_HUD_PERMISSION_KEY).orEmpty()
                val answerName = intent.getStringExtra(EXTRA_HUD_PERMISSION_ANSWER).orEmpty()
                val answer = runCatching { HudPermissionAnswer.valueOf(answerName) }
                    .getOrNull() ?: HudPermissionAnswer.DENY
                val pending = JarvisStateRepository.pendingHudPermission.value
                if (pending == null || pending.key != key ||
                    pending.kind != HudPermissionKind.ANDROID
                ) {
                    return START_STICKY
                }
                JarvisStateRepository.clearHudPermission()
                when (answer) {
                    HudPermissionAnswer.DENY -> Unit
                    HudPermissionAnswer.ALLOW_ONCE,
                    HudPermissionAnswer.ALLOW_ALL_TIME -> {
                        if (answer == HudPermissionAnswer.ALLOW_ALL_TIME) {
                            prefs.grantHudPermission(key)
                        }
                        openPermissionsTab()
                    }
                }
                if (!prefs.floatingOverlayEnabled) {
                    floatingOverlay?.hide()
                }
            }
            ACTION_SHOW_HUD -> {
                // 1.38.0: bring the HUD back (notification "HUD
                // dikhao" action) — re-enables it and shows it
                // expanded.
                prefs.floatingOverlayEnabled = true
                floatingOverlay?.show(expanded = true)
            }
            ACTION_START_LISTENING -> {
                // Always-on mic path (1.4.0): start once, stays on.
                // Stop any wake-word recognizer first so two
                // recognizers never fight over the mic. If the
                // loop cannot start (no mic permission / no
                // recognizer), fall back to the single-shot listen.
                if (::micManager.isInitialized) {
                    // A-M8: battery-exemption prompt at mic-enable
                    // time (previously zero callers) — non-blocking:
                    // the mic still starts even if the user
                    // dismisses the prompt.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        runCatching {
                            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                            if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                                micManager.buildBatteryExemptionIntent()
                                    ?.apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }?.let { startActivity(it) }
                            }
                        }
                    }
                    // 1.4.24-PRO step 2 (RC-C): stop wake
                    // synchronously BEFORE micManager.start() —
                    // the async post ran only after this call
                    // stack returned, i.e. while wake still held
                    // the mic (BUSY on the loop's first start).
                    voiceManager.stopListeningNow()
                    // 1.4.23-PRO (stale-first resume): no suspended
                    // state exists any more, so the FIRST check is
                    // the dead-while-enabled revival below — a tap
                    // on a stale/dead loop revives it before
                    // anything else runs.
                    // 1.4.5 (item 4): DEAD-WHILE-ENABLED revival
                    // (1.4.23-PRO: stale-first — this is the first
                    // check a tap makes). The old handler called
                    // micManager.start(), which is a no-op when
                    // already enabled — so a dead-while-enabled loop
                    // (dead session, stuck reconnect) could never be
                    // revived from the UI. Now an unhealthy enabled
                    // loop is stopped first, then started fresh.
                    // 1.36.3-PRO (tap-to-interrupt): voice barge-in
                    // is gone (the recognizer is suspended during
                    // TTS) — the mic tap is the interrupt. When
                    // the loop is on and Jarvis is speaking, the
                    // tap stops the speak; the tail gate then
                    // resumes listening. When nothing is speaking
                    // the tap keeps its current behaviour.
                    if (micManager.isEnabled() &&
                        com.jarvis.autonomous.data.JarvisStateRepository.playbackState.value ==
                            com.jarvis.autonomous.data.PlaybackState.SPEAKING
                    ) {
                        voiceManager.stopSpeaking("mic tap interrupt")
                        micManager.markUserDirectedTurn()
                    }
                    // 1.68.0 (§7.3): the loop starts through the
                    // arbiter — acquire(LOOP) stops the current
                    // owner first, synchronously (a hold or a
                    // one-shot in flight). A same-owner acquire is
                    // a no-op and the revival below still runs; a
                    // refusal (CALL / Live owns the mic) leaves
                    // the mic alone (the arbiter logged why).
                    micArbiter.acquire(MicOwner.LOOP)
                    if (micArbiter.currentOwner() == MicOwner.LOOP) {
                        if (micManager.isEnabled() && !micManager.isLoopHealthy()) {
                            micManager.stop()
                        }
                        if (micManager.start()) {
                            // 1.4.18: loop-enable tap is fresh user
                            // direction — the next turn is never
                            // media-gated.
                            micManager.markUserDirectedTurn()
                            micUserStartedThisProcess = true
                            JarvisStateRepository.setMicResumePending(false)
                            setMicLoopPersisted(true)
                            JarvisStateRepository.setMicFatal(null)
                            JarvisStateRepository.setMicLoopEnabled(true)
                            // 1.4.9 (Step 1g): mic is live now —
                            // qualify for the microphone type.
                            refreshForegroundTypes()
                            // 2.3.0 Live DEFAULT: user ke mic tap
                            // par pehle Gemini 4 Live (apni key ho
                            // to), fail par Swara loop wapas —
                            // chup kabhi nahi. Mic khud nahi khulta,
                            // ye sirf user tap ka rasta hai.
                            // 2.3.2 B14: voicePath asal gate hai —
                            // net na ho to Live koshish hi nahi,
                            // pehle se Swara sach line ke saath.
                            val voicePath = com.jarvis.autonomous.voice
                                .GeminiLivePolicy.voicePath(
                                    hasKey = prefs.apiKey.isNotBlank(),
                                    hasNet = isNetworkAvailable(),
                                    userStarted = true,
                                    liveEnabled = prefs.liveModeEnabled)
                            if (voicePath == com.jarvis.autonomous.voice
                                    .GeminiLivePolicy.VoicePath.LIVE &&
                                !liveActive) {
                                startLive()
                            } else if (prefs.liveModeEnabled &&
                                prefs.apiKey.isBlank()) {
                                // 2.3.5 shown=spoken: sach line
                                // dikhe bhi, bole bhi.
                                // 2.4.3 L1: wajah ka ek sach —
                                // NO_KEY (purani noKeyLine gayi).
                                val line = GeminiBaat242
                                    .fallbackWajahLine(
                                        GeminiBaat242
                                            .FallbackWajah.NO_KEY)
                                JarvisStateRepository.addChatMessage(
                                    "Jarvis", line)
                                serviceScope.launch {
                                    runCatching {
                                        speakWrapped(line, "live-no-key")
                                    }
                                }
                            } else if (prefs.liveModeEnabled &&
                                !isNetworkAvailable()) {
                                // 2.4.3 L1: NO_NET wajah line
                                // (purani noNetLine main caller
                                // zero; function test-caller par
                                // bacha, naam se report).
                                val line = GeminiBaat242
                                    .fallbackWajahLine(
                                        GeminiBaat242
                                            .FallbackWajah.NO_NET)
                                JarvisStateRepository.addChatMessage(
                                    "Jarvis", line)
                                serviceScope.launch {
                                    runCatching {
                                        speakWrapped(line, "live-no-net")
                                    }
                                }
                            }
                        } else {
                            micArbiter.abandon(MicOwner.LOOP)
                            voiceManager.triggerManualVoiceCommand()
                        }
                    }
                } else {
                    voiceManager.triggerManualVoiceCommand()
                }
            }

            ACTION_STOP_LISTENING -> {
                // 1.4.2: the UI had no mic-off button — buttons only
                // sent START, and start() is a no-op when already
                // enabled, so a dead loop could never be revived
                // from the UI. Stop clears the loop AND the fatal
                // banner; a later start begins fresh.
                // 1.4.17: mic-off stops BOTH Live and loop —
                // loop-off wins: end Live first (its finally
                // would otherwise restore a loop we are about
                // to stop), then stop the loop below.
                // 1.28.0 (F8c): a call-initiated stop (extra from
                // the companion) pauses the loop but must NOT clear
                // the persisted mic flag — the user never turned
                // the mic off. A user mic-off clears it AND clears
                // the companion's pause flag, so a later call-end
                // never resumes a mic the user deliberately stopped.
                val callInitiated = intent?.getBooleanExtra(EXTRA_CALL_INITIATED, false) == true
                if (isLiveActive()) {
                    stopLiveInternal(
                        GeminiLiveSession.EndKind.MANUAL, fallback = false
                    )
                }
                // 1.68.0 (§7.3): mic-off stops whatever owns the
                // mic and restores nothing. Live was stopped
                // out-of-band just above — stopLiveInternal is
                // the single funnel that also forgets the
                // GEMINI_LIVE ownership, so this stop must NOT
                // bring the loop back.
                micArbiter.releaseAll()
                if (::micManager.isInitialized) {
                    micManager.stop()
                }
                if (callInitiated) {
                    JarvisStateRepository.addLog("Mic paused for call (persisted flag kept).")
                } else {
                    micUserStartedThisProcess = false
                    wakeUserStartedThisProcess = false
                    JarvisStateRepository.setMicResumePending(false)
                    setMicLoopPersisted(false)
                    JarvisCallCompanionService.clearMicPausedByCall()
                    JarvisStateRepository.addLog("Mic stopped from UI (mic off button).")
                }
                JarvisStateRepository.setMicFatal(null)
                JarvisStateRepository.setMicLoopEnabled(false)
                JarvisStateRepository.setMicListening(false)
                // 1.4.10 (Step 5): full mic stop — downgrade to
                // specialUse-only unless wake/one-shot is live
                // (refresh recomputes from live state).
                refreshForegroundTypes()
            }

            ACTION_RETRY_MIC -> {
                // 1.4.5 (item 4): Retry ALWAYS stops first, then
                // starts — a fresh begin is guaranteed. The old
                // comment claimed Retry was fresh "because
                // stopWithError cleared enabled"; under the new
                // no-permanent-stop design that claim is false
                // (reconnecting loops stay enabled), so RETRY must
                // force the stop itself.
                if (::micManager.isInitialized) {
                    // 1.4.24-PRO step 2 (RC-C): same sync
                    // handover as ACTION_START_LISTENING —
                    // wake stops before micManager.stop()/start().
                    voiceManager.stopListeningNow()
                    // 1.68.0 (§7.3): Retry goes through the
                    // arbiter — releaseAll stops the current
                    // owner (a hold / one-shot in flight) and
                    // restores nothing; acquire(LOOP) takes the
                    // mic back for the fresh start.
                    micArbiter.releaseAll()
                    micManager.stop()
                    if (micArbiter.acquire(MicOwner.LOOP) && micManager.start()) {
                        // 1.4.18: Retry tap is fresh user direction.
                        micManager.markUserDirectedTurn()
                        micUserStartedThisProcess = true
                        JarvisStateRepository.setMicResumePending(false)
                        setMicLoopPersisted(true)
                        JarvisStateRepository.setMicFatal(null)
                        JarvisStateRepository.setMicLoopEnabled(true)
                        JarvisStateRepository.addLog("Mic restarted from Retry button.")
                        // 1.4.9 (Step 1g): mic is live now —
                        // qualify for the microphone type.
                        refreshForegroundTypes()
                    } else {
                        JarvisStateRepository.addLog("Mic Retry failed to start the loop.")
                    }
                }
            }

            // 1.68.0 (§7.3): hold-to-talk. START arbitrates
            // CHAT_HOLD (the loop is paused, not destroyed, and
            // resumes on release) and runs the one-shot with live
            // partials — the SAME recognizer path as the engine's
            // one-shot, no new SpeechRecognizer. The final result
            // is published as holdFinal; the finger-up STOP cancels
            // the session and publishes the best transcript (final
            // if delivered, else the last partial). Empty transcript
            // on release → nothing is sent, no error (the UI sends
            // only a non-blank final as a text turn).
            ACTION_HOLD_START -> {
                if (::micManager.isInitialized) {
                    // Self-hearing guard (rule 3): hold while Jarvis
                    // is speaking first stops the speak (same as the
                    // mic-tap interrupt), then starts listening — the
                    // chat mic must never hear Jarvis's own voice.
                    if (com.jarvis.autonomous.data.JarvisStateRepository.playbackState.value ==
                        com.jarvis.autonomous.data.PlaybackState.SPEAKING
                    ) {
                        voiceManager.stopSpeaking("hold-to-talk interrupt")
                    }
                    voiceManager.stopListeningNow()
                    micManager.stopWakeListening()
                    if (micArbiter.acquire(MicOwner.CHAT_HOLD)) {
                        JarvisStateRepository.clearHold()
                        micManager.listenOnceWithPartialsAsync(
                            30_000L,
                            onPartial = { partial ->
                                JarvisStateRepository.setHoldPartial(partial)
                            },
                            callback = { text ->
                                // A final that arrives mid-hold is
                                // published, not sent — the user is
                                // still holding; the turn is sent on
                                // finger-up. Ownership stays CHAT_HOLD
                                // until HOLD_STOP (the loop must not
                                // restart under the user's finger).
                                val final = text
                                    ?: micManager.lastOneShotPartialText()
                                JarvisStateRepository.setHoldFinal(
                                    final.takeIf { it.isNotBlank() }
                                )
                            }
                        )
                        refreshForegroundTypes()
                    } else {
                        JarvisStateRepository.addChatMessage(
                            "Jarvis",
                            "Mic abhi ${micArbiter.currentOwner()} ke paas hai, isliye hold sun nahi paya — thodi der me dobara try karo."
                        )
                        JarvisStateRepository.setHoldFinal(null)
                    }
                }
            }

            ACTION_HOLD_STOP -> {
                if (::micManager.isInitialized) {
                    val text = micManager.finishHoldNow()
                    if (!text.isNullOrBlank()) {
                        micArbiter.release(MicOwner.CHAT_HOLD)
                        JarvisStateRepository.setHoldFinal(text)
                    } else {
                        // 1.76.0 (vc141 point 4): recognizer
                        // empty -> Gemini audio STT fallback.
                        // Capture a fresh short clip (Silero
                        // endpointed, echo-gated) and transcribe
                        // on the user's BYOK key. Disclosure is
                        // posted BEFORE capture; failure is
                        // honest, never invented text.
                        JarvisStateRepository.addChatMessage(
                            "Jarvis",
                            "Sun nahi paya bhai — ek baar phir bolo, " +
                                "dusre tareeke se sun raha hoon. " +
                                com.jarvis.autonomous.agent.SttFallbackPolicy.DISCLOSURE
                        )
                        serviceScope.launch(Dispatchers.IO) {
                            val pcm = com.jarvis.autonomous.voice
                                .VoiceCaptureFallback.capturePcm16(
                                    this@JarvisForegroundService,
                                    jarvisSpeaking = {
                                        JarvisStateRepository.playbackState.value ==
                                            com.jarvis.autonomous.data.PlaybackState.SPEAKING
                                    }
                                )
                            val heard = if (pcm.isNotEmpty()) {
                                runCatching {
                                    agentEngine.transcribeFallback(pcm)
                                }.getOrNull()
                            } else null
                            withContext(Dispatchers.Main) {
                                micArbiter.release(MicOwner.CHAT_HOLD)
                                if (!heard.isNullOrBlank()) {
                                    JarvisStateRepository.setHoldFinal(heard)
                                } else {
                                    JarvisStateRepository.addChatMessage(
                                        "Jarvis",
                                        "Phir bhi sun nahi paya bhai — " +
                                            "type karke bhej do, main turant karta hoon."
                                    )
                                    JarvisStateRepository.setHoldFinal(null)
                                }
                                refreshForegroundTypes()
                            }
                        }
                    }
                    refreshForegroundTypes()
                }
            }

            ACTION_START_LIVE -> {
                // 1.4.17: AI Brain Save button path (gates live
                // inside startLive; idempotent when live).
                // 2.4.2 P0: key save wala trigger greeting
                // maangta hai — pending flag setupComplete
                // par bolega.
                // 2.4.3 L1 jad fix: Live pehle se chal raha
                // ho to greeting purane session (purani key
                // par bandha) se KABHI nahi — purana band,
                // naya session nayi key se, greeting uske
                // setupComplete par. Pending stop ke BAAD
                // set (stopLiveInternal use saaf karta hai),
                // liveModeEnabled kayam true, aur naya
                // startLive stop ke baad ka gen pakadta hai
                // isliye manual-stop reset restart ko abort
                // nahi karta.
                // Checker M2: async-start window (start
                // coroutine chal raha, liveActive=false,
                // session=null) bhi restart hai — stop ka
                // gen-bump purane start ko abort karega,
                // dusra double-start/session-leak nahi hoga,
                // ek hi naya start nayi key se chalega.
                // Pending naye (stop ke baad wale) gen se
                // bandha hai, purane coroutine ka abort use
                // saaf nahi karega (M3).
                val keyGreeting = intent.getBooleanExtra(
                    "key_greeting", false)
                val restartHai = GeminiBaat242
                    .nayiKeyRestartChahiye(
                        keyGreeting = keyGreeting,
                        liveActive = liveActive,
                        liveSessionHai = liveSession != null,
                        liveStartInFlight = GeminiBaat242
                            .liveStartChalRaha(
                                liveStartInFlightGen,
                                liveStartGen))
                if (restartHai) {
                    prefs.liveModeEnabled = true
                    // k2: restart par purani fallback
                    // pre-line band (epoch bump + chalti
                    // awaaz cut) — nayi Live greeting
                    // overlap nahi bolegi.
                    if (GeminiBaat242.preLineCancelChahiye(
                            keyGreeting = keyGreeting,
                            restartHai = restartHai)
                    ) {
                        voiceManager.stopSpeaking("nayi-key-live-restart")
                    }
                    stopLiveInternal(
                        GeminiLiveSession.EndKind.MANUAL,
                        fallback = false)
                    pendingKeyGreetingGen = liveStartGen
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_KEY_RESTART",
                        "Nayi key greeting: purana session/" +
                            "start band, naya session nayi " +
                            "key se.")
                } else if (keyGreeting) {
                    pendingKeyGreetingGen = liveStartGen
                }
                // P3: ye rasta settings/key-card ka hai —
                // session origin settings bandha rahega.
                startLive(settingsSe = true)
            }

            ACTION_STOP_LIVE -> {
                // 1.4.17: AI Brain Save with Live toggled OFF.
                // ACTION_STOP_TASK deliberately does NOT stop
                // Live — only this action, the overlay tap,
                // mic-off, destroy, cap, goAway, or an error do.
                // 2.4.3 L1: STOP tick iraade par nahi, asal
                // ruka par hi — pehle session tha tabhi.
                // P3: settings-off andaza sirf settings-se-
                // chale session par — mic-tap session ko
                // settings off se band karna asal STOP hai,
                // tick miss nahi hoga (Save pehle
                // liveModeEnabled=false likhta hai, phir
                // ye intent bhejta hai).
                // 2.4.3 k3: async start chal raha ho to STOP
                // asal me start abort karta hai — wo bhi
                // asal-ruka hai, tick miss nahi hoga.
                val liveTha = liveActive || liveSession != null ||
                    GeminiBaat242.liveStartChalRaha(
                        liveStartInFlightGen, liveStartGen)
                val settingsLiveOff = GeminiBaat242
                    .stopLiveSettingsOffSach(
                        prefLiveOff = !prefs.liveModeEnabled,
                        sessionSettingsSe =
                            liveSessionSettingsSe)
                stopLiveInternal(
                    GeminiLiveSession.EndKind.MANUAL, fallback = false
                )
                if (GeminiBaat242.stopLiveTickSach(
                        liveTha = liveTha,
                        settingsLiveOff = settingsLiveOff)
                ) {
                    PhoneTest242.signal(this, "stop_ruka")
                }
            }

            ACTION_STOP_TASK -> {
                // 2.4.3 L1: asal haalat STOP se PEHLE pakdo
                // (game band hone ke baad hasWork jhooth
                // bolega), tick sab rokne ke BAAD, shart par
                // hi. m4/P4 bol-roka asal saboot: asal
                // fallback speak chal raha tha (ginti,
                // playbackState andaza nahi — stale
                // non-IDLE par jhootha tick nahi) AUR
                // stopSpeaking se epoch badla. Live ki
                // awaaz is STOP se nahi rukti, isliye
                // liveActive par bol-roka tick nahi.
                // 2.4.5: engine ke alawa live tool job +
                // fallback bolna bhi asal kaam hai — warna
                // hadWork jhootha false aur STOP tick sach
                // kaam rukne par bhi nahi (ya ulta daava).
                val hadWork = Stop245.hadWork245(
                    engineWork = agentEngine.hasWorkToStop(),
                    liveToolActive =
                        liveToolJobs.values.any { it.isActive },
                    fallbackBolRaha =
                        fallbackSpeakChalRaha.get() > 0)
                val asalBolRahaTha = !liveActive &&
                    fallbackSpeakChalRaha.get() > 0
                val epochPehle = fgsSpeakEpoch
                // 2.1.3 G3: instant stop + ghera/note turant hate.
                com.jarvis.autonomous.agent.StopSignal.requestStop()
                // 2.3.7 L2: game loop ek-tap STOP par turant band.
                com.jarvis.autonomous.agent.GameLoopRunner237
                    .bandKaro()
                // 2.4.5: hadWork me gina live tool kaam asal
                // roko bhi (HUD STOP parity) — ginti sach,
                // rokna bhi sach, warna tick jhooth bolega.
                liveToolJobs.values.forEach { it.cancel() }
                liveToolJobs.clear()
                TapCursorOverlay.hideAll(this)
                voiceManager.stopSpeaking("user STOP_TASK")
                val bolRahaTha = GeminiBaat242
                    .stopTaskBolRokaSach(
                        asalBolRahaTha = asalBolRahaTha,
                        epochPehle = epochPehle,
                        epochBaad = fgsSpeakEpoch)
                // 1.36.12 (C1): same confirmation as the HUD pill —
                // speak "rok diya" when work stopped without an
                // Executor command (no bus CANCELLED line then).
                val hadExecutor = agentEngine.cancelActiveTask("Stopped by user.")
                if (GeminiBaat242.stopTaskTickSach(
                        hadWork = hadWork,
                        hadExecutor = hadExecutor,
                        bolRoka = bolRahaTha)
                ) {
                    PhoneTest242.signal(this, "stop_ruka")
                }
                if (hadWork && !hadExecutor) {
                    serviceScope.launch {
                        runCatching { speakWrapped("Theek hai bhai, rok diya.", "stop-confirm") }
                    }
                }
            }

            ACTION_TEXT_COMMAND -> {
                // 1.4.17: text commands during Live are rejected
                // to the execution log, never routed to the
                // engine (Live is conversation only).
                if (isLiveActive()) {
                    JarvisStateRepository.addLog(
                        "Live mode on hai — pehle Live band karo, phir command do"
                    )
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_COMMAND_REJECTED",
                        "Text command rejected during Live (not routed to engine)."
                    )
                    return START_STICKY
                }
                val cmd = intent.getStringExtra(EXTRA_COMMAND_TEXT) ?: ""
                if (cmd.isNotBlank()) {
                    agentEngine.handleUserCommand(cmd)
                }
            }

            // See & Ask (demand-audit top slice, D7): photo Uri +
            // question from the Command tab sheet. Live-mode
            // rejection mirrors ACTION_TEXT_COMMAND (Live is
            // conversation only). The user line posts immediately
            // so the question is visible while the engine works;
            // the answer posts + speaks when it returns (the
            // speak goes through speakWrapped — the echo gate —
            // never straight to Swara). The camera cache file is
            // deleted after the call (gallery Uris are never
            // copied, never deleted).
            ACTION_SEE_ASK -> {
                if (isLiveActive()) {
                    JarvisStateRepository.addLog(
                        "Live mode on hai — pehle Live band karo, phir photo poochho"
                    )
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_SEE_ASK_REJECTED",
                        "See & Ask rejected during Live (not routed to engine)."
                    )
                    return START_STICKY
                }
                val uriString = intent.getStringExtra(EXTRA_SEE_ASK_URI) ?: ""
                val question = intent.getStringExtra(EXTRA_SEE_ASK_QUESTION) ?: ""
                val uri = runCatching { Uri.parse(uriString) }.getOrNull()
                if (uriString.isBlank() || uri == null) return START_STICKY
                JarvisStateRepository.addChatMessage(
                    "You",
                    "📷 Photo: ${question.ifBlank { SeeAskPolicy.DEFAULT_QUESTION }}"
                )
                serviceScope.launch {
                    val result = runCatching {
                        SeeAskEngine(
                            applicationContext,
                            LlmClient(prefs),
                            ::mlKitSeeAskOcr
                        ).ask(uri, question)
                    }.getOrElse { e ->
                        if (e is CancellationException) throw e
                        SeeAskResult.Failed(
                            "Photo ka jawab nahi mila: ${(e.message ?: "error").take(120)}"
                        )
                    }
                    val line = seeAskChatLine(result)
                    JarvisStateRepository.addChatMessage("Jarvis", line)
                    runCatching { speakWrapped(line, "see-ask") }
                    runCatching { deleteSeeAskCacheFile(uri) }
                }
            }

            // 1.36.7 (Work tab §1.1): direct per-task actions from
            // the tab. RESUME continues from stepIndex+1 (the same
            // resume the Force-Stop card runs); DISCARD marks
            // DONE-discarded (record stays); RESTART starts a FRESH
            // task with the same goal (new taskId — the old DONE
            // record keeps its remarks). A blank id/goal is ignored
            // (a tap with no task is a no-op, never a crash).
            ACTION_WORK_RESUME -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: ""
                if (taskId.isNotBlank()) agentEngine.resumeBrowserTask(taskId)
            }

            ACTION_WORK_DISCARD -> {
                val taskId = intent.getStringExtra(EXTRA_TASK_ID) ?: ""
                if (taskId.isNotBlank()) agentEngine.discardBrowserTask(taskId)
            }

            ACTION_WORK_RESTART -> {
                val goal = intent.getStringExtra(EXTRA_TASK_GOAL) ?: ""
                if (goal.isNotBlank()) agentEngine.handleUserCommand(goal, suppressYouLine = true)
            }

            ACTION_ANNOUNCE_NOTIFICATION -> {
                // 1.4.17: announces suppressed while Live is
                // active (same diagnostic as greetings).
                if (isLiveActive()) {
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_ANNOUNCE_SUPPRESSED",
                        "Notification announce suppressed during Live."
                    )
                    return START_STICKY
                }
                if (!agentEngine.isTaskRunning() && prefs.autoAnnounceNotifications) {
                    val sender = intent.getStringExtra(EXTRA_NOTIF_SENDER) ?: ""
                    val msg = intent.getStringExtra(EXTRA_NOTIF_TEXT) ?: ""
                    if (sender.isNotBlank() && msg.isNotBlank()) {
                        agentEngine.announceIncomingNotification(sender, msg)
                    }
                }
            }

            ACTION_ANNOUNCE_CALL -> {
                // 1.4.17: call announces suppressed during Live.
                if (isLiveActive()) {
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_ANNOUNCE_SUPPRESSED",
                        "Call announce suppressed during Live."
                    )
                    return START_STICKY
                }
                if (!agentEngine.isTaskRunning() && prefs.autoAnnounceNotifications) {
                    val display = intent.getStringExtra(EXTRA_CALL_DISPLAY) ?: ""
                    if (display.isNotBlank()) {
                        agentEngine.announceIncomingCall(display)
                    }
                }
            }

            ACTION_REFRESH_FGS_TYPES -> {
                // WAVE-2 (§A): foreground-entry re-qualification
                // (MainActivity onResume). Level-triggered: if
                // the mic is live and RECORD_AUDIO is granted,
                // a background-downgraded service re-upgrades
                // here; if the mic is idle, this confirms the
                // specialUse-only downgrade. No mic state changes.
                refreshForegroundTypes()
            }

            ACTION_REFRESH_OVERLAY -> {
                if (prefs.floatingOverlayEnabled) {
                    floatingOverlay?.show()
                } else {
                    floatingOverlay?.hide()
                }
                // While the always-on mic loop runs it owns the
                // mic — never start the wake-word recognizer next
                // to it.
                if (::micManager.isInitialized && micManager.isEnabled()) {
                    // Mic loop owns listening; nothing to change.
                } else if (prefs.wakeWordEnabled && wakeUserStartedThisProcess) {
                    voiceManager.startWakeWordListening()
                } else if (prefs.wakeWordEnabled) {
                    // 2.0.2: overlay refresh (launch path) never
                    // auto-starts listening in a fresh process.
                    JarvisStateRepository.setMicResumePending(true)
                } else {
                    voiceManager.stopListeningInternal()
                }
            }
        }
        // Checker B-W1: har command ke ant me wake faisla
        // turant (chat/TTS/mic/live jo bhi shuru hua, uska
        // signal ab padha jayega; 60s stall intezaar nahi).
        // Sirf refresh, stamp nahi — STOP/idle command par
        // bina kaam lock nahi lagega (idle-zero kayam).
        refreshWakeLock248()
        return START_STICKY
    }

    private fun acquirePartialWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            // 2.4.8: ek hi WakeLock object reuse, purana leak nahi.
            wakeLock = (wakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "JarvisAutonomous::BackgroundAgentWakeLock"
            )).apply {
                // A-M8: non-reference-counted + timed acquire,
                // renewed by wakeLockRenewalRunnable before expiry
                // (re-acquire extends the timeout) — the old fixed
                // 4h acquire silently lapsed after 4 hours. NOTE:
                // WakeLock has no Kotlin-readable isReferenceCounted
                // property (setter only), so call setReferenceCounted
                // explicitly — property syntax does not compile here.
                setReferenceCounted(false)
                acquire(WAKE_LOCK_TIMEOUT_MS)
            }
            wakeLockHandler.removeCallbacks(wakeLockRenewalRunnable)
            wakeLockHandler.postDelayed(
                wakeLockRenewalRunnable, WAKE_LOCK_RENEWAL_MS
            )
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "JARVIS Background Autonomous Core",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps JARVIS active in background for voice commands & multi-part tasks"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
    }

    /**
     * 1.4.9 (Step 1g): FGS-type gating — phone crash 2026-11-03
     * 23:13:31 was "Unable to create service ... Starting FGS
     * with type microphone ... requires permissions". On SDK
     * 34+, startForeground() with the microphone type requires
     * RECORD_AUDIO already granted, else SecurityException —
     * and the old 2-arg startForeground() applied ALL manifest
     * types (microphone|specialUse), so ANY service start with
     * mic permission absent crashed onCreate (the 1.4.8
     * "verified N/A" verdict was wrong: onCreate never touches
     * RECORD_AUDIO, but the manifest microphone type alone
     * triggers the check). The manifest is the upper bound;
     * the runtime call picks a subset from it. So:
     * specialUse always (no runtime prerequisite); microphone
     * only when RECORD_AUDIO is currently granted. Every
     * startForeground on this service MUST go through
     * [startForegroundSafe], never the raw 2-arg call.
     */
    /**
     * 1.4.10 (Step 5): mic-in-use qualification. 1.4.9 qualified
     * on permission alone, so onCreate applied the microphone
     * type whenever RECORD_AUDIO was granted — even with the
     * loop OFF and wake-word OFF — which is a silent
     * microphone service (user brief: wake OFF = no mic
     * service) and Play-policy surface. Now the microphone
     * type applies ONLY when RECORD_AUDIO is granted AND the
     * mic is live (loop / wake session / one-shot, read live
     * from the manager, never from prefs). Every mic
     * transition refreshes (see refreshForegroundTypes), so
     * the type set always reflects live state.
     */
    private fun isMicInUse(): Boolean {
        if (!::micManager.isInitialized) return liveActive
        return micManager.isEnabled() ||
            micManager.isWakeActive() ||
            micManager.isOneShotActive() ||
            liveActive
    }

    private fun qualifiedForegroundTypes(): Int {
        var types = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        if (ContextCompat.checkSelfPermission(
                this, Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED && isMicInUse()
        ) {
            types = types or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        }
        return types
    }

    /**
     * WAVE-2 (§A): returns the ACTUALLY applied type set and
     * records it in [lastFgsTypes] — the pre-wave-2 bug was
     * that [refreshForegroundTypes] recorded the COMPUTED set
     * even when this fallback ran, so a report could show
     * "microphone|specialUse (mic live)" while the system type
     * was specialUse-only. Now a fallback logs FGS_TYPES_ACTUAL
     * with computed-vs-actual, and lastFgsTypes always holds
     * the real applied set (null when even specialUse-only
     * failed, i.e. no foreground state at all).
     */
    private fun startForegroundSafe(notification: Notification): Int? {
        val requested = qualifiedForegroundTypes()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, requested)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            lastFgsTypes = requested
            return requested
        } catch (e: Exception) {
            // TOCTOU (permission revoked between check and call)
            // or a background-start restriction: retry with
            // specialUse-only (no runtime prerequisite). If even
            // that fails, record and continue — a foreground
            // promotion must never crash service creation.
            JarvisStateRepository.addDiagnostic(
                "nav", "FGS_TYPE_FALLBACK",
                "JarvisForegroundService foreground start with qualified types failed (${e.javaClass.simpleName}) — retrying specialUse-only."
            )
            val fallback = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            val ok = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIFICATION_ID, notification, fallback)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            }
            if (ok.isSuccess) {
                lastFgsTypes = fallback
                JarvisStateRepository.addDiagnostic(
                    "nav", "FGS_TYPES_ACTUAL",
                    "JarvisForegroundService foreground types ACTUAL: specialUse-only " +
                        "(computed was " +
                        if (requested and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0) "microphone|specialUse" else "specialUse-only" +
                        " — fallback applied, computed record corrected)."
                )
                return fallback
            }
            ok.onFailure {
                JarvisStateRepository.addDiagnostic(
                    "nav", "FGS_START_FAILED",
                    "JarvisForegroundService foreground start failed even with specialUse-only (${it.javaClass.simpleName}) — service continues without foreground state."
                )
                // 1.28.5 (NS-6): the user never learns why the mic /
                // notification silently vanish — surface it once per
                // day (notification + chat line naming the fix).
                ChainFailureSurfacer.surface(
                    this,
                    ChainFailureSurfacer.KIND_FGS_START_FAILED,
                    "Jarvis foreground start fail",
                    "Jarvis foreground me start nahi ho pa raha — battery exemption allow karo " +
                        "(Settings → Battery → Jarvis → Unrestricted), warna mic aur notification band ho jayenge."
                )
            }
            // 1.4.13 G8 note: total failure leaves NO foreground
            // state, so record null (the docstring above already
            // promises this) instead of retaining the previous
            // set, which would suppress the next recovery's
            // change-only FGS_TYPES_APPLIED marker. Nothing
            // reads lastFgsTypes as truth beyond that marker's
            // prev comparison, so this is marker-only.
            lastFgsTypes = null
            return null
        }
    }

    /**
     * 1.4.9 (Step 1g): re-apply the qualified type set after a
     * mic start — the common case is a grant that arrived
     * AFTER onCreate (user grants RECORD_AUDIO in Settings,
     * then taps mic): onCreate started specialUse-only, and
     * only now does the service qualify for microphone.
     * Called only after micManager.start() returned true
     * (permission necessarily granted at that point).
     * 1.4.10 (Step 5): mic stop DOES downgrade now — a full
     * stop (loop off + wake off + no one-shot) drops to
     * specialUse-only on the next refresh. If wake restarts
     * after the stop, its start transition re-upgrades. The
     * type set is level-triggered, not edge-triggered: every
     * mic transition refreshes, so transient orderings
     * self-correct.
     */
    /**
     * R3.3: open MainActivity on the Trained tab with an overlay
     * action (add_doc / add_image / add_link) — MainActivity routes
     * it through the overlay-action flow and the Trained tab
     * launches the picker for it.
     */
    private fun openTrainedTab(action: String) {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OVERLAY_ACTION, action)
        }
        runCatching { startActivity(intent) }
    }

    /**
     * 1.38.0: open MainActivity on a tab (the app consumes the
     * request and shows the tab). Tab 1 = Permissions, tab 9 =
     * Trained.
     */
    private fun openAppTab(tab: Int) {
        JarvisStateRepository.requestOpenTab(tab)
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        runCatching { startActivity(intent) }
    }

    /** 1.38.0: open MainActivity on the Permissions tab (tab 1). */
    private fun openPermissionsTab() {
        openAppTab(1)
    }

    private fun refreshForegroundTypes() {
        // 2.4.8: har mic transition par wake faisla bhi taaza.
        refreshWakeLock248()
        // 1.4.10 (Step 5): change-only marker — refresh runs on
        // EVERY mic transition, so an every-call marker would
        // flood diagnostics. Only a changed type set is logged
        // (FGS_TYPES_APPLIED), which is what a phone report
        // needs to prove the mic-in-use rule.
        // WAVE-2 (§A): the APPLIED marker fires ONLY when the
        // actually-applied set (returned by startForegroundSafe)
        // equals the computed set AND changed — a fallback run
        // already logged FGS_TYPES_ACTUAL inside
        // startForegroundSafe and set lastFgsTypes to the real
        // specialUse-only set, so no APPLIED line can lie about it.
        val types = qualifiedForegroundTypes()
        val prev = lastFgsTypes
        val applied = startForegroundSafe(
            buildNotification("JARVIS Active — Listening in background")
        )
        if (applied != null && applied == types && applied != prev) {
            val micLive = applied and ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE != 0
            JarvisStateRepository.addDiagnostic(
                "nav", "FGS_TYPES_APPLIED",
                "Foreground types now: " +
                    if (micLive) "microphone|specialUse (mic live)"
                    else "specialUse-only (mic idle)"
            )
        }
    }

    // ---- 1.4.17 Live mode implementation ----
    // k1/P1: har session ka apna listener, pehchan token
    // bandha hua — purane session ka der se aaya event
    // (onEnded/onSetupComplete/frame/tool) naye session
    // ko nahi chhedega. Shared listener gaya.
    private fun liveListenerBanao(
        token: Long,
    ): GeminiLiveSession.Listener =
        object : GeminiLiveSession.Listener {
        private fun apnaEvent(): Boolean =
            GeminiBaat242.liveSessionEventSach(
                token, liveSessionToken)

        override fun onSetupComplete() {
            // P1: sirf apne session ka pehla
            // setupComplete — duplicate par capture/cap/
            // silence-checker dobara nahi banege.
            if (!GeminiBaat242.setupCompleteChale(
                    eventToken = token,
                    currentToken = liveSessionToken,
                    setupToken = liveSetupToken)
            ) {
                JarvisStateRepository.addDiagnostic(
                    "live", "LIVE_SETUP_STALE",
                    "Purana/duplicate setupComplete " +
                        "chhoda gaya (token mel nahi).")
                return
            }
            liveSetupToken = token
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_STARTED",
                "Live session ready (model gemini-4-live) — command tools + safe tools available."
            )
            lastLiveActivityMs = System.currentTimeMillis()
            // Section context Live ko mile (khaali dimaag nahi) +
            // free-tier sach line ek baar.
            runCatching {
                val lines = JarvisStateRepository.sectionChatLines()
                    .takeLast(6).joinToString("\n")
                if (lines.isNotBlank()) liveSession?.sendText(
                    "Pichhli baat ka context (yaad rakho):\n$lines")
            }
            // 2.4.2 P0: key dalte hi pehli awaaz — greeting
            // prompt Gemini ko, salaam Achernar awaaz me
            // aayega aur transcript se chat me dikhega
            // (shown=spoken). Send fail ho to wajah chat
            // me + fallback awaaz, chup kabhi nahi.
            if (pendingKeyGreetingGen >= 0L) {
                // SetupComplete par bol ke saaf kayam —
                // gen jo bhi ho, greeting ek hi baar.
                pendingGreetingEvent(
                    GeminiBaat242.PendingGreetingEvent
                        .SETUP_COMPLETE)
                val sent = runCatching {
                    liveSession?.sendText(
                        GeminiBaat242.greetingPrompt())
                }.getOrDefault(false) == true
                JarvisStateRepository.addDiagnostic(
                    "live", "LIVE_KEY_GREETING",
                    "Key greeting bheja=$sent.")
                if (!sent) {
                    val line = GeminiBaat242
                        .fallbackWajahLine(
                            GeminiBaat242.FallbackWajah
                                .LIVE_SEND_FAIL)
                    JarvisStateRepository.addChatMessage(
                        "Jarvis", line)
                    serviceScope.launch {
                        runCatching {
                            speakWrapped(line, "live-greeting-fail")
                        }
                    }
                }
            }
            if (!liveFreeTierShown) {
                liveFreeTierShown = true
                JarvisStateRepository.addChatMessage("Jarvis",
                    com.jarvis.autonomous.voice.GeminiLivePolicy
                        .freeTierLine())
            }
            serviceScope.launch {
                // Session beech me band/badla ho to cap/
                // silence is token ke liye na bane.
                if (!apnaEvent()) return@launch
                if (!liveCaptureRunning) startLiveCapture()
                liveCapRunnable?.let { wakeLockHandler.removeCallbacks(it) }
                val cap = Runnable {
                    // k1: cap sirf apne session ko band kare.
                    if (apnaEvent()) {
                        serviceScope.launch {
                            stopLiveInternal(
                                GeminiLiveSession.EndKind.CAP, fallback = true
                            )
                        }
                    }
                }
                liveCapRunnable = cap
                wakeLockHandler.postDelayed(cap, liveCapMs)
                // 120s khamoshi par session band (quota/battery).
                val silenceCheck = object : Runnable {
                    override fun run() {
                        // k1/P1: purane session ka checker
                        // naye ko na band kare, dobara
                        // post bhi na ho.
                        if (!liveActive || !apnaEvent()) return
                        if (com.jarvis.autonomous.voice.GeminiLivePolicy
                                .shouldCloseForSilence(
                                    lastLiveActivityMs,
                                    System.currentTimeMillis())) {
                            serviceScope.launch {
                                stopLiveInternal(
                                    GeminiLiveSession.EndKind.TIMEOUT,
                                    fallback = true)
                            }
                        } else {
                            wakeLockHandler.postDelayed(this, 15_000L)
                        }
                    }
                }
                wakeLockHandler.postDelayed(silenceCheck, 15_000L)
            }
        }

        override fun onAudioFrame(pcm: ByteArray) {
            if (!liveActive || !apnaEvent()) return
            // 2.4.2 P1 asal signal: pehla Live audio frame
            // ek hi baar tick kare.
            if (GeminiBaat242.pehlaFrameSignal(
                    liveAwaazSignalHua)
            ) {
                liveAwaazSignalHua = true
                PhoneTest242.signal(
                    this@JarvisForegroundService, "live_awaaz")
                // G2: achernar tick session start par
                // bandhi validated awaaz par — frame ke
                // samay ka pref nahi (beech me pref badle
                // to galat tick/miss nahi).
                if (GeminiBaat242.achernarTickSach(liveSessionVoiceName)) {
                    PhoneTest242.signal(
                        this@JarvisForegroundService,
                        "achernar_awaaz")
                }
            }
            liveAudioBytesTurn += pcm.size
            // 2.3.6 L1: Gemini Live awaaz stream tap (listener ho
            // tabhi; playback rasta bilkul nahi badla)
            com.jarvis.autonomous.live.LiveVoiceTap.offer(pcm)
            livePlaybackQueue.offer(pcm)
            if (!liveModelSpeaking) {
                liveModelSpeaking = true
                JarvisStateRepository.setPlaybackState(
                    com.jarvis.autonomous.data.PlaybackState.SPEAKING
                )
            }
        }

        override fun onInterrupted() {
            if (!apnaEvent()) return
            interruptLivePlayback()
        }

        override fun onToolCall(callId: String, name: String, argsJson: String) {
            // k1: purane session ka tool call naye par nahi.
            if (!apnaEvent()) return
            // R3.6: dispatch through the engine (gate-checked) and
            // answer EVERY call with a function response — even a
            // refusal, or the model's turn stalls. Runs in the
            // service scope; the session continues on the response.
            val job = serviceScope.launch {
                if (!apnaEvent()) return@launch
                val session = liveSession ?: return@launch
                if (name == "translate_mode") {
                    // 2.3.0: asal Translate session switch.
                    val lang = runCatching {
                        org.json.JSONObject(argsJson)
                            .optString("target_language", "en")
                    }.getOrDefault("en")
                    session.sendFunctionResponse(callId, name,
                        "OK: " + com.jarvis.autonomous.voice
                            .GeminiLivePolicy.translateSachLine(lang),
                        scheduling = "INTERRUPT")
                    // P3: translate switch session origin
                    // wahi rakhe (stop se pehle pakdo).
                    val originSettingsSe = liveSessionSettingsSe
                    stopLiveInternal(
                        GeminiLiveSession.EndKind.MANUAL, fallback = false)
                    startLive(
                        com.jarvis.autonomous.voice.GeminiLivePolicy
                            .Mode.TRANSLATE, lang,
                        settingsSe = originSettingsSe)
                    return@launch
                }
                lastLiveActivityMs = System.currentTimeMillis()
                if (name == "stop_current_task") {
                    // STOP asal cancel: baki chalte Live tool
                    // job turant rukein (khud wala nahi, warna
                    // jawab hi nahi jayega).
                    liveToolJobs.entries
                        .filter { it.key != callId }
                        .forEach { liveToolJobs.remove(it.key)
                            ?.cancel() }
                }
                val result = runCatching {
                    agentEngine?.executeLiveTool(name, argsJson)
                }.getOrNull() ?: "ERROR: engine available nahi hai."
                liveToolJobs.remove(callId)
                // 2.3.5: haath tool ka result turant bolo
                // (INTERRUPT), lambe kaam WHEN_IDLE rahein.
                session.sendFunctionResponse(
                    callId, name, result,
                    scheduling = if (com.jarvis.autonomous.agent
                            .LiveHaathPolicy.interruptResult(name))
                        "INTERRUPT" else "WHEN_IDLE")
            }
            liveToolJobs[callId] = job
        }

        override fun onEnded(kind: GeminiLiveSession.EndKind) {
            // k1: purane session ka natural-end der se
            // aaye to naya session fallback se band na ho.
            if (!apnaEvent()) {
                JarvisStateRepository.addDiagnostic(
                    "live", "LIVE_ENDED_STALE",
                    "Purane session ka onEnded chhoda " +
                        "gaya (token mel nahi).")
                return
            }
            serviceScope.launch {
                // Launch tak session badal gaya ho to
                // bhi naya na band ho.
                if (apnaEvent()) {
                    stopLiveInternal(kind, fallback = true)
                }
            }
        }

        // 2.3.0 shown=spoken: Live transcript chat me dikhega.
        override fun onTranscript(isInput: Boolean, text: String) {
            if (!apnaEvent()) return
            lastLiveActivityMs = System.currentTimeMillis()
            synchronized(liveTranscriptBuf) {
                liveTranscriptBuf[isInput] =
                    com.jarvis.autonomous.agent.MissFix231Policy
                        .transcriptJoin(
                            liveTranscriptBuf[isInput].orEmpty(), text)
            }
        }

        override fun onUsage(totalTokens: Long) {
            if (!apnaEvent()) return
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_USAGE", "tokens=$totalTokens")
        }

        override fun onToolCallCancellation(ids: List<String>) {
            if (!apnaEvent()) return
            // Asal cancel: chalta tool coroutine ruke, purana
            // result baad me function-response ban kar na jaye.
            ids.forEach { id -> liveToolJobs.remove(id)?.cancel() }
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_TOOL_CANCELLED",
                "barge-in se radd calls=${ids.size}")
        }

        override fun onResumptionHandle(handle: String) {
            if (!apnaEvent()) return
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_RESUMPTION", "handle mila (value log nahi)")
        }

        override fun onTurnComplete() {
            if (!apnaEvent()) return
            // Checker A-MAJOR1: turn poora hona Live band
            // NAHI hai — watcher/audio-stream yahan band
            // karne se dusre turn se screen-frame ruk jata
            // tha. Dono asal band stopLiveInternal me hai.
            flushLiveTranscript()
        }
    }

    private fun flushLiveTranscript() {
        val snapshot = synchronized(liveTranscriptBuf) {
            val copy = liveTranscriptBuf.toMap()
            liveTranscriptBuf.clear()
            copy
        }
        snapshot[true]?.takeIf { it.isNotBlank() }?.let {
            JarvisStateRepository.addChatMessage("You", it)
        }
        snapshot[false]?.takeIf { it.isNotBlank() }?.let { line ->
            JarvisStateRepository.addChatMessage("Jarvis", line)
            // 2.3.5 root: message dikha par Live awaaz nahi
            // aayi to wahi line Swara se bolo — chup kabhi nahi.
            if (com.jarvis.autonomous.agent.RootFix235
                    .liveTurnNeedsSwara(line, liveAudioBytesTurn)) {
                JarvisStateRepository.addDiagnostic(
                    "live", "LIVE_NO_AUDIO_SWARA",
                    "Live transcript aaya, audio frame nahi — " +
                        "Swara se wahi line boli gayi.")
                serviceScope.launch {
                    runCatching {
                        speakWrapped(
                            com.jarvis.autonomous.agent.RootFix235
                                .liveNoAudioLine() + " " + line,
                            "live-no-audio-swara")
                    }
                }
            }
        }
        liveAudioBytesTurn = 0L
    }

    /**
     * 1.4.17: starts a Live session. Gates (refusals only log
     * + reset the persisted toggle — they never speak, except
     * the cooldown and task-running refusals, which speak
     * their exact strings):
     * already live, a task already running, provider != GEMINI
     * or blank Gemini key, mic loop off, or within
     * GeminiBaat242.LIVE_COOLDOWN_MS (15s) of a
     * fallback end. A task-running refusal never cancels the
     * running task. The task gate is also re-checked inside
     * the start coroutine just before pauseForLive(), to close
     * the race where a task starts during the "Live mode on
     * hai" speak window. On the normal
     * path the LIVE_STARTED line is spoken FIRST via
     * speakWrapped — it serialises behind any in-flight speak,
     * so by its return VoiceManager is not mid-speak (the
     * entry assert), and the mic speaking state is clear. Then
     * pauseForLive hands the mic over (pump-drain proven
     * there); Live AudioRecord + AudioTrack are created only
     * after the pump is proven dead. Capture starts only after
     * setupComplete (see liveListenerBanao). This never touches
     * speakMutex state, LlmClient, modelName, the fallback
     * chain, or provider handling — Live reads ONLY
     * prefs.apiKey, plus the provider gate above.
     */
    private fun startLive(
        mode: com.jarvis.autonomous.voice.GeminiLivePolicy.Mode =
            com.jarvis.autonomous.voice.GeminiLivePolicy.Mode.LIVE,
        targetLanguage: String = "en",
        // P3: session origin — settings/key-card rasta
        // true, mic-tap false. STOP tick sach isi par.
        settingsSe: Boolean = false
    ) {
        liveVoiceMode = mode
        liveTargetLanguage = targetLanguage
        if (liveActive) {
            // 2.4.3 L1: already-live par pending chhuo nahi
            // — send-fail/setup-baki wala greeting usi
            // session ke setupComplete ka hai.
            pendingGreetingEvent(
                GeminiBaat242.PendingGreetingEvent
                    .ALREADY_LIVE_RAHE)
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_ALREADY",
                "Live start ignored: a Live session is already active."
            )
            return
        }
        if (GeminiBaat242.liveStartChalRaha(
                liveStartInFlightGen, liveStartGen)
        ) {
            // Checker M2: isi generation ka start pehle se
            // chal raha hai (async window) — dusra coroutine
            // launch hua to dono pauseForLive/session
            // banayenge, pehla session/record leak hoga.
            // Pending greeting usi chal rahe start ki hai,
            // chhuo nahi (already-live wala sach). Nayi key
            // yahan aati hi nahi: ACTION handler restart se
            // gen badha ke purana start abort kar chuka
            // hota hai, tab ye guard nahi rokta.
            pendingGreetingEvent(
                GeminiBaat242.PendingGreetingEvent
                    .ALREADY_LIVE_RAHE)
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_START_IN_FLIGHT",
                "Live start ignored: isi generation ka " +
                    "start pehle se chal raha hai."
            )
            return
        }
        if (agentEngine.isTaskRunning()) {
            // 2.4.3 L1: refusal par pending greeting saaf.
            pendingGreetingEvent(
                GeminiBaat242.PendingGreetingEvent.REFUSAL)
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_TASK_RUNNING",
                "Live refused: a task is already running — let it finish or stop it first, then turn Live on."
            )
            // P2 shown=spoken: line chat me bhi, awaaz me bhi.
            val line = "Ek kaam abhi chal raha hai — pehle use poora hone do ya roko, phir Live on karo."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            serviceScope.launch {
                runCatching {
                    speakWrapped(line, "live-task-running")
                }
            }
            return
        }
        if (!isNetworkAvailable()) {
            pendingGreetingEvent(
                GeminiBaat242.PendingGreetingEvent.REFUSAL)
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_REFUSED",
                "Live refused: net nahi hai — fallback pehle se."
            )
            // 2.4.3 L1: NO_NET wajah ka asal caller.
            val line = GeminiBaat242.fallbackWajahLine(
                GeminiBaat242.FallbackWajah.NO_NET)
            JarvisStateRepository.addChatMessage("Jarvis", line)
            serviceScope.launch {
                runCatching { speakWrapped(line, "live-no-net") }
            }
            return
        }
        if (prefs.apiKey.isBlank()) {
            pendingGreetingEvent(
                GeminiBaat242.PendingGreetingEvent.REFUSAL)
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_REFUSED",
                "Live refused: apni Gemini key nahi hai — fallback."
            )
            // 2.4.3 L1: NO_KEY wajah ka asal caller.
            val line = GeminiBaat242.fallbackWajahLine(
                GeminiBaat242.FallbackWajah.NO_KEY)
            JarvisStateRepository.addChatMessage("Jarvis", line)
            serviceScope.launch {
                runCatching { speakWrapped(line, "live-no-key") }
            }
            return
        }
        if (!::micManager.isInitialized || !micManager.isEnabled()) {
            // 2.4.2 P0 jad: ye refusal pehle sirf diagnostic
            // tha — user ko chup milti thi. Ab sach line
            // chat me bhi, fallback awaaz me bhi.
            pendingGreetingEvent(
                GeminiBaat242.PendingGreetingEvent.REFUSAL)
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_REFUSED",
                "Live refused: mic loop is off — pehle mic on karo, phir Live on karo."
            )
            val line = GeminiBaat242.fallbackWajahLine(
                GeminiBaat242.FallbackWajah.MIC_OFF)
            JarvisStateRepository.addChatMessage("Jarvis", line)
            serviceScope.launch {
                runCatching { speakWrapped(line, "live-mic-off") }
            }
            return
        }
        val nowMs = System.currentTimeMillis()
        // P2: asal seema 15s (LIVE_COOLDOWN_MS) — diagnostic
        // aur line dono wahi sach, purana jhooth gaya.
        if (GeminiBaat242.cooldownRokaSach(
                lastLiveFallbackMs, nowMs)) {
            pendingGreetingEvent(
                GeminiBaat242.PendingGreetingEvent.REFUSAL)
            JarvisStateRepository.addDiagnostic(
                "live", "LIVE_COOLDOWN",
                "Live re-toggle refused within " +
                    "${GeminiBaat242.LIVE_COOLDOWN_MS / 1000}s " +
                    "of a fallback end."
            )
            // P2 shown=spoken: chat me bhi, awaaz me bhi.
            val line = "Live abhi thodi der ke liye band hai — kuch second baad phir try karo."
            JarvisStateRepository.addChatMessage("Jarvis", line)
            serviceScope.launch {
                runCatching {
                    speakWrapped(line, "live-cooldown")
                }
            }
            return
        }
        val startGen = liveStartGen
        // Checker M2: launch se PEHLE inFlight nishaan —
        // async window me nayi key/double-start isi se
        // pehchana jayega. Finally me sirf apni
        // generation ka nishaan saaf hoga, purana abort
        // hua coroutine naye start ka nishaan nahi
        // mitayega (liveStartInFlightKhatam).
        liveStartInFlightGen = startGen
        // P3: origin start ke saath bandha — async window
        // me STOP aaye to tick sach isi par hoga.
        liveSessionSettingsSe = settingsSe
        serviceScope.launch {
            try {
                // 2.4.2 P0: key greeting pending ho to pehli
                // awaaz Gemini ki hi ho — purani fallback
                // awaaz ki pre-line skip.
                if (pendingKeyGreetingGen < 0L) {
                    runCatching {
                        speakWrapped(
                            com.jarvis.autonomous.agent.Skydive213Policy.liveTruthLine(),
                            "live-started"
                        )
                    }
                }
                // Manual stop bolte beech aaya ho to ye start ruke —
                // par default pref waisa hi rahega, agla tap phir Live.
                if (liveStartGen != startGen) {
                    // 2.4.3 L1: async abort par pending saaf.
                    pendingGreetingEvent(
                        GeminiBaat242.PendingGreetingEvent.ABORT,
                        eventGen = startGen)
                    return@launch
                }
                // A STOP sent while the line above was speaking
                // (Save OFF, overlay tap, mic-off) already flipped
                // the persisted toggle off while no live state
                // existed yet — honour it instead of starting a
                // session the user just cancelled. This is the only
                // interleave window: everything after this point in
                // the coroutine runs synchronously on Main.
                if (!prefs.liveModeEnabled) {
                    pendingGreetingEvent(
                        GeminiBaat242.PendingGreetingEvent.ABORT,
                        eventGen = startGen)
                    liveSessionSettingsSe = false
                    return@launch
                }
                // Second task-gate check: a task may have started
                // during the "Live mode on hai" speak above. Refuse
                // the same way (diagnostic + spoken refusal, toggle
                // reset, running task untouched) — no snapshot exists
                // yet, so there is nothing to resume or abort.
                if (agentEngine.isTaskRunning()) {
                    pendingGreetingEvent(
                        GeminiBaat242.PendingGreetingEvent.ABORT,
                        eventGen = startGen)
                    JarvisStateRepository.addDiagnostic(
                        "live", "LIVE_TASK_RUNNING",
                        "Live refused: a task started during Live start — let it finish or stop it first, then turn Live on."
                    )
                    // P2 shown=spoken: chat + awaaz dono.
                    val line = "Ek kaam abhi chal raha hai — pehle use poora hone do ya roko, phir Live on karo."
                    JarvisStateRepository.addChatMessage(
                        "Jarvis", line)
                    liveSessionSettingsSe = false
                    runCatching {
                        speakWrapped(line, "live-task-running")
                    }
                    return@launch
                }
                val snapshot = runCatching { micManager.pauseForLive() }.getOrNull()
                if (snapshot == null) {
                    // Loop-off race, or pump-stuck abort (the pause
                    // already restored the loop on the stuck path).
                    abortLiveStart(null, startGen)
                    return@launch
                }
                val record = createLiveRecord()
                if (record == null) {
                    abortLiveStart(snapshot, startGen)
                    return@launch
                }
                val track = createLiveTrack()
                if (track == null) {
                    runCatching { record.stop() }
                    runCatching { record.release() }
                    abortLiveStart(snapshot, startGen)
                    return@launch
                }
                liveSnapshot = snapshot
                liveRecord = record
                liveTrack = track
                // 1.68.0 (§7.3, F9): the Live mic goes through the
                // arbiter. Ownership starts HERE — after the loop was
                // suspended by pauseForLive (the acquire's LOOP→
                // GEMINI_LIVE special case records the handover without
                // stopping the loop again). A refusal (CALL / a live
                // stream owns the mic) aborts the start and the loop
                // is restored from the snapshot.
                if (!micArbiter.acquire(MicOwner.GEMINI_LIVE)) {
                    // G3: record/track identity ke saath —
                    // abort unhe stop/release karega, field
                    // stale nahi bachege.
                    abortLiveStart(snapshot, startGen,
                        record = record, track = track)
                    return@launch
                }
                liveActive = true
                // 2.4.2 P0: naya session — pehla frame signal
                // phir se ek baar jayega.
                liveAwaazSignalHua = false
                JarvisStateRepository.setCurrentStepInfo("Live mode — baat chal rahi hai")
                refreshForegroundTypes()
                startLivePlayback()
                val session = GeminiLiveSession()
                liveSession = session
                currentLiveSession = session
                // k1/G2: session pehchan token + start par
                // bandhi validated awaaz. Session asal me
                // yahi awaaz leta hai (galat/khaali pref
                // validate se Achernar) — tick bhi isi par.
                val sessionToken = ++liveSessionTokenAgla
                liveSessionToken = sessionToken
                liveSetupToken = 0L
                val sessionVoiceName =
                    com.jarvis.autonomous.voice.LiveVoice232.validate(
                        prefs.liveVoiceName)
                liveSessionVoiceName = sessionVoiceName
                // B1 checker-fix: YouTube viewer chat is tool-wale
                // Live session me kabhi inject nahi hoga (public
                // prompt-injection). Chat jawab LLM+Swara hi hai.
                val ok = runCatching {
                    session.start(prefs.apiKey,
                        liveListenerBanao(sessionToken),
                        liveVoiceMode, liveTargetLanguage,
                        voiceName = sessionVoiceName)
                }.getOrDefault(false)
                if (!ok) {
                    stopLiveInternal(
                        GeminiLiveSession.EndKind.ERROR, fallback = true
                    )
                }
            } finally {
                liveStartInFlightGen = GeminiBaat242
                    .liveStartInFlightKhatam(
                        liveStartInFlightGen, startGen)
            }
        }
    }

    /**
     * 1.4.17: failed-start path — no session ever became live,
     * so there is no cap/queue to tear down: resume the
     * loop (when a snapshot exists), mark the cooldown, and
     * speak the generic fallback AFTER the loop resumes.
     * G3: poori safai — field me rakhe apne record/track
     * stop/release, stale field saaf, snapshot ek hi baar
     * resume (dobara resume kabhi nahi). Identity se
     * faisla (abortSafaiPlan): purana abort naye session
     * ke field na chhede.
     */
    private fun abortLiveStart(
        snapshot: AlwaysOnMicManager.LivePauseSnapshot?,
        startGen: Long,
        record: AudioRecord? = null,
        track: AudioTrack? = null,
    ) {
        // 2.4.3 L1: snapshot/record/track/arbiter fail sab
        // yahi se guzarte hain — pending greeting saaf,
        // purani greeting baad me achanak nahi.
        // Checker M3: saaf sirf isi start ki generation —
        // beech me nayi key ki pending bandh chuki ho to
        // wo is abort se nahi mitegi.
        pendingGreetingEvent(
            GeminiBaat242.PendingGreetingEvent.ABORT,
            eventGen = startGen)
        val plan = GeminiBaat242.abortSafaiPlan(
            snapshotHai = snapshot != null,
            snapshotFieldMe = snapshot != null &&
                liveSnapshot === snapshot,
            fieldSnapshotHai = liveSnapshot != null,
            recordFieldMe = record != null &&
                liveRecord === record,
            trackFieldMe = track != null &&
                liveTrack === track)
        if (plan.recordBand) {
            val r = liveRecord
            liveRecord = null
            runCatching { r?.stop() }
            runCatching { r?.release() }
        }
        if (plan.trackBand) {
            val t = liveTrack
            liveTrack = null
            runCatching { t?.stop() }
            runCatching { t?.flush() }
            runCatching { t?.release() }
        }
        // Snapshot field resume se PEHLE saaf — beech me
        // stopLiveInternal aaye to wahi snapshot dobara
        // resume nahi hoga.
        if (plan.snapshotFieldSaaf) liveSnapshot = null
        // Session pehchan bhi saaf: abort ke baad koi
        // stale token/awaaz/origin na bache. (Session
        // bana hi nahi tha is rasta par; field me dusra
        // session ho to uski pehchan plan ke identity
        // sach se bachi rehti hai — yahan sirf tab saaf
        // jab koi session field me nahi hai.)
        if (liveSession == null && startGen == liveStartGen) {
            liveSessionToken = 0L
            liveSetupToken = 0L
            liveSessionVoiceName = null
            liveSessionSettingsSe = false
        }
        if (plan.snapshotResume && snapshot != null) {
            runCatching { micManager.resumeFromLive(snapshot) }
            refreshForegroundTypes()
        }
        lastLiveFallbackMs = System.currentTimeMillis()
        JarvisStateRepository.addDiagnostic(
            "live", "LIVE_FALLBACK_ERROR",
            "Live start failed before setup — normal mic restored."
        )
        // 2.4.3 L1: LIVE_FAIL wajah ka asal caller —
        // shown=spoken, chat + fallback awaaz dono.
        val line = GeminiBaat242.fallbackWajahLine(
            GeminiBaat242.FallbackWajah.LIVE_FAIL)
        JarvisStateRepository.addChatMessage("Jarvis", line)
        serviceScope.launch {
            runCatching {
                speakWrapped(line, "live-fallback")
            }
        }
    }

    /**
     * 1.4.17: ends a Live session on EVERY path (toggle OFF,
     * overlay tap, mic-off, destroy, 9-min cap, goAway, any
     * error). Order is fixed: cancel the cap, stop + release
     * the Live AudioRecord and AudioTrack, cancel the Live WS,
     * THEN resume the loop from the snapshot in a finally —
     * the fallback line is spoken only AFTER the loop resumes.
     * Manual ends (fallback=false) speak nothing, set no
     * cooldown, and reset the persisted toggle. Fallback ends
     * set the 15s cooldown (LIVE_COOLDOWN_MS) and speak the
     * exact string
     * for the kind. ACTION_STOP_TASK deliberately never calls
     * this. Idempotent: a second call with no live state is a
     * no-op (the session's own onEnded cannot re-enter after
     * stop(), which clears liveSession first).
     */
    private fun stopLiveInternal(
        kind: GeminiLiveSession.EndKind,
        fallback: Boolean,
        resumeLoop: Boolean = true,
        refreshTypes: Boolean = true
    ) {
        // Manual ends reset the persisted toggle FIRST, even
        // when no live state exists yet (a stop sent while the
        // STARTED line was still speaking): the start coroutine
        // re-checks this flag after the speak and aborts.
        // 2.3.1: manual stop session band kare, default nahi.
        if (!fallback) liveStartGen++
        // 2.4.2 P0: band session ka greeting pending na rahe.
        // Checker M3: STOP hamesha saaf kayam (gen jo bhi
        // ho) — uske BAAD bandhi nayi pending isse nahi
        // mitegi kyunki ye call usse pehle ki hai, aur
        // purane coroutine ka abort apni gen se bandha hai.
        // InFlight nishaan yahan nahi chhuta: manual stop
        // ka gen-bump use stale bana deta hai, coroutine
        // apne finally me sirf apna nishaan saaf karega.
        pendingGreetingEvent(
            GeminiBaat242.PendingGreetingEvent.STOP)
        if (!liveActive && liveSession == null && liveSnapshot == null) {
            // k1/G3: stale pehchan bachi na rahe — purana
            // event ab token 0 se kabhi sach nahi hoga.
            liveSessionToken = 0L
            liveSetupToken = 0L
            liveSessionVoiceName = null
            return
        }
        liveActive = false
        // k1: pehchan pehle saaf — band hote session ke
        // der se aaye event naye ko na chhedein.
        liveSessionToken = 0L
        liveSetupToken = 0L
        liveSessionVoiceName = null
        liveSessionSettingsSe = false
        liveCapRunnable?.let { wakeLockHandler.removeCallbacks(it) }
        liveCapRunnable = null
        liveCaptureRunning = false
        val record = liveRecord
        liveRecord = null
        runCatching { record?.stop() }
        runCatching { record?.release() }
        runCatching { liveCaptureThread?.join(1000L) }
        liveCaptureThread = null
        livePlaybackRunning = false
        livePlaybackQueue.clear()
        val track = liveTrack
        liveTrack = null
        runCatching { track?.stop() }
        runCatching { track?.flush() }
        runCatching { track?.release() }
        runCatching { livePlaybackThread?.join(1000L) }
        livePlaybackThread = null
        flushLiveTranscript()
        liveToolJobs.values.forEach { it.cancel() }
        liveToolJobs.clear()
        // Checker A-MAJOR1 asal jagah: Live band par,
        // session stop se PEHLE audio flush + screen
        // watcher band (har turn par nahi).
        runCatching { liveSession?.sendAudioStreamEnd() }
        if (::agentEngine.isInitialized) {
            runCatching { agentEngine.stopLiveWatch248() }
        }
        liveSession?.stop()
        liveSession = null
        currentLiveSession = null
        runCatching {
            val am = getSystemService(Context.AUDIO_SERVICE)
                as android.media.AudioManager
            if (am.mode == android.media.AudioManager.MODE_IN_COMMUNICATION) {
                am.mode = android.media.AudioManager.MODE_NORMAL
            }
        }
        val snapshot = liveSnapshot
        liveSnapshot = null
        liveModelSpeaking = false
        JarvisStateRepository.setPlaybackState(
            com.jarvis.autonomous.data.PlaybackState.IDLE
        )
        JarvisStateRepository.setCurrentStepInfo("Ready — Say 'Hey Jarvis' or tap the Core")
        if (resumeLoop && snapshot != null && ::micManager.isInitialized) {
            runCatching { micManager.resumeFromLive(snapshot) }
        }
        // 1.68.0 (§7.3): the single funnel for ending Live — the
        // loop was already resumed from the snapshot above, so the
        // arbiter just forgets the GEMINI_LIVE ownership (no
        // second restore). Every end path (manual, mic-off,
        // destroy, cap, error) flows through here. If the loop is
        // running again, it owns the mic — recorded, so a later
        // hold arbitrates against it instead of thinking the mic
        // is free. (Mic-off mid-Live leaves enabled false, so
        // nothing is re-acquired — mic-off wins.)
        if (::micArbiter.isInitialized) {
            micArbiter.abandon(MicOwner.GEMINI_LIVE)
            if (resumeLoop && snapshot != null && ::micManager.isInitialized &&
                micManager.isEnabled()
            ) {
                micArbiter.acquire(MicOwner.LOOP)
            }
        }
        if (refreshTypes) refreshForegroundTypes()
        JarvisStateRepository.addDiagnostic(
            "live", "LIVE_ENDED",
            "Live ended reason=$kind fallback=$fallback."
        )
        if (!fallback) {
            return
        }
        lastLiveFallbackMs = System.currentTimeMillis()
        // 2.4.3 L1: wajah line ka ek sach — KEY_GALAT /
        // PROJECT_PERMISSION / QUOTA / else LIVE_FAIL sab
        // GeminiBaat242.fallbackWajahLine se, chat me bhi
        // dikhe aur fallback awaaz bole (shown=spoken).
        // Purani GeminiLivePolicy.errorLine gayi.
        // P2 shown=spoken bandish se: har fallback
        // line chat me bhi dikhe, awaaz me bhi bole —
        val (text, code) = when (kind) {
            GeminiLiveSession.EndKind.CAP,
            GeminiLiveSession.EndKind.LIMIT -> Pair(
                "Live limit par pahunch gaya hai — normal mic par wapas aa gaya hoon. Thodi der baad phir Live try karna.",
                "LIVE_FALLBACK_LIMIT"
            )
            GeminiLiveSession.EndKind.KEY_GALAT -> Pair(
                GeminiBaat242.fallbackWajahLine(
                    GeminiBaat242.FallbackWajah.KEY_GALAT),
                "LIVE_FALLBACK_KEY"
            )
            GeminiLiveSession.EndKind.PROJECT_PERMISSION -> Pair(
                GeminiBaat242.fallbackWajahLine(
                    GeminiBaat242.FallbackWajah
                        .PROJECT_PERMISSION),
                "LIVE_FALLBACK_PERMISSION"
            )
            GeminiLiveSession.EndKind.QUOTA -> Pair(
                GeminiBaat242.fallbackWajahLine(
                    GeminiBaat242.FallbackWajah.QUOTA),
                "LIVE_FALLBACK_QUOTA"
            )
            GeminiLiveSession.EndKind.NETWORK -> Pair(
                "Live connection toot gaya hai — normal mic par wapas aa gaya hoon.",
                "LIVE_FALLBACK_NETWORK"
            )
            GeminiLiveSession.EndKind.GOAWAY,
            GeminiLiveSession.EndKind.TIMEOUT -> Pair(
                "Live session khatam ho gayi hai — normal mic par wapas aa gaya hoon.",
                "LIVE_FALLBACK_TIMEOUT"
            )
            else -> Pair(
                GeminiBaat242.fallbackWajahLine(
                    GeminiBaat242.FallbackWajah.LIVE_FAIL),
                "LIVE_FALLBACK_ERROR"
            )
        }
        JarvisStateRepository.addDiagnostic("live", code, "Live fallback shown+spoken after loop resume.")
        JarvisStateRepository.addChatMessage("Jarvis", text)
        serviceScope.launch {
            runCatching { speakWrapped(text, "live-fallback") }
        }
    }

    private fun createLiveRecord(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            16_000, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val record = runCatching {
            AudioRecord(
                // 2.3.0 echo: VOICE_COMMUNICATION + AEC/NS/AGC
                // (VOICE_RECOGNITION par canceller arm nahi hota).
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                16_000, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, minBuf * 2
            )
        }.getOrNull()
        if (record == null || record.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { record?.release() }
            return null
        }
        // 2.3.0 echo: AEC+NS+AGC audio session par (device support
        // check karke). Vivo par asal asar phone test hi batayega.
        runCatching {
            val sessionId = record.audioSessionId
            if (android.media.audiofx.AcousticEchoCanceler.isAvailable()) {
                android.media.audiofx.AcousticEchoCanceler
                    .create(sessionId)?.enabled = true
            }
            if (android.media.audiofx.NoiseSuppressor.isAvailable()) {
                android.media.audiofx.NoiseSuppressor
                    .create(sessionId)?.enabled = true
            }
            if (android.media.audiofx.AutomaticGainControl.isAvailable()) {
                android.media.audiofx.AutomaticGainControl
                    .create(sessionId)?.enabled = true
            }
            val am = getSystemService(Context.AUDIO_SERVICE)
                as android.media.AudioManager
            am.mode = android.media.AudioManager.MODE_IN_COMMUNICATION
        }
        return record
    }

    private fun createLiveTrack(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(
            24_000, AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(24_000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBuf * 4)
                .build()
        }.getOrNull()
        if (track == null || track.state != AudioTrack.STATE_INITIALIZED) {
            runCatching { track?.release() }
            return null
        }
        runCatching { track.play() }
        return track
    }

    private fun startLiveCapture() {
        val record = liveRecord ?: return
        runCatching { record.startRecording() }
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            serviceScope.launch {
                stopLiveInternal(
                    GeminiLiveSession.EndKind.ERROR, fallback = true
                )
            }
            return
        }
        liveCaptureRunning = true
        val thread = Thread {
            val buf = ByteArray(3200)
            try {
                while (liveCaptureRunning) {
                    val read = runCatching { record.read(buf, 0, buf.size) }
                        .getOrDefault(-1)
                    if (read > 0) {
                        liveSession?.sendPcm(buf, read)
                    } else if (read < 0) {
                        break
                    }
                }
            } catch (_: Exception) {
                // Capture death ends via the session watchdog /
                // cap path; never throws out of the thread.
            }
        }
        liveCaptureThread = thread
        thread.start()
    }

    private fun startLivePlayback() {
        val track = liveTrack ?: return
        livePlaybackRunning = true
        val thread = Thread {
            while (livePlaybackRunning) {
                val chunk = runCatching {
                    livePlaybackQueue.poll(
                        100, java.util.concurrent.TimeUnit.MILLISECONDS
                    )
                }.getOrNull() ?: continue
                runCatching { track.write(chunk, 0, chunk.size) }
                if (livePlaybackQueue.isEmpty() && liveModelSpeaking) {
                    liveModelSpeaking = false
                    JarvisStateRepository.setPlaybackState(
                        com.jarvis.autonomous.data.PlaybackState.IDLE
                    )
                }
            }
        }
        livePlaybackThread = thread
        thread.start()
    }

    /**
     * 1.4.17 server-native interruption: stop the Live
     * AudioTrack at once, drop the ENTIRE pending PCM queue,
     * keep capturing (mic thread untouched, no activity_end
     * sent — the session protocol has none). NEVER touches
     * BargeInDetector, TurnDetector, VoiceManager.stopSpeaking,
     * or micManager.setSpeaking on this path.
     */
    private fun interruptLivePlayback() {
        val track = liveTrack ?: return
        livePlaybackQueue.clear()
        runCatching { track.stop() }
        runCatching { track.flush() }
        runCatching { track.play() }
        liveModelSpeaking = false
        JarvisStateRepository.setPlaybackState(
            com.jarvis.autonomous.data.PlaybackState.IDLE
        )
        JarvisStateRepository.addDiagnostic(
            "live", "LIVE_INTERRUPTED",
            "Server interruption: model audio stopped, pending queue dropped, mic capture continues."
        )
    }

    private fun buildNotification(statusText: String): Notification {
        // 1.4.21 Agent Mode: while a plan runs, the notification
        // shows the current activity instead of the generic
        // listening line (visual only, no sound/vibration change).
        // R1 (no-step): plain words only — no count, no "Plan N/M".
        // The text is derived from the repository plan flow at
        // build time, so every re-issue of the notification picks
        // up the latest activity; a completed plan falls back to
        // the passed-in status text.
        val planView = JarvisStateRepository.planState.value
        val effectiveStatusText = if (planView != null && !planView.completed) {
            val current = planView.steps.firstOrNull { it.state == PlanState.RUNNING }
                ?: planView.steps.firstOrNull { it.state == PlanState.BLOCKED }
                ?: planView.steps.firstOrNull { it.state == PlanState.PENDING }
            if (current != null) {
                "Jarvis — Abhi ${current.title} kar raha hoon"
            } else {
                statusText
            }
        } else {
            statusText
        }
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val listenIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, JarvisForegroundService::class.java).apply {
                action = ACTION_START_LISTENING
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, JarvisForegroundService::class.java).apply {
                action = ACTION_STOP_TASK
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // 1.38.0: "HUD dikhao" — the user's way back after hiding
        // the HUD (re-enables it and shows it expanded). Request
        // code 4: listen=1, stop=2, share=3.
        val showHudIntent = PendingIntent.getService(
            this,
            4,
            Intent(this, JarvisForegroundService::class.java).apply {
                action = ACTION_SHOW_HUD
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        // 1.4.4 notification Share action (UI-independent report
        // path): when a bounce report file exists, the persistent
        // notification gains "Share bounce report", which opens
        // the SYSTEM share sheet with the report file — this works
        // even if Jarvis UI never stays open, because the chooser
        // is system UI, not Jarvis UI. The file is served via
        // FileProvider (external files dir only); the URI grant
        // is read-only and single-use per share.
        val shareAction: NotificationCompat.Action? = runCatching {
            val file = bounceShareFile(this) ?: return@runCatching null
            val uri = FileProvider.getUriForFile(
                this, "${packageName}.fileprovider", file
            )
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Jarvis bounce report")
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Jarvis launch-bounce report (poori report file me hai)."
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(send, "Share bounce report")
            val shareIntent = PendingIntent.getActivity(
                this, 3, chooser,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            NotificationCompat.Action(0, "Share bounce report", shareIntent)
        }.getOrNull()

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_core)
            .setContentTitle("JARVIS AI Autonomous Agent")
            .setContentText(effectiveStatusText)
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "🎙️ Speak", listenIntent)
            .addAction(0, "⏹ Stop Task", stopIntent)
            .addAction(0, "HUD dikhao", showHudIntent)
        if (shareAction != null) {
            builder.addAction(shareAction)
            bounceShareActionAdded = true
        }
        return builder.build()
    }

    /**
     * 1.65.0 (§3.10): post the "needs your OK" notification for a
     * confirm question. Money / security / delete are review-only:
     * no one-tap Approve/Deny — the tap opens the app chat, where
     * the user reviews the exact item and answers by voice or
     * text. Other tiers get Approve/Deny actions that answer the
     * gate's voice wait directly.
     */
    private fun postNeedsOkNotification(request: JarvisStateRepository.NeedsOkRequest) {
        val reviewOnly = request.tier.uppercase() in setOf("MONEY", "SECURITY", "DELETE")
        val openAppIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_jarvis_core)
            .setContentTitle("Jarvis — aapki OK chahiye")
            .setContentText(request.question.take(200))
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
        if (!reviewOnly) {
            val approveIntent = PendingIntent.getService(
                this, 0,
                Intent(this, JarvisForegroundService::class.java).apply {
                    action = ACTION_CONFIRM_APPROVE
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val denyIntent = PendingIntent.getService(
                this, 0,
                Intent(this, JarvisForegroundService::class.java).apply {
                    action = ACTION_CONFIRM_DENY
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(0, "Approve", approveIntent)
                .addAction(0, "Deny", denyIntent)
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(NEEDS_OK_NOTIFICATION_ID, builder.build())
    }

    private fun cancelNeedsOkNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(NEEDS_OK_NOTIFICATION_ID)
        pendingConfirmAnswer = null
        pendingConfirmAnswerAtMs = 0L
    }

    /** Complete the gate's voice wait from a notification tap (or store the answer for 5 s). */
    private fun answerConfirmFromNotification(answer: String) {
        val pending = pendingVoiceReply
        if (pending != null) {
            pending.complete(answer)
            pendingConfirmAnswer = null
            pendingConfirmAnswerAtMs = 0L
        } else {
            // No wait in progress yet — the answer is stored for
            // 5 s (awaitMicReply consumes it); it must NOT be
            // cleared here, or the tap would be lost.
            pendingConfirmAnswer = answer
            pendingConfirmAnswerAtMs = System.currentTimeMillis()
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.cancel(NEEDS_OK_NOTIFICATION_ID)
        JarvisStateRepository.setNeedsOk(null)
    }

    /**
     * 1.4.4: re-issue the persistent notification (same ID, same
     * text) so a freshly written bounce report file gains its
     * Share action. Calling startForeground again on a running
     * service only updates the notification.
     */
    private fun refreshBounceNotification() {
        runCatching {
            // 1.4.9 (Step 1g): same crash vector as onCreate —
            // the old 2-arg call re-applied all manifest types,
            // including microphone, even when RECORD_AUDIO was
            // absent. Route through the qualified helper.
            startForegroundSafe(buildNotification("JARVIS Active — Listening in background"))
        }
    }

    /**
     * 1.36.19 (L7): the user swiped the app away from recents.
     * A foreground service survives that by design, but on some
     * OEMs (Vivo) the swipe also kills the service — so this
     * handler writes a diagnostic and re-enqueues the backstop
     * (the 15-min tick restarts the FGS if it died). It does NOT
     * cancel the running task and does NOT touch the durable
     * record (loop_task / journal) — the task stays resumable via
     * the journal. A Force Stop is different: it kills the app
     * entirely (no callback runs) and no app-side code can revive
     * it — see APP_NOTES.
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        JarvisStateRepository.addDiagnostic(
            "fgs", "FGS_TASK_REMOVED",
            "App recents se hataya gaya — backstop re-enqueue kiya; running task ka durable record untouched (journal se resumable)."
        )
        runCatching { JarvisBackstop.enqueue(applicationContext) }
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        // 1.4.3 home-redirect gate: a clean service destroy
        // writes this marker; a battery/process kill writes
        // NOTHING after the last marker — that absence is the
        // kill-vs-crash signal in the next report.
        JarvisStateRepository.addDiagnostic("nav", "SVC_DESTROY", "Foreground service destroyed.")
        // 2b-2: stop the hub WS client first — no STEP_RESULT may
        // race the destroy, and the UI must see OFFLINE at once.
        hubWsClient?.stop()
        HubWsClient.setInstance(null)
        hubWsClient = null
        floatingOverlay?.hide()
        // 1.4.17: explicit Live end on destroy — audio + WS
        // released, loop NOT resumed (shutdown below stops it).
        if (isLiveActive() || liveSession != null || liveSnapshot != null) {
            stopLiveInternal(
                GeminiLiveSession.EndKind.MANUAL,
                fallback = false,
                resumeLoop = false,
                refreshTypes = false
            )
        }
        // A-H8: destroy cancels a pending reply (a stale reply
        // must never swallow the next command after recreation).
        // NOTE: the persisted mic flag is deliberately NOT cleared
        // here — recreation restores the mic from it (A-M8); only
        // an explicit user stop clears it.
        cancelPendingVoiceReply()
        wakeLockHandler.removeCallbacks(wakeLockRenewalRunnable)
        // 1.36.16 (D4/S3-6): stop the proactive stall check.
        wakeLockHandler.removeCallbacks(stallCheckRunnable)
        if (::micManager.isInitialized) {
            micManager.shutdown()
        }
        if (::micArbiter.isInitialized) {
            micArbiter.abandon(MicOwner.LOOP)
            if (MicArbiterHolder.arbiter === micArbiter) {
                MicArbiterHolder.arbiter = null
            }
        }
        // F24 (1.30.0): destroy can land before finishServiceInit
        // ran (service killed during the Store load) — the
        // lateinits below are guarded, as micManager already was.
        serviceScope.cancel()
        if (::voiceManager.isInitialized) voiceManager.shutdown()
        if (::agentEngine.isInitialized) {
            agentEngine.cancelActiveTask("Foreground service destroyed.")
        }
        // G10 (1.30.0): the trim hook holds this service (via its
        // scope) — clear it so a dead service is never retained by
        // the repository singleton.
        JarvisStateRepository.chatTrimHook = null
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        // 2.4.8: destroy par Store flush (lossless) — saveNow
        // ka asal caller, pehle public flush dead tha.
        runCatching { JarvisStore.saveNow() }
        JarvisStateRepository.setForegroundRunning(false)
        // 1.4.13 G8 MINOR: reset playback state on destroy.
        // speakWrapped sets PREPARING before waiting on
        // speakMutex; a speak cancelled while QUEUED (this
        // serviceScope.cancel() above, in the destroy path)
        // never reaches the in-mutex clears or the
        // post-withLock clear, so PREPARING would otherwise
        // survive in the singleton repository and MainActivity
        // could show "BOLNE KI TAYYARI…" with no audio until
        // the next speak. An outer try/finally around withLock
        // was NOT used: withLock releases the mutex before an
        // outer finally runs, so a queued successor could
        // acquire and re-assert PREPARING in that window and
        // the predecessor's finally would then clobber it to
        // IDLE mid-speak, and a wait-cancel clear without the
        // mutex could clobber the running holder's state.
        // Destroy is terminal — no successor can re-assert
        // after this point, and every speak finally clears to
        // IDLE anyway — so this reset cannot clobber anyone.
        JarvisStateRepository.setPlaybackState(
            com.jarvis.autonomous.data.PlaybackState.IDLE
        )
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
