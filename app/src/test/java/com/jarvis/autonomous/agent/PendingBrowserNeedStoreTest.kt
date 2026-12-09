package com.jarvis.autonomous.agent

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.16-PRO (vc 98) — the durable parked-browser-agent need
 * (Audit 1 K1). Pure JVM: the JSON round-trip and the 30-minute
 * freshness rule.
 */
class PendingBrowserNeedStoreTest {

    private val maxAge = 30L * 60L * 1000L
    private val now = 1_700_000_000_000L

    private fun need(createdAtMs: Long = now - 60_000L) = PendingBrowserNeed(
        taskId = "task-1", goal = "form bharo", tabId = "tab-1",
        currentUrl = "https://example.com/form", question = "Email kya hai?",
        createdAtMs = createdAtMs
    )

    @Test
    fun `round-trip preserves every field`() {
        val original = need()
        val decoded = PendingBrowserNeedStore.fromJson(PendingBrowserNeedStore.toJson(original))
        assertEquals(original, decoded)
    }

    @Test
    fun `decode rejects null, wrong types and missing taskId`() {
        assertNull(PendingBrowserNeedStore.fromJson(null))
        assertNull(PendingBrowserNeedStore.fromJson("not json"))
        assertNull(PendingBrowserNeedStore.fromJson(JSONObject()))
        assertNull(
            PendingBrowserNeedStore.fromJson(
                JSONObject().put("goal", "x").put("question", "y?")
            )
        )
    }

    @Test
    fun `decode tolerates missing optional fields`() {
        val decoded = PendingBrowserNeedStore.fromJson(
            JSONObject().put("taskId", "t-1")
        )
        assertEquals("t-1", decoded?.taskId)
        assertEquals("", decoded?.goal)
        assertEquals("", decoded?.question)
        assertEquals(0L, decoded?.createdAtMs)
    }

    @Test
    fun `fresh within thirty minutes, stale after`() {
        assertTrue(PendingBrowserNeedStore.isFresh(need(now - maxAge), now, maxAge))
        assertTrue(PendingBrowserNeedStore.isFresh(need(now - 60_000L), now, maxAge))
        assertFalse(PendingBrowserNeedStore.isFresh(need(now - maxAge - 1L), now, maxAge))
    }

    @Test
    fun `future timestamp is not fresh`() {
        assertFalse(PendingBrowserNeedStore.isFresh(need(now + 60_000L), now, maxAge))
    }

    @Test
    fun `zero timestamp is fresh once (pre-timestamp rows)`() {
        assertTrue(PendingBrowserNeedStore.isFresh(need(0L), now, maxAge))
    }
}
