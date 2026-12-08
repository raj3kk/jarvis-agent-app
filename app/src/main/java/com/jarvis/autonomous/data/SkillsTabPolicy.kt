package com.jarvis.autonomous.data

/**
 * 1.36.9 — the Skills tab's sections, filter and ordering. Pure,
 * no Android, no network, never throws — the JVM unit-test seam for
 * the tab rebuild (user order 2026-12-08 ~10:32 IST: Installed in
 * one section, Not-installed in another, filter, most useful on top,
 * full skill detail).
 *
 * Ordering rule ("most useful on top"), defined from evidence: the
 * Installed section comes FIRST — installed means the user already
 * chose the skill, so by definition it is the most useful to him.
 * Within Installed: enabled first, then name A–Z. Within
 * Not-installed: name A–Z. NO invented usage scores — no per-skill
 * use-count exists for catalog skills, so none is faked; the
 * planner's keyword ranking is a different path and does not apply
 * to the tab.
 *
 * The filter is AND across its three parts: the search query matches
 * name / description / category / trigger (case-insensitive
 * substring), the category must match exactly when set, the tier
 * must match exactly when set. Blank filter = everything.
 */
object SkillsTabPolicy {

    data class Filter(
        val query: String = "",
        val category: String = "",
        val tier: String = ""
    )

    /** Installed skills, in display order (enabled first, then name). */
    fun installedSection(
        skills: List<SkillsClient.CatalogSkill>,
        disabledIds: Set<String> = emptySet()
    ): List<SkillsClient.CatalogSkill> =
        skills.filter { it.installed }
            .sortedWith(
                compareBy<SkillsClient.CatalogSkill> { it.id in disabledIds }
                    .thenBy { it.name.lowercase() }
            )

    /** Not-installed skills, in display order (name A–Z). */
    fun notInstalledSection(
        skills: List<SkillsClient.CatalogSkill>
    ): List<SkillsClient.CatalogSkill> =
        skills.filter { !it.installed }
            .sortedBy { it.name.lowercase() }

    /** Distinct categories present in the loaded catalog, A–Z. */
    fun categories(skills: List<SkillsClient.CatalogSkill>): List<String> =
        skills.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()

    /** The filter applied to one list (a section). Blank filter = the list as-is. */
    fun applyFilter(
        skills: List<SkillsClient.CatalogSkill>,
        filter: Filter
    ): List<SkillsClient.CatalogSkill> {
        val q = filter.query.trim().lowercase()
        val cat = filter.category.trim()
        val tier = filter.tier.trim().lowercase()
        if (q.isEmpty() && cat.isEmpty() && tier.isEmpty()) return skills
        return skills.filter { skill ->
            val queryOk = q.isEmpty() || listOf(
                skill.name, skill.description, skill.category, skill.trigger
            ).any { it.lowercase().contains(q) }
            val categoryOk = cat.isEmpty() || skill.category == cat
            val tierOk = tier.isEmpty() || skill.tier.lowercase() == tier
            queryOk && categoryOk && tierOk
        }
    }

    /** True when any part of the filter is set (the tab shows a "clear" action). */
    fun isActive(filter: Filter): Boolean =
        filter.query.isNotBlank() || filter.category.isNotBlank() || filter.tier.isNotBlank()
}
