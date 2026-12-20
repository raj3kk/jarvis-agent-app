package com.jarvis.autonomous.voice

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.jarvis.autonomous.agent.EkFallback238
import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * VoiceManager — Swara PRIMARY + system-TTS fallback (1.4.12).
 *
 * SPEECH (output) is Swara (Microsoft Edge Read-Aloud voice
 * hi-IN-SwaraNeural, cloud, free, no key) first, via
 * SwaraTtsClient in the MAIN process (streaming MP3 decode to
 * AudioTrack, first-audio-ASAP). The 1.3.0 chain is gone,
 * deliberately:
 *  - Deepgram TTS (cloud, user key) — REMOVED.
 *  - Gemini TTS Sulafat (cloud, user key, tiny free quota) — REMOVED.
 *  - Android system TextToSpeech as a PRIMARY voice — REMOVED.
 *  - The 1.4.11 bundled on-device voice — REMOVED in 1.4.12
 *    (user order 2026-11-04: Swara primary, bundled voice fully
 *    removed, replies fast via streaming).
 * 1.4.12 hybrid: system TextToSpeech returns as a fallback when
 * Swara is latched (3 consecutive failed speaks), when the
 * failing speak trips the latch, OR when the Swara toggle is
 * OFF — toggle-OFF no longer refuses (the 1.4.11 OFF-refusal is
 * gone: OFF means "system voice speaks", never silence).
 * Never for a first/second failure, never silently
 * (TTS_FALLBACK_USED + latch card name the voice that spoke).
 * 1.4.23-PRO MIC POLICY (Item 1 staged; SUPERSEDES the 1.4.5
 * Deepgram-only policy): listening is the system SpeechRecognizer
 * ONLY — loop, one-shot, wake-word, everywhere — via the
 * AlwaysOnMicManager session lambdas wired by the service
 * ([startWakeSession]/[stopWakeSession]/[listenOnceSession]/
 * [cancelListenOnceSession]). No API key, no websocket, no
 * per-minute cost.
 *
 * If Swara is unavailable, [speakAndWait] returns false and logs a
 * clear message — UNLESS the Swara latch is active (or this
 * speak trips it) or the toggle is OFF, in which case the
 * system-TTS fallback speaks instead (1.4.12 hybrid, see above)
 * and true means "spoken by the fallback". It never leaves the
 * caller guessing: false means "nothing was spoken". Callers
 * that only need fire-and-forget speech can ignore the return
 * value — the service lambda
 * `onSpeakAndAwait = { text, origin -> speakWrapped(text, origin) }`
 * still compiles unchanged, because a Boolean result is coerced to
 * Unit for a `suspend (String, String) -> Unit` function type.
 *
 * Signature change (documented, see INTEGRATION_NOTES_Swara.md):
 *  - 1.3.0: `suspend fun speakAndWait(text: String)` (Unit)
 *  - 1.4.0: `suspend fun speakAndWait(text: String): Boolean`
 * [stopSpeaking] is unchanged in signature.
 *
 * First-run behaviour (1.4.12): there is NO bundled-voice copy
 * any more — Swara needs no local model. The first 1.4.12 run
 * deletes the legacy bundled-voice model dir in the background
 * (see SwaraTtsClient.cleanupLegacyModelDir, called from
 * MainActivity launch) to free ~190 MB; a rollback to 1.4.11
 * would re-copy from that APK's bundled assets.
 *
 * prefs.voiceSpeed / prefs.voicePitch are no longer applied here:
 * they only ever tuned system TTS. Swara speaks at Edge prosody
 * defaults (rate +22%, pitch +0%, volume +0%). The prefs fields
 * themselves live in JarvisPreferences (outside this worker's
 * ownership) and are listed as dead in the integration notes
 * until the coordinator removes or rewires the slider.
 */
