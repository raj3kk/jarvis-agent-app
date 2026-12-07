package com.jarvis.autonomous.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.34.0-PRO — BackstopWakePolicy tests (B1–B4).
 * The Android call sites (JarvisBackstop.enqueue,
 * BootCompletedReceiver, JarvisBackstopWorker) honour these
 * decisions; these tests pin the decisions themselves.
 */
class BackstopWakePolicyTest {

    @Test
    fun `B1 backstop request carries the CONNECTED constraint`() {
        assertTrue(BackstopWakePolicy.NETWORK_CONSTRAINT_CONNECTED)
    }

    @Test
    fun `B2 boot fallback fires only when the FGS start was denied and auto-start is on`() {
        assertTrue(BackstopWakePolicy.shouldFallbackToExpeditedWorker(fgsStartThrew = true, autoStartOn = true))
        assertFalse(BackstopWakePolicy.shouldFallbackToExpeditedWorker(fgsStartThrew = false, autoStartOn = true))
        assertFalse(BackstopWakePolicy.shouldFallbackToExpeditedWorker(fgsStartThrew = true, autoStartOn = false))
        assertFalse(BackstopWakePolicy.shouldFallbackToExpeditedWorker(fgsStartThrew = false, autoStartOn = false))
    }

    @Test
    fun `B4 foreground info type is NONE zero, never SPECIAL_USE`() {
        // The 1.23.0 launch crash: SPECIAL_USE (0x40000000) vs the
        // manifest's SystemForegroundService type 0. The safe form
        // is the untyped ForegroundInfo — type 0.
        assertEquals(0, BackstopWakePolicy.foregroundInfoType())
        assertEquals(0, BackstopWakePolicy.FOREGROUND_INFO_TYPE_SAFE)
        assertFalse(BackstopWakePolicy.foregroundInfoType() == 0x40000000)
    }

    @Test
    fun `B3 handoff round-trips and dedupes by job id`() {
        val empty = BackstopWakePolicy.decodeHandoffs(null)
        assertTrue(empty.isEmpty())
        assertTrue(BackstopWakePolicy.decodeHandoffs("not json").isEmpty())
        val one = BackstopWakePolicy.addHandoff(empty, "local-1", "yaad dila do", 1000L)
        assertEquals(1, one.size)
        assertEquals(1, one[0].attempts)
        // A re-failure of the same job bumps attempts, never duplicates.
        val two = BackstopWakePolicy.addHandoff(one, "local-1", "yaad dila do", 2000L)
        assertEquals(1, two.size)
        assertEquals(2, two[0].attempts)
        assertEquals(1000L, two[0].firstFailedAtMs)
        val decoded = BackstopWakePolicy.decodeHandoffs(BackstopWakePolicy.encodeHandoffs(two))
        assertEquals(1, decoded.size)
        assertEquals("local-1", decoded[0].jobId)
        assertEquals("yaad dila do", decoded[0].command)
    }

    @Test
    fun `B3 next retry is the oldest handoff and removal clears it`() {
        var list = emptyList<BackstopWakePolicy.DueJobHandoff>()
        list = BackstopWakePolicy.addHandoff(list, "local-1", "first", 1000L)
        list = BackstopWakePolicy.addHandoff(list, "local-2", "second", 2000L)
        assertEquals("local-1", BackstopWakePolicy.nextRetry(list, 3000L)?.jobId)
        val afterRemove = BackstopWakePolicy.removeHandoff(list, "local-1")
        assertEquals(listOf("local-2"), afterRemove.map { it.jobId })
        assertEquals("local-2", BackstopWakePolicy.nextRetry(afterRemove, 3000L)?.jobId)
        assertNull(BackstopWakePolicy.nextRetry(BackstopWakePolicy.removeHandoff(afterRemove, "local-2"), 3000L))
    }

    @Test
    fun `B3 handoffs older than 7 days are dropped, never retried forever`() {
        var list = emptyList<BackstopWakePolicy.DueJobHandoff>()
        list = BackstopWakePolicy.addHandoff(list, "local-old", "stale", 1000L)
        val eightDaysLater = 1000L + 8L * 24 * 60 * 60 * 1000
        assertNull(BackstopWakePolicy.nextRetry(list, eightDaysLater))
        // Adding a fresh handoff prunes the stale one.
        val grown = BackstopWakePolicy.addHandoff(list, "local-new", "fresh", eightDaysLater)
        assertEquals(listOf("local-new"), grown.map { it.jobId })
    }
}
