package com.jarvis.autonomous.live

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.53.0 (Live L2 + camera) — pure tests for LiveAudioMixer:
 * half-duplex ducking, summing + clamping, length mismatch and
 * odd-byte handling. No Android APIs — runs in the JVM harness.
 *
 * Samples are s16le little-endian: value 0x0100 = bytes [0x00,
 * 0x01]; value -0x0100 = [0x00, 0xFF].
 */
class LiveAudioMixerTest {

    private fun sample(value: Int): ByteArray {
        val v = value.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
        return byteArrayOf((v and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte())
    }

    private fun readSample(bytes: ByteArray, index: Int): Int {
        val lo = bytes[index * 2].toInt() and 0xFF
        val hi = bytes[index * 2 + 1].toInt()
        return (hi shl 8) or lo
    }

    @Test
    fun `mic passes through when tts is silent`() {
        val out = LiveAudioMixer.mix(null, sample(1000), ttsActive = false)
        assertEquals(1000, readSample(out, 0))
    }

    @Test
    fun `tts passes through when mic is silent`() {
        val out = LiveAudioMixer.mix(sample(2000), null, ttsActive = true)
        assertEquals(2000, readSample(out, 0))
    }

    @Test
    fun `mic is ducked to zero while tts is active`() {
        val out = LiveAudioMixer.mix(sample(2000), sample(1000), ttsActive = true)
        assertEquals(2000, readSample(out, 0))
    }

    @Test
    fun `tts and mic sum when tts is not active`() {
        val out = LiveAudioMixer.mix(sample(2000), sample(1000), ttsActive = false)
        assertEquals(3000, readSample(out, 0))
    }

    @Test
    fun `sum clamps at the short range instead of wrapping`() {
        val out = LiveAudioMixer.mix(sample(30000), sample(30000), ttsActive = false)
        assertEquals(Short.MAX_VALUE.toInt(), readSample(out, 0))
        val outNeg = LiveAudioMixer.mix(sample(-30000), sample(-30000), ttsActive = false)
        assertEquals(Short.MIN_VALUE.toInt(), readSample(outNeg, 0))
    }

    @Test
    fun `longer tail passes through`() {
        val tts = sample(100) + sample(200)
        val mic = sample(10)
        val out = LiveAudioMixer.mix(tts, mic, ttsActive = false)
        assertEquals(2, out.size / 2)
        assertEquals(110, readSample(out, 0))
        assertEquals(200, readSample(out, 1))
    }

    @Test
    fun `both empty returns empty`() {
        assertArrayEquals(ByteArray(0), LiveAudioMixer.mix(null, null, false))
        assertArrayEquals(ByteArray(0), LiveAudioMixer.mix(ByteArray(0), ByteArray(0), true))
    }

    @Test
    fun `trailing odd byte is dropped`() {
        val out = LiveAudioMixer.mix(byteArrayOf(0x01), sample(500), ttsActive = false)
        assertEquals(2, out.size)
        assertEquals(500, readSample(out, 0))
    }

    @Test
    fun `mic ducked inside the hold window after tts`() {
        assertTrue(LiveAudioMixer.isMicDucked(lastTtsAtMs = 1_000L, nowMs = 1_200L))
        assertFalse(LiveAudioMixer.isMicDucked(lastTtsAtMs = 1_000L, nowMs = 1_301L))
        assertFalse(LiveAudioMixer.isMicDucked(lastTtsAtMs = 0L, nowMs = 1_200L))
    }
}
