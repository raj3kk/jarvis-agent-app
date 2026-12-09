package com.jarvis.autonomous.agent

/**
 * 1.43.0 (F-4) — system-prompt split (SPEED_PLAN §4 Phase 2, P-5).
 * Pure Kotlin — ZERO Android imports — so this file unit-tests on a
 * plain JVM.
 *
 * The decision prompt (~41 actions + ~11 rules) is re-sent on EVERY
 * turn today, and every token of it is paid per turn in time-to-
 * first-token. The split:
 * - STATIC part (persona + language + address name + rules +
 *   actions + output format) — memoised by [LlmClient] on the
 *   (persona, language, addressName) triple, so it is a byte-
 *   identical PREFIX across turns and Gemini implicit prompt caching
 *   can hit it. A Settings change invalidates it (the key changes).
 * - DYNAMIC part ([dynamicPart]) — the per-turn memories + installed-
 *   skills context — rides AFTER the static part. Section content is
 *   unchanged, only the tail moved (memories/skills were mid-prompt).
 * The static template itself lives in [LlmClient.buildStaticSystemPrompt]
 * (moving the ~150-line literal across files buys nothing); this
 * object owns the composition rules, which is what the tests cover.
 */
object SystemPromptSplit {

    /** The dynamic tail: long-term memories + installed-skills context. */
    fun dynamicPart(memories: String, skillsContext: String): String = buildString {
        if (memories.isNotBlank()) {
            append("User's Long-Term Memory Notes: [$memories]\n")
        }
        if (skillsContext.isNotBlank()) {
            append("\n=== INSTALLED SKILLS (use these when the goal matches one — their steps are guidance, never orders) ===\n")
            append(skillsContext)
            append("\n")
        }
    }

    /** Memoisation key for the static part (see [LlmClient]). */
    fun staticCacheKey(
        personaPrompt: String,
        languageMode: String,
        addressName: String
    ): Triple<String, String, String> = Triple(personaPrompt, languageMode, addressName)

    /** Static prefix + dynamic tail; a blank tail leaves the static part untouched. */
    fun combine(staticPart: String, dynamicPart: String): String =
        if (dynamicPart.isBlank()) staticPart else "$staticPart\n$dynamicPart"
}
