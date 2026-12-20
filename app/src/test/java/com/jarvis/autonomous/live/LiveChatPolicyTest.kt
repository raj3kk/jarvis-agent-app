package com.jarvis.autonomous.live

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.53.0 (Live L2) — pure tests for LiveChatPolicy: question /
 * mention detection, the auto-reply throttle, dedupe, quota
 * estimate and reply sanitising. No Android APIs — runs in the
 * JVM harness.
 */
class LiveChatPolicyTest {

    @Test
    fun `a message with a question mark is a question`() {
        assertTrue(LiveChatPolicy.isQuestion("Jarvis ye kaise hota hai?"))
        assertTrue(LiveChatPolicy.isQuestion("What time is it?"))
    }

    @Test
    fun `a message starting with a question word is a question`() {
        assertTrue(LiveChatPolicy.isQuestion("kya ye live hai"))
        assertTrue(LiveChatPolicy.isQuestion("how does this work"))
        assertFalse(LiveChatPolicy.isQuestion("hello bhai"))
    }

    @Test
    fun `mentioning jarvis counts even without a question`() {
        assertTrue(LiveChatPolicy.mentionsJarvis("Jarvis bhai kya haal hai"))
        assertTrue(LiveChatPolicy.mentionsJarvis("hey JARVIS"))
        assertFalse(LiveChatPolicy.mentionsJarvis("nice stream"))
    }

    @Test
    fun `plain chatter is shown but not worth answering`() {
        assertFalse(LiveChatPolicy.worthAnswering("nice"))
        assertFalse(LiveChatPolicy.worthAnswering("hello"))
        assertTrue(LiveChatPolicy.worthAnswering("Jarvis, ye kya hai?"))
    }

    @Test
    fun `auto reply throttles to one per gap`() {
        val now = 100_000L
        assertTrue(
            LiveChatPolicy.shouldAutoReply("kya haal hai?", 0L, now)
        )
        assertFalse(
            LiveChatPolicy.shouldAutoReply(
                "kya haal hai?", now - 5_000L, now
            )
        )
        assertTrue(
            LiveChatPolicy.shouldAutoReply(
                "kya haal hai?", now - 15_000L, now
            )
        )
    }

    @Test
    fun `dedupe drops already seen ids and blank ids`() {
        val seen = setOf("a", "b")
        val incoming = listOf(
            LiveChatMessage("a", "A", "hi"),
            LiveChatMessage("c", "C", "hello?"),
            LiveChatMessage("", "X", "no id"),
        )
        val fresh = LiveChatPolicy.dedupe(seen, incoming)
        assertEquals(listOf(LiveChatMessage("c", "C", "hello?")), fresh)
    }

    @Test
    fun `two hour live costs 3600 list units`() {
        assertEquals(3_600, LiveChatPolicy.estimateListCostUnits(2.0))
    }

    @Test
    fun `sanitizeReply trims collapses and caps at 200 chars`() {
        assertEquals("hello world", LiveChatPolicy.sanitizeReply("  hello   world  "))
        assertEquals("", LiveChatPolicy.sanitizeReply("   "))
        val long = "x".repeat(300)
        val capped = LiveChatPolicy.sanitizeReply(long)
        assertTrue(capped.length <= 200)
        assertTrue(capped.endsWith("…"))
    }

    @Test
    fun `chat id must be a single non-blank token`() {
        assertTrue(LiveChatPolicy.isValidChatId("Cg0KC2..."))
        assertFalse(LiveChatPolicy.isValidChatId(""))
        assertFalse(LiveChatPolicy.isValidChatId("  "))
        assertFalse(LiveChatPolicy.isValidChatId("has space"))
    }

    @Test
    fun `poll interval is 10 seconds and page size is 200 official range`() {
        assertEquals(10_000L, LiveChatPolicy.POLL_INTERVAL_MS)
        assertEquals(200, LiveChatPolicy.PAGE_SIZE) // 2.3.5 official 200-2000
    }
}
