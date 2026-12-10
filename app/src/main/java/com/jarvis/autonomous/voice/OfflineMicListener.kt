package com.jarvis.autonomous.voice

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlin.math.sqrt

/**
 * 1.49.0 (P3, offline STT) — one-shot offline mic capture.
 *
 * Records 16 kHz mono PCM from the mic with a simple energy
 * VAD: capture starts returning once speech is heard, and ends
 * after [OfflineSttPolicy.END_SILENCE_MS] of silence (or the
 * [OfflineSttPolicy.MAX_LISTEN_MS] cap, or
 * [OfflineSttPolicy.MAX_LEADING_SILENCE_MS] with no speech at
 * all). Deliberately cruder than Silero VAD (plan §3.1) — this
 * is the v1 one-shot fallback, not the always-on loop; the loop
 * replacement with a real VAD is v2.
 *
 * Blocking — the caller runs it on Dispatchers.IO. Never
 * throws: null on any problem (no mic permission, AudioRecord
 * init failure, no speech). CI-gated (needs a mic) — NOT in the
 * JVM harness. The thresholds live in [OfflineSttPolicy].
 */
object OfflineMicListener {

    private const val CHUNK_MS = 100L
    private const val CHUNK_SAMPLES = (OfflineSttPolicy.SAMPLE_RATE * CHUNK_MS / 1000).toInt()

    /**
     * Captures one utterance (16 kHz mono PCM16), or null when
     * nothing was heard / the mic could not start. Leading
     * silence is trimmed (the returned array starts at the first
     * speech chunk); up to one trailing silence chunk is kept
     * (the decoder tolerates it, and it avoids clipping the
     * last word).
     */
    fun captureOnce(): ShortArray? {
        val minBuf = AudioRecord.getMinBufferSize(
            OfflineSttPolicy.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null
        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                OfflineSttPolicy.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, CHUNK_SAMPLES * 4)
            )
        }.getOrNull() ?: return null
        return try {
            if (record.state != AudioRecord.STATE_INITIALIZED) return null
            record.startRecording()
            captureLoop(record)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { record.stop() }
            runCatching { record.release() }
        }
    }

    private fun captureLoop(record: AudioRecord): ShortArray? {
        val out = ArrayList<Short>()
        val buf = ShortArray(CHUNK_SAMPLES)
        val maxChunks = (OfflineSttPolicy.MAX_LISTEN_MS / CHUNK_MS).toInt()
        val silenceChunks = (OfflineSttPolicy.END_SILENCE_MS / CHUNK_MS).toInt()
        val leadingChunks = (OfflineSttPolicy.MAX_LEADING_SILENCE_MS / CHUNK_MS).toInt()
        var heardSpeech = false
        var silenceRun = 0
        var chunks = 0
        while (chunks < maxChunks) {
            val read = record.read(buf, 0, buf.size)
            if (read <= 0) break
            chunks++
            val rmsDb = rmsDb(buf, read)
            val isSpeech = rmsDb > OfflineSttPolicy.SPEECH_RMS_DB
            if (isSpeech) {
                heardSpeech = true
                silenceRun = 0
                for (i in 0 until read) out.add(buf[i])
            } else if (heardSpeech) {
                silenceRun++
                for (i in 0 until read) out.add(buf[i])
                if (silenceRun >= silenceChunks) break
            } else {
                if (chunks >= leadingChunks) break
            }
        }
        if (!heardSpeech || out.isEmpty()) return null
        return out.toShortArray()
    }

    /** RMS of a PCM16 chunk in dBFS (pure math — see the test seam in OfflineSttPolicyTest for the formula). */
    fun rmsDb(samples: ShortArray, count: Int): Float {
        if (count <= 0) return -120f
        var sum = 0.0
        for (i in 0 until count) {
            val v = samples[i] / 32768.0
            sum += v * v
        }
        val rms = sqrt(sum / count)
        if (rms <= 0.0) return -120f
        return (20.0 * kotlin.math.log10(rms)).toFloat()
    }
}
