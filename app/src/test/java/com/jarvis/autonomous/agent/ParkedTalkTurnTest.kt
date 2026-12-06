package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.28.3 (B-F1) — ParkedTurnSlot tests. Pure JVM: the slot is pure
 * logic, no I/O of any kind.
 *
 * The hard rules under test: one slot only (a newer turn supersedes
 * the parked one); a fresh turn is answered once, never twice; a
 * turn older than the 15-min TTL is dropped, never answered late —
 * and an expired turn is reported plainly (takeExpired), never
 * silently dropped (1.32.0 BUSY-1).
 */
class ParkedTalkTurnTest {

    private fun turn(goal: String = "website banao", parkedAtMs: Long = 1_000L) =
        ParkedTalkTurn(goal, docContext = "", recallHitCount = 0, parkedAtMs = parkedAtMs)

    @Test
    fun parkEmptySlotThenTakeReturnsTurn() {
        val slot = ParkedTurnSlot()
        assertFalse("first park supersedes nothing", slot.park(turn()))
        val taken = slot.takeIfFresh(2_000L)
        assertEquals("website banao", taken?.goal)
    }

    @Test
    fun takeConsumesSlot() {
        val slot = ParkedTurnSlot()
        slot.park(turn())
        slot.takeIfFresh(2_000L)
        assertNull("second take must be empty", slot.takeIfFresh(2_000L))
    }

    @Test
    fun takeEmptySlotReturnsNull() {
        val slot = ParkedTurnSlot()
        assertNull(slot.takeIfFresh(2_000L))
    }

    @Test
    fun secondParkSupersedesFirst() {
        val slot = ParkedTurnSlot()
        slot.park(turn("pehla sawaal"))
        assertTrue("second park supersedes the first", slot.park(turn("dusra sawaal")))
        val taken = slot.takeIfFresh(2_000L)
        assertEquals("newer turn wins", "dusra sawaal", taken?.goal)
    }

    @Test
    fun expiredTurnIsDropped() {
        val slot = ParkedTurnSlot()
        slot.park(turn(parkedAtMs = 0L))
        assertNull(
            "a turn older than the TTL must never be answered",
            slot.takeIfFresh(ParkedTurnSlot.DEFAULT_TTL_MS + 1L)
        )
    }

    @Test
    fun turnAtTtlBoundaryIsStillFresh() {
        val slot = ParkedTurnSlot()
        slot.park(turn(parkedAtMs = 0L))
        val taken = slot.takeIfFresh(ParkedTurnSlot.DEFAULT_TTL_MS)
        assertEquals("website banao", taken?.goal)
    }

    @Test
    fun expiredTurnFreesTheSlot() {
        val slot = ParkedTurnSlot()
        slot.park(turn("purana", parkedAtMs = 0L))
        slot.takeIfFresh(ParkedTurnSlot.DEFAULT_TTL_MS + 1L)
        assertFalse("expired drop leaves an empty slot", slot.park(turn("naya")))
    }

    @Test
    fun ttlCoversFifteenMinuteTaskBudget() {
        // 1.32.0 (BUSY-1): the park TTL must outlive the 15-min
        // executor timeout and the 15-min loop watchdog — the old
        // 5-min TTL expired while the task was still running.
        assertEquals(15 * 60 * 1000L, ParkedTurnSlot.DEFAULT_TTL_MS)
    }

    @Test
    fun takeExpiredReturnsExpiredTurn() {
        // 1.32.0 (BUSY-1): an expired turn is reported plainly
        // (expiredParkedLine), never silently dropped.
        val slot = ParkedTurnSlot()
        slot.park(turn("purana sawaal", parkedAtMs = 0L))
        val expired = slot.takeExpired(ParkedTurnSlot.DEFAULT_TTL_MS + 1L)
        assertEquals("purana sawaal", expired?.goal)
        assertNull("takeExpired consumes the slot", slot.takeExpired(ParkedTurnSlot.DEFAULT_TTL_MS + 1L))
    }

    @Test
    fun takeExpiredLeavesFreshTurnParked() {
        val slot = ParkedTurnSlot()
        slot.park(turn(parkedAtMs = 1_000L))
        assertNull("a fresh turn is not expired", slot.takeExpired(2_000L))
        assertEquals("fresh turn stays parked", "website banao", slot.takeIfFresh(2_000L)?.goal)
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
}
