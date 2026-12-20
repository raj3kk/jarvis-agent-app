package com.jarvis.autonomous.agent

/** 2.3.6 L4 deferred select: index sab ka, detail sirf chuni
 * category ka. Ambiguous = poora detail (fallback sach). */
object ToolSelectPolicy {
    val CORE = setOf("NOTIFY", "SCHEDULE_LIST", "HAND_TO_USER")

    private val KEYWORDS: Map<String, List<String>> = mapOf(
        "mail" to listOf("mail", "email", "gmail", "inbox"),
        "file" to listOf("file", "document", "pdf", "folder", "download"),
        "schedule" to listOf("schedule", "reminder", "alarm", "calendar", "yaad dilao"),
        "browser" to listOf("browser", "website", "site", "form", "login"),
        "build" to listOf("code", "app banao", "website banao", "github", "deploy"),
        "shell" to listOf("shell", "command", "terminal"),
    )

    /** Category chuno; match na ho to null = poora detail. */
    fun selectCategory(goal: String): String? {
        val g = goal.lowercase()
        val hits = KEYWORDS.filter { (_, words) -> words.any { it in g } }
        return if (hits.size == 1) hits.keys.first() else null
    }

    fun detailTools(goal: String, all: List<ToolRegistry.ToolEntry>):
        List<ToolRegistry.ToolEntry> {
        val cat = selectCategory(goal) ?: return all
        return all.filter { it.category == cat || it.name in CORE }
    }

    fun describeDetail(entry: ToolRegistry.ToolEntry): String {
        val args = if (entry.argSpecs.isNotEmpty()) {
            entry.argSpecs.joinToString(", ") {
                it.name + ":" + it.type + (if (it.required) "*" else "") +
                    if (it.formatHint.isNotBlank()) " (${it.formatHint})" else ""
            }
        } else entry.args.joinToString(", ")
        return "${entry.name} [${entry.gate}] (${entry.category}) args: $args — ${entry.description}"
    }

    fun describeIndex(entry: ToolRegistry.ToolEntry): String =
        "${entry.name} [${entry.gate}] ${entry.description}"
}
