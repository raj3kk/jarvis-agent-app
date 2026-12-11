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
 * Samajhdar P7 — unit tests for skills auto-update: a sync that
 * sees a newer catalog version AUTO-APPLIES the already-
 * downloaded manifest (enabled preserved, updated ids
 * reported); an older catalog version never downgrades the
 * stored manifest. (Pre-P7 this pinned the opposite S6
 * contract — flag it and wait for the Update tap.)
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
    fun persistAutoAppliesNewerManifestAndReportsUpdated() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill("1.0.0", "Old playbook v1."))
        // Sync sees v1.1.0 in the catalog: it lands immediately.
        val updated = InstalledSkills.persist(
            context,
            listOf(emailSkill("1.1.0", "New playbook v2.")),
            12345L
        )
        assertEquals(listOf("cat-email-management"), updated)
        val snap = InstalledSkills.snapshot()
        assertEquals(1, snap.size)
        assertEquals("1.1.0", snap[0].version)
        assertEquals("New playbook v2.", snap[0].instructions)
        assertFalse(snap[0].updateAvailable)
        assertEquals("", snap[0].latestVersion)
        assertFalse(InstalledSkills.isUpdateAvailable("cat-email-management"))
        assertEquals(12345L, InstalledSkills.syncedAtMs())
    }

    @Test
    fun persistAutoUpdatePreservesDisabledFlag() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill("1.0.0", "Old playbook v1."))
        InstalledSkills.setEnabled("cat-email-management", false)
        val updated = InstalledSkills.persist(
            context,
            listOf(emailSkill("1.1.0", "New playbook v2.")),
            12346L
        )
        assertEquals(listOf("cat-email-management"), updated)
        // The manifest updated; the user's disable survived it.
        assertEquals("1.1.0", InstalledSkills.snapshot()[0].version)
        assertFalse(InstalledSkills.isEnabled("cat-email-management"))
    }

    @Test
    fun persistNeverDowngradesStoredManifest() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill("2.0.0", "Newer local playbook."))
        // A stale/rolled-back catalog list must not un-fix the phone.
        val updated = InstalledSkills.persist(
            context,
            listOf(emailSkill("1.0.0", "Old playbook v1.")),
            12347L
        )
        assertTrue(updated.isEmpty())
        val snap = InstalledSkills.snapshot()
        assertEquals("2.0.0", snap[0].version)
        assertEquals("Newer local playbook.", snap[0].instructions)
    }

    @Test
    fun mergeForSyncSelectsAutoApplyNoDowngradeAndNew() {
        fun stored(version: String, enabled: Boolean) =
            InstalledSkills.StoredInstalledSkill(
                emailSkill(version, "playbook $version"), enabled
            )
        // Newer catalog -> auto-apply, enabled preserved.
        val (applied, updatedIds) = InstalledSkills.mergeForSync(
            listOf(stored("1.0.0", enabled = false)),
            listOf(emailSkill("1.1.0", "playbook 1.1.0"))
        )
        assertEquals(listOf("cat-email-management"), updatedIds)
        assertEquals("1.1.0", applied[0].skill.version)
        assertFalse(applied[0].enabled)
        // Older catalog -> keep local, nothing reported updated.
        val (kept, keptIds) = InstalledSkills.mergeForSync(
            listOf(stored("2.0.0", enabled = true)),
            listOf(emailSkill("1.0.0", "playbook 1.0.0"))
        )
        assertTrue(keptIds.isEmpty())
        assertEquals("2.0.0", kept[0].skill.version)
        // Brand-new skill -> stored enabled, not an "update".
        val (fresh, freshIds) = InstalledSkills.mergeForSync(
            emptyList(),
            listOf(emailSkill("1.0.0", "playbook 1.0.0"))
        )
        assertTrue(freshIds.isEmpty())
        assertTrue(fresh[0].enabled)
        // Absent from the catalog list -> drops out (tier downgrade).
        val (dropped, _) = InstalledSkills.mergeForSync(
            listOf(stored("1.0.0", enabled = true)),
            emptyList()
        )
        assertTrue(dropped.isEmpty())
    }

    @Test
    fun persistOneClearsLegacyPendingUpdateFlag() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill("1.0.0", "Old playbook v1."))
        // A manual install's manifest replaces + clears any flag.
        InstalledSkills.persistOne(context, emailSkill("1.1.0", "New playbook v2."))
        val snap = InstalledSkills.snapshot()
        assertEquals("1.1.0", snap[0].version)
        assertEquals("New playbook v2.", snap[0].instructions)
        assertFalse(snap[0].updateAvailable)
        assertEquals("", snap[0].latestVersion)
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
