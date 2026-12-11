package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.68.0 (§5.2) — pure JVM tests for the section operations the
 * side panel and the repository share (ChatSectionOps). No
 * Android: the delete rule, the panel order and the title
 * search are all pinned here.
 */
class ChatSectionOpsTest {

    private fun section(id: String, title: String) =
        ChatSection(id = id, title = title, createdAtMs = 0L)

    @Test
    fun deleteRemovesSectionAndItsMessages() {
        val sections = listOf(
            section("s1", "Pehla"),
            section("s2", "Doosra"),
            section("s3", "Teesra")
        )
        val messageIds = listOf("s1", "s2", "s1", "s3", "s2")
        val result = ChatSectionOps.deleteSectionPure(sections, messageIds, "s2")
        assertEquals(listOf(section("s1", "Pehla"), section("s3", "Teesra")), result!!.first)
        assertEquals(listOf(0, 2, 3), result.second)
    }

    @Test
    fun deleteFirstSectionDeletesBlankSectionMessages() {
        // Blank sectionId counts under the FIRST section (§4.1).
        val sections = listOf(section("s1", "Pehla"), section("s2", "Doosra"))
        val messageIds = listOf("", "s2", "", "s1")
        val result = ChatSectionOps.deleteSectionPure(sections, messageIds, "s1")
        assertEquals(listOf(section("s2", "Doosra")), result!!.first)
        assertEquals(listOf(1), result.second)
    }

    @Test
    fun deleteSecondSectionKeepsBlankSectionMessages() {
        val sections = listOf(section("s1", "Pehla"), section("s2", "Doosra"))
        val messageIds = listOf("", "s2", "", "s1")
        val result = ChatSectionOps.deleteSectionPure(sections, messageIds, "s2")
        assertEquals(listOf(section("s1", "Pehla")), result!!.first)
        assertEquals(listOf(0, 2, 3), result.second)
    }

    @Test
    fun migrationSectionCanNeverBeDeleted() {
        val sections = listOf(
            section("s1", ChatSectionStore.MIGRATION_TITLE),
            section("s2", "Doosra")
        )
        val result = ChatSectionOps.deleteSectionPure(
            sections, listOf("s1", "s2"), "s1"
        )
        assertNull(result)
    }

    @Test
    fun deleteUnknownIdDeletesNothing() {
        val sections = listOf(section("s1", "Pehla"))
        assertNull(ChatSectionOps.deleteSectionPure(sections, listOf("s1"), "nope"))
        assertNull(ChatSectionOps.deleteSectionPure(emptyList(), emptyList(), "s1"))
    }

    @Test
    fun deleteOnlySectionLeavesEmptyList() {
        val sections = listOf(section("s1", "Pehla"))
        val result = ChatSectionOps.deleteSectionPure(sections, listOf("s1", "s1"), "s1")
        assertTrue(result!!.first.isEmpty())
        assertTrue(result.second.isEmpty())
    }

    @Test
    fun latestFirstReversesCreationOrder() {
        val sections = listOf(
            section("s1", "Pehla"),
            section("s2", "Doosra"),
            section("s3", "Teesra")
        )
        assertEquals(
            listOf(section("s3", "Teesra"), section("s2", "Doosra"), section("s1", "Pehla")),
            ChatSectionOps.latestFirst(sections)
        )
        assertTrue(ChatSectionOps.latestFirst(emptyList()).isEmpty())
    }

    @Test
    fun titleSearchIsCaseInsensitiveAndTitleOnly() {
        val sections = listOf(
            section("s1", "Flight booking"),
            section("s2", "UPI payment"),
            section("s3", "flight status")
        )
        assertEquals(
            listOf(section("s1", "Flight booking"), section("s3", "flight status")),
            ChatSectionOps.filterSectionsByTitle(sections, "FLIGHT")
        )
        assertEquals(sections, ChatSectionOps.filterSectionsByTitle(sections, "  "))
        assertEquals(sections, ChatSectionOps.filterSectionsByTitle(sections, ""))
        assertTrue(ChatSectionOps.filterSectionsByTitle(sections, "xyz").isEmpty())
    }
}
