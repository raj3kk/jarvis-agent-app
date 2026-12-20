package com.jarvis.autonomous.ui.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.3.4 L1: haath-draw stroke hisaab + local media sach. */
class HudHandDraw234Test {

    @Test fun strokePointHisaabSach() {
        val h = HudHandDraw234()
        assertTrue(h.summary().contains("0 stroke"))
        h.begin(100f, 100f); h.extend(200f, 150f); h.end()
        h.begin(-50f, 2000f); h.extend(500f, 500f); h.end()
        assertEquals(2, h.strokeCount)
        assertEquals(4, h.pointCount)
        assertEquals(0f, h.strokes()[1][0].x)
        assertEquals(1000f, h.strokes()[1][0].y)
        h.extend(1f, 1f)
        assertEquals(4, h.pointCount)
        h.clear()
        assertEquals(0, h.strokeCount)
        assertEquals(0, h.pointCount)
    }

    @Test fun localImagePickSach() {
        assertTrue(HudLocalMedia234.isLocalImagePath("/d/a.png"))
        assertTrue(HudLocalMedia234.isLocalImagePath("file:///d/a.jpg"))
        assertFalse(HudLocalMedia234.isLocalImagePath("https://x/a.png"))
        assertFalse(HudLocalMedia234.isLocalImagePath("/d/a.mp4"))
        assertEquals(
            "/d/b.webp",
            HudLocalMedia234.pickLocalImage(
                listOf("", "https://x/a.png", "/d/b.webp")))
        assertNull(HudLocalMedia234.pickLocalImage(listOf("/d/a.mp4")))
        assertTrue(HudLocalMedia234.sachLine("/d/b.webp")
            .contains("b.webp"))
        assertTrue(HudLocalMedia234.sachLine(null).contains("nahi"))
    }
}
