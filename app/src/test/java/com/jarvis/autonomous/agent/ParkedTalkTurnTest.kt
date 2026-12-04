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
 * turn older than the ~5 min TTL is dropped, never answered late.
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
}
