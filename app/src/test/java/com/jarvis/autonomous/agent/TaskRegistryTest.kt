package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.34.0-PRO — TaskRegistry tests (design §1.3, G13 fix).
 * M3/M4 pin the parallel + queue behaviour here (the phone checks
 * prove the live behaviour; these tests pin the registry math).
 */
class TaskRegistryTest {

    private fun record(id: String, kind: BrowserTaskKind = BrowserTaskKind.SEARCH, tabId: String? = "tab-$id") =
        TaskRecord(taskId = id, goal = "goal $id", kind = kind, status = BrowserTaskStatus.QUEUED, tabId = tabId)

    @Test
    fun `three concurrent tasks run, the fourth queues with a named position`() {
        // M4: start a 4th task — it queues with a named position line, starts when a slot frees.
        val registry = TaskRegistry()
        assertTrue(registry.register(record("t1")) is RegisterOutcome.Started)
        assertTrue(registry.register(record("t2")) is RegisterOutcome.Started)
        assertTrue(registry.register(record("t3")) is RegisterOutcome.Started)
        val fourth = registry.register(record("t4"))
        assertTrue(fourth is RegisterOutcome.Queued)
        assertEquals(1, (fourth as RegisterOutcome.Queued).position)
        assertEquals(3, registry.runningCount())
        val line = registry.queueLine(fourth.record)
        assertTrue(line.contains("3 kaam chal rahe hain"))
        assertTrue(line.contains("goal t4"))
        assertTrue(line.contains("queue me hai"))
    }

    @Test
    fun `two tasks run in parallel and the first keeps running when the second starts`() {
        // M3: start a long browser job, start a second one — the first keeps running (no supersede kill).
        val registry = TaskRegistry()
        registry.register(record("long", BrowserTaskKind.BROWSER_JOB, "tab-a"))
        registry.register(record("second", BrowserTaskKind.BROWSER_JOB, "tab-b"))
        assertEquals(2, registry.runningCount())
        assertEquals(BrowserTaskStatus.RUNNING, registry.get("long")?.status)
        assertEquals(BrowserTaskStatus.RUNNING, registry.get("second")?.status)
    }

    @Test
    fun `supersede is scoped to same kind and same tab only`() {
        val registry = TaskRegistry()
        registry.register(record("a", BrowserTaskKind.BROWSER_JOB, "tab-1"))
        registry.register(record("b", BrowserTaskKind.SEARCH, "tab-1"))
        registry.register(record("c", BrowserTaskKind.BROWSER_JOB, "tab-2"))
        // A new BROWSER_JOB on tab-1 supersedes only "a" — not the search on tab-1, not the job on tab-2.
        val cancelled = registry.supersedeSameKindSameTab(BrowserTaskKind.BROWSER_JOB, "tab-1")
        assertEquals(listOf("a"), cancelled)
        assertNull(registry.get("a"))
        assertEquals(BrowserTaskStatus.RUNNING, registry.get("b")?.status)
        assertEquals(BrowserTaskStatus.RUNNING, registry.get("c")?.status)
    }

    @Test
    fun `dispatcher starts the next queued task FIFO when a slot frees`() {
        val registry = TaskRegistry()
        registry.register(record("t1"))
        registry.register(record("t2"))
        registry.register(record("t3"))
        registry.register(record("t4"))
        registry.register(record("t5"))
        registry.finish("t1", BrowserTaskStatus.DONE)
        val next = registry.nextQueued()
        assertEquals("t4", next?.taskId)
        assertEquals("t4", registry.promoteToRunning("t4")?.taskId)
        assertEquals(BrowserTaskStatus.RUNNING, registry.get("t4")?.status)
        assertEquals(3, registry.runningCount())
        assertEquals("t5", registry.nextQueued()?.taskId)
    }

    @Test
    fun `priority task jumps the queue`() {
        val registry = TaskRegistry()
        registry.register(record("t1"))
        registry.register(record("t2"))
        registry.register(record("t3"))
        registry.register(record("t4"))
        val priority = record("t5").copy(priority = true)
        registry.register(priority)
        assertEquals("t5", registry.nextQueued()?.taskId)
    }

    @Test
    fun `cancel frees the slot and the dispatcher picks the queued task`() {
        val registry = TaskRegistry()
        registry.register(record("t1"))
        registry.register(record("t2"))
        registry.register(record("t3"))
        registry.register(record("t4"))
        assertTrue(registry.cancel("t2"))
        assertEquals(2, registry.runningCount())
        assertEquals("t4", registry.promoteToRunning("t4")?.taskId)
    }

    @Test
    fun `finish requires a terminal or parked status`() {
        val registry = TaskRegistry()
        registry.register(record("t1"))
        assertEquals(BrowserTaskStatus.DONE, registry.finish("t1", BrowserTaskStatus.DONE)?.status)
        assertNull(registry.finish("missing", BrowserTaskStatus.DONE))
    }

    @Test
    fun `queue position is zero for a running task and one-based for queued tasks`() {
        val registry = TaskRegistry()
        registry.register(record("t1"))
        registry.register(record("t2"))
        registry.register(record("t3"))
        registry.register(record("t4"))
        registry.register(record("t5"))
        assertEquals(0, registry.queuePosition("t1"))
        assertEquals(1, registry.queuePosition("t4"))
        assertEquals(2, registry.queuePosition("t5"))
        assertFalse(registry.hasFreeSlot())
        registry.finish("t1", BrowserTaskStatus.DONE)
        assertTrue(registry.hasFreeSlot())
    }

    @Test
    fun `per-task budgets are independent records`() {
        val registry = TaskRegistry()
        val a = record("a").copy(llmCallsUsed = 19, workUnitsDone = 9)
        val b = record("b").copy(llmCallsUsed = 1, workUnitsDone = 0)
        registry.register(a)
        registry.register(b)
        assertEquals(19, registry.get("a")?.llmCallsUsed)
        assertEquals(1, registry.get("b")?.llmCallsUsed)
    }
}
