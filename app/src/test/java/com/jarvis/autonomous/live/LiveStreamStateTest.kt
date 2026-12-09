package com.jarvis.autonomous.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.37.0 (YouTube Live v1) — pure tests for LiveStreamState:
 * config defaults, endpoint building, reconnect backoff and the
 * human status line. No Android APIs — runs in the JVM harness.
 */
class LiveStreamStateTest {

    @Test
    fun `default settings are 720p`() {
        val s = LiveSettings()
        assertFalse(s.use1080p)
        assertEquals(1280, s.width)
        assertEquals(720, s.height)
        assertEquals(4_000_000, s.videoBitrate)
        assertEquals("720p", s.label)
    }

    @Test
    fun `1080p settings are 1920x1080 at 6 Mbps`() {
        val s = LiveSettings(use1080p = true)
        assertEquals(1920, s.width)
        assertEquals(1080, s.height)
        assertEquals(6_000_000, s.videoBitrate)
        assertEquals("1080p", s.label)
    }

    @Test
    fun `endpoint is the YouTube RTMPS base plus the key`() {
        val endpoint = LiveStreamConfig.buildEndpoint("abcd-efgh-1234")
        assertEquals("rtmps://a.rtmps.youtube.com/live2/abcd-efgh-1234", endpoint)
        assertTrue(endpoint.startsWith("rtmps://"))
    }

    @Test
    fun `endpoint trims surrounding whitespace from the key`() {
        val endpoint = LiveStreamConfig.buildEndpoint("  abcd-efgh  ")
        assertEquals("rtmps://a.rtmps.youtube.com/live2/abcd-efgh", endpoint)
    }

    @Test
    fun `reconnect backoff is 2s 5s 10s 20s then 30s flat`() {
        assertEquals(2_000L, LiveStreamConfig.reconnectDelayMs(0))
        assertEquals(5_000L, LiveStreamConfig.reconnectDelayMs(1))
        assertEquals(10_000L, LiveStreamConfig.reconnectDelayMs(2))
        assertEquals(20_000L, LiveStreamConfig.reconnectDelayMs(3))
        assertEquals(30_000L, LiveStreamConfig.reconnectDelayMs(4))
        assertEquals(30_000L, LiveStreamConfig.reconnectDelayMs(9))
        assertEquals(30_000L, LiveStreamConfig.reconnectDelayMs(100))
    }

    @Test
    fun `idle status describes the next step`() {
        val line = LiveStreamConfig.describe(LiveStatus.IDLE, 1_000L)
        assertTrue(line.contains("stream key"))
        assertFalse(line.contains("rtmp"))
    }

    @Test
    fun `live status shows YouTube label picture and elapsed time`() {
        val status = LiveStatus(
            state = LiveState.LIVE,
            startedAtMs = 1_000L,
            bitrateKbps = 4_000L,
            settings = LiveSettings(use1080p = false),
        )
        val line = LiveStreamConfig.describe(status, 1_000L + 252_000L)
        assertTrue(line.contains("LIVE"))
        assertTrue(line.contains("YouTube"))
        assertTrue(line.contains("720p"))
        assertTrue(line.contains("04:12"))
        assertTrue(line.contains("4000 kbps"))
        assertFalse(line.contains("rtmp"))
        assertFalse(line.contains("live2"))
    }

    @Test
    fun `reconnecting status names the attempt out of the max`() {
        val status = LiveStatus(state = LiveState.RECONNECTING, reconnectAttempt = 1)
        val line = LiveStreamConfig.describe(status, 1_000L)
        assertTrue(line.contains("2/10"))
    }

    @Test
    fun `error status carries the reason`() {
        val status = LiveStatus(state = LiveState.ERROR, lastError = "Stream key galat hai")
        val line = LiveStreamConfig.describe(status, 1_000L)
        assertTrue(line.contains("Stream key galat hai"))
    }

    @Test
    fun `error status without a reason still reads honestly`() {
        val line = LiveStreamConfig.describe(LiveStatus(LiveState.ERROR), 1_000L)
        assertEquals("Live ruk gaya.", line)
    }

    @Test
    fun `max reconnect attempts is 10`() {
        assertEquals(10, LiveStreamConfig.MAX_RECONNECT_ATTEMPTS)
    }
}
