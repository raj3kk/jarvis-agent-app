package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F16 (1.28.0) — unit tests for the event-sync sender's pure parts:
 * the /api/sync canonical payload, the sent-up-to cursor filter, and
 * the redaction of every row before it leaves the phone. No network,
 * no pairing — the signed POST itself is covered by the live hub
 * once the parent wires syncPendingEvents() into the service.
 */
class EventSyncClientTest {

    private fun event(
        id: String,
        tsMs: Long,
        action: String = "TURN",
        result: String = "DONE",
        verdict: String = "ok",
        screenMeaning: String = "example.com khola"
    ) = JarvisEventLog.JarvisEvent(
        id = id, tsMs = tsMs, turnId = "turn-1",
        action = action, result = result, verdict = verdict,
        screenMeaning = screenMeaning
    )

    @Test
    fun syncPayloadRawMatchesTheServerShape() {
        // Must be byte-identical to hub crypto.ts canonicalString
        // (device_id, nonce, ts, payloadRaw) with payloadRaw =
        // JSON.stringify(rows).
        assertEquals(
            "dev-1\nabc123\n1700000000000\n[{\"kind\":\"jarvis_event\"}]",
            EventSyncClient.syncPayloadRaw(
                "dev-1", "abc123", 1700000000000L, "[{\"kind\":\"jarvis_event\"}]"
            )
        )
    }

    @Test
    fun pendingEventsNullCursorMeansEverything() {
        val all = listOf(event("ev-1", 100L), event("ev-2", 200L))
        assertEquals(all, EventSyncClient.pendingEvents(all, null))
    }

    @Test
    fun pendingEventsDropsUpToAndIncludingCursor() {
        val all = listOf(event("ev-1", 100L), event("ev-2", 200L), event("ev-3", 300L))
        val pending = EventSyncClient.pendingEvents(
            all, EventSyncClient.Cursor(200L, "ev-2")
        )
        assertEquals(listOf("ev-3"), pending.map { it.id })
    }

    @Test
    fun pendingEventsCursorAtLastMeansNothingPending() {
        val all = listOf(event("ev-1", 100L), event("ev-2", 200L))
        assertTrue(
            EventSyncClient.pendingEvents(all, EventSyncClient.Cursor(200L, "ev-2")).isEmpty()
        )
    }

    @Test
    fun pendingEventsFallsBackToTimestampWhenCursorTrimmed() {
        // The 500-event FIFO cap dropped the cursor line itself — the
        // timestamp still separates sent from unsent.
        val all = listOf(event("ev-2", 200L), event("ev-3", 300L))
        val pending = EventSyncClient.pendingEvents(
            all, EventSyncClient.Cursor(100L, "ev-1")
        )
        assertEquals(listOf("ev-2", "ev-3"), pending.map { it.id })
    }

    @Test
    fun eventToRowRedactsSensitiveScreenMeaning() {
        val row = EventSyncClient.eventToRow(
            event("ev-1", 100L, screenMeaning = "mera otp 123456 hai")
        )
        assertEquals("jarvis_event", row.optString("kind"))
        val detail = row.optJSONObject("detail")!!
        assertTrue(detail.optString("screen_meaning").contains("redacted"))
        assertFalse(detail.optString("screen_meaning").contains("123456"))
        // The event itself is kept — kind + result still travel.
        assertEquals("TURN", detail.optString("action"))
        assertEquals("DONE", detail.optString("result"))
    }

    @Test
    fun eventToRowStripsUrlQueryStrings() {
        val row = EventSyncClient.eventToRow(
            event("ev-1", 100L, screenMeaning = "https://example.com/page?ref=home khola")
        )
        val meaning = row.optJSONObject("detail")!!.optString("screen_meaning")
        assertFalse(meaning.contains("ref=home"))
        assertTrue(meaning.contains("https://example.com/page"))
    }

    @Test
    fun eventToRowRedactsSensitiveActionField() {
        val row = EventSyncClient.eventToRow(
            event("ev-1", 100L, action = "SEND_OTP_CODE")
        )
        assertTrue(
            row.optJSONObject("detail")!!.optString("action").contains("redacted")
        )
    }

    @Test
    fun eventToRowKeepsCleanEventsIntact() {
        val row = EventSyncClient.eventToRow(event("ev-1", 100L))
        val detail = row.optJSONObject("detail")!!
        assertEquals("ev-1", detail.optString("event_id"))
        assertEquals("turn-1", detail.optString("turn_id"))
        assertEquals("TURN", detail.optString("action"))
        assertEquals("example.com khola", detail.optString("screen_meaning"))
        assertEquals(100L, detail.optLong("ts_ms"))
    }

    @Test
    fun buildRowsKeepsOneRowPerEvent() {
        val rows = EventSyncClient.buildRows(
            listOf(event("ev-1", 100L), event("ev-2", 200L))
        )
        assertEquals(2, rows.length())
        assertEquals("jarvis_event", rows.optJSONObject(0).optString("kind"))
        assertEquals("jarvis_event", rows.optJSONObject(1).optString("kind"))
    }
}
