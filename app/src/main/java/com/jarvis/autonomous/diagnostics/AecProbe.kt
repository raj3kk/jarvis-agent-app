package com.jarvis.autonomous.diagnostics

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.jarvis.autonomous.R
import java.io.IOException
import java.io.OutputStream
import java.util.Collections
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * AEC probe engine (DIAGNOSTICS BUILD ONLY — never in a release).
 *
 * Answers the one question the 1.36.0 AEC pipeline depends on: does
 * Google's SpeechRecognizer on THIS phone honor
 * RecognizerIntent.EXTRA_AUDIO_SOURCE (API 33+)? The probe feeds
 * audio the app captured/generated itself through a
 * ParcelFileDescriptor pipe into the system recognizer and shows
 * on-screen whether the transcripts came back from the supplied
 * stream.
 *
 * Tests (research: work/AEC_OPEN_SOURCE_RESEARCH_2026-12-07.md §7):
 * - P0-1a CLIP (cloud): bundled phrase via pipe, room silent — the
 *   go/no-go discriminator. PASS = the clip's words came back.
 * - P0-1b LIVE MIC: AudioRecord → pipe → recognizer, user speaks.
 *   Proves the owned-mic plumbing (NOT the discriminator: if the
 *   recognizer ignored the extra and opened the mic itself, it
 *   would still transcribe here).
 * - P0-1c SILENCE: 8 s of zeros via pipe — the session must end
 *   cleanly, not hang.
 * - P0-1d CLIP (on-device): same clip through
 *   createOnDeviceSpeechRecognizer, if available.
 * - P0-2 PLATFORM AEC: AcousticEchoCanceler.isAvailable() +
 *   getEnabled() on a VOICE_COMMUNICATION AudioRecord.
 * - P0-3 LATENCY: output frames-per-buffer + sample rate (the AEC
 *   delay-line number).
 *
 * The probe NEVER touches the app's own mic loop: run it with the
 * mic OFF (Command tab), or a concurrent session may return
 * ERROR_RECOGNIZER_BUSY. Every recognizer / AudioRecord / pipe is
 * created, used and destroyed inside one test — nothing leaks into
 * normal Jarvis behavior.
 */
class AecProbeRunner(private val appContext: Context) {

    companion object {
        const val SAMPLE_RATE_HZ = 16000
        const val CLIP_TIMEOUT_MS = 25_000L
        const val LIVE_MIC_TIMEOUT_MS = 30_000L
        const val SILENCE_TIMEOUT_MS = 20_000L
        const val SILENCE_SECONDS = 8
        const val LIVE_MIC_MAX_SECONDS = 15
        private const val CHUNK_BYTES = 3200 // 100 ms at 16 kHz mono PCM16
        private const val CHUNK_MS = 100L
    }

    /** What to write into the pipe. */
    private sealed interface Feed {
        /** Finite bytes, written paced at real-time speed. */
        data class Bytes(val data: ByteArray) : Feed

        /** Zeros for [seconds] seconds, paced. */
        data class Silence(val seconds: Int) : Feed

        /** Live AudioRecord pump until the job is cancelled, then the stream is closed. */
        data class LiveMic(val maxSeconds: Int) : Feed

        suspend fun writeTo(out: OutputStream, log: (String) -> Unit) {
            when (this) {
                is Bytes -> writePaced(out, data, log)
                is Silence -> {
                    val total = SAMPLE_RATE_HZ * 2 * seconds
                    writePaced(out, ByteArray(total), log)
                }
                is LiveMic -> pumpLiveMic(out, maxSeconds, log)
            }
        }

        private suspend fun writePaced(out: OutputStream, data: ByteArray, log: (String) -> Unit) {
            var offset = 0
            while (offset < data.size) {
                val chunkStart = System.currentTimeMillis()
                val n = minOf(CHUNK_BYTES, data.size - offset)
                out.write(data, offset, n)
                out.flush()
                offset += n
                val elapsed = System.currentTimeMillis() - chunkStart
                val sleepMs = CHUNK_MS - elapsed
                if (sleepMs > 0) delay(sleepMs)
            }
            log("pipe-feed-done bytes=${data.size}")
        }

