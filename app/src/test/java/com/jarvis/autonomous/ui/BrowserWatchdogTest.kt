package com.jarvis.autonomous.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.27.0 (B1/B3) — pure JVM tests for the Browser tab's
 * load-watchdog decision ([BrowserWatchdog.shouldReload]).
 * No Android, no I/O.
 */
class BrowserWatchdogTest {

    @Test
    fun freshTabWithNoLoadReloadsAfterFiveSeconds() {
        assertFalse(BrowserWatchdog.shouldReload(0, 4_999L, 0L, false, false))
        assertTrue(BrowserWatchdog.shouldReload(0, 5_000L, 0L, false, false))
    }

    @Test
    fun midLoadStallReloadsAfterFifteenSeconds() {
        assertFalse(BrowserWatchdog.shouldReload(50, 14_999L, 0L, true, false))
        assertTrue(BrowserWatchdog.shouldReload(50, 15_000L, 0L, true, false))
    }

    @Test
    fun recentActivityResetsTheStallClock() {
        // Progress 50, but a progress event 10 s ago — only 10 s
        // of silence, not 15 s.
        assertFalse(BrowserWatchdog.shouldReload(50, 20_000L, 10_000L, true, false))
    }

    @Test
    fun finishedLoadNeverReloads() {
        assertFalse(BrowserWatchdog.shouldReload(100, 60_000L, 0L, true, false))
    }

    @Test
    fun blankTabWithStartedLoadIsNotAStall() {
        // Progress 0 with a started load is a blank tab, not a
        // mid-load stall — the fresh-tab branch does not apply
        // once the load has started.
        assertFalse(BrowserWatchdog.shouldReload(0, 60_000L, 0L, true, false))
    }

    @Test
    fun alreadyReloadedNeverReloadsAgain() {
        assertFalse(BrowserWatchdog.shouldReload(50, 60_000L, 0L, true, true))
        assertFalse(BrowserWatchdog.shouldReload(0, 60_000L, 0L, false, true))
    }

    @Test
    fun progressBoundsCountAsMidLoad() {
        assertTrue(BrowserWatchdog.shouldReload(1, 15_000L, 0L, true, false))
        assertTrue(BrowserWatchdog.shouldReload(99, 15_000L, 0L, true, false))
    }
}
