package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 1.36.18-PRO (vc 100) — SkillAttribution for the two new
 * planner actions (pure JVM, no Android). LEARN_SKILL (U2) and
 * WEATHER_NEWS (P0 N1) map to their skills so the progress
 * card + prompt line name them.
 */
class SkillAttribution13618Test {

    @Test
    fun `skillForAction maps LEARN_SKILL and WEATHER_NEWS`() {
        assertEquals("cat-learn-skill", SkillAttribution.skillForAction("LEARN_SKILL")?.id)
        assertEquals("Learn Skill", SkillAttribution.skillForAction("LEARN_SKILL")?.name)
        assertEquals("cat-weather-news", SkillAttribution.skillForAction("WEATHER_NEWS")?.id)
        assertEquals("Weather News", SkillAttribution.skillForAction("WEATHER_NEWS")?.name)
    }

    @Test
    fun `actionForSkill returns the primary action`() {
        assertEquals("LEARN_SKILL", SkillAttribution.actionForSkill("cat-learn-skill"))
        assertEquals("WEATHER_NEWS", SkillAttribution.actionForSkill("cat-weather-news"))
    }

    @Test
    fun `music-media skill has no dedicated action mapping (MEDIA_CONTROL is shared)`() {
        // MEDIA_CONTROL already maps to cat-device-control — a
        // Map cannot hold two keys, so N2 runs via EXECUTE_SKILL
        // + the executor override, not via attribution.
        assertEquals("cat-device-control", SkillAttribution.skillForAction("MEDIA_CONTROL")?.id)
        assertNull(SkillAttribution.actionForSkill("cat-music-media"))
    }
}
