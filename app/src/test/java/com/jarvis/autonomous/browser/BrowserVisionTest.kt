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

    // ---- 1.41.0 (vc 106): SoM element numbering --------------------

    @Test
    fun parseSomElements_parsesValidList() {
        val json = """[{"id":0,"tag":"button","role":"","label":"Login","x":420,"y":600,"w":160,"h":40},{"id":1,"tag":"a","role":"link","label":"Sign up","x":300,"y":700,"w":100,"h":30}]"""
        val elements = BrowserVision.parseSomElements(json)
        assertEquals(2, elements.size)
        assertEquals(0, elements[0].id)
        assertEquals("button", elements[0].tag)
        assertEquals("Login", elements[0].label)
        assertEquals(500, elements[0].centerX) // 420 + 160/2
        assertEquals(620, elements[0].centerY) // 600 + 40/2
        assertEquals("a", elements[1].tag)
        assertEquals("link", elements[1].role)
    }

    @Test
    fun parseSomElements_skipsOutOfRangeEntries() {
        val json = """[{"id":0,"tag":"button","role":"","label":"ok","x":100,"y":100,"w":50,"h":20},{"id":1,"tag":"button","role":"","label":"bad x","x":1200,"y":100,"w":50,"h":20},{"id":2,"tag":"button","role":"","label":"bad w","x":900,"y":100,"w":200,"h":20}]"""
        val elements = BrowserVision.parseSomElements(json)
        assertEquals(1, elements.size)
        assertEquals("ok", elements[0].label)
    }

    @Test
    fun parseSomElements_returnsEmptyOnBadInput() {
        assertEquals(0, BrowserVision.parseSomElements("").size)
        assertEquals(0, BrowserVision.parseSomElements("not json").size)
        assertEquals(0, BrowserVision.parseSomElements("{}").size)
    }

    @Test
    fun parseSomElements_capsAtSixty() {
        val one = """{"id":0,"tag":"button","role":"","label":"b","x":10,"y":10,"w":10,"h":10}"""
        val json = "[" + (1..100).joinToString(",") { one } + "]"
        assertEquals(60, BrowserVision.parseSomElements(json).size)
    }

    @Test
    fun somContextText_listsNumberedElements() {
        val elements = BrowserVision.parseSomElements(
            """[{"id":0,"tag":"button","role":"","label":"Login","x":420,"y":600,"w":160,"h":40},{"id":1,"tag":"a","role":"link","label":"Sign up","x":300,"y":700,"w":100,"h":30}]"""
        )
        val text = BrowserVision.somContextText(elements)
        assertTrue(text.contains("Elements (numbered — tap by number with tap_element):"))
        assertTrue(text.contains("[0] button \"Login\" (500,620)"))
        assertTrue(text.contains("[1] a (link) \"Sign up\" (350,715)"))
    }

    @Test
    fun somContextText_emptyIsEmpty() {
        assertEquals("", BrowserVision.somContextText(emptyList()))
    }

    @Test
    fun somElement_centreClampsToSpace() {
        val el = BrowserVision.SomElement(0, "button", "", "x", 990, 990, 20, 20)
        assertEquals(1000, el.centerX)
        assertEquals(1000, el.centerY)
    }
}
