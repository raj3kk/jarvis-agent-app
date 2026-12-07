package com.jarvis.autonomous.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.35.0 (chat sections + export): harness tests for the export
 * writers (ChatExport.kt) — markdown grouping, scope, system toggle,
 * unknown timestamps, appendix, JSON. The PDF renderer is not
 * exercised here (android.graphics stubs); CI covers the APK path.
 */
class ChatExportTest {

    private val t0 = 1_765_000_000_000L
    private val sections = listOf(
        ChatSection("sec-1", "Flow99", t0),
        ChatSection("sec-2", "Cricket", t0 + 3_600_000)
    )
    private val live = listOf(
        ExportTurn("You", "Flow99 WhatsApp automation kaam", t0, "sec-1"),
        ExportTurn("Jarvis", "Ho gaya bhai", t0 + 60_000, "sec-1"),
        ExportTurn("You", "cricket score batao", t0 + 3_600_000, "sec-2"),
        ExportTurn("System", "mic band hai", t0 + 3_660_000, "sec-2")
    )
    private val archive = listOf(
        ExportTurn("You", "purana sawal", t0 - 86_400_000, "sec-1")
    )

    @Test
    fun markdownGroupsSectionsInOrder() {
        val md = ChatExportText.buildMarkdown(sections, live, archive, emptyList(), false, null, t0)
        val flowIdx = md.indexOf("## Flow99")
        val cricketIdx = md.indexOf("## Cricket")
        assertTrue(flowIdx >= 0)
        assertTrue(cricketIdx > flowIdx)
        assertTrue(md.contains("Flow99 WhatsApp automation kaam"))
        assertTrue(md.contains("cricket score batao"))
    }

    @Test
    fun markdownArchiveComesFirstUnderOwnHeading() {
        val md = ChatExportText.buildMarkdown(sections, live, archive, emptyList(), false, null, t0)
        val archIdx = md.indexOf("## ${ChatExportText.ARCHIVE_HEADING}")
        val flowIdx = md.indexOf("## Flow99")
        assertTrue(archIdx >= 0)
        assertTrue(archIdx < flowIdx)
        assertTrue(md.contains("purana sawal"))
    }

    @Test
    fun markdownSystemExcludedByDefault() {
        val md = ChatExportText.buildMarkdown(sections, live, archive, emptyList(), false, null, t0)
        assertFalse(md.contains("mic band hai"))
        val withSys = ChatExportText.buildMarkdown(sections, live, archive, emptyList(), true, null, t0)
        assertTrue(withSys.contains("mic band hai"))
    }

    @Test
    fun markdownScopeFiltersToOneSection() {
        val md = ChatExportText.buildMarkdown(sections, live, archive, emptyList(), false, "sec-2", t0)
        assertTrue(md.contains("cricket score batao"))
        assertFalse(md.contains("Flow99 WhatsApp automation kaam"))
        assertFalse(md.contains(ChatExportText.ARCHIVE_HEADING))
    }

    @Test
    fun markdownUnknownTimeShownHonestly() {
        val turns = listOf(ExportTurn("You", "purani baat", -1L, "sec-1"))
        val md = ChatExportText.buildMarkdown(sections, turns, emptyList(), emptyList(), false, null, t0)
        assertTrue(md.contains("[samay pata nahi]"))
    }

    @Test
    fun markdownSummariesAppendixOnlyWhenPresent() {
        val md = ChatExportText.buildMarkdown(
            sections, live, archive, listOf("Flow99 ke baare me baat"), false, null, t0
        )
        assertTrue(md.contains("## ${ChatExportText.SUMMARIES_HEADING}"))
        assertTrue(md.contains("Flow99 ke baare me baat"))
        val empty = ChatExportText.buildMarkdown(sections, live, archive, emptyList(), false, null, t0)
        assertFalse(empty.contains(ChatExportText.SUMMARIES_HEADING))
    }

    @Test
    fun jsonRoundTrip() {
        val json = ChatExportText.buildJson(sections, live, archive, t0)
        val obj = JSONObject(json)
        assertEquals(2, obj.getJSONArray("sections").length())
        assertEquals(4, obj.getJSONArray("live").length())
        assertEquals(1, obj.getJSONArray("archive").length())
        assertEquals("Flow99", obj.getJSONArray("sections").getJSONObject(0).optString("title"))
        assertEquals(t0, obj.getJSONArray("live").getJSONObject(0).optLong("tsMs"))
    }

    @Test
    fun fileNameBaseFormat() {
        val name = ChatExportText.fileNameBase(t0)
        assertTrue(name.startsWith("Jarvis-Chat-"))
        assertTrue(name.matches(Regex("Jarvis-Chat-\\d{4}-\\d{2}-\\d{2}-\\d{4}")))
    }

    @Test
    fun turnLineFormat() {
        val line = ChatExportText.turnLine(ExportTurn("You", "hello", t0, "sec-1"))
        assertTrue(line.startsWith("- ["))
        assertTrue(line.contains("You: hello"))
    }
}
