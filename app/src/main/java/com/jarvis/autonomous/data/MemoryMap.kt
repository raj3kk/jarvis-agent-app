package com.jarvis.autonomous.data

import org.json.JSONArray

/** 2.3.6 L4 MemoryMap: yaad ka naksha (registry, data nahi).
 * Koi migration nahi, kuch delete nahi, install-OVER safe. */
object MemoryMap {
    enum class Layer { SECTION, USER_FACT, TRAINED_PATTERN, KAAM_KAGAZ }
    enum class Source { USER_BOLA, JARVIS_NIKALA, TRAINED_DOC, PURANI_YAAD }

    data class Entry(
        val layer: Layer,
        val section: String,
        val malik: String,
        val viewDelete: String,
        val personalAllowed: Boolean,
        val hubSync: Boolean,
    )

    data class FactRecord(
        val text: String,
        val source: Source,
        val atMs: Long,
        val sectionId: String = "",
    ) {
        fun encode(): String =
            listOf(source.name, atMs.toString(), sectionId, text)
                .joinToString("\u0001")
        companion object {
            fun decode(raw: String): FactRecord? {
                val parts = raw.split("\u0001", limit = 4)
                if (parts.size < 4) return null
                return FactRecord(
                    text = parts[3],
                    source = runCatching { Source.valueOf(parts[0]) }
                        .getOrDefault(Source.PURANI_YAAD),
                    atMs = parts[1].toLongOrNull() ?: 0L,
                    sectionId = parts[2],
                )
            }
            /** Purana fact: source/samajh record nahi — jhoothi
             * tareekh kabhi nahi. */
            fun purana(text: String) = FactRecord(text, Source.PURANI_YAAD, 0L)
        }
    }

    fun citationLine(fact: FactRecord): String = when {
        fact.source == Source.USER_BOLA && fact.atMs > 0 ->
            "Aapne kaha tha: ${fact.text}"
        fact.source == Source.PURANI_YAAD ->
            "${fact.text} (purani yaad, samay record nahi)"
        else -> fact.text
    }

    val REGISTRY: List<Entry> = listOf(
        Entry(Layer.SECTION, JarvisStore.SEC_CHAT, "ChatSections",
            "Chat screen / section delete", true, false),
        Entry(Layer.SECTION, JarvisStore.SEC_CHAT_SECTIONS, "ChatSections",
            "Section picker", true, false),
        Entry(Layer.SECTION, JarvisStore.SEC_CHAT_ARCHIVE, "ChatSections",
            "Archive", true, false),
        Entry(Layer.SECTION, JarvisStore.SEC_CONTEXT_KEEPER, "ContextKeeper2040",
            "Memory screen", true, false),
        Entry(Layer.USER_FACT, JarvisStore.SEC_FRIEND_MEMORIES, "MemoryIndex",
            "MemoryUiScreen edit/delete", true, false),
        Entry(Layer.USER_FACT, JarvisStore.SEC_MEMORY_INDEX, "MemoryIndex",
            "MemoryUiScreen", true, false),
        Entry(Layer.USER_FACT, JarvisStore.SEC_MEMORY_FACTS_V2, "MemoryMap",
            "MemoryUiScreen fact delete + sab-bhool-jao", true, false),
        Entry(Layer.USER_FACT, JarvisStore.SEC_FIELDS, "FieldStore",
            "TrainedJarvisScreen", true, false),
        Entry(Layer.TRAINED_PATTERN, JarvisStore.SEC_LEARNED_PATTERNS,
            "TrainedIngestion", "TrainedJarvisScreen", false, true),
        Entry(Layer.TRAINED_PATTERN, JarvisStore.SEC_INSTRUCTIONS,
            "TrainedIngestion", "TrainedJarvisScreen", false, true),
        Entry(Layer.TRAINED_PATTERN, JarvisStore.SEC_DOCS_INDEX,
            "DocumentMemory", "TrainedJarvisScreen docs delete", false, true),
        Entry(Layer.KAAM_KAGAZ, JarvisStore.SEC_TASK_JOURNAL, "TaskJournal",
            "7-din prune", false, false),
        Entry(Layer.KAAM_KAGAZ, JarvisStore.SEC_SKILL_RUNS, "SkillRunRecord",
            "7-din prune", false, false),
        Entry(Layer.KAAM_KAGAZ, JarvisStore.SEC_AGENT_PLAN, "AgentPlanStore",
            "Plan screen", false, false),
    )