class VoiceManager(
    private val context: Context,
    private val prefs: JarvisPreferences,
    private val onWakeCommandDetected: (String) -> Unit,
    /**
     * A-H3 single mic-owner gate, wired by the service to
     * AlwaysOnMicManager.isEnabled(). EVERY recognizer start in
     * this class checks it first: the wake-word recognizer NEVER
     * runs alongside the mic-loop recognizer.
     */
    private val isMicLoopEnabled: () -> Boolean = { false },
    /**
     * 1.4.23-PRO policy wiring (service -> AlwaysOnMicManager):
     * system-recognizer wake/one-shot sessions. Defaults are
     * no-ops so unit callers without a service keep compiling;
     * the service MUST wire all four, or listening never starts.
     */
    private val startWakeSession: (((String) -> Unit) -> Unit) = { },
    private val stopWakeSession: (() -> Unit) = { },
    private val listenOnceSession: (((String?) -> Unit) -> Unit) = { },
    private val cancelListenOnceSession: (() -> Unit) = { },
    /**
     * 1.4.13 (F-E6): fired on EVERY explicit stopSpeaking, so
     * the coordinator can drop speaks still waiting on ITS
     * own mutex (the VM epoch alone cannot reach them).
     */
    private val onStop: (() -> Unit)? = null
) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingSingleReplyCallback: ((String?) -> Unit)? = null
    /** B-M13: ALL speaks serialise through this mutex. */
    private val speakMutex = Mutex()
    // 1.4.10 (Step 3): bounded-queue bookkeeping, guarded by
    // queueGuard (never held across suspension). The mutex
    // serialises; this bookkeeping bounds, coalesces and drains.
    private val queueGuard = Any()
    private var queueWaiters = 0
    private var queueEpoch = 0L
    private val queuedTexts = mutableSetOf<String>()
    private var currentSpeakText: String? = null

    private enum class SpeakSlot { ACQUIRED, COALESCED, FULL, TIMEOUT, DRAINED }
    /**
     * 1.4.3: true while a Swara utterance is playing. Mic-tap
     * paths read this to QUEUE listening until TTS ends instead
     * of cutting speech mid-word (the old stopSpeaking() on tap
     * was a top "bolti hi nahi / band ho jati hai" cause).
     */
    @Volatile
    private var speakInProgress: Boolean = false
    // 1.4.5 (item 5): same-reason SPEAK_ABORT dedupe window — the
    // STOP itself always fires (idempotent); only the duplicate
    // log line is suppressed within 3 s of the same reason.
    private var lastAbortReason: String? = null
    private var lastAbortMs: Long = 0L

    /**
     * 1.36.18 (S-B): pre-connects one Swara socket while the
     * LLM streams, so the first speak of the turn skips the
     * connect wait. Fire-and-forget — delegates to
     * [SwaraTtsClient.warmUp], which never throws. Call only
     * from a background thread: the warm-up blocks up to 10 s
     * on the connect wait.
     */
    fun warmUp() {
        if (SwaraTtsClient.isSwaraLatched()) return
        SwaraTtsClient.warmUp()
    }

    /**
     * Speaks [text] with Swara primary + system-TTS fallback
     * (1.4.12 hybrid). Returns true if the full text was spoken
     * (by either voice), false if nothing (or only part) was
     * spoken — e.g. Swara unreachable, playback interrupted by
     * [stopSpeaking], or both voices failed. On false, the
     * reason is in the app log. The fallback runs when Swara is
     * latched (see [speakLocked]) or the toggle is OFF — never
     * for a first/second failure, never silently: the latch card +
     * TTS_FALLBACK_USED say which voice spoke.
     */
    suspend fun speakAndWait(text: String): Boolean {
        return speakAndWait(text, priority = false)
    }

    /**
     * 1.36.18 (S-C): [priority] is the TTS priority lane — the
     * engine's early ack + per-step replies speak here. A
     * priority speak bypasses the queue CAPACITY (it still
     * waits for the speech slot — the mutex serialises, so it
     * never cuts a playing utterance) with a shorter 30 s
     * acquisition timeout. Identical-text coalescing still
     * applies.
     */
    suspend fun speakAndWait(text: String, priority: Boolean): Boolean {
        if (text.isBlank()) return false
        // 1.4.10 (Step 3): BOUNDED single-consumer queue. The old
        // speakMutex queue was unbounded: rapid taps / repeated
        // engine replies could stack speaks indefinitely behind
        // one long utterance, and a stop only cut the playing
        // one. Now: capacity 5 waiters (TTS_QUEUE_FULL refusal),
        // identical consecutive texts coalesce (TTS_QUEUE_COALESCE
        // — returns true, the twin speaks it), a 120 s
        // acquisition timeout (TTS_QUEUE_TIMEOUT), and an
        // explicit stop drains the whole queue (epoch bump —
        // waiters drop with TTS_QUEUE_DRAINED). A wait over 5 s
        // is still marked (TTS_SPEAK_QUEUED, 1.4.9). The slot
        // holder runs speakLocked(); the slot is released in
        // finally so a throw can never wedge the queue.
        when (acquireSpeakSlot(text, priority)) {
            SpeakSlot.ACQUIRED -> { /* fall through to speakLocked */ }
            SpeakSlot.COALESCED -> {
                JarvisStateRepository.addDiagnostic(
                    "tts", "TTS_QUEUE_COALESCE",
                    "Speak coalesced: identical text already playing or queued — twin speaks it (no duplicate)."
                )
                return true
            }
            SpeakSlot.FULL -> {
                JarvisStateRepository.addDiagnostic(
                    "tts", "TTS_QUEUE_FULL",
                    "Speak refused: queue full ($QUEUE_CAPACITY waiters) — caller degrades visibly, retry on next command."
                )
                return false
            }
            SpeakSlot.TIMEOUT -> {
                JarvisStateRepository.addDiagnostic(
                    "tts", "TTS_QUEUE_TIMEOUT",
                    "Speak dropped: waited ${if (priority) PRIORITY_QUEUE_WAIT_TIMEOUT_MS else QUEUE_WAIT_TIMEOUT_MS}ms for the speech slot — caller degrades visibly."
                )
                return false
            }
            SpeakSlot.DRAINED -> {
                JarvisStateRepository.addDiagnostic(
                    "tts", "TTS_QUEUE_DRAINED",
                    "Queued speak dropped by an explicit stop (queue drained) — caller degrades visibly."
                )
                return false
            }
        }
        try {
            return speakLocked(text)
        } finally {
            releaseSpeakSlot()
        }
    }

    /** Bounded-queue admission (Step 3). Never holds queueGuard
     * across suspension; the tryLock loop polls every 100 ms so
     * the wait can observe a drain (epoch bump) or a timeout
     * without cancelling the holder's speak (withTimeoutOrNull
     * around a lock would cancel a legitimate long speak).
     * Polling is not strictly FIFO — the 120 s timeout bounds
     * any barging cost to a visible drop. Cancellation of the
     * waiter itself undoes its bookkeeping and rethrows. */
    private suspend fun acquireSpeakSlot(text: String, priority: Boolean = false): SpeakSlot {
        // 1.36.18 (S-C): a priority speak bypasses the queue
        // CAPACITY (it still waits for the mutex — never cuts a
        // playing utterance) with a shorter timeout.
        val waitTimeoutMs = if (priority) PRIORITY_QUEUE_WAIT_TIMEOUT_MS else QUEUE_WAIT_TIMEOUT_MS
        val epochAtEntry: Long
        synchronized(queueGuard) {
            if (queuedTexts.contains(text) || currentSpeakText == text) {
                return SpeakSlot.COALESCED
            }
            if (!priority && queueWaiters >= QUEUE_CAPACITY) return SpeakSlot.FULL
            queueWaiters++
            queuedTexts.add(text)
            epochAtEntry = queueEpoch
        }
        var waitedMs = 0L
        var queuedMarked = false
        try {
            while (true) {
                if (speakMutex.tryLock()) {
                    synchronized(queueGuard) {
                        queueWaiters--
                        queuedTexts.remove(text)
                        currentSpeakText = text
                    }
                    return SpeakSlot.ACQUIRED
                }
                if (queueEpoch != epochAtEntry) {
                    synchronized(queueGuard) {
                        queueWaiters--
                        queuedTexts.remove(text)
                    }
                    return SpeakSlot.DRAINED
                }
                if (waitedMs >= waitTimeoutMs) {
                    synchronized(queueGuard) {
                        queueWaiters--
                        queuedTexts.remove(text)
                    }
                    return SpeakSlot.TIMEOUT
                }
                if (!queuedMarked && waitedMs >= 5_000L) {
                    queuedMarked = true
                    JarvisStateRepository.addDiagnostic(
                        "tts", "TTS_SPEAK_QUEUED",
                        "Speak waited ${waitedMs}ms for the speech slot (concurrent speaks queue)."
                    )
                }
                delay(100L)
                waitedMs += 100L
            }
        } catch (e: CancellationException) {
            synchronized(queueGuard) {
                queueWaiters--
                queuedTexts.remove(text)
            }
            throw e
        }
    }

    private fun releaseSpeakSlot() {
        synchronized(queueGuard) { currentSpeakText = null }
        speakMutex.unlock()
    }


    /** 2.3.8 R2: ek hi fallback kram (Live Achernar primary
     * LiveScreen me, yahan Swara -> system). Sab fail ho to
     * chup kabhi nahi — wajah wali line chat me. */
    private fun chupWajah238() {
        val rasta = EkFallback238.rasta(
            liveOk = false, swaraOk = false, systemOk = false)
        if (rasta == EkFallback238.Rasta.CHUP_WAJAH_LINE) {
            JarvisStateRepository.addDiagnostic(
                "tts", "TTS_CHUP_WAJAH",
                "sab awaaz raste fail — wajah line chat me gayi")
            JarvisStateRepository.addChatMessage(
                "Jarvis", EkFallback238.wajahLine(
                    "Live is turn me nahi chala",
                    SwaraTtsClient.lastFailure ?: ""))
        }
    }

    /** The slot holder's speak: Swara primary, system-TTS
     * fallback when latched or toggled OFF (1.4.12). Runs with
     * the queue slot held — never call directly without a slot. */
    private suspend fun speakLocked(text: String): Boolean {
        stopListeningInternal()

        // 1.4.12 BEHAVIOUR CHANGE (user order 2026-11-04):
        // toggle-OFF no longer refuses. Swara OFF means the
        // system voice speaks (visible: TTS_FALLBACK_USED) —
        // Jarvis is never silent because of a toggle.
        if (!prefs.swaraEnabled) {
            JarvisStateRepository.addDiagnostic(
                "tts", "TTS_FALLBACK_USED",
                "Swara OFF in settings — system-voice fallback (reason=Swara OFF; toggle ON in AI Brain for Swara)."
            )
            return speakViaFallback(text)
        }

        // 1.4.12 hybrid: latched Swara is NOT retried — the
        // latch means auto-retry is stopped, so go straight to
        // the system-voice fallback (visible: SWARA_LATCHED_REFUSED
        // + TTS_FALLBACK_USED + latch card). Toggle-OFF never
        // reaches here (above).
        if (SwaraTtsClient.isSwaraLatched()) {
            JarvisStateRepository.addDiagnostic(
                "tts", "SWARA_LATCHED_REFUSED",
                "Swara latched — speak refused without retry (latch), system-voice fallback follows."
            )
            JarvisStateRepository.addDiagnostic(
                "tts", "TTS_FALLBACK_USED",
                "Swara latched — system-voice fallback (reason=latched)."
            )
            return speakViaFallback(text)
        }

        // 1.4.12: synthesis runs in the MAIN process
        // (SwaraTtsClient, streaming Edge voice) — there is no
        // isolated speech process any more. A Swara failure
        // returns false (with SWARA_* markers recorded) instead
        // of the app vanishing; see SwaraTtsClient.
        val ok = speakViaSwaraOnce(text)
        if (ok) {
            restartWakeIfNeeded()
            return true
        }
        // Swara failed: fall back ONLY if this failure
        // tripped the latch. First/second failures stay visible
        // failures — falling back on every failure would mask
        // transient faults and make the fallback the de-facto
        // voice.
        if (SwaraTtsClient.isSwaraLatched()) {
            JarvisStateRepository.addDiagnostic(
                "tts", "TTS_FALLBACK_USED",
                "Swara speak failed and latch tripped (lastFailure=${SwaraTtsClient.lastFailure}) — system-voice fallback."
            )
            return speakViaFallback(text)
        }
        // 1.36.18 (S-C): first failure in this turn, nothing
        // heard — ONE Swara retry, then the system voice (never
        // silent on a first failure). The gate is whether ANY
        // audio played, not the failure code: a synthesize
        // failure before first audio (the 2026-12-09 20:21
        // report: cause=synthesize, SPK_END ok=false, nothing
        // heard) is safe to retry + fall back, while a
        // mid-stream failure already played partial audio and
        // a retry would replay the whole text from the start.
        // See SwaraTtsClient.isPreAudioFailure.
        val preAudioFailure = SwaraTtsClient.isPreAudioFailure(
            SwaraTtsClient.lastFailure, SwaraTtsClient.lastFailureHadAudio
        )
        if (!preAudioFailure) {
            JarvisStateRepository.addLog(
                "Swara unavailable — nothing spoken " +
                    "(latch not tripped: fallback runs only when Swara is latched or OFF)."
            )
            // 1.4.19: restart wake on EVERY speak exit, not only on
            // ok — a failed speak used to strand wake (no restart,
            // no listening) until the next successful speak.
            chupWajah238()
            restartWakeIfNeeded()
            return false
        }
        JarvisStateRepository.addDiagnostic(
            "tts", "SWARA_FIRST_RETRY",
            "Swara first failure (${SwaraTtsClient.lastFailure}) — one retry in this turn."
        )
        if (speakViaSwaraOnce(text)) {
            restartWakeIfNeeded()
            return true
        }
        if (SwaraTtsClient.isSwaraLatched()) {
            JarvisStateRepository.addDiagnostic(
                "tts", "TTS_FALLBACK_USED",
                "Swara speak failed twice and latch tripped (lastFailure=${SwaraTtsClient.lastFailure}) — system-voice fallback."
            )
            return speakViaFallback(text)
        }
        JarvisStateRepository.addDiagnostic(
            "tts", "TTS_FALLBACK_USED",
            "Swara speak failed twice in this turn (first failure, lastFailure=${SwaraTtsClient.lastFailure}) — system-voice fallback."
        )
        return speakViaFallback(text)
    }

    /** One Swara attempt with the focus + speakInProgress discipline. True only if the full text played. */
    private suspend fun speakViaSwaraOnce(text: String): Boolean {
        val focus = requestTransientFocus()
        speakInProgress = true
        return try {
            SwaraTtsClient.speak(context, text)
        } finally {
            speakInProgress = false
            abandonFocus(focus)
        }
    }

    /** System-voice fallback speak. Same focus + wake-restart
     * discipline as the Swara path. */
    private suspend fun speakViaFallback(text: String): Boolean {
        val focus = requestTransientFocus()
        speakInProgress = true
        var ok = try {
            SystemTtsFallbackSpeaker.speak(context, text)
        } finally {
            speakInProgress = false
            abandonFocus(focus)
        }
        // 2.0.2 (vc167): bounded ONE retry when fallback failed
        // before any utterance audio (fast init/engine failure —
        // the 654ms ok=false class). Mid-utterance failure never
        // replays. Chat guarantee in the engine covers total failure.
        if (!ok && com.jarvis.autonomous.agent.PhoneReport2020Policy
                .shouldRetryFallback(SystemTtsFallbackSpeaker.lastUtteranceStarted, 0)
        ) {
            JarvisStateRepository.addDiagnostic(
                "tts", "TTS_FALLBACK_RETRY",
                "Fallback pre-utterance failure (stage=${SystemTtsFallbackSpeaker.lastFailureStage}) — one bounded retry."
            )
            delay(300L)
            val focus2 = requestTransientFocus()
            speakInProgress = true
            ok = try {
                SystemTtsFallbackSpeaker.speak(context, text)
            } finally {
                speakInProgress = false
                abandonFocus(focus2)
            }
        }
        // 1.4.19: restart wake on EVERY fallback exit, not only
        // on ok — same failed-speak stranding fix as speakLocked.
        // Every speakLocked exit path restarts: ok path above,
        // fallback paths here (unconditional), failed-Swara path
        // above. Wake is never (re)started mid-speak: this runs
        // only after playback/failure has fully exited.
        if (!ok) chupWajah238()
        restartWakeIfNeeded()
        return ok
    }

    /** A-H3 speak-resume leak fix (kept): a speak that ends
     * while the mic loop is enabled must NOT restart wake-word
     * listening — the loop already owns the mic. A-H9: when
     * wake-word mode is on and the loop is off, the restart no
     * longer depends on the agent being IDLE. */
    private fun restartWakeIfNeeded() {
        if (prefs.wakeWordEnabled && !isMicLoopEnabled()) {
            startWakeWordListening()
        }
    }

    fun stopSpeaking() {
        stopSpeaking("unspecified (legacy call)")
    }

    /**
     * 1.4.3: EVERY speak abort is logged with its cause — the old
     * silent stop made "bolti hi nahi / band ho jati hai"
     * undebuggable. Only explicit stops (barge-in keyword,
     * STOP_TASK) cut speech; mic taps queue instead (see
     * triggerManualVoiceCommand / listenForSingleReply).
     */
    fun stopSpeaking(reason: String) {
        // 1.4.10 (Step 3): an explicit stop drains the WHOLE
        // queue — the old comment ("Stop never cancels the whole
        // queue") is dead. Bumping the epoch makes every waiter
        // drop with TTS_QUEUE_DRAINED; the playing utterance is
        // stopped below; speaks arriving AFTER the stop take the
        // new epoch and proceed normally.
        synchronized(queueGuard) { queueEpoch++ }
        JarvisStateRepository.addDiagnostic(
            "tts", "TTS_QUEUE_DRAIN",
            "Speech stop drains the queue (epoch bump) — queued speaks drop: $reason"
        )
        // B-M13: stops only the utterance currently playing.
        // Queued speaks (waiting for the slot) are dropped by
        // the epoch bump above — Stop now cancels the whole queue.
        // 1.4.5 (item 5): dedupe — one barge-in used to log TWO
        // SPEAK_ABORT entries (handleTranscript + this call).
        // The STOP still fires every time; only the repeat log
        // within 3 s of the same reason is skipped.
        val nowMs = System.currentTimeMillis()
        if (!(reason == lastAbortReason && nowMs - lastAbortMs < 3_000L)) {
            lastAbortReason = reason
            lastAbortMs = nowMs
            JarvisStateRepository.addDiagnostic(
                "tts", "SPEAK_ABORT", "Speech stopped: $reason"
            )
        }
        // 1.4.13 (F-E6): tell the coordinator this stop
        // happened, so ITS mutex waiters drop too (they cannot
        // see the VM epoch bump above).
        onStop?.invoke()
        // 1.4.12: playback lives in the main process
        // (SwaraTtsClient) — stop it there: socket closed,
        // track stopped, decoder flushed, generation bumped.
        SwaraTtsClient.stop()
        // 1.4.13 (F-E4): the system-TTS fallback finally has a
        // static stop handle — a barge-in cut during a fallback
        // utterance stops it here instead of letting it play
        // out (its old tts.stop() fired only on internal
        // timeout). Mic listening is untouched by design.
        SystemTtsFallbackSpeaker.stop()
    }

    /** B-M13: transient focus for one utterance; null if unavailable. */
    private fun requestTransientFocus(): Any? {
        return runCatching {
            val audioManager =
                context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setOnAudioFocusChangeListener { }
                    .build()
                audioManager.requestAudioFocus(request)
                request
            } else {
                @Suppress("DEPRECATION")
                val listener = AudioManager.OnAudioFocusChangeListener { }
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    listener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT
                )
                listener
            }
        }.getOrNull()
    }

    private fun abandonFocus(focus: Any?) {
        if (focus == null) return
        runCatching {
            val audioManager =
                context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            // Branch on SDK FIRST: the AudioFocusRequest type must
            // never even be resolved on pre-O devices, where the
            // class does not exist.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioManager.abandonAudioFocusRequest(focus as AudioFocusRequest)
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(
                    focus as AudioManager.OnAudioFocusChangeListener
                )
            }
        }
    }

    /**
     * Listens for a single user voice response (e.g., when mic button is tapped or Jarvis asks a mid-task question).
     */
    suspend fun listenForSingleReply(): String? {
        // A-H3: while the mic loop owns the mic, no second
        // recognizer may start here — the service answers single
        // replies from the loop's next turn instead.
        if (isMicLoopEnabled()) {
            JarvisStateRepository.addLog(
                "Single reply not started: mic loop owns the mic."
            )
            return null
        }
        // 1.4.13 (F-H3): the 12 s timeout used to start at call
        // entry and INCLUDE the up-to-8 s wait for playing TTS
        // to finish (200 ms polls) — a tap mid-speak left only
        // ~4 s of listen window. Now the wait runs FIRST (same
        // 8 s bound, same polls), and the 12 s timeout starts
        // only when the wait ENDS — the wait end is the event,
        // so the user always gets the full 12 s to answer.
        val waitStart = System.currentTimeMillis()
        while (speakInProgress &&
            System.currentTimeMillis() - waitStart < 8_000L
        ) {
            delay(200L)
        }
        // 1.49.0 (P3, offline STT): when the offline path is
        // wanted (offline-first pref, or no network at all — the
        // system recognizer cannot work offline) and the Moonshine
        // model is ready, listen offline directly instead of
        // starting a system session that is guaranteed to fail.
        // When the model is not ready, the download starts
        // (Wi-Fi-only) and the system path runs as before — the
        // turn never hangs on a missing model.
        if (OfflineSttManager.shouldUseOffline(context, prefs)) {
            if (OfflineSttManager.isModelReady(context)) {
                JarvisStateRepository.setAgentState(
                    AgentRunState.LISTENING,
                    "Offline sun raha hoon — bolo..."
                )
                return withTimeoutOrNull(12_000L) {
                    OfflineSttManager.listenOfflineOnce(context)
                }
            }
            OfflineSttManager.ensureModelAsync(context)
            JarvisStateRepository.addDiagnostic(
                "stt", "OFFLINE_STT_NOT_READY",
                "Offline sunna chahiye (no network / offline-first) par model nahi hai — Wi-Fi download shuru; tab tak system recognizer."
            )
        }
        return withTimeoutOrNull(12_000L) {
            // 1.4.3: queue BEHIND any playing TTS instead of
            // cutting it — the old stopSpeaking() here was why
            // Jarvis "bolti hi nahi / band ho jati hai" when the
            // user tapped mic mid-speech. The wait above already
            // ran; this block only listens, without stopping.
            suspendCancellableCoroutine { cont ->
            mainHandler.post {
                // System-recognizer single shot (1.4.23-PRO): stop any wake
                // session first (one mic owner), then listen once.
                stopWakeSession()
                pendingSingleReplyCallback = { recognizedText ->
                    if (cont.isActive) cont.resume(recognizedText)
                }
                listenOnceSession { text ->
                    val cb = pendingSingleReplyCallback
                    pendingSingleReplyCallback = null
                    cb?.invoke(text)
                }
            }
            cont.invokeOnCancellation {
                mainHandler.post {
                    pendingSingleReplyCallback = null
                    cancelListenOnceSession()
                }
            }
            }
        }
    }

    fun triggerManualVoiceCommand() {
        // A-H3: overlay mic tap while the mic loop runs must not
        // start a second recognizer — the loop is already
        // listening, so the tap is a no-op (not a double start).
        if (isMicLoopEnabled()) {
            JarvisStateRepository.addLog(
                "Mic tap ignored: mic loop already listening."
            )
            return
        }
        // 1.4.3: a mic tap during TTS QUEUES listening until the
        // utterance ends — it never cuts speech. Only an explicit
        // stop (voice "ruk"/"bas", STOP button) stops TTS.
        val startTapListening = object : Runnable {
            var tries = 0
            override fun run() {
                if (speakInProgress && tries < 32) {
                    tries++
                    mainHandler.postDelayed(this, 250L)
                    return
                }
                // F30 (1.28.0): the mic loop may have started during
                // the TTS wait above — re-check the gate before
                // starting a one-shot. Without this, listenOnceAsync
                // refuses with null (correct) but the callback below
                // still sets agent state IDLE ("Didn't catch that.")
                // while the loop is listening. No-op: no state
                // change, no callback.
                if (isMicLoopEnabled()) {
                    JarvisStateRepository.addLog(
                        "Mic tap ignored: mic loop started during TTS wait."
                    )
                    return
                }
                JarvisStateRepository.setAgentState(
                    AgentRunState.LISTENING,
                    "Listening... बोलो भाई क्या करना है?"
                )
                // System-recognizer single shot (1.4.23-PRO): wake session
                // stops first — one mic owner at a time.
                stopWakeSession()
                pendingSingleReplyCallback = { text ->
                    if (!text.isNullOrBlank()) {
                        onWakeCommandDetected(text)
                    } else {
                        JarvisStateRepository.setAgentState(
                            AgentRunState.IDLE,
                            "Didn't catch that. Tap Core to speak."
                        )
                        if (prefs.wakeWordEnabled) startWakeWordListening()
                    }
                }
                listenOnceSession { text ->
                    val cb = pendingSingleReplyCallback
                    pendingSingleReplyCallback = null
                    cb?.invoke(text)
                }
            }
        }
        mainHandler.post(startTapListening)
    }

    /**
     * System-recognizer wake-word listening (1.4.23-PRO policy).
     * Pref + RECORD_AUDIO + loop-off gate, then the manager's
     * continuous system recognizer session. Finals arrive via the session
     * callback; [matchWakeTrigger] decides (start/bare only);
     * non-matches are ignored and the session KEEPS running.
     * On a match the session stops first (one mic owner), then
     * the remainder goes to the engine or a bare trigger opens
     * the manual command listener.
     */
    fun startWakeWordListening() {
        if (!prefs.wakeWordEnabled) return
        if (ContextCompat.checkSelfPermission(
                context, Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            JarvisStateRepository.addLog(
                "Wake-word not started: RECORD_AUDIO not granted."
            )
            return
        }
        mainHandler.post {
            // A-H3 single-owner gate: never next to the loop, and
            // never while a single reply is pending.
            if (isMicLoopEnabled()) return@post
            if (pendingSingleReplyCallback != null) return@post
            startWakeSession { text ->
                if (!prefs.wakeWordEnabled || isMicLoopEnabled()) return@startWakeSession
                val matched = matchWakeTrigger(text) ?: return@startWakeSession
                val (trigger, remainder) = matched
                stopWakeSession()
                if (remainder.isNotEmpty()) {
                    onWakeCommandDetected(remainder)
                } else {
                    // Bare "Hey Jarvis" -> open the active command
                    // listener (which itself stops the wake session
                    // first — already stopped here, idempotent).
                    triggerManualVoiceCommand()
                }
            }
        }
    }

    /**
     * 1.4.19: delegate to the ONE shared matcher in
     * TurnDetector (moved verbatim — ZERO behavior change to
     * the loop-OFF path). See TurnDetector.matchWakeTrigger
     * for the trigger / object-marker rules.
     */
    private fun matchWakeTrigger(text: String): Pair<String, String>? {
        return TurnDetector.matchWakeTrigger(text)
    }

    /**
     * 1.4.24-PRO step 2 (RC-C): synchronous twin of
     * [stopListeningInternal] — the posted runnable's body
     * executed synchronously, on the calling thread. Callers
     * are the service's onStartCommand / onCreate (main
     * thread), so the wake recognizer is destroyed BEFORE the
     * caller starts the loop recognizer — the async post in
     * [stopListeningInternal] could not run until the current
     * call stack returned, so a tap/Retry started the loop
     * while wake still held the mic (BUSY on first start).
     * Speak paths keep the async [stopListeningInternal];
     * no loop start follows them.
     */
    fun stopListeningNow() {
        stopWakeSession()
        cancelListenOnceSession()
        val cb = pendingSingleReplyCallback
        pendingSingleReplyCallback = null
        cb?.invoke(null)
        JarvisStateRepository.addDiagnostic(
            "mic", "WAKE_STOPPED_SYNC",
            "Wake/one-shot stopped synchronously before loop start (tap/Retry handover)."
        )
    }

    fun stopListeningInternal() {
        mainHandler.post {
            // System-recognizer teardown (1.4.23-PRO): stop the wake session
            // and cancel any one-shot; complete any pending single
            // reply as cancelled so a stale reply never swallows
            // the next command.
            stopWakeSession()
            cancelListenOnceSession()
            val cb = pendingSingleReplyCallback
            pendingSingleReplyCallback = null
            cb?.invoke(null)
        }
    }

    fun shutdown() {
        mainHandler.post {
            stopWakeSession()
            cancelListenOnceSession()
            val cb = pendingSingleReplyCallback
            pendingSingleReplyCallback = null
            cb?.invoke(null)
        }
    }

    companion object {
        /** 1.4.10 (Step 3): bounded-queue capacity (waiters) +
         * acquisition timeout. 5 absorbs greeting + reply +
         * prompt bursts; 120 s covers a multi-chunk reply
         * without hanging behind a stuck holder forever. */
        const val QUEUE_CAPACITY = 5
        const val QUEUE_WAIT_TIMEOUT_MS = 120_000L
        /** 1.36.18 (S-C): priority-lane acquisition timeout — the ack must not wait behind a long queue. */
        const val PRIORITY_QUEUE_WAIT_TIMEOUT_MS = 30_000L
    }
}
