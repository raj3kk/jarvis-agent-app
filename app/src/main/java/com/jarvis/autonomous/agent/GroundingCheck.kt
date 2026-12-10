package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — Mika §verification (Grounding, adapted):
 * deterministic final-answer grounding.
 *
 * Mika ships verification OFF on its product path (TaskRun
 * passes reviewFinalAnswer = false). Jarvis does NOT copy that
 * deferral: the deterministic check runs ON. Quoted text and
 * numbers in the final answer must appear in observed screen
 * text. Rules, adapted from Mika's Grounding: NFKC folding,
 * zero-width removal, thousands separators, per-line
 * comparison, no cross-line joins.
 *
 * The model-based verifier defers to 1.58.0 — this file is the
 * deterministic half only.
 *
 * Pure Kotlin — no Android imports.
 */
object GroundingCheck {

    data class GroundingResult(
        /** Every quoted claim in the answer that was checked. */
        val checked: Int,
        /** Claims found in the observed text. */
        val grounded: Int,
        /** Claims NOT found (the answer must not state them as fact). */
        val ungrounded: List<String>
    ) {
        val allGrounded: Boolean get() = checked > 0 && ungrounded.isEmpty()
        val nothingToCheck: Boolean get() = checked == 0
    }

    /** Normalize for comparison: NFKC fold, zero-width removal, thousands separators, case + space fold. */
    fun normalize(text: String): String {
        val folded = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC)
        val noZeroWidth = folded.replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "")
        val noThousands = noZeroWidth.replace(Regex("(?<=\\d)[,\\s](?=\\d{3}\\b)"), "")
        return noThousands.lowercase().replace(Regex("\\s+"), " ").trim()
    }

    /** Extract the checkable claims from an answer: quoted strings + numbers. */
    fun extractClaims(answer: String): List<String> {
        val out = ArrayList<String>()
        val quoted = Regex("\"([^\"]{2,120})\"").findAll(answer)
        for (m in quoted) out.add(m.groupValues[1])
        val numbers = Regex("(?<!\\d)(\\d[\\d,]*\\.?\\d*)").findAll(answer)
        for (m in numbers) {
            val num = m.groupValues[1]
            // A bare year / list position is not a claim (Mika's ordinals rule, adapted).
            if (num.length == 4 && num.toIntOrNull() in 1900..2100) continue
            out.add(num)
        }
        return out.distinct()
    }

    /**
     * Check [answer] against [observedLines] (the screen text
     * the run actually saw). Each answer line is checked
     * against each observed line separately — an answer line is
     * never joined with the next one.
     */
    fun check(answer: String, observedLines: List<String>): GroundingResult {
        val claims = extractClaims(answer)
        if (claims.isEmpty()) return GroundingResult(0, 0, emptyList())
        val observed = observedLines.map { normalize(it) }.filter { it.isNotBlank() }
        val ungrounded = ArrayList<String>()
        var grounded = 0
        for (claim in claims) {
            val n = normalize(claim)
            val found = observed.any { it.contains(n) }
            if (found) grounded++ else ungrounded.add(claim)
        }
        return GroundingResult(claims.size, grounded, ungrounded)
    }
}
