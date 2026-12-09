package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PerceptionCascadeTest {

    @Test fun `order is cheapest first`() {
        assertEquals(
            listOf(
                PerceptionCascade.PerceptionSource.A11Y_TREE,
                PerceptionCascade.PerceptionSource.SHIZUKU_DUMP,
                PerceptionCascade.PerceptionSource.OCR,
                PerceptionCascade.PerceptionSource.VISION
            ),
            PerceptionCascade.ORDER
        )
    }

    @Test fun `pick source prefers a11y over everything`() {
        val source = PerceptionCascade.pickSource(
            a11yAvailable = true, shizukuDumpAvailable = true, ocrAvailable = true, visionAvailable = true
        )
        assertEquals(PerceptionCascade.PerceptionSource.A11Y_TREE, source)
    }

    @Test fun `pick source falls to the shizuku dump when a11y is off`() {
        val source = PerceptionCascade.pickSource(
            a11yAvailable = false, shizukuDumpAvailable = true, ocrAvailable = true, visionAvailable = true
        )
        assertEquals(PerceptionCascade.PerceptionSource.SHIZUKU_DUMP, source)
    }

    @Test fun `pick source falls to ocr then vision`() {
        assertEquals(
            PerceptionCascade.PerceptionSource.OCR,
            PerceptionCascade.pickSource(a11yAvailable = false, shizukuDumpAvailable = false, ocrAvailable = true, visionAvailable = true)
        )
        assertEquals(
            PerceptionCascade.PerceptionSource.VISION,
            PerceptionCascade.pickSource(a11yAvailable = false, shizukuDumpAvailable = false, ocrAvailable = false, visionAvailable = true)
        )
    }

    @Test fun `pick source is blank when nothing is available`() {
        assertEquals(
            PerceptionCascade.PerceptionSource.BLANK,
            PerceptionCascade.pickSource(a11yAvailable = false, shizukuDumpAvailable = false, ocrAvailable = false, visionAvailable = false)
        )
    }

    @Test fun `only blank is blind`() {
        assertTrue(PerceptionCascade.isBlind(PerceptionCascade.PerceptionSource.BLANK))
        assertFalse(PerceptionCascade.isBlind(PerceptionCascade.PerceptionSource.A11Y_TREE))
        assertFalse(PerceptionCascade.isBlind(PerceptionCascade.PerceptionSource.SHIZUKU_DUMP))
        assertFalse(PerceptionCascade.isBlind(PerceptionCascade.PerceptionSource.OCR))
        assertFalse(PerceptionCascade.isBlind(PerceptionCascade.PerceptionSource.VISION))
    }

    @Test fun `a blank reading never counts toward stuck`() {
        assertFalse(PerceptionCascade.countsTowardStuck(PerceptionCascade.PerceptionSource.BLANK))
        assertTrue(PerceptionCascade.countsTowardStuck(PerceptionCascade.PerceptionSource.A11Y_TREE))
        assertTrue(PerceptionCascade.countsTowardStuck(PerceptionCascade.PerceptionSource.SHIZUKU_DUMP))
        assertTrue(PerceptionCascade.countsTowardStuck(PerceptionCascade.PerceptionSource.OCR))
        assertTrue(PerceptionCascade.countsTowardStuck(PerceptionCascade.PerceptionSource.VISION))
    }
}
