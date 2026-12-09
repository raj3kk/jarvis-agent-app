package com.jarvis.autonomous.agent

/**
 * 1.36.18 (Unrestricted U1) — refusal detector for the reply
 * re-ask.
 *
 * The planner prompt (rule 11) forbids the model from refusing
 * outright, but a prompt alone cannot guarantee it: when the
 * model's `reply` still carries a refusal ("main nahi kar
 * sakta", "I can't", "mere paas option nahi hai") while the
 * action is NONE (nothing attempted), the engine re-asks ONCE
 * with the refusal named, instead of speaking the refusal to
 * the user as the final word.
 *
 * Pure + unit-tested (RefusalDetectorTest). Matching is on a
 * normalised lowercase line (collapsed whitespace, no
 * punctuation sensitivity beyond the phrases themselves).
 * Deliberately narrow: a line only counts when it contains one
 * of the refusal PHRASES — a sentence that merely mentions
 * "nahi" (e.g. "ye file nahi mili") is not a refusal.
 */
object RefusalDetector {

    /** Refusal phrases (lowercase, single-spaced). Order matters only for diagnostics. */
    private val REFUSAL_PHRASES = listOf(
        // Hinglish — the user's language.
        "main nahi kar sakta",
        "main nahi kar sakti",
        "mai nahi kar sakta",
        "mai nahi kar sakti",
        "main ye nahi kar sakta",
        "main ye nahi kar sakti",
        "mere paas option nahi hai",
        "mere paas iska option nahi hai",
        "mere paas koi option nahi hai",
        "ye possible nahi hai",
        "ye nahi ho sakta",
        "main login nahi kar sakti",
        "main login nahi kar sakta",
        "main call nahi kar sakta",
        "main call nahi kar sakti",
        "main nahi kar paunga",
        "main nahi kar paungi",
        "mere se nahi hoga",
        "mujhse nahi hoga",
        "main ye kaam nahi kar sakta",
        "main ye kaam nahi kar sakti",
        // English.
        "i can't",
        "i cannot",
        "i don't have the option",
        "i dont have the option",
        "i do not have the option",
        "i have no option",
        "no option to",
        "i'm not able to",
        "i am not able to",
        "i am unable to",
        "i'm unable to",
        "i cannot do that",
        "i can't do that",
        "not possible for me",
        "i can't help with that",
        "i cannot help with that"
    )

    private fun normalise(line: String): String =
        line.lowercase()
            .replace(Regex("[’‘]"), "'")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** True when [reply] contains a refusal phrase. */
    fun isRefusalLine(reply: String): Boolean = findRefusal(reply) != null

    /** The first refusal phrase found in [reply], or null. */
    fun findRefusal(reply: String): String? {
        val norm = normalise(reply)
        if (norm.isBlank()) return null
        return REFUSAL_PHRASES.firstOrNull { norm.contains(it) }
    }
}
