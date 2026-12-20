package com.jarvis.autonomous.call

import android.content.Context
import android.media.AudioManager
import android.os.ParcelFileDescriptor
import com.jarvis.autonomous.data.CallPower
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.shizuku.ShizukuManager
import com.jarvis.autonomous.voice.OfflineSttEngine
import com.jarvis.autonomous.voice.AwaazTap240
import java.io.OutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 1.64.0 (call receive — Mika route): the app side of one call's
 * two-way audio.
 *
 * Sequence (mirrors Mika's CallMediaOps: mute -> open -> verify ->
 * bridge -> stop -> unmute):
 * 1. Wait for MODE_IN_CALL (<= 2 s).
 * 2. Acquire the Telecom mute lease ([requestMute](true) via the
 *    companion + a stable-baseline check) so room audio never
 *    leaks into the uplink.
 * 3. Open the shell audio session (DIRECT then REDIRECT) and verify
 *    the rates are 16 kHz in / 24 kHz out with both pipes present.
 *    Any failure here -> [Result] failure and the caller falls back
 *    to the speakerphone path (the session never claims CLEAN_TAP
 *    it does not have).
 * 4. Downlink reader thread: 16 kHz PCM -> energy VAD -> utterance
 *    buffer -> OfflineSttEngine (sherpa-onnx, already bundled) ->
 *    [CallConversation].
 * 5. Uplink writer: Fallback awaaz ki decoded 24 kHz PCM (call-uplink tap)
 *    -> bounded queue -> uplink pipe. The tap listener never
 *    blocks: full queue drops the oldest chunk.
 * 6. Watchdog: poll callAudioStats every 1 s; a dead session ends
 *    the bridge cleanly.
 * 7. Stop: close pipes -> stopCallAudio -> release the mute lease.
 *
 * Audio is never stored: downlink PCM lives only in the utterance
 * buffer, transcripts are in-memory only, and the call log stays
 * metadata-only (no recording by default, per spec point 10).
 */
