package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.13-PRO (vc 95) — BrowserVision pure-JVM tests.
 *
 * Covers the pure parts only: coordinate validation, normalized →
 * view-pixel conversion, downscale math, and the blank-frame check.
 * The Android parts (measure/layout/draw/compress — Bitmap, Canvas,
 * WebView) cannot run on a plain JVM (android.jar stubs throw) and
 * are proven by PR CI + phone checks V1–V6.
 */
class BrowserVisionTest {

    @Test
    fun isValidCoord_acceptsEdgesRejectsOutside() {
        assertTrue(BrowserVision.isValidCoord(0))
        assertTrue(BrowserVision.isValidCoord(500))
        assertTrue(BrowserVision.isValidCoord(1000))
        assertFalse(BrowserVision.isValidCoord(-1))
        assertFalse(BrowserVision.isValidCoord(1001))
        assertFalse(BrowserVision.isValidCoord(5000))
    }

    @Test
    fun toViewPoint_mapsNormalizedToViewPixels() {
        // 1080x1920 viewport: centre (500,500) -> (540,960).
        val (x, y) = BrowserVision.toViewPoint(500, 500, 1080, 1920)
        assertEquals(540f, x, 0.01f)
        assertEquals(960f, y, 0.01f)
        // Corners: (0,0) -> (0,0); (1000,1000) -> (1080,1920).
        val (x0, y0) = BrowserVision.toViewPoint(0, 0, 1080, 1920)
        assertEquals(0f, x0, 0.01f)
        assertEquals(0f, y0, 0.01f)
        val (x1, y1) = BrowserVision.toViewPoint(1000, 1000, 1080, 1920)
        assertEquals(1080f, x1, 0.01f)
        assertEquals(1920f, y1, 0.01f)
    }

    @Test
    fun toViewPoint_clampsOutsideValues() {
        // Out-of-range coordinates (a model slip) clamp to the edge,
        // never past it — a tap can never land outside the view.
        val (x, y) = BrowserVision.toViewPoint(-50, 1200, 1080, 1920)
        assertEquals(0f, x, 0.01f)
        assertEquals(1920f, y, 0.01f)
    }

    @Test
    fun toViewPoint_smallViewportScales() {
        // A 720x1280 laid-out view: (250,750) -> (180,960).
        val (x, y) = BrowserVision.toViewPoint(250, 750, 720, 1280)
        assertEquals(180f, x, 0.01f)
        assertEquals(960f, y, 0.01f)
    }

    @Test
    fun downscaleForVision_capsWidthPreservesAspect() {
        // 1080x1920 -> 768 wide, height scaled the same.
        val (w, h) = BrowserVision.downscaleForVision(1080, 1920)
        assertEquals(768, w)
        assertEquals(1365, h)
        // Already small: unchanged (never upscaled).
        val (w2, h2) = BrowserVision.downscaleForVision(480, 800)
        assertEquals(480, w2)
        assertEquals(800, h2)
        // Exactly at the cap: unchanged.
        val (w3, h3) = BrowserVision.downscaleForVision(768, 1024)
        assertEquals(768, w3)
        assertEquals(1024, h3)
    }

    @Test
    fun isBlankPixels_uniformIsBlankVariedIsNot() {
        // All the same colour (white) -> blank.
        assertTrue(BrowserVision.isBlankPixels(intArrayOf(-1, -1, -1, -1)))
        // One pixel different -> not blank.
        assertFalse(BrowserVision.isBlankPixels(intArrayOf(-1, -1, -16777216, -1)))
        // Empty -> blank (nothing rendered).
        assertTrue(BrowserVision.isBlankPixels(intArrayOf()))
        // Near-identical (within tolerance) -> blank (anti-aliasing noise).
        assertTrue(BrowserVision.isBlankPixels(intArrayOf(-1, -2, -1, -3)))
        // Clearly different colours -> not blank.
        assertFalse(BrowserVision.isBlankPixels(intArrayOf(-1, -1, -65536, -1)))
    }

    @Test
    fun constants_matchDesign() {
        assertEquals(1080, BrowserVision.VISION_VIEWPORT_W)
        assertEquals(1920, BrowserVision.VISION_VIEWPORT_H)
        assertEquals(768, BrowserVision.VISION_MAX_W)
        assertEquals(1000, BrowserVision.COORD_MAX)
    }
}
