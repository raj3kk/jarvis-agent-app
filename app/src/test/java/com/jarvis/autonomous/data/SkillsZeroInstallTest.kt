package com.jarvis.autonomous.data

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Zero-install A10: free-24/pro-61 seed sets, pacing, typed 429,
 * bulk parse + 404 fallback signal, blocklist one-time clear,
 * backstop rule, single-flight coalescing, merge downgrade/
 * re-upgrade, status honesty, prerequisite badges, and the
 * 61-installed planner prompt cap (top-5 / 2000 chars).
 */
class SkillsZeroInstallTest {

    private fun catalog(id: String, tier: String, version: String = "1.0.0") =
        SkillsClient.CatalogSkill(
            id = id, name = id, description = "desc $id", category = "test",
            tier = tier, installed = false, version = version,
            trigger = "trigger $id", instructions = "playbook $id ".repeat(20)
        )

    private val fullCatalog =
        (1..24).map { catalog("cat-free-$it", "free") } +
            (1..37).map { catalog("cat-pro-$it", "pro") }

    @Test
    fun freeSeedsAll24ProSeedsAll61() {
        assertEquals(61, fullCatalog.size)
        assertEquals(24, SkillsClient.eligibleForTier("free", fullCatalog).size)
        assertEquals(61, SkillsClient.eligibleForTier("pro", fullCatalog).size)
        assertEquals(61, SkillsClient.eligibleForTier("business", fullCatalog).size)
        assertEquals(24, SkillsClient.eligibleForTier("", fullCatalog).size)
    }

    @Test
    fun seedPacingCapsAt20PerRun() {
        val missing = (1..61).map { "cat-$it" }
        val (toTry, later) = SkillsClient.planSeed(missing)
        assertEquals(20, toTry.size)
        assertEquals(41, later.size)
        assertEquals(41, SkillsClient.seedRemaining(missing, toTry, emptyList()))
        assertEquals(0, SkillsClient.seedRemaining(missing, missing, emptyList()))
    }

    @Test
    fun rateLimitedIsTypedRetryableOutcome() {
        val outcome = SkillsClient.parseInstallJson(
            JSONObject().put("ok", false).put("error", "rate_limited")
        )
        assertTrue(outcome is SkillsClient.InstallOutcome.RateLimited)
        val bulk = SkillsClient.parseInstallAllJson(
            JSONObject().put("ok", false).put("error", "rate_limited"), 429
        )
        assertTrue(bulk is SkillsClient.BulkOutcome.RateLimited)
    }

    @Test
    fun bulkParseOkAnd404Fallback() {
        val ok = SkillsClient.parseInstallAllJson(
            JSONObject().put("ok", true)
                .put("installed_ids", org.json.JSONArray(listOf("cat-a", "cat-b"))),
            200
        )
        assertEquals(listOf("cat-a", "cat-b"), (ok as SkillsClient.BulkOutcome.Ok).installedIds)
        // Older hub without the route: 404 -> one-by-one fallback.
        assertTrue(
            SkillsClient.parseInstallAllJson(JSONObject(), 404)
                is SkillsClient.BulkOutcome.Unavailable
        )
        assertTrue(
            SkillsClient.parseInstallAllJson(
                JSONObject().put("ok", false).put("error", "route_not_found"), 404
            ) is SkillsClient.BulkOutcome.Unavailable
        )
        assertEquals(
            "catalog-install-all:lic-x", SkillsClient.installAllPayloadRaw("lic-x")
        )
    }

    @Test
    fun blocklistClearedExactlyOnce() {
        val (blocked, cleared) = SkillsClient.migrateBlocklist(setOf("cat-a"), false)
        assertTrue(blocked.isEmpty())
        assertTrue(cleared)
        val (blocked2, cleared2) = SkillsClient.migrateBlocklist(setOf("cat-a"), true)
        assertEquals(setOf("cat-a"), blocked2)
        assertFalse(cleared2)
    }

    @Test
    fun backstopSyncRulePendingOrSixHours() {
        val now = 100L * 60 * 60 * 1000
        assertTrue(SkillsClient.shouldSyncSkills(true, now, now))
        assertTrue(SkillsClient.shouldSyncSkills(false, 0L, now))
        assertTrue(SkillsClient.shouldSyncSkills(false, now - 7L * 60 * 60 * 1000, now))
        assertFalse(SkillsClient.shouldSyncSkills(false, now - 60 * 1000, now))
    }