class CallAudioSession(
    context: Context,
    private val prefs: JarvisPreferences,
    private val requestMute: (Boolean) -> Unit,
    /** Called once when a live clean-tap session dies mid-call. */
    private val onSessionLost: () -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val owner = "call-${System.currentTimeMillis()}"
    private val conversation = CallConversation(appContext, prefs)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val stopped = AtomicBoolean(false)
    private val echoMode = AtomicBoolean(false)

    @Volatile var mode: CallPower.CallAudioMode = CallPower.CallAudioMode.NONE
        private set

    private var downIn: ParcelFileDescriptor.AutoCloseInputStream? = null
    private var upOut: OutputStream? = null
    private val upQueue = ArrayBlockingQueue<ByteArray>(32)
    private var uplinkDropped = 0

    private val uplinkListener = AwaazTap240.PcmListener { pcm, rate, channels ->
        // Runs on the TTS drain thread: copy and return, never block.
        if (rate == 24000 && channels == 1) {
            if (!upQueue.offer(pcm.copyOf())) {
                upQueue.poll()
                upQueue.offer(pcm.copyOf())
                uplinkDropped++
            }
        }
    }

    companion object {
        private const val CAPTURE_RATE = 16000
        private const val FRAME_SAMPLES = 320 // 20 ms at 16 kHz
        private const val SILENCE_FRAMES_TO_END = 40 // 800 ms
        private const val MIN_UTTERANCE_FRAMES = 15 // 300 ms
        private const val MAX_UTTERANCE_FRAMES = 1000 // 20 s
        private const val SPEECH_ENERGY = 400 // mean |sample| per frame
        private const val ECHO_TEST_MS = 10_000L
    }

    /** Starts the session. Returns ok=false when the clean tap is unavailable. */
    suspend fun start(): Result<CallPower.CallAudioMode> {
        setStatus("Call audio khul raha hai…")
        val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        // 1. MODE_IN_CALL (<= 2 s).
        var waited = 0
        while (am.mode != AudioManager.MODE_IN_CALL && waited < 2000) {
            delay(100)
            waited += 100
        }
        if (am.mode != AudioManager.MODE_IN_CALL) {
            return Result.failure(IllegalStateException("cellular_audio_not_ready"))
        }
        // 2. Telecom mute lease with a stable baseline (250 ms).
        requestMute(true)
        waited = 0
        while (!am.isMicrophoneMute && waited < 2000) {
            delay(100)
            waited += 100
        }
        if (!am.isMicrophoneMute) {
            requestMute(false)
            return Result.failure(IllegalStateException("mic_not_muted"))
        }
        delay(250)
        if (!am.isMicrophoneMute) {
            requestMute(false)
            return Result.failure(IllegalStateException("mic_not_muted"))
        }
        // 3. Open the shell session.
        val opened = ShizukuManager.openCallAudio(ShizukuManager.CallAudioMode.AUTO, owner)
            .getOrNull()
        if (opened == null || !opened.ok || opened.downlink == null || opened.uplink == null ||
            opened.captureRate != CAPTURE_RATE || opened.playRate != 24000
        ) {
            requestMute(false)
            runCatching { ShizukuManager.stopCallAudio(owner) }
            return Result.failure(
                IllegalStateException(opened?.error?.takeIf { it.isNotBlank() } ?: "open failed")
            )
        }
        mode = CallPower.CallAudioMode.CLEAN_TAP
        downIn = ParcelFileDescriptor.AutoCloseInputStream(opened.downlink)
        upOut = ParcelFileDescriptor.AutoCloseOutputStream(opened.uplink)
        JarvisStateRepository.updateCallState {
            it.copy(audioMode = CallPower.CallAudioMode.CLEAN_TAP)
        }
        // 5. Uplink tap + writer thread.
        AwaazTap240.lagao(AwaazTap240.Tap.CALL_UPLINK, uplinkListener, this)
        scope.launch { uplinkWriterLoop() }
        // 4. Downlink reader (its own thread — blocking pipe reads).
        scope.launch(Dispatchers.IO) { downlinkLoop() }
        // 6. Watchdog.
        scope.launch { watchdogLoop() }
        // Disclosure greeting FIRST, then the conversation runs on
        // caller transcripts from the downlink loop. The greeting
        // is retried once: a call Jarvis answers must start with
        // the disclosure — if TTS is down entirely, the status
        // line says so honestly instead of leaving the caller in
        // silence (the user can still relay typed text or end).
        setStatus("Clean tap chal raha hai (${opened.backend}) — Jarvis caller se baat kar raha hai.")
        scope.launch {
            var greeted = runCatching { conversation.greet() }.getOrDefault(false)
            if (!greeted) {
                delay(2000)
                greeted = runCatching { conversation.greet() }.getOrDefault(false)
            }
            if (!greeted) {
                setStatus("Jarvis bol nahi paya (TTS fail) — caller ko parichay nahi sunaya. Relay se bolo ya call khatm karo.")
                JarvisStateRepository.addDiagnostic(
                    "call", "CALL_GREET_TTS_FAIL",
                    "Disclosure greeting TTS failed twice on a Jarvis-answered call"
                )
            }
        }
        return Result.success(mode)
    }

    /**
     * Echo test (P10): for 10 s the downlink is fed straight back
     * into the uplink. The helper on the other end confirms whether
     * they hear themselves — that confirmation (a Calls-tab tap) is
     * the only thing that sets callAudioVerified. Byte counts alone
     * never prove the far end heard anything.
     */
    fun startEchoTest() {
        if (mode != CallPower.CallAudioMode.CLEAN_TAP) return
        echoMode.set(true)
        setStatus("Echo test chal raha hai (10 s) — caller ko apni awaaz wapas sunai deni chahiye.")
        scope.launch {
            delay(ECHO_TEST_MS)
            echoMode.set(false)
            setStatus("Echo test khatm — caller ne echo suna? Calls tab me 'Haan' dabao.")
        }
    }

    /** The user typed a reply in the Calls tab — speak it to the caller. */
    suspend fun relayUserText(text: String): Boolean {
        if (mode != CallPower.CallAudioMode.CLEAN_TAP) return false
        return conversation.relayUserText(text)
    }

    /** Ends the session: pipes -> stopCallAudio -> release mute lease. */
    suspend fun stop() {
        if (!stopped.compareAndSet(false, true)) return
        echoMode.set(false)
        scope.cancel()
        AwaazTap240.hatao(AwaazTap240.Tap.CALL_UPLINK, this)
        runCatching { downIn?.close() }
        runCatching { upOut?.close() }
        downIn = null
        upOut = null
        val stats = ShizukuManager.stopCallAudio(owner).getOrNull()
        requestMute(false)
        JarvisStateRepository.updateCallState {
            it.copy(audioMode = CallPower.CallAudioMode.NONE, audioStatus = "")
        }
        conversation.clear()
        val downKb = (stats?.getLong("downBytes", 0) ?: 0) / 1024
        val upKb = (stats?.getLong("upBytes", 0) ?: 0) / 1024
        JarvisStateRepository.addDiagnostic(
            "call", "CALL_AUDIO_STOP",
            "clean tap band — down ${downKb}KB up ${upKb}KB rebuilds=${stats?.getInt("rebuilds", 0) ?: 0}"
        )
    }

    private fun setStatus(text: String) {
        JarvisStateRepository.updateCallState { it.copy(audioStatus = text) }
    }

    private suspend fun uplinkWriterLoop() {
        val out = upOut ?: return
        while (scope.isActive) {
            // Poll (never blocking-take): scope.cancel() must be
            // able to end this loop without a leaked thread.
            val chunk = withContext(Dispatchers.IO) {
                runCatching { upQueue.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS) }.getOrNull()
            } ?: continue
            // Echo test: the downlink loop feeds this same queue.
            runCatching {
                out.write(chunk)
                out.flush()
            }.onFailure { break }
        }
    }

    private suspend fun downlinkLoop() {
        val inp = downIn ?: return
        val frameBytes = ByteArray(FRAME_SAMPLES * 2)
        val utterance = ArrayList<Short>(FRAME_SAMPLES * MAX_UTTERANCE_FRAMES)
        var silenceFrames = 0
        var sttUnavailableReported = false
        try {
            while (scope.isActive) {
                val read = withContext(Dispatchers.IO) {
                    runCatching { readFull(inp, frameBytes) }.getOrDefault(-1)
                }
                if (read < frameBytes.size) break // pipe closed
                val frame = ShortArray(FRAME_SAMPLES) { i ->
                    ((frameBytes[i * 2].toInt() and 0xFF) or
                        (frameBytes[i * 2 + 1].toInt() shl 8)).toShort()
                }
                if (echoMode.get()) {
                    // P10: feed the caller's audio straight back —
                    // resampled 16 kHz -> 24 kHz first (feeding
                    // 16 kHz bytes into the 24 kHz track would play
                    // them ~1.5x fast and the helper would not
                    // recognise their own voice).
                    val up = resample16to24(frame)
                    if (!upQueue.offer(up)) {
                        upQueue.poll()
                        upQueue.offer(up)
                    }
                    continue
                }
                var energy = 0L
                for (s in frame) energy += kotlin.math.abs(s.toInt())
                val meanEnergy = (energy / FRAME_SAMPLES).toInt()
                if (meanEnergy >= SPEECH_ENERGY) {
                    silenceFrames = 0
                    for (s in frame) {
                        if (utterance.size < FRAME_SAMPLES * MAX_UTTERANCE_FRAMES) utterance.add(s)
                    }
                } else if (utterance.isNotEmpty()) {
                    silenceFrames++
                    for (s in frame) {
                        if (utterance.size < FRAME_SAMPLES * MAX_UTTERANCE_FRAMES) utterance.add(s)
                    }
                    if (silenceFrames >= SILENCE_FRAMES_TO_END ||
                        utterance.size >= FRAME_SAMPLES * MAX_UTTERANCE_FRAMES
                    ) {
                        val samples = utterance.toShortArray()
                        utterance.clear()
                        silenceFrames = 0
                        if (samples.size >= FRAME_SAMPLES * MIN_UTTERANCE_FRAMES) {
                            transcribeAndAnswer(samples).also { ok ->
                                if (!ok && !sttUnavailableReported) {
                                    sttUnavailableReported = true
                                    setStatus(
                                        "Caller ki awaaz sunai de rahi hai, lekin STT model " +
                                            "download nahi hai — transcript nahi ban raha."
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } catch (e: Exception) {
            // Pipe closed / session stopping — the watchdog ends it.
        }
    }

    /** Linear-interpolation resample, 16 kHz mono -> 24 kHz mono PCM16. */
    private fun resample16to24(frame: ShortArray): ByteArray {
        val outSamples = frame.size * 3 / 2
        val out = ByteArray(outSamples * 2)
        for (j in 0 until outSamples) {
            val pos = j * frame.size.toFloat() / outSamples
            val idx = pos.toInt().coerceIn(0, frame.size - 1)
            val frac = pos - idx
            val next = frame[(idx + 1).coerceAtMost(frame.size - 1)]
            val value = (frame[idx] + ((next - frame[idx]) * frac)).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            out[j * 2] = (value.toInt() and 0xFF).toByte()
            out[j * 2 + 1] = ((value.toInt() shr 8) and 0xFF).toByte()
        }
        return out
    }

    /** Reads exactly [buf.size] bytes, or -1 on EOF. */
    private fun readFull(inp: ParcelFileDescriptor.AutoCloseInputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val r = inp.read(buf, off, buf.size - off)
            if (r < 0) return -1
            off += r
        }
        return off
    }

    /**
     * Transcribes one utterance and answers it. Returns false when
     * the offline STT model is not ready (honest, not faked).
     */
    private suspend fun transcribeAndAnswer(samples: ShortArray): Boolean {
        if (!OfflineSttEngine.isReady(appContext)) return false
        val text = withContext(Dispatchers.Default) {
            OfflineSttEngine.transcribe(appContext, samples)
        }?.trim().orEmpty()
        if (text.isEmpty()) return true // silence / unintelligible — not an error
        conversation.onCallerText(text)
        return true
    }

    private suspend fun watchdogLoop() {
        var noBytesReported = false
        while (scope.isActive) {
            delay(1000)
            val stats = ShizukuManager.callAudioStats(owner).getOrNull()
            if (stats == null) continue
            if (!stats.active) {
                setStatus("Call audio band ho gaya (${stats.error.ifBlank { "shell session khatm" }}) — speakerphone par wapas.")
                JarvisStateRepository.updateCallState {
                    it.copy(audioMode = CallPower.CallAudioMode.SPEAKERPHONE)
                }
                mode = CallPower.CallAudioMode.SPEAKERPHONE
                runCatching { onSessionLost() }
                break
            }
            if (!noBytesReported && stats.downBytes == 0L && stats.downStallMs > 7_000) {
                noBytesReported = true
                setStatus("Caller ki awaaz abhi tak tap me nahi aayi (7 s) — bridge timeout.")
            }
        }
    }
}
