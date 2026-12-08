package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.28.3 (B-F1) / 1.33.2 (B1) — ParkedTurnQueue tests. Pure JVM:
 * the queue is pure logic, no I/O of any kind.
 *
 * The hard rules under test: up to 3 turns queue up (a 4th park
 * drops the oldest, and says so); a fresh turn is answered once,
 * never twice, oldest first; a turn older than the 15-min TTL is
 * dropped, never answered late — and an expired turn is reported
 * plainly (takeExpired), never silently dropped (1.32.0 BUSY-1).
 */
class ParkedTalkTurnTest {

    private fun turn(goal: String = "website banao", parkedAtMs: Long = 1_000L) =
        ParkedTalkTurn(goal, docContext = "", recallHitCount = 0, parkedAtMs = parkedAtMs)

    @Test
    fun parkEmptyQueueThenTakeReturnsTurn() {
        val queue = ParkedTurnQueue()
        assertFalse("first park drops nothing", queue.park(turn()))
        assertEquals(1, queue.depth())
        val taken = queue.takeIfFresh(2_000L)
        assertEquals("website banao", taken?.goal)
    }

    @Test
    fun takeConsumesQueueOldestFirst() {
        val queue = ParkedTurnQueue()
        queue.park(turn("pehla"))
        queue.park(turn("dusra"))
        assertEquals("pehla", queue.takeIfFresh(2_000L)?.goal)
        assertEquals("dusra", queue.takeIfFresh(2_000L)?.goal)
        assertNull("third take must be empty", queue.takeIfFresh(2_000L))
    }

    @Test
    fun takeEmptyQueueReturnsNull() {
        val queue = ParkedTurnQueue()
        assertNull(queue.takeIfFresh(2_000L))
    }

    @Test
    fun threeParkedTurnsAllKept() {
        val queue = ParkedTurnQueue()
        assertFalse(queue.park(turn("pehla")))
        assertFalse(queue.park(turn("dusra")))
        assertFalse(queue.park(turn("teesra")))
        assertEquals(3, queue.depth())
        assertEquals("pehla", queue.takeIfFresh(2_000L)?.goal)
        assertEquals("dusra", queue.takeIfFresh(2_000L)?.goal)
        assertEquals("teesra", queue.takeIfFresh(2_000L)?.goal)
    }

    @Test
    fun fourthParkDropsOldest() {
        // 1.33.2 (B1): the queue is 3-deep — the 4th park drops
        // the oldest and reports it, so the busy branch can say so.
        val queue = ParkedTurnQueue()
        queue.park(turn("pehla"))
        queue.park(turn("dusra"))
        queue.park(turn("teesra"))
        assertTrue("4th park drops the oldest", queue.park(turn("chautha")))
        assertEquals(3, queue.depth())
        assertEquals("dusra", queue.takeIfFresh(2_000L)?.goal)
    }

    @Test
    fun expiredTurnIsDropped() {
        val queue = ParkedTurnQueue()
        queue.park(turn(parkedAtMs = 0L))
        assertNull(
            "a turn older than the TTL must never be answered",
            queue.takeIfFresh(ParkedTurnQueue.DEFAULT_TTL_MS + 1L)
        )
    }

    @Test
    fun takeIfFreshSkipsExpiredHeadToReachFreshTurn() {
        // 1.33.2 (B1): an expired head must not block the fresh
        // turn behind it — takeIfFresh drops expired heads.
        val queue = ParkedTurnQueue()
        queue.park(turn("purana", parkedAtMs = 0L))
        queue.park(turn("naya", parkedAtMs = ParkedTurnQueue.DEFAULT_TTL_MS))
        assertEquals("naya", queue.takeIfFresh(ParkedTurnQueue.DEFAULT_TTL_MS + 1L)?.goal)
    }

    @Test
    fun turnAtTtlBoundaryIsStillFresh() {
        val queue = ParkedTurnQueue()
        queue.park(turn(parkedAtMs = 0L))
        val taken = queue.takeIfFresh(ParkedTurnQueue.DEFAULT_TTL_MS)
        assertEquals("website banao", taken?.goal)
    }

    @Test
    fun expiredTurnFreesSpace() {
        val queue = ParkedTurnQueue()
        queue.park(turn("purana", parkedAtMs = 0L))
        queue.takeIfFresh(ParkedTurnQueue.DEFAULT_TTL_MS + 1L)
        assertEquals(0, queue.depth())
        assertFalse("expired drop leaves room", queue.park(turn("naya")))
    }

    @Test
    fun ttlCoversFifteenMinuteTaskBudget() {
        // 1.32.0 (BUSY-1): the park TTL must outlive the 15-min
        // executor timeout and the 15-min loop watchdog — the old
        // 5-min TTL expired while the task was still running.
        assertEquals(15 * 60 * 1000L, ParkedTurnQueue.DEFAULT_TTL_MS)
    }

    @Test
    fun takeExpiredReturnsOldestExpiredTurn() {
        // 1.32.0 (BUSY-1): an expired turn is reported plainly
        // (expiredParkedLine), never silently dropped.
        val queue = ParkedTurnQueue()
        queue.park(turn("purana sawaal", parkedAtMs = 0L))
        queue.park(turn("naya sawaal", parkedAtMs = 1_000L))
        val expired = queue.takeExpired(ParkedTurnQueue.DEFAULT_TTL_MS + 1L)
        assertEquals("purana sawaal", expired?.goal)
        assertEquals("fresh turn stays parked", "naya sawaal", queue.takeIfFresh(ParkedTurnQueue.DEFAULT_TTL_MS + 1L)?.goal)
    }

    @Test
    fun takeExpiredLeavesFreshTurnParked() {
        val queue = ParkedTurnQueue()
        queue.park(turn(parkedAtMs = 1_000L))
        assertNull("a fresh turn is not expired", queue.takeExpired(2_000L))
        assertEquals("fresh turn stays parked", "website banao", queue.takeIfFresh(2_000L)?.goal)
    }

    @Test
    fun expiredParkedLineNamesGoalAndTtl() {
        val line = TalkerReplyPolicy.expiredParkedLine("website banao")
        assertTrue(line.contains("website banao"))
        assertTrue(line.contains("15 minute"))
        assertTrue(line.contains("Dobara bolo"))
    }

    @Test
    fun parkSupersededLineIsSpokenInsteadOfBusy() {
        // 1.32.0 (BUSY-5): the supersede line names no goal.
        val line = TalkerReplyPolicy.parkSupersededLine()
        assertTrue(line.contains("Pehla wala sawaal reh gaya"))
        assertTrue(line.contains("naya wala yaad rakh liya"))
    }

    @Test
    fun clearDropsEveryParkedTurn() {
        // 1.36.12 (C1): a user stop owes no answers — the queue is
        // emptied, so the completion hook has nothing to replay.
        val queue = ParkedTurnQueue()
        queue.park(turn(goal = "pehla sawal", parkedAtMs = 1_000L))
        queue.park(turn(goal = "doosra sawal", parkedAtMs = 2_000L))
        assertEquals(2, queue.depth())
        queue.clear()
        assertEquals(0, queue.depth())
        assertNull(queue.takeIfFresh(3_000L))
        assertNull(queue.takeExpired(3_000L))
    }
}
