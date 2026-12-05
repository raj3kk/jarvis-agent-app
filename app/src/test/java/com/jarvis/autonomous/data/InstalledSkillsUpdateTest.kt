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
 * 1.31.0 (S6) — unit tests for the skill-update record: a sync
 * that sees a newer catalog version flags the update and KEEPS
 * the old manifest (never auto-updates); an install (persistOne)
 * replaces the manifest and clears the flag.
 *
 * Robolectric (SharedPreferences path, Store not loaded) — runs
 * in CI (./gradlew testDebugUnitTest), not in the plain-JVM
 * harness. The pure version compare itself is covered by
 * SkillVersionCompareTest, which does run in the harness.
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
    fun persistWithUpdateKeepsOldManifestAndFlagsUpdate() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill("1.0.0", "Old playbook v1."))
        // Sync sees v1.1.0 in the catalog: flag it, keep v1.0.0.
        InstalledSkills.persist(
            context,
            listOf(emailSkill("1.1.0", "New playbook v2.")),
            12345L,
            updates = mapOf("cat-email-management" to "1.1.0")
        )
        val snap = InstalledSkills.snapshot()
        assertEquals(1, snap.size)
        assertEquals("1.0.0", snap[0].version)
        assertEquals("Old playbook v1.", snap[0].instructions)
        assertTrue(snap[0].updateAvailable)
        assertEquals("1.1.0", snap[0].latestVersion)
        assertTrue(InstalledSkills.isUpdateAvailable("cat-email-management"))
        assertEquals("1.1.0", InstalledSkills.latestVersionFor("cat-email-management"))
        assertEquals(12345L, InstalledSkills.syncedAtMs())
    }

    @Test
    fun persistWithoutUpdateStoresNewManifestAndClearsFlag() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill("1.0.0", "Old playbook v1."))
        InstalledSkills.persist(
            context,
            listOf(emailSkill("1.1.0", "New playbook v2.")),
            12346L,
            updates = mapOf("cat-email-management" to "1.1.0")
        )
        assertTrue(InstalledSkills.isUpdateAvailable("cat-email-management"))
        // Next sync: same version, no update pending — the catalog
        // manifest is stored and the flag clears.
        InstalledSkills.persist(
            context,
            listOf(emailSkill("1.1.0", "New playbook v2.")),
            12347L
        )
        val snap = InstalledSkills.snapshot()
        assertEquals("1.1.0", snap[0].version)
        assertEquals("New playbook v2.", snap[0].instructions)
        assertFalse(snap[0].updateAvailable)
        assertEquals("", snap[0].latestVersion)
        assertFalse(InstalledSkills.isUpdateAvailable("cat-email-management"))
    }

    @Test
    fun persistOneClearsPendingUpdateFlag() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill("1.0.0", "Old playbook v1."))
        InstalledSkills.persist(
            context,
            listOf(emailSkill("1.1.0", "New playbook v2.")),
            12345L,
            updates = mapOf("cat-email-management" to "1.1.0")
        )
        assertTrue(InstalledSkills.isUpdateAvailable("cat-email-management"))
        // The user tapped Update and the hub returned v1.1.0.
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
}
