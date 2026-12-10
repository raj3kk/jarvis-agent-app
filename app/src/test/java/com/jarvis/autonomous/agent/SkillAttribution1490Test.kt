package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 1.49.0-PRO (vc 114) — SkillAttribution for the two new
 * planner actions (pure JVM, no Android). PACKAGE_TRACKING (P3
 * N11) and PODCAST_PLAY (P3 N12) map to their skills so the
 * progress card + prompt line name them.
 */
class SkillAttribution1490Test {

    @Test
    fun `skillForAction maps PACKAGE_TRACKING and PODCAST_PLAY`() {
        assertEquals("cat-package-tracking", SkillAttribution.skillForAction("PACKAGE_TRACKING")?.id)
        assertEquals("Package Tracking", SkillAttribution.skillForAction("PACKAGE_TRACKING")?.name)
        assertEquals("cat-podcasts-audiobooks", SkillAttribution.skillForAction("PODCAST_PLAY")?.id)
        assertEquals("Podcasts & Audiobooks", SkillAttribution.skillForAction("PODCAST_PLAY")?.name)
    }

    @Test
    fun `actionForSkill returns the primary action`() {
        assertEquals("PACKAGE_TRACKING", SkillAttribution.actionForSkill("cat-package-tracking"))
        assertEquals("PODCAST_PLAY", SkillAttribution.actionForSkill("cat-podcasts-audiobooks"))
    }
}
