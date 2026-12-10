package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.44.0-PRO (vc 109) — Browser agent P1 (c): parallel fan-out tests.
 */
class BrowserParallelPolicyTest {

    private fun task(goal: String, url: String) = BrowserParallelPolicy.FanOutTask(goal, url)

    @Test
    fun `two tasks on different hosts validate`() {
        val tasks = BrowserParallelPolicy.validate(
            listOf(
                task("price on A", "https://a.example.com/item"),
                task("price on B", "https://b.example.com/item")
            )
        )
        assertNotNull(tasks)
        assertEquals(2, tasks!!.size)
    }

    @Test
    fun `three tasks validate at the cap`() {
        val tasks = BrowserParallelPolicy.validate(
            listOf(
                task("a", "https://a.example.com/1"),
                task("b", "https://b.example.com/1"),
                task("c", "https://c.example.com/1")
            )
        )
        assertNotNull(tasks)
        assertEquals(3, tasks!!.size)
    }

    @Test
    fun `one task is not a fan-out`() {
        assertNull(BrowserParallelPolicy.validate(listOf(task("a", "https://a.example.com/1"))))
    }

    @Test
    fun `four tasks exceed the cap`() {
        assertNull(
            BrowserParallelPolicy.validate(
                listOf(
                    task("a", "https://a.example.com/1"),
                    task("b", "https://b.example.com/1"),
                    task("c", "https://c.example.com/1"),
                    task("d", "https://d.example.com/1")
                )
            )
        )
    }

    @Test
    fun `duplicate URLs are rejected`() {
        assertNull(
            BrowserParallelPolicy.validate(
                listOf(
                    task("a", "https://a.example.com/1"),
                    task("b", "https://a.example.com/1")
                )
            )
        )
    }

    @Test
    fun `three tasks on one host exceed the per-host cap`() {
        assertNull(
            BrowserParallelPolicy.validate(
                listOf(
                    task("a", "https://a.example.com/1"),
                    task("b", "https://a.example.com/2"),
                    task("c", "https://a.example.com/3")
                )
            )
        )
    }

    @Test
    fun `two tasks on one host are allowed`() {
        assertNotNull(
            BrowserParallelPolicy.validate(
                listOf(
                    task("a", "https://a.example.com/1"),
                    task("b", "https://a.example.com/2")
                )
            )
        )
    }

    @Test
    fun `non-http URLs are rejected`() {
        assertNull(
            BrowserParallelPolicy.validate(
                listOf(
                    task("a", "https://a.example.com/1"),
                    task("b", "ftp://b.example.com/1")
                )
            )
        )
    }

    @Test
    fun `blank goal is rejected`() {
        assertNull(
            BrowserParallelPolicy.validate(
                listOf(
                    task("", "https://a.example.com/1"),
                    task("b", "https://b.example.com/1")
                )
            )
        )
    }

    @Test
    fun `mergeResults numbers each sub-task with its outcome`() {
        val merged = BrowserParallelPolicy.mergeResults(
            listOf(
                task("price on A", "https://a.example.com/item") to (true to "Rs 499"),
                task("price on B", "https://b.example.com/item") to (false to "page nahi khula")
            )
        )
        assertTrue(merged.contains("1. [price on A] ho gaya: Rs 499"))
        assertTrue(merged.contains("2. [price on B] nahi hua: page nahi khula"))
    }

    @Test
    fun `hostOf extracts the host`() {
        assertEquals("a.example.com", BrowserParallelPolicy.hostOf("https://a.example.com:8080/x?y=1"))
        assertEquals("", BrowserParallelPolicy.hostOf("not a url"))
    }
}
