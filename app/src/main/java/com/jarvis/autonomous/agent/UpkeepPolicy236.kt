package com.jarvis.autonomous.agent

/** 2.3.6 L4 upkeep: din me ek baar, sirf kaam khatm/app khulne
 * par, network KABHI nahi (idle fetch 0). Naya periodic job nahi.
 * 2.3.7: asal runner EngineUpkeep237.runIfDue (executor kaam-khatm
 * caller); report user ko Hinglish label me, task-id kabhi nahi. */
object UpkeepPolicy236 {
    const val DIN_MS = 24L * 60L * 60L * 1000L
    val TASKS = listOf(
        "task_journal_prune", "skill_runs_prune", "trash_plan",
        "browser_stale", "cafe_ttl", "memory_index_rebuild",
        "archive_cap",
    )

    val LABELS: Map<String, String> = mapOf(
        "task_journal_prune" to "purana kaam-kagaz",
        "skill_runs_prune" to "purane skill record",
        "trash_plan" to "trash saaf hone wala",
        "browser_stale" to "purane browser kaam",
        "cafe_ttl" to "cafe purani pehchan-jankari",
        "memory_index_rebuild" to "yaad ka naksha theek",
        "archive_cap" to "purani chat archive",
    )

    fun plan(nowMs: Long, lastUpkeepMs: Long, kaamKhatmHua: Boolean): List<String> {
        if (!kaamKhatmHua) return emptyList()
        if (lastUpkeepMs > 0 && nowMs - lastUpkeepMs < DIN_MS) return emptyList()
        return TASKS
    }

    fun reportLine(ginati: Map<String, Int>): String {
        val hisse = ginati.filter { it.value > 0 }
            .map { "${LABELS[it.key] ?: it.key} ${it.value}" }
        return if (hisse.isEmpty())
            "Safai ho gayi bhai — kuch purana nahi mila. Kuch personal nahi hataya."
        else
            "Safai ho gayi bhai — ${hisse.joinToString(", ")}. Kuch personal nahi hataya."
    }
}
