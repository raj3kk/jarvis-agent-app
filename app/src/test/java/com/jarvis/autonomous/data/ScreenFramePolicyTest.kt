package com.jarvis.autonomous.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.68.0 (§8.2) — pure JVM tests for the screen-frame publish
 * rule (ScreenFramePolicy). No Android: the rule is the same
 * for the Accessibility path and the browser-tab fallback, so
 * it is pinned once, here.
 */
class ScreenFramePolicyTest {

    private val jpeg = byteArrayOf(1, 2, 3)

    @Test
    fun publishesCleanFrameWithTextAndBytes() {
        assertTrue(
            ScreenFramePolicy.shouldPublish(
                excluded = false, textBlank = false, jpegBytes = jpeg
            )
        )
    }

    @Test
    fun excludedFrameNeverPublishes() {
        // OTP / banking / password / payment — the exclusion
        // check runs BEFORE the copy, so an excluded frame never
        // produces an image, even with valid bytes and text.
        assertFalse(
            ScreenFramePolicy.shouldPublish(
                excluded = true, textBlank = false, jpegBytes = jpeg
            )
        )
    }

    @Test
    fun blankTextNeverPublishes() {
        assertFalse(
            ScreenFramePolicy.shouldPublish(
                excluded = false, textBlank = true, jpegBytes = jpeg
            )
        )
    }

    @Test
    fun missingOrEmptyBytesNeverPublish() {
        assertFalse(
            ScreenFramePolicy.shouldPublish(
                excluded = false, textBlank = false, jpegBytes = null
            )
        )
        assertFalse(
            ScreenFramePolicy.shouldPublish(
                excluded = false, textBlank = false, jpegBytes = byteArrayOf()
            )
        )
    }

    @Test
    fun excludedWinsOverEverything() {
        assertFalse(
            ScreenFramePolicy.shouldPublish(
                excluded = true, textBlank = true, jpegBytes = null
            )
        )
    }
}
