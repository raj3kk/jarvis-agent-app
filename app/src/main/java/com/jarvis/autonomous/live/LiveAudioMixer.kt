package com.jarvis.autonomous.live

/**
 * 1.53.0 (Live L2 + camera) — pure live-audio mixer. No Android
 * imports: this file compiles in the local JVM harness.
 *
 * Why a mixer: in camera mode the audience must hear BOTH Jarvis
 * (TTS) and the user (mic), but RootEncoder's GenericStream takes
 * ONE audio source (BufferAudioSource). The service feeds the
 * mixed 48 kHz mono s16le PCM into that one source.
 *
 * Half-duplex ducking (no echo loop): while Jarvis is speaking
 * (TTS PCM arriving), the mic is ducked to ZERO — the speaker
 * output would otherwise come back through the mic and echo in
 * the stream. The user is heard when Jarvis is silent. A short
 * hold ([TTS_HOLD_MS]) keeps the mic ducked just after speech
 * ends so the tail does not cut in mid-word.
 *
 * Inputs are 48 kHz mono s16le (TTS via PcmResampler, mic via
 * AudioRecord at 48 kHz). Lengths may differ — the overlap is
 * mixed, the longer tail passes through. Samples are clamped to
 * the Short range (never wrap).
 */
object LiveAudioMixer {

    /** Mic stays ducked this long after the last TTS chunk. */
    const val TTS_HOLD_MS = 300L

    /** Mixes [ttsPcm] (48 kHz mono, nullable) with [micPcm]
     *  (48 kHz mono, nullable). When [ttsActive] the mic is
     *  ducked to zero; otherwise the two are summed and clamped.
     *  A null/empty input is silence. Returns an empty array when
     *  both inputs are empty. Never throws on odd/short input —
     *  a trailing odd byte is dropped. */
    fun mix(ttsPcm: ByteArray?, micPcm: ByteArray?, ttsActive: Boolean): ByteArray {
        val ttsLen = (ttsPcm?.size ?: 0) - ((ttsPcm?.size ?: 0) % 2)
        val micLen = (micPcm?.size ?: 0) - ((micPcm?.size ?: 0) % 2)
        val outLen = maxOf(ttsLen, micLen)
        if (outLen <= 0) return ByteArray(0)
        val out = ByteArray(outLen)
        var i = 0
        while (i < outLen) {
            val tts = if (i < ttsLen) readShort(ttsPcm!!, i) else 0
            val mic = if (!ttsActive && i < micLen) readShort(micPcm!!, i) else 0
            val mixed = (tts + mic).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i] = (mixed and 0xFF).toByte()
            out[i + 1] = ((mixed ushr 8) and 0xFF).toByte()
            i += 2
        }
        return out
    }

    /** Is the mic ducked right now? True while TTS is active or
     *  inside the hold window after the last TTS chunk. */
    fun isMicDucked(lastTtsAtMs: Long, nowMs: Long): Boolean =
        lastTtsAtMs > 0L && nowMs - lastTtsAtMs < TTS_HOLD_MS

    private fun readShort(bytes: ByteArray, off: Int): Int {
        val lo = bytes[off].toInt() and 0xFF
        val hi = bytes[off + 1].toInt()
        return (hi shl 8) or lo
    }
}
