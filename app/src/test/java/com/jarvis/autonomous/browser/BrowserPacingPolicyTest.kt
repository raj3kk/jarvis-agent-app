package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (d): human pacing tests.
 * The jitter lambda is fixed (floor / ceiling) so the ranges are
 * asserted deterministically.
 */
class BrowserPacingPolicyTest {

    private val floor: (Long, Long) -> Long = { min, _ -> min }
    private val ceiling: (Long, Long) -> Long = { _, max -> max }

    @Test
    fun `goto waits longest`() {
        assertEquals(1200L, BrowserPacingPolicy.delayForMs("goto", randomMs = floor))
        assertEquals(2000L, BrowserPacingPolicy.delayForMs("goto", randomMs = ceiling))
    }

    @Test
    fun `submit waits longer than a plain fill`() {
        val submit = BrowserPacingPolicy.delayForMs("fill_form", submit = true, randomMs = floor)
        val plain = BrowserPacingPolicy.delayForMs("fill_form", submit = false, randomMs = floor)
        assertEquals(1500L, submit)
        assertEquals(800L, plain)
        assertTrue(submit > plain)
    }

    @Test
    fun `clicks wait a beat, taps wait a beat`() {
        assertEquals(600L, BrowserPacingPolicy.delayForMs("click_link", randomMs = floor))
        assertEquals(300L, BrowserPacingPolicy.delayForMs("tap_xy", randomMs = floor))
        assertEquals(300L, BrowserPacingPolicy.delayForMs("type", randomMs = floor))
    }

    @Test
    fun `reads never pace`() {
        assertEquals(0L, BrowserPacingPolicy.delayForMs("extract"))
        assertEquals(0L, BrowserPacingPolicy.delayForMs("wait_text"))
        assertEquals(0L, BrowserPacingPolicy.delayForMs("assert_text"))
        assertEquals(0L, BrowserPacingPolicy.delayForMs("wait"))
        assertEquals(0L, BrowserPacingPolicy.delayForMs("screenshot"))
        assertFalse(BrowserPacingPolicy.paces("extract"))
    }

    @Test
    fun `unknown actions pace a beat (fail-safe, never zero-gap)`() {
        assertEquals(300L, BrowserPacingPolicy.delayForMs("mystery_action", randomMs = floor))
        assertTrue(BrowserPacingPolicy.paces("mystery_action"))
    }

    @Test
    fun `delays stay inside their range`() {
        for (action in listOf("goto", "fill_form", "click_link", "type", "scroll", "select", "copy")) {
            val d = BrowserPacingPolicy.delayForMs(action)
            val range = BrowserPacingPolicy.rangeFor(action)
            assertTrue("$action delay $d outside $range", d in range.minMs..range.maxMs)
        }
    }

    @Test
    fun `minimise checklist names all three legs`() {
        val checklist = BrowserPacingPolicy.minimiseChecklist()
        assertTrue(checklist.contains("session=persistent"))
        assertTrue(checklist.contains("challenged-url=no reload"))
        assertTrue(checklist.contains("pacing=human gaps"))
    }
}
