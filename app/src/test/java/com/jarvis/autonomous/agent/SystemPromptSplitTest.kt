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
    fun `dynamic part is the methodology block alone when there are no memories and no skills`() {
        // 1.56.0 (deliberate change): the methodology rules are
        // unconditional — the verify law applies on turns with no
        // skills too — so the tail is never blank any more. The
        // old "blank when empty" assertion is replaced, not
        // deleted silently: this test IS the new contract.
        val dynamic = SystemPromptSplit.dynamicPart("", "")
        assertTrue(dynamic.contains("SKILL-FIRST"))
        assertTrue(dynamic.contains("VERIFY-BEFORE-DONE"))
        // No skills SECTION (the methodology block itself names
        // "the INSTALLED SKILLS list above", so the assertion is
        // on the section header, not the bare phrase).
        assertFalse(dynamic.contains("=== INSTALLED SKILLS"))
        assertTrue(SystemPromptSplit.dynamicPart("   ", "  ").contains("SKILL-FIRST"))
    }

    @Test
    fun `methodology block comes after the skills section`() {
        // 1.56.0 (POINTS_1560 D1): methodology prompts AFTER the
        // pre-filter in prompt assembly — the SKILL-FIRST rule
        // reads "the INSTALLED SKILLS list above" and must mean
        // the list on THIS turn.
        val dynamic = SystemPromptSplit.dynamicPart("likes chai", "cat-weather: steps…")
        val skillsAt = dynamic.indexOf("INSTALLED SKILLS")
        val methodAt = dynamic.indexOf("SKILL-FIRST")
        assertTrue(skillsAt >= 0 && methodAt > skillsAt)
        assertTrue(dynamic.indexOf("VERIFY-BEFORE-DONE") > skillsAt)
    }

    @Test
    fun `methodology block names the skill action and the completion rule`() {
        val dynamic = SystemPromptSplit.dynamicPart("", "")
        assertTrue(dynamic.contains("EXECUTE_SKILL"))
        assertTrue(dynamic.contains("isCompleted=true"))
        assertTrue(dynamic.contains("isCompleted=false"))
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
