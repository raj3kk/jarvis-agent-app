package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneSeatsTest {

    @Test fun `one seat only`() {
        assertEquals(1, PhoneSeats.SEAT_COUNT)
    }

    @Test fun `first take wins, second waits`() {
        var state = PhoneSeats.SeatState()
        val (s1, first) = PhoneSeats.take(state, "run-a", "WhatsApp bhejo", 1000L)
        state = s1
        assertTrue(first is PhoneSeats.TakeResult.Held)
        val (_, second) = PhoneSeats.take(state, "run-b", "Photo dekho", 1000L)
        assertTrue(second is PhoneSeats.TakeResult.Waiting)
        assertEquals(1, (second as PhoneSeats.TakeResult.Waiting).position)
    }

    @Test fun `re-take by the holder is idempotent`() {
        var state = PhoneSeats.SeatState()
        val (s1, _) = PhoneSeats.take(state, "run-a", "kaam", 1000L)
        state = s1
        val (_, again) = PhoneSeats.take(state, "run-a", "kaam", 2000L)
        assertTrue(again is PhoneSeats.TakeResult.AlreadyHeld)
    }

    @Test fun `release hands the seat to the waiter`() {
        var state = PhoneSeats.SeatState()
        val (s1, _) = PhoneSeats.take(state, "run-a", "kaam a", 1000L)
        val (s2, _) = PhoneSeats.take(s1, "run-b", "kaam b", 1000L)
        state = PhoneSeats.release(s2, "run-a", 2000L)
        assertEquals("run-b", state.holderRunId)
    }

    @Test fun `heartbeat keeps the seat, stale seat is reclaimed`() {
        var state = PhoneSeats.SeatState()
        val (s1, _) = PhoneSeats.take(state, "run-a", "kaam", 1000L)
        state = PhoneSeats.heartbeat(s1, "run-a", 1000L + PhoneSeats.STALE_SEAT_MS - 1000L)
        // Heartbeat was recent: not stale yet.
        state = PhoneSeats.reclaimStale(state, 1000L + PhoneSeats.STALE_SEAT_MS + 1000L)
        assertEquals("run-a", state.holderRunId)
        // No heartbeat since the first one: stale at 1000 + 15 min.
        val (s2, _) = PhoneSeats.take(PhoneSeats.SeatState(), "run-a", "kaam", 1000L)
        val reclaimed = PhoneSeats.reclaimStale(s2, 1000L + PhoneSeats.STALE_SEAT_MS + 1L)
        assertTrue(reclaimed.isFree)
    }

    @Test fun `cancelWaiting removes the waiter`() {
        var state = PhoneSeats.SeatState()
        val (s1, _) = PhoneSeats.take(state, "run-a", "kaam a", 0L)
        val (s2, _) = PhoneSeats.take(s1, "run-b", "kaam b", 0L)
        state = PhoneSeats.cancelWaiting(s2, "run-b")
        assertTrue(state.queue.isEmpty())
        assertEquals("run-a", state.holderRunId)
    }

    @Test fun `waiting line names the holder`() {
        var state = PhoneSeats.SeatState()
        val (s1, _) = PhoneSeats.take(state, "run-a", "WhatsApp bhejo", 0L)
        val (s2, _) = PhoneSeats.take(s1, "run-b", "Photo dekho", 0L)
        assertTrue(PhoneSeats.waitingLine(s2, "run-b").contains("WhatsApp bhejo"))
    }
}
