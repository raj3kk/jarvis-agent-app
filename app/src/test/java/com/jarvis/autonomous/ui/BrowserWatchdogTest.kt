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

    // 1.28.1 (F1/G3): a navigation whose load never starts IS a
    // stall — progress pinned at 0 with a started load and no
    // progress event for 15 s reloads once. The old behaviour
    // (progress 0 + loadStarted = never a stall) left a typed
    // search/URL stuck silently forever with no error and no retry.
    @Test
    fun noProgressAfterNavigationReloadsAfterFifteenSeconds() {
        assertFalse(BrowserWatchdog.shouldReload(0, 14_999L, 0L, true, false))
        assertTrue(BrowserWatchdog.shouldReload(0, 15_000L, 0L, true, false))
    }

    @Test
    fun noProgressAfterNavigationNeedsFifteenSecondsOfSilence() {
        // Progress 0, load started, but a progress event 10 s ago —
        // only 10 s of silence, not 15 s.
        assertFalse(BrowserWatchdog.shouldReload(0, 20_000L, 10_000L, true, false))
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

    // 1.28.0 (finding 19): the stall error must also fire when the
    // one reload itself never starts — progress stays 0 with the
    // retry already spent and no activity for 15 s.
    @Test
    fun stallErrorShowsWhenReloadNeverStarts() {
        assertFalse(BrowserWatchdog.shouldShowStallError(0, 14_999L, 0L, true))
        assertTrue(BrowserWatchdog.shouldShowStallError(0, 15_000L, 0L, true))
    }

    @Test
    fun stallErrorShowsForMidLoadAfterRetry() {
        assertTrue(BrowserWatchdog.shouldShowStallError(50, 15_000L, 0L, true))
        assertTrue(BrowserWatchdog.shouldShowStallError(99, 15_000L, 0L, true))
    }

    @Test
    fun stallErrorNeverShowsBeforeRetryOrWhenFinished() {
        // Before the one auto-retry the watchdog reloads instead of
        // showing an error — even after 60 s of silence.
        assertFalse(BrowserWatchdog.shouldShowStallError(0, 60_000L, 0L, false))
        assertFalse(BrowserWatchdog.shouldShowStallError(50, 60_000L, 0L, false))
        // A finished load never shows the error, retry spent or not.
        assertFalse(BrowserWatchdog.shouldShowStallError(100, 60_000L, 0L, true))
    }

    @Test
    fun stallErrorNeedsFifteenSecondsOfSilence() {
        // Progress 0, retry spent, but a load event 10 s ago — only
        // 10 s of silence, not 15 s.
        assertFalse(BrowserWatchdog.shouldShowStallError(0, 20_000L, 10_000L, true))
    }
}
