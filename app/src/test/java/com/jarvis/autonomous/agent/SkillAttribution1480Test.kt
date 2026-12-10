package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 1.48.0-PRO (vc 113) — SkillAttribution for the three new
 * planner actions (pure JVM, no Android). EXPENSE_TRACKER,
 * ANALYSE_DATA and CONTACTS map to their skills so the progress
 * card + prompt line name them.
 */
class SkillAttribution1480Test {

    @Test
    fun `skillForAction maps the three new actions`() {
        assertEquals("cat-expense-tracker", SkillAttribution.skillForAction("EXPENSE_TRACKER")?.id)
        assertEquals("Expense Tracker", SkillAttribution.skillForAction("EXPENSE_TRACKER")?.name)
        assertEquals("cat-data-analysis", SkillAttribution.skillForAction("ANALYSE_DATA")?.id)
        assertEquals("Data Analysis", SkillAttribution.skillForAction("ANALYSE_DATA")?.name)
        assertEquals("cat-contacts-relationships", SkillAttribution.skillForAction("CONTACTS")?.id)
        assertEquals("Contacts", SkillAttribution.skillForAction("CONTACTS")?.name)
    }

    @Test
    fun `actionForSkill returns the primary action`() {
        assertEquals("EXPENSE_TRACKER", SkillAttribution.actionForSkill("cat-expense-tracker"))
        assertEquals("ANALYSE_DATA", SkillAttribution.actionForSkill("cat-data-analysis"))
        assertEquals("CONTACTS", SkillAttribution.actionForSkill("cat-contacts-relationships"))
    }

    @Test
    fun `unknown actions still map to null`() {
        assertNull(SkillAttribution.skillForAction("NO_SUCH_ACTION"))
        assertNull(SkillAttribution.actionForSkill("cat-no-such-skill"))
    }
}
