package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** 1.65.0 — TaskCenterQueue (§4.2): per-conversation FIFO + atomic save + corrupt quarantine. */
class TaskCenterQueueTest {

    @Test
    fun `enqueue then dequeue is FIFO per conversation`() {
        val (queue1, first) = TaskCenterQueue.enqueue(TaskCenterQueue.Queue(), "main", "pehla follow-up", "ui", 1000L)
        val (queue2, _) = TaskCenterQueue.enqueue(queue1, "main", "doosra follow-up", "ui", 2000L)
        val queue = TaskCenterQueue.enqueue(queue2, "other", "doosri baat-cheet", "ui", 3000L).first
        assertEquals(first.id, queue.peek("main")?.id)
        val (after, dequeued) = TaskCenterQueue.dequeue(queue, "main")
        assertEquals(first.id, dequeued?.id)
        assertEquals("doosra follow-up", after.peek("main")?.goal)
        assertEquals("doosri baat-cheet", after.peek("other")?.goal)
    }

    @Test
    fun `dequeue on an empty conversation returns null`() {
        val (queue, dequeued) = TaskCenterQueue.dequeue(TaskCenterQueue.Queue(), "main")
        assertNull(dequeued)
        assertTrue(queue.items.isEmpty())
    }

    @Test
    fun `remove drops only the named follow-up`() {
        var queue = TaskCenterQueue.Queue()
        val (_, first) = TaskCenterQueue.enqueue(queue, "main", "A", "ui", 1000L)
        queue = TaskCenterQueue.enqueue(queue, "main", "B", "ui", 2000L).first
        val removed = TaskCenterQueue.remove(queue, first.id)
        assertEquals(listOf("B"), removed.items.map { it.goal })
    }

    @Test
    fun `json round-trips`() {
        var queue = TaskCenterQueue.Queue()
        queue = TaskCenterQueue.enqueue(queue, "main", "follow-up", "ui", 1000L).first
        val back = TaskCenterQueue.fromJson(TaskCenterQueue.toJson(queue))
        assertEquals(1, back.items.size)
        assertEquals("follow-up", back.items.first().goal)
        assertTrue(TaskCenterQueue.fromJson("{garbage").items.isEmpty())
    }

    @Test
    fun `file store saves atomically and loads back`() {
        val dir = Files.createTempDirectory("task-center-test").toFile()
        try {
            var queue = TaskCenterQueue.Queue()
            queue = TaskCenterQueue.enqueue(queue, "main", "follow-up", "ui", 1000L).first
            assertTrue(TaskCenterQueue.FileStore.save(dir, queue))
            assertTrue(File(dir, TaskCenterQueue.FileStore.FILE_NAME).exists())
            assertTrue(!File(dir, TaskCenterQueue.FileStore.TMP_NAME).exists())
            val loaded = TaskCenterQueue.FileStore.load(dir)
            assertEquals(1, loaded.items.size)
            assertEquals("follow-up", loaded.items.first().goal)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun `a corrupt file is quarantined and the queue restarts empty`() {
        val dir = Files.createTempDirectory("task-center-corrupt").toFile()
        try {
            File(dir, TaskCenterQueue.FileStore.FILE_NAME).writeText("{corrupt json")
            val loaded = TaskCenterQueue.FileStore.load(dir)
            assertTrue(loaded.items.isEmpty())
            assertTrue(!File(dir, TaskCenterQueue.FileStore.FILE_NAME).exists())
            val quarantined = dir.listFiles { f -> f.name.startsWith("task_center_queue.corrupt-") }
            assertEquals(1, quarantined?.size)
        } finally {
            dir.deleteRecursively()
        }
    }
}
