package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.9 — unit tests for the Skills tab's sections, filter and
 * ordering (SkillsTabPolicy). Pure, no Android, no network.
 *
 * Ordering rule ("most useful on top"), defined from evidence:
 * the Installed section comes FIRST — installed means the user
 * already chose the skill, so by definition it is the most useful
 * to him. Within Installed: enabled first, then name A–Z. Within
 * Not-installed: name A–Z. NO invented usage scores — no per-skill
 * use-count exists for catalog skills, so none is faked.
 *
 * The filter is AND across its three parts: the search query
 * matches name / description / category / trigger
 * (case-insensitive substring), the category must match exactly
 * when set, the tier must match exactly when set.
 */
class SkillsTabPolicyTest {

    private fun skill(
        id: String,
        name: String,
        category: String = "productivity",
        tier: String = "free",
        installed: Boolean = false,
        trigger: String = "",
        description: String = ""
    ) = SkillsClient.CatalogSkill(
        id = id,
        name = name,
        description = description,
        category = category,
        tier = tier,
        installed = installed,
        trigger = trigger
    )

    private val mixed = listOf(
        skill("b", "Zebra Notes", installed = true),
        skill("a", "Alpha Mail", installed = true),
        skill("c", "Beta Docs", installed = false),
        skill("d", "Gamma Shop", category = "commerce", tier = "pro", installed = false),
        skill("e", "Delta Call", category = "communication", tier = "pro", installed = true)
    )

    @Test
    fun installedSectionKeepsOnlyInstalledSortedByName() {
        val out = SkillsTabPolicy.installedSection(mixed)
        assertEquals(listOf("Alpha Mail", "Delta Call", "Zebra Notes"), out.map { it.name })
    }

    @Test
    fun installedSectionPutsDisabledLast() {
        val out = SkillsTabPolicy.installedSection(mixed, disabledIds = setOf("a"))
        // "Alpha Mail" is disabled, so it sorts after the enabled ones.
        assertEquals(listOf("Delta Call", "Zebra Notes", "Alpha Mail"), out.map { it.name })
    }

    @Test
    fun notInstalledSectionKeepsOnlyNotInstalledSortedByName() {
        val out = SkillsTabPolicy.notInstalledSection(mixed)
        assertEquals(listOf("Beta Docs", "Gamma Shop"), out.map { it.name })
    }

    @Test
    fun blankFilterReturnsTheListAsIs() {
        val installed = SkillsTabPolicy.installedSection(mixed)
        assertEquals(installed, SkillsTabPolicy.applyFilter(installed, SkillsTabPolicy.Filter()))
        assertEquals(mixed, SkillsTabPolicy.applyFilter(mixed, SkillsTabPolicy.Filter()))
    }

    @Test
    fun queryMatchesNameCaseInsensitive() {
        val out = SkillsTabPolicy.applyFilter(mixed, SkillsTabPolicy.Filter(query = "ALPHA"))
        assertEquals(listOf("Alpha Mail"), out.map { it.name })
    }

    @Test
    fun queryMatchesDescriptionAndTrigger() {
        val withText = listOf(
            skill("x", "One", description = "Inbox triage aur draft"),
            skill("y", "Two", trigger = "email"),
            skill("z", "Three")
        )
        assertEquals(
            listOf("One"),
            SkillsTabPolicy.applyFilter(withText, SkillsTabPolicy.Filter(query = "triage")).map { it.name }
        )
        assertEquals(
            listOf("Two"),
            SkillsTabPolicy.applyFilter(withText, SkillsTabPolicy.Filter(query = "email")).map { it.name }
        )
    }

    @Test
    fun queryMatchesCategory() {
        val out = SkillsTabPolicy.applyFilter(mixed, SkillsTabPolicy.Filter(query = "commerce"))
        assertEquals(listOf("Gamma Shop"), out.map { it.name })
    }

    @Test
    fun queryWithNoMatchIsEmpty() {
        assertTrue(
            SkillsTabPolicy.applyFilter(mixed, SkillsTabPolicy.Filter(query = "zzz-no-such-skill")).isEmpty()
        )
    }

    @Test
    fun categoryFilterIsExact() {
        val out = SkillsTabPolicy.applyFilter(
            mixed, SkillsTabPolicy.Filter(category = "communication")
        )
        assertEquals(listOf("Delta Call"), out.map { it.name })
        assertTrue(
            SkillsTabPolicy.applyFilter(mixed, SkillsTabPolicy.Filter(category = "comm")).isEmpty()
        )
    }

    @Test
    fun tierFilterIsExactCaseInsensitive() {
        // applyFilter preserves input order (it filters, never
        // sorts) — "mixed" lists Gamma Shop before Delta Call.
        val out = SkillsTabPolicy.applyFilter(mixed, SkillsTabPolicy.Filter(tier = "PRO"))
        assertEquals(listOf("Gamma Shop", "Delta Call"), out.map { it.name })
        val free = SkillsTabPolicy.applyFilter(mixed, SkillsTabPolicy.Filter(tier = "free"))
        assertEquals(listOf("Zebra Notes", "Alpha Mail", "Beta Docs"), free.map { it.name })
    }

    @Test
    fun filterPartsCombineWithAnd() {
        // "a" matches several names, but only the pro one in
        // communication survives all three parts.
        val out = SkillsTabPolicy.applyFilter(
            mixed,
            SkillsTabPolicy.Filter(query = "a", category = "communication", tier = "pro")
        )
        assertEquals(listOf("Delta Call"), out.map { it.name })
        // Same query + category, wrong tier → nothing.
        assertTrue(
            SkillsTabPolicy.applyFilter(
                mixed,
                SkillsTabPolicy.Filter(query = "a", category = "communication", tier = "free")
            ).isEmpty()
        )
    }

    @Test
    fun categoriesAreDistinctAndSorted() {
        assertEquals(
            listOf("commerce", "communication", "productivity"),
            SkillsTabPolicy.categories(mixed)
        )
    }

    @Test
    fun isActiveDetectsAnyPart() {
        assertFalse(SkillsTabPolicy.isActive(SkillsTabPolicy.Filter()))
        assertFalse(SkillsTabPolicy.isActive(SkillsTabPolicy.Filter(query = "  ")))
        assertTrue(SkillsTabPolicy.isActive(SkillsTabPolicy.Filter(query = "mail")))
        assertTrue(SkillsTabPolicy.isActive(SkillsTabPolicy.Filter(category = "commerce")))
        assertTrue(SkillsTabPolicy.isActive(SkillsTabPolicy.Filter(tier = "pro")))
    }
}
