package com.jarvis.autonomous.data

/**
 * Skills tab sections, filter, ordering, zero-install status and
 * prerequisite badges. Pure, no Android, no network, never throws.
 *
 * Zero-install: there is no manual Install/Update/Uninstall. The
 * tab shows taiyaar (installed) skills first — enabled first, then
 * name A–Z — and a "taiyaar ho rahi hain" (pending) section for
 * in-tier skills the automatic seed has not reached yet. NO
 * invented usage scores.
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

    /** Pending (automatic seed baaki) skills, name A–Z. Status only, no tap. */
    fun pendingSection(
        skills: List<SkillsClient.CatalogSkill>
    ): List<SkillsClient.CatalogSkill> =
        skills.filter { !it.installed }
            .sortedBy { it.name.lowercase() }

    /**
     * Honest zero-install status line (ZM-15): never claims all
     * taiyaar while seeding is incomplete.
     */
    fun statusLine(installed: Int, total: Int, remaining: Int): String = when {
        total <= 0 -> "Skills automatic hain — pairing ke baad khud taiyaar ho jayengi."
        remaining > 0 || installed < total ->
            "Skills taiyaar ho rahi hain — $installed/$total taiyaar, baaki automatic aa jayengi. Kuch karna nahi hai."
        else -> "Sab skills automatic hain — $installed/$total taiyaar ✓"
    }

    /** Prerequisite kinds a skill may need before it can actually run (ZM-11). */
    enum class Prerequisite(val label: String, val where: String) {
        GOOGLE("Google connect", "AI Brain tab me Google connect karo"),
        ACCESSIBILITY("Accessibility", "Accessibility settings me Jarvis on karo"),
        SHIZUKU("Shizuku", "Phone Control tab me Shizuku setup karo"),
        VAULT("Vault login", "Vault me is site ka login save karo")
    }

    /**
     * App-side prerequisite map v1 (ZM-11): keyword match over the
     * skill's id/name/category/tools (not free-text instructions — too many false badges). Hub manifest
     * `requires` field is the follow-up; until then this keeps
     * "installed but silently broken" visible as "setup chahiye".
     */
    fun prerequisiteFor(skill: SkillsClient.CatalogSkill): Prerequisite? {
        val hay = listOf(
            skill.id, skill.name, skill.category,
            skill.allowedTools.joinToString(" ")
        ).joinToString(" ").lowercase()
        fun has(vararg words: String) = words.any { it in hay }
        return when {
            has("shizuku") -> Prerequisite.SHIZUKU
            has("accessibility", "phone-control", "phone control", "screen-control") ->
                Prerequisite.ACCESSIBILITY
            has("vault", "password", "credential") -> Prerequisite.VAULT
            has("gmail", "google", "calendar", "drive", "email-management") ->
                Prerequisite.GOOGLE
            else -> null
        }
    }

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
