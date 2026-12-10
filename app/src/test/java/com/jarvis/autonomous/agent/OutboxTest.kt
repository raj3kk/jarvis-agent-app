package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutboxTest {

    @Test fun `record creates a pending entry before sending`() {
        val (entries, entry) = Outbox.record(emptyList(), "run-1", 1, "msg-1", "WhatsApp", "hello", 1000L)
        assertEquals(Outbox.DeliveryState.PENDING, entry?.state)
        assertEquals("run-1|1", entry?.id)
        assertEquals(1, entries.size)
        assertTrue(Outbox.maySend(entries, "run-1|1"))
    }

    @Test fun `a duplicate message id is refused - never sent twice`() {
        val (entries, _) = Outbox.record(emptyList(), "run-1", 1, "msg-1", "WhatsApp", "hello", 1000L)
        val (_, dup) = Outbox.record(entries, "run-1", 2, "msg-1", "WhatsApp", "hello again", 2000L)
        assertNull(dup)
    }

    @Test fun `delivered may not be resent`() {
        val (entries, _) = Outbox.record(emptyList(), "run-1", 1, "msg-1", "WhatsApp", "hello", 1000L)
        val delivered = Outbox.markDelivered(entries, "run-1|1", 2000L)
        assertFalse(Outbox.maySend(delivered, "run-1|1"))
    }

    @Test fun `uncertain is never auto-resent`() {
        val (entries, _) = Outbox.record(emptyList(), "run-1", 1, "msg-1", "WhatsApp", "hello", 1000L)
        val uncertain = Outbox.markUncertain(entries, "run-1|1", 2000L)
        assertFalse(Outbox.maySend(uncertain, "run-1|1"))
    }

    @Test fun `failed may be retried as a new delivery`() {
        val (entries, _) = Outbox.record(emptyList(), "run-1", 1, "msg-1", "WhatsApp", "hello", 1000L)
        val failed = Outbox.markFailed(entries, "run-1|1", 2000L)
        assertTrue(Outbox.maySend(failed, "run-1|1"))
    }

    @Test fun `attempting grows the attempt count`() {
        val (entries, _) = Outbox.record(emptyList(), "run-1", 1, "msg-1", "WhatsApp", "hello", 1000L)
        val attempted = Outbox.markAttempting(entries, "run-1|1", 2000L)
        assertEquals(1, attempted.first().attempts)
        assertEquals(Outbox.DeliveryState.ATTEMPTING, attempted.first().state)
    }

    @Test fun `entries cap at 50`() {
        var entries: List<Outbox.Entry> = emptyList()
        repeat(60) { i ->
            val (next, _) = Outbox.record(entries, "run-$i", 1, "msg-$i", "WhatsApp", "hello $i", 1000L + i)
            entries = next
        }
        assertEquals(Outbox.MAX_ENTRIES, entries.size)
    }
}