        private suspend fun pumpLiveMic(out: OutputStream, maxSeconds: Int, log: (String) -> Unit) {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBuf <= 0) {
                log("audiorecord-minbuf-error=$minBuf")
                return
            }
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                log("audiorecord-not-initialized (mic permission ya busy?)")
                rec.release()
                return
            }
            val buf = ByteArray(CHUNK_BYTES)
            val deadlineMs = System.currentTimeMillis() + maxSeconds * 1000L
            try {
                rec.startRecording()
                log("audiorecord-started")
                while (currentCoroutineContext().isActive &&
                    System.currentTimeMillis() < deadlineMs
                ) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n > 0) {
                        out.write(buf, 0, n)
                        out.flush()
                    } else if (n == 0) {
                        delay(10)
                    } else {
                        log("audiorecord-read-error=$n")
                        break
                    }
                }
                log("audiorecord-pump-done")
            } finally {
                runCatching { rec.stop() }
                rec.release()
                log("audiorecord-released")
            }
        }
    }

    private sealed interface SessionOutcome {
        data class Results(val transcript: String, val partials: List<String>) : SessionOutcome
        data class Error(val code: Int, val partials: List<String>) : SessionOutcome
        object Timeout : SessionOutcome
        object UnsupportedApi : SessionOutcome
    }

    /** Runs all six tests in order, calling [onResult] as each finishes. */
    suspend fun runAll(onResult: (AecProbeResult) -> Unit): List<AecProbeResult> {
        val results = mutableListOf<AecProbeResult>()
        val clip = runClipTest(useOnDevice = false)
        results.add(clip); onResult(clip)
        val live = runLiveMicTest()
        results.add(live); onResult(live)
        val silence = runSilenceTest()
        results.add(silence); onResult(silence)
        val onDevice = runClipTest(useOnDevice = true)
        results.add(onDevice); onResult(onDevice)
        val aec = runPlatformAecTest()
        results.add(aec); onResult(aec)
        val latency = runLatencyTest()
        results.add(latency); onResult(latency)
        return results
    }

    /** P0-1a (cloud) / P0-1d (on-device): the bundled clip through the pipe. */
    suspend fun runClipTest(useOnDevice: Boolean): AecProbeResult {
        val id = if (useOnDevice) "P0-1d" else "P0-1a"
        val title = if (useOnDevice) "CLIP (on-device recognizer)" else "CLIP (cloud recognizer)"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "API < 33 — EXTRA_AUDIO_SOURCE is phone par available hi nahi.", ""
            )
        }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            return AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "SpeechRecognizer is phone par available nahi hai.", ""
            )
        }
        if (useOnDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            !SpeechRecognizer.isOnDeviceRecognitionAvailable(appContext)
        ) {
            return AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "On-device recognizer available nahi hai.", ""
            )
        }
        val clip = readClipBytes()
            ?: return AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "Bundled clip asset nahi mila (R.raw.aec_probe_clip_pcm).", ""
            )
        if (clip.size != AecProbeVerdict.CLIP_BYTES) {
            return AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "Clip asset ka size galat hai (${clip.size} bytes, expected ${AecProbeVerdict.CLIP_BYTES}).", ""
            )
        }
        val logLines = Collections.synchronizedList(mutableListOf<String>())
        val outcome = runSession(Feed.Bytes(clip), useOnDevice, CLIP_TIMEOUT_MS) { logLines.add(it) }
        val (status, detail) = when (outcome) {
            is SessionOutcome.Results ->
                AecProbeVerdict.evaluateClip(outcome.transcript, null, false)
            is SessionOutcome.Error ->
                AecProbeVerdict.evaluateClip(null, outcome.code, false)
            SessionOutcome.Timeout ->
                AecProbeVerdict.evaluateClip(null, null, true)
            SessionOutcome.UnsupportedApi ->
                AecProbeStatus.UNKNOWN to "API < 33."
        }
        val partials = when (outcome) {
            is SessionOutcome.Results -> outcome.partials
            is SessionOutcome.Error -> outcome.partials
            else -> emptyList()
        }
        return AecProbeResult(id, title, status, detail, buildRaw(logLines, partials))
    }

    /** P0-1b: live mic audio via AudioRecord → pipe → recognizer. */
    suspend fun runLiveMicTest(): AecProbeResult {
        val id = "P0-1b"
        val title = "LIVE MIC (AudioRecord → pipe)"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "API < 33 — EXTRA_AUDIO_SOURCE is phone par available hi nahi.", ""
            )
        }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            return AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "SpeechRecognizer is phone par available nahi hai.", ""
            )
        }
        val logLines = Collections.synchronizedList(mutableListOf<String>())
        val outcome = runSession(
            Feed.LiveMic(LIVE_MIC_MAX_SECONDS), useOnDevice = false, LIVE_MIC_TIMEOUT_MS
        ) { logLines.add(it) }
        val (status, detail) = when (outcome) {
            is SessionOutcome.Results ->
                AecProbeVerdict.evaluateLiveMic(outcome.transcript, null, false)
            is SessionOutcome.Error ->
                AecProbeVerdict.evaluateLiveMic(null, outcome.code, false)
            SessionOutcome.Timeout ->
                AecProbeVerdict.evaluateLiveMic(null, null, true)
            SessionOutcome.UnsupportedApi ->
                AecProbeStatus.UNKNOWN to "API < 33."
        }
        val partials = when (outcome) {
            is SessionOutcome.Results -> outcome.partials
            is SessionOutcome.Error -> outcome.partials
            else -> emptyList()
        }
        return AecProbeResult(
            id, title, status,
            "$detail (Note: ye test akele prove nahi karta ki extra honor hua — CLIP test discriminator hai.)",
            buildRaw(logLines, partials)
        )
    }

    /** P0-1c: silence through the pipe — the session must end cleanly, not hang. */
    suspend fun runSilenceTest(): AecProbeResult {
        val id = "P0-1c"
        val title = "SILENCE (8s zeros via pipe)"
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "API < 33 — EXTRA_AUDIO_SOURCE is phone par available hi nahi.", ""
            )
        }
        if (!SpeechRecognizer.isRecognitionAvailable(appContext)) {
            return AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "SpeechRecognizer is phone par available nahi hai.", ""
            )
        }
        val logLines = Collections.synchronizedList(mutableListOf<String>())
        val outcome = runSession(
            Feed.Silence(SILENCE_SECONDS), useOnDevice = false, SILENCE_TIMEOUT_MS
        ) { logLines.add(it) }
        val (status, detail) = when (outcome) {
            is SessionOutcome.Results ->
                AecProbeVerdict.evaluateSilence(true, null, false)
            is SessionOutcome.Error ->
                AecProbeVerdict.evaluateSilence(true, outcome.code, false)
            SessionOutcome.Timeout ->
                AecProbeVerdict.evaluateSilence(false, null, true)
            SessionOutcome.UnsupportedApi ->
                AecProbeStatus.UNKNOWN to "API < 33."
        }
        val partials = when (outcome) {
            is SessionOutcome.Results -> outcome.partials
            is SessionOutcome.Error -> outcome.partials
            else -> emptyList()
        }
        return AecProbeResult(id, title, status, detail, buildRaw(logLines, partials))
    }

    /** P0-2: platform AEC availability on this device. */
    fun runPlatformAecTest(): AecProbeResult {
        val id = "P0-2"
        val title = "PLATFORM AEC (AcousticEchoCanceler)"
        if (!AcousticEchoCanceler.isAvailable()) {
            return AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "Is phone par platform AEC hai hi nahi (isAvailable=false) — Speex hi rasta hai.", ""
            )
        }
        var rec: AudioRecord? = null
        var aec: AcousticEchoCanceler? = null
        return try {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                SAMPLE_RATE_HZ, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                (if (minBuf > 0) minBuf else 4096) * 2
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                AecProbeResult(
                    id, title, AecProbeStatus.UNKNOWN,
                    "VOICE_COMMUNICATION AudioRecord init nahi hua — platform AEC check nahi ho paya.", ""
                )
            } else {
                aec = AcousticEchoCanceler.create(rec.audioSessionId)
                if (aec == null) {
                    AecProbeResult(
                        id, title, AecProbeStatus.FAIL,
                        "isAvailable=true par create(session) null aaya — HAL AEC deta hai par attach nahi hota.", ""
                    )
                } else if (aec.enabled) {
                    AecProbeResult(
                        id, title, AecProbeStatus.PASS,
                        "Platform AEC available + enabled hai (session ${rec.audioSessionId}) — free bonus, Speex ke saath try ho sakta hai.", ""
                    )
                } else {
                    AecProbeResult(
                        id, title, AecProbeStatus.FAIL,
                        "Platform AEC available hai par enabled=false — HAL deta hai par on nahi hota.", ""
                    )
                }
            }
        } catch (e: Exception) {
            AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "Platform AEC check me exception: ${e.javaClass.simpleName}.", ""
            )
        } finally {
            runCatching { aec?.release() }
            rec?.release()
        }
    }

    /** P0-3: output buffer latency (the AEC delay-line number). */
    fun runLatencyTest(): AecProbeResult {
        val id = "P0-3"
        val title = "OUTPUT LATENCY (AudioTrack buffer)"
        return try {
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val frames = am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()
            val rate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
            if (frames == null || rate == null || rate <= 0) {
                AecProbeResult(
                    id, title, AecProbeStatus.UNKNOWN,
                    "Output frames/rate nahi mile (frames=$frames, rate=$rate).", ""
                )
            } else {
                val ms = frames * 1000 / rate
                AecProbeResult(
                    id, title, AecProbeStatus.PASS,
                    "Output buffer: $frames frames @ $rate Hz = ~$ms ms (ye AEC delay-line ke kaam aayega).",
                    "framesPerBuffer=$frames sampleRate=$rate"
                )
            }
        } catch (e: Exception) {
            AecProbeResult(
                id, title, AecProbeStatus.UNKNOWN,
                "Latency check me exception: ${e.javaClass.simpleName}.", ""
            )
        }
    }

    /**
     * One recognizer session fed from [feed] through a pipe.
     * Recognizer create/startListening/destroy happen on the main
     * thread (the app's own convention — callbacks arrive there);
     * the pipe writer runs on IO; the session ends on the first
     * terminal callback (results/error) or the timeout.
     */
    private suspend fun runSession(
        feed: Feed,
        useOnDevice: Boolean,
        timeoutMs: Long,
        log: (String) -> Unit
    ): SessionOutcome = coroutineScope {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return@coroutineScope SessionOutcome.UnsupportedApi
        }
        val pipe = ParcelFileDescriptor.createPipe()
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        val done = CompletableDeferred<SessionOutcome>()
        val partials = Collections.synchronizedList(mutableListOf<String>())
        val listener = object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                log("ready")
            }

            override fun onBeginningOfSpeech() {
                log("speech-start")
            }

            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}

            override fun onEndOfSpeech() {
                log("speech-end")
            }

            override fun onError(error: Int) {
                log("error=${AecProbeVerdict.errorName(error)}")
                done.complete(SessionOutcome.Error(error, partials.toList()))
            }

            override fun onResults(results: Bundle?) {
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull().orEmpty()
                log("results=\"$text\"")
                done.complete(SessionOutcome.Results(text, partials.toList()))
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val matches = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                val text = matches?.firstOrNull().orEmpty()
                if (text.isNotBlank()) {
                    partials.add(text)
                    log("partial=\"$text\"")
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {
                log("event=$eventType")
            }
        }
        var recognizer: SpeechRecognizer? = null
        try {
            recognizer = withContext(Dispatchers.Main) {
                try {
                    val r = if (useOnDevice) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            SpeechRecognizer.createOnDeviceSpeechRecognizer(appContext)
                        } else {
                            null
                        }
                    } else {
                        SpeechRecognizer.createSpeechRecognizer(appContext)
                    }
                    r?.setRecognitionListener(listener)
                    r
                } catch (e: Exception) {
                    log("create-failed: ${e.javaClass.simpleName}: ${e.message}")
                    null
                }
            }
            if (recognizer == null) {
                return@coroutineScope SessionOutcome.Error(SpeechRecognizer.ERROR_CLIENT, emptyList())
            }
            val started = withContext(Dispatchers.Main) {
                try {
                    recognizer.startListening(buildProbeIntent(readEnd))
                    true
                } catch (e: Exception) {
                    log("startListening-failed: ${e.javaClass.simpleName}: ${e.message}")
                    false
                }
            }
            if (!started) {
                return@coroutineScope SessionOutcome.Error(SpeechRecognizer.ERROR_CLIENT, emptyList())
            }
            // Mic-indicator sample (informational): during the CLIP
            // test the probe itself holds no AudioRecord, so any
            // active recording config means the recognizer opened
            // the mic itself. During LIVE MIC the probe's own
            // AudioRecord shows up — expected there.
            val micSampleJob = launch(Dispatchers.IO) {
                delay(1500)
                val sample = sampleActiveRecordings()
                if (sample.isNotBlank()) log(sample)
            }
            val writerJob = launch(Dispatchers.IO) {
                try {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeEnd).use { stream ->
                        feed.writeTo(stream, log)
                    }
                } catch (e: IOException) {
                    log("pipe-write: ${e.message}")
                } catch (e: Exception) {
                    log("pipe-write-failed: ${e.javaClass.simpleName}: ${e.message}")
                }
            }
            val outcome = withTimeoutOrNull(timeoutMs) { done.await() } ?: SessionOutcome.Timeout
            micSampleJob.cancel()
            writerJob.cancel()
            outcome
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                runCatching { recognizer?.destroy() }
            }
            runCatching { readEnd.close() }
            runCatching { writeEnd.close() }
        }
    }

    private fun buildProbeIntent(audioSource: ParcelFileDescriptor): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, appContext.packageName)
            // API 33+: the escape hatch — the recognizer reads OUR audio.
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, audioSource)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SAMPLE_RATE_HZ)
        }
    }

    private fun sampleActiveRecordings(): String {
        return try {
            val am = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val active = am.activeRecordingConfigurations
            if (active.isEmpty()) {
                "mic-active-during-feed: none (koi mic khula nahi — recognizer ne mic nahi khola)"
            } else {
                val sources = active.map { audioSourceName(it.clientAudioSource) }.distinct()
                "mic-active-during-feed: ${active.size} (source: ${sources.joinToString(", ")})"
            }
        } catch (e: Exception) {
            "mic-active-sample-failed: ${e.javaClass.simpleName}"
        }
    }

    private fun audioSourceName(source: Int): String = when (source) {
        MediaRecorder.AudioSource.DEFAULT -> "DEFAULT"
        MediaRecorder.AudioSource.MIC -> "MIC"
        MediaRecorder.AudioSource.VOICE_COMMUNICATION -> "VOICE_COMMUNICATION"
        MediaRecorder.AudioSource.VOICE_RECOGNITION -> "VOICE_RECOGNITION"
        MediaRecorder.AudioSource.CAMCORDER -> "CAMCORDER"
        MediaRecorder.AudioSource.VOICE_CALL -> "VOICE_CALL"
        else -> "src=$source"
    }

    private fun readClipBytes(): ByteArray? {
        return try {
            appContext.resources.openRawResource(R.raw.aec_probe_clip_pcm).use { it.readBytes() }
        } catch (e: Exception) {
            null
        }
    }

    private fun buildRaw(logLines: List<String>, partials: List<String>): String {
        val sb = StringBuilder()
        if (logLines.isNotEmpty()) sb.append("log: ").append(logLines.joinToString(" | "))
        if (partials.isNotEmpty()) {
            if (sb.isNotEmpty()) sb.append(" | ")
            sb.append("partials: ").append(partials.joinToString(" / "))
        }
        return sb.toString()
    }
}
