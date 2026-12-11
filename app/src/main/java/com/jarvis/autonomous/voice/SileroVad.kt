package com.jarvis.autonomous.voice

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import com.jarvis.autonomous.agent.SttFallbackPolicy
import com.jarvis.autonomous.agent.VadPolicy
import java.nio.FloatBuffer
import java.nio.LongBuffer

/**
 * 1.76.0 (vc141 point 3/4) — Silero VAD (MIT, Silero Team;
 * assets/silero_vad.onnx, 2,204,103 bytes, SHA-256 pinned in
 * VadPolicy) on the already-bundled ONNX Runtime, plus the
 * short AudioRecord capture used ONLY by the Gemini-audio STT
 * fallback when the platform recognizer returns empty.
 *
 * Echo-gate: VadPolicy.step refuses to open a user turn while
 * Jarvis speaks. Endpointing: 600 ms min-silence, 300 ms
 * pre-roll kept in the captured clip.
 */
class SileroVadEngine(context: Context) {
    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession
    private var state = FloatArray(2 * 1 * 128)
    private var contextSamples = FloatArray(VadPolicy.CONTEXT_SAMPLES)
    private var policyState = VadPolicy.State()

    init {
        val bytes = context.assets.open(VadPolicy.MODEL_ASSET).use {
            it.readBytes()
        }
        require(bytes.size.toLong() == VadPolicy.MODEL_BYTES) {
            "silero model size mismatch"
        }
        session = env.createSession(bytes, OrtSession.SessionOptions())
    }

    fun reset() {
        state = FloatArray(2 * 1 * 128)
        contextSamples = FloatArray(VadPolicy.CONTEXT_SAMPLES)
        policyState = VadPolicy.State()
    }

    /** Speech probability for one 512-sample 16 kHz window. */
    fun probability(window: FloatArray): Float {
        require(window.size == VadPolicy.WINDOW_SAMPLES)
        val input = FloatArray(VadPolicy.CONTEXT_SAMPLES + window.size)
        contextSamples.copyInto(input, 0)
        window.copyInto(input, VadPolicy.CONTEXT_SAMPLES)
        contextSamples = window.copyOfRange(
            window.size - VadPolicy.CONTEXT_SAMPLES, window.size
        )
        val inputTensor = OnnxTensor.createTensor(
            env, FloatBuffer.wrap(input),
            longArrayOf(1, input.size.toLong())
        )
        val stateTensor = OnnxTensor.createTensor(
            env, FloatBuffer.wrap(state), longArrayOf(2, 1, 128)
        )
        val srTensor = OnnxTensor.createTensor(
            env,
            LongBuffer.wrap(longArrayOf(VadPolicy.SAMPLE_RATE.toLong())),
            longArrayOf(1)
        )
        inputTensor.use { i ->
            stateTensor.use { s ->
                srTensor.use { sr ->
                    session.run(
                        mapOf("input" to i, "state" to s, "sr" to sr)
                    ).use { result ->
                        val prob = (result[0].value as Array<FloatArray>)[0][0]
                        @Suppress("UNCHECKED_CAST")
                        val newState =
                            result[1].value as Array<Array<FloatArray>>
                        var idx = 0
                        for (a in newState) for (b in a) for (v in b) {
                            state[idx++] = v
                        }
                        return prob
                    }
                }
            }
        }
    }

    /** Feed one window; returns the endpointing event. */
    fun feed(window: FloatArray, jarvisSpeaking: Boolean): VadPolicy.Event {
        val prob = if (jarvisSpeaking) 0f else probability(window)
        val windowMs = window.size * 1000 / VadPolicy.SAMPLE_RATE
        val (next, event) = VadPolicy.step(
            policyState, prob, windowMs, jarvisSpeaking
        )
        policyState = next
        return event
    }

    fun close() {
        runCatching { session.close() }
    }
}

/**
 * Short fallback capture: 16 kHz mono PCM16, Silero endpoint
 * or hard cap. Returns raw PCM16 bytes (empty on any failure
 * — the caller then says so honestly, never invents text).
 */
object VoiceCaptureFallback {
    fun capturePcm16(
        context: Context,
        jarvisSpeaking: () -> Boolean,
        maxSeconds: Int = 10
    ): ByteArray {
        val cap = minOf(maxSeconds, SttFallbackPolicy.MAX_AUDIO_SECONDS)
        val minBuf = AudioRecord.getMinBufferSize(
            VadPolicy.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return ByteArray(0)
        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                VadPolicy.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, VadPolicy.WINDOW_SAMPLES * 4)
            )
        }.getOrNull() ?: return ByteArray(0)
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            return ByteArray(0)
        }
        val vad = runCatching { SileroVadEngine(context) }.getOrNull()
        val out = mutableListOf<Byte>()
        val preRoll = ArrayDeque<ByteArray>()
        val preRollWindows =
            VadPolicy.PRE_ROLL_MS * VadPolicy.SAMPLE_RATE / 1000 /
                VadPolicy.WINDOW_SAMPLES
        var heardSpeech = false
        try {
            record.startRecording()
            val window = ShortArray(VadPolicy.WINDOW_SAMPLES)
            val maxWindows = cap * VadPolicy.SAMPLE_RATE /
                VadPolicy.WINDOW_SAMPLES
            var windows = 0
            while (windows < maxWindows) {
                var read = 0
                while (read < window.size) {
                    val n = record.read(
                        window, read, window.size - read,
                        AudioRecord.READ_BLOCKING
                    )
                    if (n <= 0) break
                    read += n
                }
                if (read < window.size) break
                windows++
                val pcm = ByteArray(window.size * 2)
                val floats = FloatArray(window.size)
                for (i in window.indices) {
                    val v = window[i].toInt()
                    pcm[i * 2] = (v and 0xFF).toByte()
                    pcm[i * 2 + 1] = ((v shr 8) and 0xFF).toByte()
                    floats[i] = v / 32768f
                }
                val event = vad?.feed(floats, jarvisSpeaking())
                    ?: VadPolicy.Event.NONE
                if (!heardSpeech) {
                    preRoll.addLast(pcm)
                    while (preRoll.size > preRollWindows) preRoll.removeFirst()
                    if (event == VadPolicy.Event.SPEECH_START) {
                        heardSpeech = true
                        preRoll.forEach { chunk -> chunk.forEach { out.add(it) } }
                        preRoll.clear()
                    }
                } else {
                    pcm.forEach { out.add(it) }
                    if (event == VadPolicy.Event.ENDPOINT) break
                }
                if (jarvisSpeaking()) return ByteArray(0)
            }
        } catch (e: Exception) {
            return ByteArray(0)
        } finally {
            runCatching { record.stop() }
            record.release()
            vad?.close()
        }
        return if (heardSpeech) out.toByteArray() else ByteArray(0)
    }
}
