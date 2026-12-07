package com.jarvis.autonomous.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.35.0 (chat sections + export): harness tests for the pure core
 * (ChatSections.kt) — detector signals, titles, archive bound,
 * section encode/decode. No Android calls; runs in kotlinc+JUnit.
 */
class ChatSectionsTest {

    private fun noonMs(): Long {
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, 12)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    private val hourMs = 60L * 60 * 1000

    @Test
    fun titleShortenedToSixWords() {
        val title = ChatSectionTitles.titleFor(
            "Flow99 WhatsApp automation kaam nahi kar raha hai aur mujhe fix chahiye abhi", 0L
        )
        assertTrue(title.split(" ").size <= 6)
        assertTrue(title.startsWith("Flow99"))
    }

    @Test
    fun titleBlankTurnFallsBackToDateLabel() {
        val title = ChatSectionTitles.titleFor("   ", noonMs())
        assertTrue(title.contains("•"))
    }

    @Test
    fun detectorKeywordShiftSplitsAfterThree() {
        val d = SectionDetector()
        val t = noonMs()
        val first = d.onUserTurn("Flow99 WhatsApp automation kaam", t, null, null)
        assertFalse(first.newSection)
        assertFalse(d.onUserTurn("cricket match kal", t + 60_000, null, null).newSection)
        assertFalse(d.onUserTurn("mausam acha hai", t + 120_000, null, null).newSection)
        val third = d.onUserTurn("ghar ka khana", t + 180_000, null, null)
        assertTrue(third.newSection)
        assertEquals("topic", third.reason)
    }

    @Test
    fun detectorSingleDriftDoesNotSplit() {
        val d = SectionDetector()
        val t = noonMs()
        d.onUserTurn("Flow99 WhatsApp automation kaam", t, null, null)
        assertFalse(d.onUserTurn("cricket match kal", t + 60_000, null, null).newSection)
    }

    @Test
    fun detectorEmptyKeywordTurnKeepsStreak() {
        val d = SectionDetector()
        val t = noonMs()
        d.onUserTurn("Flow99 WhatsApp automation kaam", t, null, null)
        d.onUserTurn("cricket match kal", t + 60_000, null, null)
        d.onUserTurn("mausam acha hai", t + 120_000, null, null)
        // "the" has no significant keywords — no signal either way.
        assertFalse(d.onUserTurn("the", t + 180_000, null, null).newSection)
        val third = d.onUserTurn("ghar ka khana", t + 240_000, null, null)
        assertTrue(third.newSection)
        assertEquals("topic", third.reason)
    }

    @Test
    fun detectorGapSplits() {
        val d = SectionDetector()
        val t = noonMs()
        d.onUserTurn("Flow99 WhatsApp automation kaam", t, null, null)
        val next = d.onUserTurn("Flow99 WhatsApp automation kaam", t + 5 * hourMs, null, null)
        assertTrue(next.newSection)
        assertEquals("gap", next.reason)
    }

    @Test
    fun detectorDayChangeSplits() {
        val d = SectionDetector()
        val t = noonMs()
        d.onUserTurn("Flow99 WhatsApp automation kaam", t, null, null)
        val next = d.onUserTurn("Flow99 WhatsApp automation kaam", t + 25 * hourMs, null, null)
        assertTrue(next.newSection)
        assertEquals("day", next.reason)
    }

    @Test
    fun detectorCommandStartsSectionAndRetitles() {
        val d = SectionDetector()
        val t = noonMs()
        d.onUserTurn("Flow99 WhatsApp automation kaam", t, null, null)
        val cmd = d.onUserTurn("naya section banao", t + 60_000, null, null)
        assertTrue(cmd.newSection)
        assertEquals("command", cmd.reason)
        assertEquals("Naya section", cmd.title)
        assertTrue(cmd.retitleFromNextTurn)
        val next = d.onUserTurn("cricket score batao", t + 120_000, null, null)
        assertFalse(next.newSection)
        assertEquals("cricket score batao", next.retitleTitle)
    }

    @Test
    fun detectorTaskSignal() {
        val d = SectionDetector()
        val t = noonMs()
        val first = d.onUserTurn("kuch bhi", t, "job-1", "Flow99 WhatsApp check karo")
        assertTrue(first.newSection)
        assertEquals("task", first.reason)
        assertEquals("Flow99 WhatsApp check karo", first.title)
        val second = d.onUserTurn("aur batao", t + 60_000, "job-1", "Flow99 WhatsApp check karo")
        assertFalse(second.newSection)
        assertEquals("task-continue", second.reason)
    }

    @Test
    fun detectorTaskChangeStartsNewSection() {
        val d = SectionDetector()
        val t = noonMs()
        d.onUserTurn("kuch bhi", t, "job-1", "Flow99 WhatsApp check karo")
        val next = d.onUserTurn("kuch bhi", t + 60_000, "job-2", "YouTube video dhundo")
        assertTrue(next.newSection)
        assertEquals("task", next.reason)
    }

    @Test
    fun sectionEncodeDecodeRoundTrip() {
        val sections = listOf(
            ChatSection("sec-1", "Flow99", 1000L),
            ChatSection("sec-2", "Cricket", 2000L)
        )
        val decoded = ChatSectionStore.decode(ChatSectionStore.encode(sections))
        assertEquals(sections, decoded)
    }

    @Test
    fun migrationTitleConstant() {
        assertEquals("Purani baat-cheet", ChatSectionStore.MIGRATION_TITLE)
    }

    @Test
    fun archiveTrimsTo500() {
        val arr = JSONArray()
        for (i in 0 until 505) {
            arr.put(JSONObject().apply {
                put("sender", "You")
                put("message", "msg $i")
                put("tsMs", i.toLong())
                put("sectionId", "sec-1")
            })
        }
        val trimmed = ChatArchivePolicy.trim(arr)
        assertEquals(500, trimmed.length())
        assertEquals("msg 5", trimmed.getJSONObject(0).optString("message"))
        assertEquals("msg 504", trimmed.getJSONObject(499).optString("message"))
    }

    @Test
    fun archiveTrimsToOneMb() {
        val big = "x".repeat(50_000)
        val arr = JSONArray()
        for (i in 0 until 30) {
            arr.put(JSONObject().apply {
                put("sender", "You")
                put("message", big)
                put("tsMs", i.toLong())
                put("sectionId", "sec-1")
            })
        }
        val trimmed = ChatArchivePolicy.trim(arr)
        assertTrue(ChatArchivePolicy.approxBytes(trimmed) <= ChatArchivePolicy.MAX_BYTES)
        assertTrue(trimmed.length() < 30)
        assertTrue(trimmed.length() > 0)
    }

    @Test
    fun archiveUnderBoundPassesThrough() {
        val arr = JSONArray()
        arr.put(JSONObject().apply {
            put("sender", "You")
            put("message", "hello")
            put("tsMs", 1L)
            put("sectionId", "sec-1")
        })
        assertEquals(1, ChatArchivePolicy.trim(arr).length())
    }
}
