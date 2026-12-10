package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.65.0 — RunInbox-lite (§4.1): steer parks + queues, cancel per run, confirm/answer/handback. */
class RunInboxTest {

    @Test
    fun `enqueue makes the run active`() {
        val (inbox, record) = RunInbox.enqueue(RunInbox.Inbox(), "Amit ko message karo", "ui", 1000L)
        assertEquals(RunInbox.RunState.RUNNING, record.state)
        assertEquals(record.id, inbox.active()?.id)
    }

    @Test
    fun `steer parks the running run and queues the new one`() {
        val (first, _) = RunInbox.enqueue(RunInbox.Inbox(), "pehla kaam", "ui", 1000L)
        val (second, newRecord) = RunInbox.steer(first, "doosra kaam", "ui", 2000L)
        assertEquals(RunInbox.RunState.PAUSED, second.findByGoal("pehla kaam")?.state)
        assertEquals(RunInbox.RunState.RUNNING, newRecord.state)
        assertEquals(1, second.pending().size)
    }

    @Test
    fun `cancel marks only the named run cancelled`() {
        val (first, a) = RunInbox.enqueue(RunInbox.Inbox(), "kaam A", "ui", 1000L)
        val (second, _) = RunInbox.enqueue(first, "kaam B", "ui", 2000L)
        val cancelled = RunInbox.cancel(second, a.id, 3000L)
        assertEquals(RunInbox.RunState.CANCELLED, cancelled.find(a.id)?.state)
        assertEquals(RunInbox.RunState.RUNNING, cancelled.findByGoal("kaam B")?.state)
    }

    @Test
    fun `confirm resumes a waiting run with the answer`() {
        val (first, record) = RunInbox.enqueue(RunInbox.Inbox(), "paise bhejo", "ui", 1000L)
        val handedBack = RunInbox.handback(first, record.id, "kitne bheju?", 2000L)
        assertEquals(RunInbox.RunState.WAITING_USER, handedBack.find(record.id)?.state)
        val (resumed, answered) = RunInbox.confirm(handedBack, record.id, "500 bhejo", 3000L)
        assertEquals(RunInbox.RunState.RUNNING, answered?.state)
        assertEquals("500 bhejo", answered?.answer)
        assertEquals(RunInbox.RunState.RUNNING, resumed.find(record.id)?.state)
    }

    @Test
    fun `confirm on a non-waiting run returns null`() {
        val (inbox, record) = RunInbox.enqueue(RunInbox.Inbox(), "kaam", "ui", 1000L)
        val (_, answered) = RunInbox.confirm(inbox, record.id, "haan", 2000L)
        assertNull(answered)
    }

    @Test
    fun `markTerminal closes a live run`() {
        val (inbox, record) = RunInbox.enqueue(RunInbox.Inbox(), "kaam", "ui", 1000L)
        val done = RunInbox.markTerminal(inbox, record.id, true, 2000L)
        assertEquals(RunInbox.RunState.DONE, done.find(record.id)?.state)
        // A terminal state is final — a later mark cannot reopen it.
        val failed = RunInbox.markTerminal(done, record.id, false, 3000L)
        assertEquals(RunInbox.RunState.DONE, failed.find(record.id)?.state)
    }

    @Test
    fun `pendingLine names waiting and paused runs`() {
        val (first, a) = RunInbox.enqueue(RunInbox.Inbox(), "Amit ko message", "ui", 1000L)
        val handedBack = RunInbox.handback(first, a.id, "kya likhu?", 2000L)
        val line = RunInbox.pendingLine(handedBack)
        assertTrue(line.contains("Amit ko message"))
        assertTrue(line.contains("jawab chahiye"))
    }

    @Test
    fun `runId is stable for the same goal and time`() {
        assertEquals(RunInbox.runId("kaam", 1000L), RunInbox.runId("kaam", 1000L))
    }
}
