package com.jarvis.autonomous.live

/**
 * 1.37.0 (YouTube Live v1) — pure PCM resampler for the live
 * stream's audio track. No Android imports: this file compiles in
 * the local JVM harness.
 *
 * Why: Swara TTS decodes to 24 kHz mono s16le PCM (see
 * SwaraTtsClient.SAMPLE_RATE), while the RTMP audio encoder runs
 * at 48 kHz mono (YouTube's standard ingest rate). The resampler
 * converts the TTS tap to 48 kHz mono before it is fed to
 * RootEncoder's BufferAudioSource. Silence is never manufactured
 * here — when Jarvis is not speaking, no PCM arrives and the
 * BufferAudioSource streams its own silence.
 *
 * This is NOT speaker re-capture: the PCM comes straight from the
 * TTS decoder via the live-stream tap in SwaraTtsClient (in-process
 * only). The speaker+mic path would be echo/feedback and is never
 * used for the stream.
 *
 * Linear interpolation, chunk-continuous: the last sample of the
 * previous chunk is kept ([prevSample]) so a chunk boundary never
 * clicks. Stereo input is downmixed to mono by averaging the two
 * channels (Int math, no overflow). A trailing odd byte is
 * dropped (s16le needs pairs).
 */
class PcmResampler(
    private val sourceRateHz: Int,
    private val channels: Int,
    private val targetRateHz: Int = LiveStreamConfig.AUDIO_SAMPLE_RATE_HZ,
) {
    private var prevSample: Short = 0
    private var havePrev: Boolean = false

    fun reset() {
        prevSample = 0
        havePrev = false
    }

    /**
     * Resamples one s16le PCM chunk to [targetRateHz] mono.
     * Returns an empty array for empty input. Never throws on
     * short/odd input — a trailing odd byte is dropped.
     */
    fun feed(pcm: ByteArray): ByteArray {
        if (pcm.isEmpty()) return ByteArray(0)
        val usable = pcm.size - (pcm.size % 2)
        if (usable <= 0) return ByteArray(0)
        // Bytes -> mono shorts (s16le; stereo averaged to mono).
        val frames = usable / 2
        val monoCount = if (channels == 2) frames / 2 else frames
        if (monoCount <= 0) return ByteArray(0)
        val mono = ShortArray(monoCount)
        if (channels == 2) {
            for (i in 0 until monoCount) {
                val l = readShort(pcm, i * 4)
                val r = readShort(pcm, i * 4 + 2)
                mono[i] = ((l.toInt() + r.toInt()) / 2).toShort()
            }
        } else {
            for (i in 0 until monoCount) {
                mono[i] = readShort(pcm, i * 2)
            }
        }
        // Passthrough: already the target rate and mono.
        if (sourceRateHz == targetRateHz) {
            prevSample = mono[monoCount - 1]
            havePrev = true
            return toBytes(mono)
        }
        // Generic ratio resample with linear interpolation.
        // ext[0] is the previous chunk's last sample (or the
        // first sample when there is no previous chunk), so the
        // interpolation grid is continuous across chunk ends.
        val ext = ShortArray(monoCount + 1)
        ext[0] = if (havePrev) prevSample else mono[0]
        mono.copyInto(ext, 1)
        prevSample = mono[monoCount - 1]
        havePrev = true
        val outCount = ((monoCount.toLong() * targetRateHz + sourceRateHz - 1) / sourceRateHz).toInt()
        if (outCount <= 0) return ByteArray(0)
        val out = ShortArray(outCount)
        val ratio = sourceRateHz.toDouble() / targetRateHz.toDouble()
        for (j in 0 until outCount) {
            val pos = j * ratio + 1.0 // position in ext coordinates
            val i0 = pos.toInt().coerceIn(0, monoCount)
            val frac = (pos - i0).coerceIn(0.0, 1.0)
            val i1 = (i0 + 1).coerceAtMost(monoCount)
            val a = ext[i0].toInt()
            val b = ext[i1].toInt()
            out[j] = (a + ((b - a) * frac)).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return toBytes(out)
    }

    private fun readShort(bytes: ByteArray, off: Int): Short {
        val lo = bytes[off].toInt() and 0xFF
        val hi = bytes[off + 1].toInt()
        return ((hi shl 8) or lo).toShort()
    }

    private fun toBytes(samples: ShortArray): ByteArray {
        val out = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val v = samples[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        return out
    }
}
