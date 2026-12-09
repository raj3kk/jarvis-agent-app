package com.jarvis.autonomous.live

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.37.0 (YouTube Live v1) — pure tests for PcmResampler:
 * 24 kHz -> 48 kHz mono upsampling (the Swara TTS -> RTMP path),
 * passthrough, stereo downmix and degenerate input. No Android
 * APIs — runs in the JVM harness.
 */
class TtsStreamMixerTest {

    private fun shorts(vararg values: Short): ByteArray {
        val out = ByteArray(values.size * 2)
        for (i in values.indices) {
            val v = values[i].toInt()
            out[i * 2] = (v and 0xFF).toByte()
            out[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
        }
        return out
    }

    private fun toShorts(bytes: ByteArray): ShortArray {
        val out = ShortArray(bytes.size / 2)
        for (i in out.indices) {
            val lo = bytes[i * 2].toInt() and 0xFF
            val hi = bytes[i * 2 + 1].toInt()
            out[i] = ((hi shl 8) or lo).toShort()
        }
        return out
    }

    @Test
    fun `24k to 48k doubles the sample count`() {
        val resampler = PcmResampler(24000, 1)
        val out = resampler.feed(shorts(0, 1000, 2000, 3000))
        assertEquals(8, toShorts(out).size)
    }

    @Test
    fun `24k to 48k keeps the original samples on even positions`() {
        val resampler = PcmResampler(24000, 1)
        val out = toShorts(resampler.feed(shorts(0, 1000, 2000, 3000)))
        assertEquals(0, out[0].toInt())
        assertEquals(1000, out[2].toInt())
        assertEquals(2000, out[4].toInt())
        assertEquals(3000, out[6].toInt())
    }

    @Test
    fun `24k to 48k interpolates the odd positions`() {
        val resampler = PcmResampler(24000, 1)
        val out = toShorts(resampler.feed(shorts(0, 1000, 2000, 3000)))
        assertEquals(500, out[1].toInt())
        assertEquals(1500, out[3].toInt())
        assertEquals(2500, out[5].toInt())
        assertEquals(3000, out[7].toInt())
    }

    @Test
    fun `silence stays silence`() {
        val resampler = PcmResampler(24000, 1)
        val out = toShorts(resampler.feed(shorts(0, 0, 0, 0)))
        assertTrue(out.all { it == 0.toShort() })
    }

    @Test
    fun `chunk boundary stays continuous`() {
        val resampler = PcmResampler(24000, 1)
        val first = toShorts(resampler.feed(shorts(0, 1000)))
        val second = toShorts(resampler.feed(shorts(2000, 3000)))
        // First chunk: [0, 500, 1000, 1000]; second chunk starts
        // at 2000's grid — the last sample of chunk 1 (1000) and
        // the first sample of chunk 2 (2000) are one source step
        // apart, i.e. no click wider than the signal itself.
        assertEquals(1000, first[3].toInt())
        assertEquals(2000, second[0].toInt())
        assertEquals(2500, second[1].toInt())
        assertEquals(3000, second[2].toInt())
    }

    @Test
    fun `passthrough when already 48k mono`() {
        val resampler = PcmResampler(48000, 1)
        val input = shorts(100, -200, 300, -400)
        assertArrayEquals(input, resampler.feed(input))
    }

    @Test
    fun `stereo is downmixed to mono by averaging`() {
        val resampler = PcmResampler(48000, 2)
        // L/R pairs: (1000, 3000) -> 2000; (-1000, 1000) -> 0.
        val out = toShorts(resampler.feed(shorts(1000, 3000, -1000, 1000)))
        assertEquals(2, out.size)
        assertEquals(2000, out[0].toInt())
        assertEquals(0, out[1].toInt())
    }

    @Test
    fun `empty input gives empty output`() {
        val resampler = PcmResampler(24000, 1)
        assertEquals(0, resampler.feed(ByteArray(0)).size)
    }

    @Test
    fun `a trailing odd byte is dropped`() {
        val resampler = PcmResampler(48000, 1)
        val input = shorts(100, 200) + byteArrayOf(0x7F)
        val out = toShorts(resampler.feed(input))
        assertEquals(2, out.size)
        assertEquals(100, out[0].toInt())
        assertEquals(200, out[1].toInt())
    }

    @Test
    fun `reset restarts the boundary state`() {
        val resampler = PcmResampler(24000, 1)
        resampler.feed(shorts(1000, 2000))
        resampler.reset()
        // After reset the first sample is its own value again —
        // no stale previous sample leaks in.
        val out = toShorts(resampler.feed(shorts(4000, 4000)))
        assertEquals(4000, out[0].toInt())
    }

    @Test
    fun `negative samples interpolate correctly`() {
        val resampler = PcmResampler(24000, 1)
        val out = toShorts(resampler.feed(shorts(-1000, 1000)))
        assertEquals(-1000, out[0].toInt())
        assertEquals(0, out[1].toInt())
        assertEquals(1000, out[2].toInt())
    }
}
