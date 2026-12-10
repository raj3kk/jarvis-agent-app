package com.jarvis.autonomous.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.53.0 (Live L3 — multistream) — pure tests for
 * MultiStreamPolicy: endpoint building, eligibility gating,
 * camera single-destination rule, Instagram screen block and
 * the upload estimate. No Android APIs — runs in the JVM harness.
 */
class MultiStreamPolicyTest {

    @Test
    fun `facebook endpoint is the RTMPS base plus the key`() {
        val endpoint = MultiStreamPolicy.buildEndpoint(
            LiveDestination.FACEBOOK, "fb-key-123"
        )
        assertEquals("rtmps://live-api-s.facebook.com:443/rtmp/fb-key-123", endpoint)
    }

    @Test
    fun `youtube endpoint matches the v1 builder`() {
        assertEquals(
            LiveStreamConfig.buildEndpoint("yt-key"),
            MultiStreamPolicy.buildEndpoint(LiveDestination.YOUTUBE, "yt-key")
        )
    }

    @Test
    fun `instagram endpoint is the Live Producer server URL plus the per-session key`() {
        val endpoint = MultiStreamPolicy.buildEndpoint(
            LiveDestination.INSTAGRAM, "ig-session-key",
            "rtmps://live-upload.instagram.com:443/rtmp"
        )
        assertEquals(
            "rtmps://live-upload.instagram.com:443/rtmp/ig-session-key", endpoint
        )
    }

    @Test
    fun `instagram endpoint is null without a server URL`() {
        assertNull(
            MultiStreamPolicy.buildEndpoint(LiveDestination.INSTAGRAM, "ig-key", "")
        )
    }

    @Test
    fun `endpoint is null without a key`() {
        assertNull(MultiStreamPolicy.buildEndpoint(LiveDestination.FACEBOOK, "   "))
        assertNull(MultiStreamPolicy.buildEndpoint(LiveDestination.YOUTUBE, ""))
    }

    @Test
    fun `screen plus youtube and facebook is allowed when eligible`() {
        val allowed = MultiStreamPolicy.allowedDestinations(
            setOf(LiveDestination.YOUTUBE, LiveDestination.FACEBOOK),
            setOf(LiveDestination.FACEBOOK),
            LiveSettings(source = LiveVideoSource.SCREEN),
        )
        assertEquals(
            setOf(LiveDestination.YOUTUBE, LiveDestination.FACEBOOK), allowed
        )
    }

    @Test
    fun `facebook without attested eligibility is blocked`() {
        val blocked = mutableMapOf<LiveDestination, String>()
        val allowed = MultiStreamPolicy.allowedDestinations(
            setOf(LiveDestination.YOUTUBE, LiveDestination.FACEBOOK),
            emptySet(),
            LiveSettings(source = LiveVideoSource.SCREEN),
            blocked,
        )
        assertEquals(setOf(LiveDestination.YOUTUBE), allowed)
        assertTrue(blocked.containsKey(LiveDestination.FACEBOOK))
        assertTrue(blocked.getValue(LiveDestination.FACEBOOK).contains("eligibility"))
    }

    @Test
    fun `instagram with screen source is blocked not stretched`() {
        val blocked = mutableMapOf<LiveDestination, String>()
        val allowed = MultiStreamPolicy.allowedDestinations(
            setOf(LiveDestination.YOUTUBE, LiveDestination.INSTAGRAM),
            setOf(LiveDestination.INSTAGRAM),
            LiveSettings(source = LiveVideoSource.SCREEN),
            blocked,
        )
        assertEquals(setOf(LiveDestination.YOUTUBE), allowed)
        assertTrue(blocked.getValue(LiveDestination.INSTAGRAM).contains("camera"))
    }

    @Test
    fun `instagram alone with camera source is allowed as vertical`() {
        val allowed = MultiStreamPolicy.allowedDestinations(
            setOf(LiveDestination.INSTAGRAM),
            setOf(LiveDestination.INSTAGRAM),
            LiveSettings(source = LiveVideoSource.CAMERA),
        )
        assertEquals(setOf(LiveDestination.INSTAGRAM), allowed)
    }

    @Test
    fun `camera with two destinations keeps youtube only`() {
        val blocked = mutableMapOf<LiveDestination, String>()
        val allowed = MultiStreamPolicy.allowedDestinations(
            setOf(LiveDestination.YOUTUBE, LiveDestination.FACEBOOK),
            setOf(LiveDestination.FACEBOOK),
            LiveSettings(source = LiveVideoSource.CAMERA),
            blocked,
        )
        assertEquals(setOf(LiveDestination.YOUTUBE), allowed)
        assertTrue(blocked.containsKey(LiveDestination.FACEBOOK))
    }

    @Test
    fun `upload estimate is 4 Mbps per 720p destination`() {
        assertEquals(
            8_000L,
            MultiStreamPolicy.uploadEstimateKbps(
                setOf(LiveDestination.YOUTUBE, LiveDestination.FACEBOOK),
                LiveSettings(use1080p = false),
            )
        )
        assertEquals(
            12_000L,
            MultiStreamPolicy.uploadEstimateKbps(
                setOf(
                    LiveDestination.YOUTUBE,
                    LiveDestination.FACEBOOK,
                    LiveDestination.INSTAGRAM
                ),
                LiveSettings(use1080p = false),
            )
        )
    }

    @Test
    fun `upload line names the destinations count`() {
        val line = MultiStreamPolicy.uploadEstimateLine(
            setOf(LiveDestination.YOUTUBE, LiveDestination.FACEBOOK),
            LiveSettings(use1080p = false),
        )
        assertTrue(line.contains("8 Mbps"))
        assertTrue(line.contains("2 destinations"))
    }

    @Test
    fun `facebook max is 8 hours and instagram max is 1 hour`() {
        assertEquals(8, MultiStreamPolicy.FACEBOOK_MAX_HOURS)
        assertEquals(1, MultiStreamPolicy.INSTAGRAM_MAX_HOURS)
    }
}
