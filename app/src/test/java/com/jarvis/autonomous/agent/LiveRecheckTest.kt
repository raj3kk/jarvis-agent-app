package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveRecheckTest {

    private fun el(id: Int, label: String, l: Int = 0, t: Int = 0, r: Int = 100, b: Int = 100) =
        LiveRecheck.LiveElement(id, label, l, t, r, b)

    @Test fun `findTarget finds the same node id`() {
        val found = LiveRecheck.findTarget(listOf(el(3, "Search")), 3, "Search", 0, 0, 100, 100)
        assertTrue(found is LiveRecheck.Recheck.Found)
        assertEquals(3, (found as LiveRecheck.Recheck.Found).element.id)
    }

    @Test fun `findTarget falls back to label plus overlapping bounds`() {
        val found = LiveRecheck.findTarget(listOf(el(9, "Search", 10, 10, 110, 110)), 3, "Search", 0, 0, 100, 100)
        assertTrue(found is LiveRecheck.Recheck.Found)
        assertEquals(9, (found as LiveRecheck.Recheck.Found).element.id)
    }

    @Test fun `findTarget reports Gone when the element moved away`() {
        val found = LiveRecheck.findTarget(listOf(el(9, "Other", 500, 500, 600, 600)), 3, "Search", 0, 0, 100, 100)
        assertTrue(found is LiveRecheck.Recheck.Gone)
    }

    @Test fun `findTarget reports Gone on an empty fresh tree`() {
        val found = LiveRecheck.findTarget(emptyList(), 3, "Search", 0, 0, 100, 100)
        assertTrue(found is LiveRecheck.Recheck.Gone)
    }

    @Test fun `pointInsideLiveElement refuses a tap into the void`() {
        assertNull(LiveRecheck.pointInsideLiveElement(listOf(el(1, "A", 0, 0, 100, 100)), 500, 500))
        assertEquals(1, LiveRecheck.pointInsideLiveElement(listOf(el(1, "A", 0, 0, 100, 100)), 50, 50)?.id)
    }

    @Test fun `sameScreen ignores digits`() {
        assertTrue(LiveRecheck.sameScreen(listOf("Price 499", "Buy"), listOf("Price 599", "Buy")))
        assertTrue(!LiveRecheck.sameScreen(listOf("Settings", "About"), listOf("Chat", "Calls")))
    }
}