    /** Map se bahar section wajah ke saath (test fail karega agar
     * naya section bina entry/wajah ke aaya). */
    val BAHAR_WAJAH: Map<String, String> = mapOf(
        JarvisStore.SEC_VOICE_ROUTINES to "routine config, yaad nahi",
        JarvisStore.SEC_LEARNED_ROUTINES to "routine config",
        JarvisStore.SEC_SKILL_MANIFESTS to "skill config",
        JarvisStore.SEC_DIAGNOSTICS_CURSOR to "diagnostic cursor",
        JarvisStore.SEC_EVENT_LOG_INDEX to "event index",
        JarvisStore.SEC_WHITEBOARD to "whiteboard haalat",
        JarvisStore.SEC_PROJECTS_REGISTRY to "project registry",
        JarvisStore.SEC_LOOP_TASK to "chalta kaam pointer",
        JarvisStore.SEC_SKILL_LIFECYCLE to "skill lifecycle",
        JarvisStore.SEC_RUN_INBOX to "run inbox",
        JarvisStore.SEC_INSTALLED_SKILLS to "skill config",
        JarvisStore.SEC_BROWSER_TABS to "browser haalat",
        JarvisStore.SEC_BROWSER_HISTORY to "browser history",
        JarvisStore.SEC_BROWSER_TASKS to "browser kaam",
        JarvisStore.SEC_PENDING_BROWSER_NEED to "browser pending",
        JarvisStore.SEC_LOOP_RELAUNCH to "relaunch pointer",
        JarvisStore.SEC_SKILL_EMBEDDINGS to "skill vector",
        JarvisStore.SEC_BROWSER_SCREEN_MAP to "screen map",
        JarvisStore.SEC_APP_SCREEN_MAP to "screen map",
        JarvisStore.SEC_OUTBOX to "outbox",
        JarvisStore.SEC_PHONE_CONTROL to "phone control haalat",
        JarvisStore.SEC_BROWSER_FLOW_SKILLS to "browser skill",
        JarvisStore.SEC_RESUME_CARD_NOTICE to "notice haalat",
        JarvisStore.SEC_WEBSITE_PLAN to "website plan",
        JarvisStore.SEC_INTENT_SLOTS to "intent slot",
        JarvisStore.SEC_PURGE_2040 to "purge nishan",
        JarvisStore.SEC_UPKEEP_236 to "upkeep samay",
    )

    fun coveredSections(): Set<String> =
        REGISTRY.map { it.section }.toSet() + BAHAR_WAJAH.keys

    // ---- 2.3.7 L4: FactRecord asal store + citation caller ----
    // SEC_MEMORY_FACTS_V2 me encoded FactRecord ki list. Personal
    // fact sirf USER_BOLA source se; Jarvis-nikala kaam-kagaz alag
    // source se, citation me sach dikhe. Hub sync kabhi nahi
    // (REGISTRY entry hubSync=false).

    const val MAX_FACTS = 100

    fun loadFacts(): List<FactRecord> {
        val arr = JarvisStore.getSection(JarvisStore.SEC_MEMORY_FACTS_V2)
            as? JSONArray ?: return emptyList()
        return (0 until arr.length())
            .mapNotNull { FactRecord.decode(arr.optString(it)) }
    }

    private fun saveFacts(facts: List<FactRecord>): Boolean =
        JarvisStore.setSection(
            JarvisStore.SEC_MEMORY_FACTS_V2,
            JSONArray(facts.takeLast(MAX_FACTS).map { it.encode() }))

    /** Fact record karo — wahi text+source dobara nahi, cap 100.
     * Phone/email/link/token sanitize hoke jaye (yaad me secret
     * kabhi nahi). */
    fun recordFact(fact: FactRecord): Boolean {
        val clean = fact.copy(
            text = AutomationStore.sanitizeRunDetail(fact.text.trim()))
        if (clean.text.isBlank()) return false
        val existing = loadFacts()
        if (existing.any {
                it.source == clean.source &&
                    it.text.equals(clean.text, ignoreCase = true)
            }) return false
        return saveFacts(existing + clean)
    }

    /** Kaam atka — provenance ke saath yaad (JARVIS_NIKALA, user
     * ka bola kabhi daava nahi). Citation line wapas. */
    fun recordBlockedKaam(
        goal: String, reason: String, sectionId: String = "",
        nowMs: Long = System.currentTimeMillis(),
    ): String {
        val fact = FactRecord(
            text = "Kaam atka: ${goal.take(80)} — ${reason.take(120)}",
            source = Source.JARVIS_NIKALA, atMs = nowMs,
            sectionId = sectionId)
        recordFact(fact)
        return citationLine(fact)
    }

    /** Section ke facts citation ke saath (Memory screen hook). */
    fun citationLines(sectionId: String = ""): List<String> =
        loadFacts()
            .filter { sectionId.isBlank() || it.sectionId == sectionId }
            .map { citationLine(it) }

    /** ContextKeeper ke purane plain facts: source/samajh record
     * nahi tha — provenance sach "purani yaad", jhoothi tareekh
     * kabhi nahi. */
    fun provenanceLines(keeperFacts: List<String>): List<String> =
        keeperFacts.filter { it.isNotBlank() }
            .map { citationLine(FactRecord.purana(it.trim())) }

    /** M4 pure: target fact bina list (ek hi occurrence —
     * wahi text/source/samay/section wala). */
    fun binaFact(
        facts: List<FactRecord>, target: FactRecord,
    ): List<FactRecord> {
        val idx = facts.indexOf(target)
        if (idx < 0) return facts
        return facts.toMutableList().also { it.removeAt(idx) }
    }

    /** M4: ek fact asal me hatao (Memory screen button).
     * True = hata, false = mila hi nahi/save fail. */
    fun deleteFact(target: FactRecord): Boolean {
        val existing = loadFacts()
        val kept = binaFact(existing, target)
        if (kept.size == existing.size) return false
        return saveFacts(kept)
    }

    /** M4: saare fact hatao ("Sab bhool jao" me summary ke
     * saath ye bhi). Hataaye gaye fact ki ginati. */
    fun clearAllFacts(): Int {
        val n = loadFacts().size
        if (n == 0) return 0
        return if (saveFacts(emptyList())) n else 0
    }

    /** Corrupt encoded fact hatao (upkeep caller). Ginati wapas. */
    fun compactFacts(): Int {
        val arr = JarvisStore.getSection(JarvisStore.SEC_MEMORY_FACTS_V2)
            as? JSONArray ?: return 0
        val decoded = loadFacts()
        val dropped = arr.length() - decoded.size
        if (dropped > 0) saveFacts(decoded)
        return dropped.coerceAtLeast(0)
    }
}
