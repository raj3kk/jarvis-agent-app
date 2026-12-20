package com.jarvis.autonomous.data

import android.content.Context
import org.json.JSONObject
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
 * 1.30.0 (S1/S4) — unit tests for InstalledSkills: the persisted
 * installed-catalog-skills contract the planner reads.
 *
 * Runs on the JVM (JUnit4 + Robolectric, no emulator/device, no
 * network). The Store is NOT loaded in these tests, so the
 * SharedPreferences fallback path is exercised (the Store path is
 * the same JSON through JarvisStore.setSection/getSection).
 * Covers: uninitialised defaults (never crash, fail-closed:
 * 2.4.4 G5 ajnabee gate approval, isEnabled false),
 * persistOne/snapshot round-trip, snapshot gate fail-closed,
 * disable/enable, local-only remove, and the pure JSON seam.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InstalledSkillsTest {

    private lateinit var context: Context

    private fun emailSkill() = SkillsClient.CatalogSkill(
        id = "cat-email-management",
        name = "email-management",
        description = "Read, search, draft and send email.",
        category = "communication",
        tier = "free",
        installed = true,
        trigger = "email",
        instructions = "Email management playbook.",
        allowedTools = listOf("gmail-messages", "gmail-send"),
        steps = listOf("follow-skill-instructions"),
        gate = "approval",
        argsJson = """{"type":"object","properties":{"action":{"type":"string"}}}""",
        version = "1.0.0"
    )

    private fun schedulingSkill() = SkillsClient.CatalogSkill(
        id = "cat-scheduling",
        name = "scheduling",
        description = "Calendar events.",
        category = "productivity",
        tier = "free",
        installed = true,
        trigger = "schedule",
        instructions = "Scheduling playbook.",
        allowedTools = listOf("calendar-events"),
        steps = listOf("follow-skill-instructions"),
        gate = "confirm",
        version = "1.0.0"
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
    fun uninitialisedReadsAreSafeDefaults() {
        // No init() call at all: snapshot empty, ajnabee
        // gate approval (fail-closed), enabled false —
        // never a crash, kabhi fail-open nahi.
        assertTrue(InstalledSkills.snapshot().isEmpty())
        assertEquals("approval",
            SkillGate244.faisla(null, known = false))
        assertFalse(InstalledSkills.isEnabled("cat-email-management"))
        assertEquals(0L, InstalledSkills.syncedAtMs())
        assertFalse(InstalledSkills.remove("cat-email-management"))
    }

    @Test
    fun persistOneThenSnapshotRoundTrip() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill())
        val snap = InstalledSkills.snapshot()
        assertEquals(1, snap.size)
        val skill = snap[0]
        assertEquals("cat-email-management", skill.id)
        assertEquals("email-management", skill.name)
        assertEquals("email", skill.trigger)
        assertEquals("Read, search, draft and send email.", skill.description)
        assertEquals("Email management playbook.", skill.instructions)
        assertEquals(listOf("gmail-messages", "gmail-send"), skill.allowedTools)
        assertEquals("approval", skill.gate)
    }

    @Test
    fun snapshotGateStoredAurAjnabeeFailClosed() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill())
        InstalledSkills.persistOne(context, schedulingSkill())
        val gateById = InstalledSkills.snapshot()
            .associate { it.id to it.gate }
        assertEquals("approval", gateById["cat-email-management"])
        assertEquals("confirm", gateById["cat-scheduling"])
        // Ajnabee skill: snapshot me hai hi nahi, gate
        // faisla approval, enabled false (fail-closed).
        assertEquals(null, gateById["cat-nope"])
        assertEquals("approval",
            SkillGate244.faisla("none", known = false))
        assertFalse(InstalledSkills.isEnabled("cat-nope"))
        // Garbage/khaali gate wali asal skill bhi approval;
        // explicit "none" wali waisi hi (sahi skill na toote).
        InstalledSkills.persistOne(context, emailSkill()
            .copy(id = "cat-garbage", gate = "admin-only"))
        InstalledSkills.persistOne(context, emailSkill()
            .copy(id = "cat-explicit-none", gate = "none"))
        val gate2 = InstalledSkills.snapshot()
            .associate { it.id to it.gate }
        assertEquals("approval", gate2["cat-garbage"])
        assertEquals("none", gate2["cat-explicit-none"])
    }

    @Test
    fun disableEnableRoundTrip() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill())
        assertTrue(InstalledSkills.isEnabled("cat-email-management"))
        InstalledSkills.setEnabled("cat-email-management", false)
        assertFalse(InstalledSkills.isEnabled("cat-email-management"))
        // A disabled skill stays in the snapshot (the planner checks
        // isEnabled); it is stored, not hidden.
        assertEquals(1, InstalledSkills.snapshot().size)
        InstalledSkills.setEnabled("cat-email-management", true)
        assertTrue(InstalledSkills.isEnabled("cat-email-management"))
    }

    @Test
    fun removeDropsOnlyThatSkill() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill())
        InstalledSkills.persistOne(context, schedulingSkill())
        assertEquals(2, InstalledSkills.snapshot().size)
        assertTrue(InstalledSkills.remove("cat-email-management"))
        assertFalse(InstalledSkills.remove("cat-email-management"))
        val snap = InstalledSkills.snapshot()
        assertEquals(1, snap.size)
        assertEquals("cat-scheduling", snap[0].id)
    }

    @Test
    fun persistReplacesWholeListButKeepsDisabledFlag() {
        InstalledSkills.init(context)
        InstalledSkills.persistOne(context, emailSkill())
        InstalledSkills.setEnabled("cat-email-management", false)
        // A fresh sync re-lists the same skill: it stays disabled.
        InstalledSkills.persist(context, listOf(emailSkill(), schedulingSkill()), 12345L)
        assertEquals(2, InstalledSkills.snapshot().size)
        assertFalse(InstalledSkills.isEnabled("cat-email-management"))
        assertTrue(InstalledSkills.isEnabled("cat-scheduling"))
        assertEquals(12345L, InstalledSkills.syncedAtMs())
        // And a skill the hub no longer lists disappears locally.
        InstalledSkills.persist(context, listOf(schedulingSkill()), 12346L)
        assertEquals(1, InstalledSkills.snapshot().size)
        assertEquals("cat-scheduling", InstalledSkills.snapshot()[0].id)
    }

    @Test
    fun sectionJsonRoundTripIsLossless() {
        val stored = listOf(
            InstalledSkills.StoredInstalledSkill(emailSkill(), true),
            InstalledSkills.StoredInstalledSkill(schedulingSkill(), false)
        )
        val json = InstalledSkills.sectionJson(stored, 999L)
        val (parsed, syncedAtMs) = InstalledSkills.parseSectionJson(json)
        assertEquals(999L, syncedAtMs)
        assertEquals(2, parsed.size)
        assertEquals("cat-email-management", parsed[0].skill.id)
        assertEquals("approval", parsed[0].skill.gate)
        assertEquals(listOf("gmail-messages", "gmail-send"), parsed[0].skill.allowedTools)
        assertEquals(listOf("follow-skill-instructions"), parsed[0].skill.steps)
        assertTrue(parsed[0].skill.argsJson.contains("action"))
        assertTrue(parsed[0].enabled)
        assertEquals("cat-scheduling", parsed[1].skill.id)
        assertFalse(parsed[1].enabled)
    }

    @Test
    fun parseSectionJsonSkipsMalformedRows() {
        val parsed = InstalledSkills.parseSectionJson(
            JSONObject("""{"syncedAtMs":7,"skills":[{"name":"no id"},{"id":"ok","trigger":"t"}]}""")
        )
        assertEquals(7L, parsed.second)
        assertEquals(1, parsed.first.size)
        assertEquals("ok", parsed.first[0].skill.id)
        // 2.4.4: raw gate khaali rehta hai (normalizeGate
        // "none" fail-open band); snapshot faisla approval.
        assertEquals("", parsed.first[0].skill.gate)
        assertEquals("approval", SkillGate244.faisla(
            parsed.first[0].skill.gate, known = true))
        assertTrue(InstalledSkills.parseSectionJson(null).first.isEmpty())
    }
}
