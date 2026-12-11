package com.jarvis.autonomous.agent

/**
 * 1.79.0-PRO (vc144) — per-chat-section memory isolation
 * (user order 2026-12-11 22:22 IST: "Chat section alag ho,
 * har chat section me Jarvis ka alag memory ho").
 *
 * Two layers, one clear rule:
 *  - SECTION layer: conversation context, summaries, task state
 *    (adhure-kaam, follow-up queue, resume notices). One
 *    section's old work/context never hijacks another.
 *  - GLOBAL layer: ONLY explicit user facts/preferences
 *    (name, language, "hamesha yaad rakho" details). Saving to
 *    global always shows the user a visible sanket line.
 * Legacy (pre-section) records carry a blank section id: they
 * map to the section current at migration, shown once
 * (notice-once), never leaked into every new section.
 * Pure Kotlin — JVM-testable.
 */
object SectionMemoryPolicy {

    const val GLOBAL_SAVE_LINE = "🌐 Global memory me save ho gaya — ye har chat me yaad rahega."
    const val SECTION_SAVE_LINE = "Is chat section ki memory me save ho gaya."

    /** Entry belongs to [sectionId] (blank = legacy, migration only). */
    fun entryInSection(entrySectionId: String, sectionId: String): Boolean =
        sectionId.isBlank() || entrySectionId == sectionId

    /** Task visible in [sectionId]: its own, or legacy-blank at migration. */
    fun taskInSection(taskSectionId: String, sectionId: String): Boolean =
        taskSectionId.isBlank() || sectionId.isBlank() || taskSectionId == sectionId

    /**
     * 1.81.0 (vc146 remainder): summary/memory-index partition —
     * a stamped summary is recalled ONLY inside its own section.
     * Blank stamp = legacy, migrated once to the running section
     * (MemoryIndex.stampLegacySections), never visible everywhere.
     */
    fun summaryInSection(summarySectionId: String, sectionId: String): Boolean =
        sectionId.isBlank() || summarySectionId == sectionId

    /** 1.81.0: plan stamp — a plan belongs to its birth section. */
    fun planInSection(planSectionId: String, sectionId: String): Boolean =
        planSectionId.isBlank() || sectionId.isBlank() || planSectionId == sectionId

    /** Follow-up queue key: the section itself (never one global queue). */
    fun queueKey(sectionId: String): String =
        sectionId.ifBlank { "main" }

    private val GLOBAL_MARKERS = listOf(
        "hamesha yaad", "global", "har chat", "sab chat", "mera naam",
        "meri bhasha", "meri language", "mujhe hamesha", "permanent yaad",
        "yaad rakho hamesha", "address name", "mujhe bulao", "mujhe bolo"
    )

    /**
     * Global only when the user explicitly makes it a standing
     * fact/preference. Everything else stays in its section.
     */
    fun isGlobalFact(text: String): Boolean {
        val lower = text.lowercase()
        return GLOBAL_MARKERS.any { lower.contains(it) }
    }

    fun saveLineFor(text: String): String =
        if (isGlobalFact(text)) GLOBAL_SAVE_LINE else SECTION_SAVE_LINE
}
