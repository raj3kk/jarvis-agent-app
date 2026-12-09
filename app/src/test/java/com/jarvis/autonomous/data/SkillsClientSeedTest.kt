package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.18-PRO (vc 100) — P0 seed tier rule + relevance
 * pre-filter cap (pure JVM). The seed installs tier-allowed
 * skills on first sync; Free must never burn slots on Pro
 * skills, and a blank/unknown tier fails closed to free-only.
 * The prompt pre-filter caps the planner context at 5 skills
 * per turn so pre-installing 50+ skills cannot bloat the
 * 21.8 s chain.
 */
class SkillsClientSeedTest {

    private fun catalog(id: String, tier: String) = SkillsClient.CatalogSkill(
        id = id,
        name = id,
        description = "",
        category = "test",
        tier = tier,
        installed = false
    )

    @Test
    fun freeSeedsFreeOnly() {
        val skills = listOf(
            catalog("cat-a", "free"),
            catalog("cat-b", "pro"),
            catalog("cat-c", "free")
        )
        val seeded = SkillsClient.eligibleForTier("free", skills)
        assertEquals(listOf("cat-a", "cat-c"), seeded.map { it.id })
    }

    @Test
    fun proAndBusinessSeedEverything() {
        val skills = listOf(catalog("cat-a", "free"), catalog("cat-b", "pro"))
        assertEquals(2, SkillsClient.eligibleForTier("pro", skills).size)
        assertEquals(2, SkillsClient.eligibleForTier("business", skills).size)
        assertEquals(2, SkillsClient.eligibleForTier(" Pro ", skills).size)
    }

    @Test
    fun blankOrUnknownTierFailsClosedToFreeOnly() {
        val skills = listOf(catalog("cat-a", "free"), catalog("cat-b", "pro"))
        assertEquals(listOf("cat-a"), SkillsClient.eligibleForTier("", skills).map { it.id })
        assertEquals(listOf("cat-a"), SkillsClient.eligibleForTier("unknown-tier", skills).map { it.id })
    }

    @Test
    fun promptContextCapIsFive() {
        // The pre-filter: buildPromptContext takes the top 5
        // ranked skills (the constant is the choke point for
        // both prompt forms). The char cap alone is not a
        // skill count.
        assertEquals(5, SkillsClient.PROMPT_CONTEXT_MAX_SKILLS)
        assertTrue(SkillsClient.PROMPT_CONTEXT_MAX_SKILLS > 0)
    }
}
