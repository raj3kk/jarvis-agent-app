package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    // ---- Samajhdar P7 pacing; zero-install 1.72.0 free seed ----

    @Test
    fun seedPlanPacesProSeedToTwentyPerRun() {
        val skills = (1..61).map { catalog("cat-$it", if (it <= 24) "free" else "pro") }
        val plan = SkillsClient.seedPlan("pro", skills, emptySet(), emptySet())
        assertEquals(SkillsClient.SEED_MAX_INSTALLS_PER_RUN, plan.toInstall.size)
        assertEquals(20, plan.toInstall.size)
        assertEquals(41, plan.remaining)
        assertFalse(plan.skippedFreeTierGuard)
    }

    @Test
    fun seedPlanSkipsInstalledAndBlocked() {
        val skills = listOf(catalog("cat-a", "free"), catalog("cat-b", "pro"), catalog("cat-c", "pro"))
        val plan = SkillsClient.seedPlan(
            "pro", skills,
            installedIds = setOf("cat-a"),
            blockedIds = setOf("cat-b")
        )
        assertEquals(listOf("cat-c"), plan.toInstall.map { it.id })
        assertEquals(0, plan.remaining)
    }

    @Test
    fun seedPlanFreeTierSeedsAllFreeSkillsPaced() {
        // Zero-install 1.72.0: free cap raised server-side, the
        // samajhdar free-slot interim guard is gone — free (and
        // blank/unknown, fail-closed to free-only) seeds its 24
        // free skills paced 20/run, never the pro row.
        val skills = (1..24).map { catalog("cat-free-$it", "free") } +
            catalog("cat-pro-1", "pro")
        for (tier in listOf("free", "", "unknown-tier")) {
            val plan = SkillsClient.seedPlan(tier, skills, emptySet(), emptySet())
            assertFalse("tier=$tier must seed", plan.skippedFreeTierGuard)
            assertEquals(20, plan.toInstall.size)
            assertTrue(plan.toInstall.all { it.tier == "free" })
            assertEquals(4, plan.remaining)
        }
        val used = SkillsClient.seedPlan(
            "free", skills, installedIds = setOf("cat-free-1"), blockedIds = emptySet()
        )
        assertFalse(used.skippedFreeTierGuard)
        assertEquals(20, used.toInstall.size)
        assertEquals(3, used.remaining)
    }

    @Test
    fun seedResultSyncPendingOnlyForRetryableRemainder() {
        // Paced remainder -> pending (backstop finishes it).
        assertTrue(
            SkillsClient.SeedResult(emptyList(), emptyList(), null, remaining = 41)
                .syncPending
        )
        // Transport stop with remainder -> pending.
        assertTrue(
            SkillsClient.SeedResult(
                emptyList(), emptyList(), "Hub se jawab nahi mila", remaining = 3
            ).syncPending
        )
        // Cap / forbidden / free-guard need a user/server change:
        // no pending (the 6 h sync catches them).
        assertFalse(
            SkillsClient.SeedResult(
                emptyList(), emptyList(), "cap reached (1/1)", remaining = 23
            ).syncPending
        )
        assertFalse(
            SkillsClient.SeedResult(
                emptyList(), emptyList(), "forbidden (tenant mismatch)", remaining = 5
            ).syncPending
        )
        assertFalse(
            SkillsClient.SeedResult(
                emptyList(), emptyList(), null, remaining = 24,
                skippedFreeTierGuard = true
            ).syncPending
        )
        // Nothing remaining -> never pending.
        assertFalse(
            SkillsClient.SeedResult(emptyList(), emptyList(), null, remaining = 0)
                .syncPending
        )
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
