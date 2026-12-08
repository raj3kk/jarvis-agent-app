package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.11-PRO (vc 93) — ChatExportFormat pure JVM tests.
 *
 * The format set is the single source of truth the engine gate,
 * the LlmClient parser, and the writer all read — so a format
 * accepted by one and rejected by another (the 1.36.10 Markdown
 * bug: the writer had a Markdown branch but the gate rejected
 * it first) can never happen again.
 */
class ChatExportFormatTest {

    @Test
    fun agentFormatsContainMarkdown() {
        assertTrue(ChatExportFormat.isAgentFormat("Markdown"))
        assertTrue(ChatExportFormat.isAgentFormat("MARKDOWN"))
        assertTrue(ChatExportFormat.isAgentFormat("MD"))
        assertTrue(ChatExportFormat.isAgentFormat("md"))
        assertTrue(ChatExportFormat.isAgentFormat("PDF"))
        assertTrue(ChatExportFormat.isAgentFormat("Text"))
        assertTrue(ChatExportFormat.isAgentFormat("JSON"))
    }

    @Test
    fun agentFormatsRejectUnknown() {
        assertFalse(ChatExportFormat.isAgentFormat(""))
        assertFalse(ChatExportFormat.isAgentFormat("DOCX"))
        assertFalse(ChatExportFormat.isAgentFormat("HTML"))
        assertFalse(ChatExportFormat.isAgentFormat("CSV"))
    }

    @Test
    fun extensionMarkdownIsMd() {
        assertEquals("md", ChatExportFormat.extension("Markdown"))
        assertEquals("md", ChatExportFormat.extension("MARKDOWN"))
        assertEquals("md", ChatExportFormat.extension("MD"))
        assertEquals("md", ChatExportFormat.extension("md"))
    }

    @Test
    fun extensionTextStaysTxt() {
        // "Text" is a Markdown body in a .txt file — the
        // Command tab writes it exactly this way, unchanged.
        assertEquals("txt", ChatExportFormat.extension("Text"))
        assertEquals("txt", ChatExportFormat.extension("TEXT"))
    }

    @Test
    fun extensionPdfAndJson() {
        assertEquals("pdf", ChatExportFormat.extension("PDF"))
        assertEquals("json", ChatExportFormat.extension("JSON"))
    }

    @Test
    fun extensionUnknownFallsBackToTxt() {
        assertEquals("txt", ChatExportFormat.extension(""))
        assertEquals("txt", ChatExportFormat.extension("DOCX"))
    }
}
