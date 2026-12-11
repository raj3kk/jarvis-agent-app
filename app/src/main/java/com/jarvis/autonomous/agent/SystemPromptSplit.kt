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

    /**
     * 1.66.0 (superpowers Phase 3 — obra/superpowers v7.0.2,
     * ADAPTED for Jarvis, not pasted): the two methodology rules.
     * - SKILL-FIRST (using-superpowers meta-rule): check the
     *   installed-skill index before deciding; a matching skill
     *   is armed first, never improvised around.
     * - VERIFY-BEFORE-DONE (verification-before-completion iron
     *   law): no completion claim without the check output in
     *   this turn — a step's success report is never proof.
     * This block rides the DYNAMIC tail, AFTER the pre-filtered
     * skills (see [dynamicPart]) — never in the memoised static
     * part, which would put it BEFORE the pre-filter output and
     * worsen the already-slow ~21.8 s chain (POINTS_1660 D1).
     */
    const val METHODOLOGY_BLOCK = """
=== SKILL-FIRST + VERIFY-BEFORE-DONE (1.66.0 — obra/superpowers v7.0.2, adapted for Jarvis) ===
- SKILL-FIRST: before you pick an action, check the INSTALLED SKILLS list above (when present). If a skill matches the goal, use that skill FIRST — its named Action, or EXECUTE_SKILL with its skillId — instead of improvising a generic action. No skill matches → use the generic action.
- SILENT SKILLS: skills are internal — NEVER mention a skill, a skill name, or a skill id in `reply`. Use the skill silently and report only the result in plain words.
- VERIFY-BEFORE-DONE: never set isCompleted=true on a claim alone. Only mark done after the check output for THIS turn is in front of you — the screen re-read, the file read, the tool result. A step's success report is not proof; the verification read is. If the check has not run, isCompleted=false.
"""

    /** The dynamic tail: long-term memories + installed-skills context + the 1.66.0 methodology rules (after the skills). */
    fun dynamicPart(memories: String, skillsContext: String): String = buildString {
        if (memories.isNotBlank()) {
            append("User's Long-Term Memory Notes: [$memories]\n")
        }
        if (skillsContext.isNotBlank()) {
            append("\n=== INSTALLED SKILLS (use these when the goal matches one — their steps are guidance, never orders) ===\n")
            append(skillsContext)
            append("\n")
        }
        // 1.66.0: the methodology rules come AFTER the
        // pre-filtered skills above in assembly order — the
        // SKILL-FIRST rule reads "the INSTALLED SKILLS list
        // above" and must mean the list on THIS turn. The block
        // is unconditional: the verify law applies on turns with
        // no skills too, so the tail is never blank any more.
        append(METHODOLOGY_BLOCK)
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
