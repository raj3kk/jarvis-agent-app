package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.43.0 (F-3) — ScreenFreshnessPolicy tests: the cached tree /
 * vision / OCR rules the planner loop uses to skip a re-capture.
 */
class ScreenFreshnessPolicyTest {

    @Test
    fun `fresh tree with no UI event since capture is reusable`() {
        assertTrue(ScreenFreshnessPolicy.shouldReuseTree(
            capturedAtMs = 1_000L, lastUiEventMs = 900L, nowMs = 5_000L
        ))
    }

    @Test
    fun `tree is not reusable once a UI event arrived after the capture`() {
        assertFalse(ScreenFreshnessPolicy.shouldReuseTree(
            capturedAtMs = 1_000L, lastUiEventMs = 1_500L, nowMs = 5_000L
        ))
    }

    @Test
    fun `tree is not reusable after 30 seconds even with no UI event`() {
        assertFalse(ScreenFreshnessPolicy.shouldReuseTree(
            capturedAtMs = 1_000L, lastUiEventMs = 900L, nowMs = 31_001L
        ))
    }

    @Test
    fun `tree is reusable just inside 30 seconds`() {
        assertTrue(ScreenFreshnessPolicy.shouldReuseTree(
            capturedAtMs = 1_000L, lastUiEventMs = 900L, nowMs = 30_999L
        ))
    }

    @Test
    fun `UI event at exactly the capture instant still counts as unchanged`() {
        assertTrue(ScreenFreshnessPolicy.shouldReuseTree(
            capturedAtMs = 1_000L, lastUiEventMs = 1_000L, nowMs = 5_000L
        ))
    }

    @Test
    fun `fresh vision with no UI event since capture is reusable`() {
        assertTrue(ScreenFreshnessPolicy.shouldReuseVision(
            capturedAtMs = 1_000L, lastUiEventMs = 900L, nowMs = 5_000L
        ))
    }

    @Test
    fun `vision is not reusable after 5 seconds even with no UI event`() {
        assertFalse(ScreenFreshnessPolicy.shouldReuseVision(
            capturedAtMs = 1_000L, lastUiEventMs = 900L, nowMs = 6_001L
        ))
    }

    @Test
    fun `vision is not reusable once a UI event arrived after the capture`() {
        assertFalse(ScreenFreshnessPolicy.shouldReuseVision(
            capturedAtMs = 1_000L, lastUiEventMs = 3_000L, nowMs = 4_000L
        ))
    }

    @Test
    fun `OCR text already in the tree is dropped`() {
        assertTrue(ScreenFreshnessPolicy.shouldDropOcr(
            ocrText = "Login", treeText = "[12] Button Login"
        ))
    }

    @Test
    fun `OCR text not in the tree is kept`() {
        assertFalse(ScreenFreshnessPolicy.shouldDropOcr(
            ocrText = "Captcha code", treeText = "[12] Button Login"
        ))
    }

    @Test
    fun `blank OCR is always dropped and matching is case and whitespace insensitive`() {
        assertTrue(ScreenFreshnessPolicy.shouldDropOcr(ocrText = "   ", treeText = "anything"))
        assertTrue(ScreenFreshnessPolicy.shouldDropOcr(
            ocrText = "  LOG  IN  ", treeText = "button log in"
        ))
        assertEquals("log in", ScreenFreshnessPolicy.normalize("  LOG\n\tIN  "))
    }
}