    @Test
    fun singleFlightCoalescesConcurrentCallers() = runBlocking {
        val flight = SkillsClient.SingleFlight<Int>()
        var runs = 0
        val a = async { flight.run { runs++; delay(50); 42 } }
        val b = async { flight.run { runs++; delay(50); 7 } }
        assertEquals(42, a.await())
        assertEquals(42, b.await())
        assertEquals(1, runs)
    }

    @Test
    fun mergeAutoUpdateNoDowngradeAndDowngradeRestore() {
        fun stored(id: String, tier: String, version: String, enabled: Boolean = true) =
            InstalledSkills.StoredInstalledSkill(
                catalog(id, tier, version).copy(installed = true), enabled
            )
        val previous = listOf(
            stored("cat-free-1", "free", "1.0.0"),
            stored("cat-pro-1", "pro", "2.0.0", enabled = false)
        )
        // Auto-update free, pro dropped by downgrade.
        val down = InstalledSkills.mergeForSync(
            previous, listOf(catalog("cat-free-1", "free", "1.1.0"))
        )
        assertEquals(listOf("cat-free-1"), down.updatedIds)
        assertEquals("1.1.0", down.stored[0].skill.version)
        assertFalse(down.stored[0].updateAvailable)
        assertEquals(listOf("cat-pro-1"), down.droppedIds)
        assertEquals(listOf("cat-pro-1"), down.droppedDisabledIds)
        // Re-upgrade restores pro still disabled.
        val up = InstalledSkills.mergeForSync(
            down.stored,
            listOf(catalog("cat-free-1", "free", "1.1.0"), catalog("cat-pro-1", "pro", "2.0.0")),
            preservedDisabledIds = down.droppedDisabledIds.toSet()
        )
        assertEquals(2, up.stored.size)
        assertFalse(up.stored.first { it.skill.id == "cat-pro-1" }.enabled)
        // No-downgrade: older catalog never replaces newer local.
        val noDown = InstalledSkills.mergeForSync(
            up.stored, listOf(catalog("cat-pro-1", "pro", "1.0.0"))
        )
        assertEquals("2.0.0", noDown.stored[0].skill.version)
        assertTrue(noDown.updatedIds.isEmpty())
    }

    @Test
    fun statusLineNeverClaimsAllReadyEarly() {
        assertTrue(SkillsTabPolicy.statusLine(24, 24, 0).contains("24/24 taiyaar"))
        val partial = SkillsTabPolicy.statusLine(20, 61, 41)
        assertTrue(partial.contains("20/61"))
        assertTrue(partial.contains("taiyaar ho rahi hain"))
        assertFalse(partial.contains("Sab skills"))
    }

    @Test
    fun prerequisiteBadges() {
        assertEquals(
            SkillsTabPolicy.Prerequisite.GOOGLE,
            SkillsTabPolicy.prerequisiteFor(catalog("cat-email-management", "free"))
        )
        assertEquals(
            SkillsTabPolicy.Prerequisite.SHIZUKU,
            SkillsTabPolicy.prerequisiteFor(
                catalog("cat-x", "pro").copy(allowedTools = listOf("shizuku-shell"))
            )
        )
        assertEquals(
            SkillsTabPolicy.Prerequisite.ACCESSIBILITY,
            SkillsTabPolicy.prerequisiteFor(catalog("cat-phone-control", "pro"))
        )
        assertEquals(
            SkillsTabPolicy.Prerequisite.VAULT,
            SkillsTabPolicy.prerequisiteFor(catalog("cat-vault-login", "pro"))
        )
        assertEquals(null, SkillsTabPolicy.prerequisiteFor(catalog("cat-reminders", "free")))
    }

    @Test
    fun promptAt61InstalledStaysTop5And2000Chars() {
        val installed = fullCatalog.map {
            InstalledSkill(
                id = it.id, name = it.name, trigger = it.trigger,
                description = it.description, instructions = it.instructions,
                allowedTools = listOf("tool-a", "tool-b"), gate = "none",
                steps = listOf("follow-skill-instructions"), tier = it.tier
            )
        }
        assertEquals(61, installed.size)
        val ranked = SkillsClient.rankSkillsForGoal("trigger cat-free-1", installed)
        val context = SkillsClient.buildPromptContext(
            if (ranked.isEmpty()) installed else ranked
        )
        assertTrue(context.length <= SkillsClient.PROMPT_CONTEXT_MAX_CHARS)
        assertTrue(context.lines().size <= SkillsClient.PROMPT_CONTEXT_MAX_SKILLS)
        // Blank-goal form is capped too.
        val all = SkillsClient.buildPromptContext(installed)
        assertTrue(all.length <= 2000)
        assertTrue(all.lines().size <= 5)
    }
}
