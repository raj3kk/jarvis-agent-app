package com.jarvis.autonomous.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.19-PRO (vc 101) — the durable loop-relaunch cap with
 * stuck-detection (L6). Pure JVM: cap, stuck flag, day reset,
 * and JSON round-trip — no Android.
 */
class LoopRelaunchPolicyTest {

    private val day = "2026-12-09"
    private val nextDay = "2026-12-10"

    @Test
    fun `no record may relaunch`() {
        assertTrue(LoopRelaunchPolicy.canRelaunch(null, day))
    }

    @Test
    fun `first relaunch starts at count 1 and is not stuck`() {
        val rec = LoopRelaunchPolicy.afterRelaunch(null, day, 3)
        assertEquals(1, rec.count)
        assertEquals(3, rec.lastStepCount)
        assertFalse(rec.stuck)
        assertEquals(day, rec.day)
        assertTrue(LoopRelaunchPolicy.canRelaunch(rec, day))
    }

    @Test
    fun `second relaunch with no progress is stuck and may not relaunch`() {
        val first = LoopRelaunchPolicy.afterRelaunch(null, day, 3)
        val second = LoopRelaunchPolicy.afterRelaunch(first, day, 3)
        assertEquals(2, second.count)
        assertTrue(second.stuck)
        assertFalse(LoopRelaunchPolicy.canRelaunch(second, day))
    }

    @Test
    fun `second relaunch with progress is not stuck but the cap is reached`() {
        val first = LoopRelaunchPolicy.afterRelaunch(null, day, 3)
        val second = LoopRelaunchPolicy.afterRelaunch(first, day, 7)
        assertEquals(2, second.count)
        assertFalse(second.stuck)
        // The cap (2/day) is still reached — it just is not stuck.
        assertFalse(LoopRelaunchPolicy.canRelaunch(second, day))
    }

    @Test
    fun `a stuck record stays stuck`() {
        val first = LoopRelaunchPolicy.afterRelaunch(null, day, 3)
        val stuck = LoopRelaunchPolicy.afterRelaunch(first, day, 3)
        assertTrue(stuck.stuck)
        assertFalse(LoopRelaunchPolicy.canRelaunch(stuck, day))
    }

    @Test
    fun `a new day resets the count`() {
        val first = LoopRelaunchPolicy.afterRelaunch(null, day, 3)
        val second = LoopRelaunchPolicy.afterRelaunch(first, day, 3)
        assertTrue(second.stuck)
        assertTrue(LoopRelaunchPolicy.canRelaunch(second, nextDay))
        val fresh = LoopRelaunchPolicy.afterRelaunch(second, nextDay, 0)
        assertEquals(1, fresh.count)
        assertFalse(fresh.stuck)
        assertEquals(nextDay, fresh.day)
    }

    @Test
    fun `toRoot parseAll round-trips records and drops corrupt ones`() {
        val goals = mapOf(
            "hash1" to LoopRelaunchPolicy.GoalRecord(day, 1, 3, false),
            "hash2" to LoopRelaunchPolicy.GoalRecord(day, 2, 3, true)
        )
        val root = LoopRelaunchPolicy.toRoot(goals, 1_000_000L)
        val parsed = LoopRelaunchPolicy.parseAll(root)
        assertEquals(goals, parsed)
        assertTrue(LoopRelaunchPolicy.parseAll(null).isEmpty())
        assertTrue(LoopRelaunchPolicy.parseAll(JSONObject()).isEmpty())
    }

    @Test
    fun `cap constant is 2 relaunches per goal per day`() {
        assertEquals(2, LoopRelaunchPolicy.MAX_RELAUNCHES_PER_GOAL_PER_DAY)
    }
}
