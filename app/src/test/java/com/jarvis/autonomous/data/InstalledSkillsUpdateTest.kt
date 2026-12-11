package com.jarvis.autonomous.data

import android.content.Context
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Zero-install: a sync that sees a newer catalog version
 * AUTO-APPLIES it (manifest replaced, enabled preserved, flag
 * cleared, no user tap); a catalog downgrade never replaces a
 * newer local manifest.
 *
 * Robolectric (SharedPreferences path, Store not loaded) — runs
 * in CI (./gradlew testDebugUnitTest), not in the plain-JVM
 * harness. The pure merge selection is also covered here via
 * InstalledSkills.mergeForSync; the version compare itself is
 * SkillVersionCompareTest.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InstalledSkillsUpdateTest {

    private lateinit var context: Context

    private fun emailSkill(version: String, instructions: String) = SkillsClient.CatalogSkill(
        id = "cat-email-management",
        name = "email-management",
        description = "Read, search, draft and send email.",
        category = "communication",
        tier = "free",
        installed = true,
        trigger = "email",
        instructions = instructions,
        allowedTools = listOf("gmail-messages", "gmail-send"),
        steps = listOf("follow-skill-instructions"),
        gate = "approval",
        version = version
    )

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication().applicationContext
        JarvisStore.resetForTests()
        InstalledSkills.resetForTests()
        context.getSharedPreferences("jarvis_installed_skills", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        InstalledSkills.resetForTests()
        JarvisStore.resetForTests()
        context.getSharedPreferences("jarvis_installed_skills", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun persistAutoAppliesNewerManifestAndClearsFlag() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill("1.0.0", "Old playbook v1."))
        InstalledSkills.setEnabled("cat-email-management", false)
        val merge = InstalledSkills.persist(
            context,
            listOf(emailSkill("1.1.0", "New playbook v2.")),
            12345L
        )
        assertEquals(listOf("cat-email-management"), merge.updatedIds)
        val snap = InstalledSkills.snapshot()
        assertEquals(1, snap.size)
        assertEquals("1.1.0", snap[0].version)
        assertEquals("New playbook v2.", snap[0].instructions)
        assertFalse(snap[0].updateAvailable)
        assertEquals("", snap[0].latestVersion)
        // Disabled survives the auto-update.
        assertFalse(InstalledSkills.isEnabled("cat-email-management"))
        assertFalse(InstalledSkills.isUpdateAvailable("cat-email-management"))
        assertEquals(12345L, InstalledSkills.syncedAtMs())
    }

    @Test
    fun persistNeverDowngradesLocalManifest() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill("2.0.0", "Newer local."))
        val merge = InstalledSkills.persist(
            context,
            listOf(emailSkill("1.1.0", "Older catalog.")),
            12346L
        )
        assertTrue(merge.updatedIds.isEmpty())
        val snap = InstalledSkills.snapshot()
        assertEquals("2.0.0", snap[0].version)
        assertEquals("Newer local.", snap[0].instructions)
    }

    @Test
    fun downgradeDropsProAndReUpgradeRestoresDisabled() {
        InstalledSkills.init(context)
        val pro = emailSkill("1.0.0", "Pro playbook.").copy(
            id = "cat-pro-thing", tier = "pro"
        )
        InstalledSkills.persist(context, listOf(emailSkill("1.0.0", "Free."), pro), 1L)
        InstalledSkills.setEnabled("cat-pro-thing", false)
        // Downgrade: catalog now free-only.
        val down = InstalledSkills.persist(
            context, listOf(emailSkill("1.0.0", "Free.")), 2L
        )
        assertEquals(listOf("cat-pro-thing"), down.droppedIds)
        assertEquals(listOf("cat-pro-thing"), down.droppedDisabledIds)
        assertEquals(1, InstalledSkills.snapshot().size)
        // Re-upgrade: pro row returns, still disabled.
        InstalledSkills.persist(context, listOf(emailSkill("1.0.0", "Free."), pro), 3L)
        assertEquals(2, InstalledSkills.snapshot().size)
        assertFalse(InstalledSkills.isEnabled("cat-pro-thing"))

    @Test
    fun mergeForSyncSelectsAutoApplyNoDowngradeAndNew() {
        fun stored(version: String, enabled: Boolean) =
            InstalledSkills.StoredInstalledSkill(
                emailSkill(version, "playbook $version"), enabled
            )
        val applied = InstalledSkills.mergeForSync(
            listOf(stored("1.0.0", enabled = false)),
            listOf(emailSkill("1.1.0", "playbook 1.1.0"))
        )
        assertEquals(listOf("cat-email-management"), applied.updatedIds)
        assertEquals("1.1.0", applied.stored[0].skill.version)
        assertFalse(applied.stored[0].enabled)
        val kept = InstalledSkills.mergeForSync(
            listOf(stored("2.0.0", enabled = true)),
            listOf(emailSkill("1.0.0", "playbook 1.0.0"))
        )
        assertTrue(kept.updatedIds.isEmpty())
        assertEquals("2.0.0", kept.stored[0].skill.version)
        val fresh = InstalledSkills.mergeForSync(
            emptyList(),
            listOf(emailSkill("1.0.0", "playbook 1.0.0"))
        )
        assertTrue(fresh.updatedIds.isEmpty())
        assertTrue(fresh.stored[0].enabled)
        val dropped = InstalledSkills.mergeForSync(
            listOf(stored("1.0.0", enabled = true)),
            emptyList()
        )
        assertTrue(dropped.stored.isEmpty())
        assertEquals(listOf("cat-email-management"), dropped.droppedIds)
    }

    @Test
    fun mergeForSyncPreservesLocalLearnedSkills() {
        // Samajhdar P5 kept at rebase: hub sync must not erase
        // or report dropped a locally learned skill.
        val learned = emailSkill("1.0.0", "Learned.").copy(
            id = "browser-flow-abc", category = "local-learned"
        )
        val result = InstalledSkills.mergeForSync(
            listOf(InstalledSkills.StoredInstalledSkill(learned, false)),
            listOf(emailSkill("1.0.0", "Free."))
        )
        assertEquals(2, result.stored.size)
        assertTrue(result.droppedIds.isEmpty())
        assertFalse(result.stored.first { it.skill.id == "browser-flow-abc" }.enabled)
    }

    @Test
    fun persistOneClearsLegacyPendingUpdateFlag() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill("1.0.0", "Old playbook v1."))
        InstalledSkills.persistOne(context, emailSkill("1.1.0", "New playbook v2."))
        val snap = InstalledSkills.snapshot()
        assertEquals("1.1.0", snap[0].version)
        assertEquals("New playbook v2.", snap[0].instructions)
        assertFalse(snap[0].updateAvailable)
        assertEquals("", snap[0].latestVersion)
    }
    }

    @Test
    fun updateFlagSurvivesJsonRoundTrip() {
        val stored = listOf(
            InstalledSkills.StoredInstalledSkill(
                emailSkill("1.0.0", "Old playbook v1."),
                true,
                updateAvailable = true,
                latestVersion = "1.1.0"
            )
        )
        val json = InstalledSkills.sectionJson(stored, 999L)
        val (parsed, syncedAtMs) = InstalledSkills.parseSectionJson(json)
        assertEquals(999L, syncedAtMs)
        assertEquals(1, parsed.size)
        assertTrue(parsed[0].updateAvailable)
        assertEquals("1.1.0", parsed[0].latestVersion)
        assertEquals("1.0.0", parsed[0].skill.version)
    }

    @Test
    fun updateAccessorsDefaultForUnknownSkill() {
        InstalledSkills.init(context)
        assertFalse(InstalledSkills.isUpdateAvailable("cat-nope"))
        assertEquals("", InstalledSkills.latestVersionFor("cat-nope"))
    }

    @Test
    fun mergeForSyncPreservesLocalLearnedSkills() {
        // Samajhdar P5: a hub sync must not erase a playbook
        // learned on this phone (hub never listed it).
        val local = SkillsClient.CatalogSkill(
            id = "browser-flow-flow99-in-orders",
            name = "Browser: orders",
            description = "local",
            category = "local-learned",
            tier = "free",
            installed = true,
            steps = listOf("BROWSER_AGENT"),
            version = "1.0.0"
        )
        val (merged, _) = InstalledSkills.mergeForSync(
            listOf(
                InstalledSkills.StoredInstalledSkill(local, enabled = false),
                InstalledSkills.StoredInstalledSkill(
                    emailSkill("1.0.0", "playbook"), enabled = true
                )
            ),
            listOf(emailSkill("1.0.0", "playbook"))
        )
        val kept = merged.firstOrNull { it.skill.id == local.id }
        assertTrue(kept != null)
        assertFalse(kept!!.enabled)
    }
}
