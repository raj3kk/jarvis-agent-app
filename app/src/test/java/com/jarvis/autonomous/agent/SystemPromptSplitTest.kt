package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.43.0 (F-4) — SystemPromptSplit tests: the static/dynamic split
 * composition rules (the static template itself lives in LlmClient).
 */
class SystemPromptSplitTest {

    @Test
    fun `dynamic part carries memories`() {
        val dynamic = SystemPromptSplit.dynamicPart("likes chai", "")
        assertTrue(dynamic.contains("likes chai"))
        assertTrue(dynamic.contains("Long-Term Memory Notes"))
    }

    @Test
    fun `dynamic part carries the skills section when skills are present`() {
        val dynamic = SystemPromptSplit.dynamicPart("", "cat-weather: steps…")
        assertTrue(dynamic.contains("INSTALLED SKILLS"))
        assertTrue(dynamic.contains("cat-weather"))
    }

    @Test
    fun `dynamic part is blank when there are no memories and no skills`() {
        assertTrue(SystemPromptSplit.dynamicPart("", "").isBlank())
        assertTrue(SystemPromptSplit.dynamicPart("   ", "  ").isBlank())
    }

    @Test
    fun `combine appends the dynamic tail after the static prefix`() {
        val combined = SystemPromptSplit.combine("STATIC", "DYNAMIC")
        assertTrue(combined.startsWith("STATIC"))
        assertTrue(combined.endsWith("DYNAMIC"))
        assertTrue(combined.indexOf("STATIC") < combined.indexOf("DYNAMIC"))
    }

    @Test
    fun `combine leaves a static part untouched when the tail is blank`() {
        assertEquals("STATIC", SystemPromptSplit.combine("STATIC", ""))
        assertEquals("STATIC", SystemPromptSplit.combine("STATIC", "   "))
    }

    @Test
    fun `static cache key changes when any component changes`() {
        val base = SystemPromptSplit.staticCacheKey("persona", "hinglish", "bhai")
        assertNotEquals(base, SystemPromptSplit.staticCacheKey("other", "hinglish", "bhai"))
        assertNotEquals(base, SystemPromptSplit.staticCacheKey("persona", "english", "bhai"))
        assertNotEquals(base, SystemPromptSplit.staticCacheKey("persona", "hinglish", "raj"))
        assertEquals(base, SystemPromptSplit.staticCacheKey("persona", "hinglish", "bhai"))
    }

    @Test
    fun `dynamic part keeps memories before skills`() {
        val dynamic = SystemPromptSplit.dynamicPart("likes chai", "cat-weather: steps…")
        assertTrue(dynamic.indexOf("likes chai") < dynamic.indexOf("INSTALLED SKILLS"))
    }

    @Test
    fun `combine never loses static content when the tail is long`() {
        val static = "RULES-AND-ACTIONS"
        val combined = SystemPromptSplit.combine(static, "m1\nm2\nskills…")
        assertTrue(combined.contains(static))
        assertTrue(combined.contains("skills…"))
        assertFalse(combined.contains("Long-Term Memory Notes: []"))
    }
}
