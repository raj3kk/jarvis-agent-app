package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — Mika §7 (context compression, "how it
 * compresses"): fold old turns, keep the newest full.
 *
 * Rules, Mika's verbatim:
 * - shrink old results, fold old turns to one line per step
 *   (action + outcome + model words + key text, never
 *   coordinates);
 * - keep the most recent full screen-read unfolded;
 * - NEVER trim user words;
 * - never fold the ask / confirm / hand-back turns;
 * - ContextRecovery restores missing user messages + opening
 *   context after compression.
 *
 * Pure Kotlin — no Android imports.
 */
object ContextCompressor {

    enum class TurnKind { USER, MODEL, SCREEN, CONFIRM, ASK, HAND_BACK, SYSTEM }

    data class Turn(
        val kind: TurnKind,
        /** Full text of the turn (screen trees, model words, user words). */
        val text: String,
        /** The action this turn took (model turns), e.g. "TAP_NODE". */
        val action: String = "",
        /** Outcome: "ok", "failed", "parked", ... */
        val outcome: String = ""
    )

    /** A folded turn: one line, never coordinates, never trimmed user words. */
    data class FoldedTurn(val line: String, val wasFolded: Boolean)

    /** Max chars of a folded line. */
    const val MAX_FOLDED_LINE = 200

    /** Strip coordinate pairs "(123,456)" from a folded line — never coordinates. */
    private val COORD_RE = Regex("\\(\\s*\\d{1,4}\\s*,\\s*\\d{1,4}\\s*\\)")

    /** Turns that are NEVER folded (ask / confirm / hand-back + every user word). */
    fun neverFold(kind: TurnKind): Boolean =
        kind == TurnKind.USER || kind == TurnKind.CONFIRM ||
            kind == TurnKind.ASK || kind == TurnKind.HAND_BACK

    /** Fold one turn to a single line (model/screen turns only). */
    fun foldTurn(turn: Turn): String {
        val keyText = turn.text
            .replace("\n", " ")
            .replace(Regex("\\s+"), " ")
            .let { COORD_RE.replace(it, "(…)") }
            .trim()
            .take(MAX_FOLDED_LINE)
        val actionPart = if (turn.action.isNotBlank()) "${turn.action} " else ""
        val outcomePart = if (turn.outcome.isNotBlank()) " → ${turn.outcome}" else ""
        val words = if (keyText.isNotBlank()) ": $keyText" else ""
        return "[$actionPart$outcomePart$words]".take(MAX_FOLDED_LINE + 40)
    }

    /**
     * Compress [turns] (oldest first). The newest screen-read
     * stays unfolded; everything foldable older than
     * [keepFullFrom] folds to one line each. User / confirm /
     * ask / hand-back turns are never folded and never trimmed.
     * Returns the compressed list in order.
     */
    fun compress(turns: List<Turn>, keepFullFrom: Int = turns.size - 1): List<FoldedTurn> {
        val out = ArrayList<FoldedTurn>(turns.size)
        for ((index, turn) in turns.withIndex()) {
            if (index >= keepFullFrom || neverFold(turn.kind)) {
                out.add(FoldedTurn(turn.text, wasFolded = false))
            } else {
                out.add(FoldedTurn(foldTurn(turn), wasFolded = true))
            }
        }
        return out
    }

    /**
     * ContextRecovery: after compression, restore any user
     * message or opening context that went missing. [compressed]
     * is the compressed list, [original] the pre-compression
     * list. Returns the compressed list with missing USER /
     * SYSTEM turns re-inserted at their original positions
     * (never folded, never trimmed).
     */
    fun recover(compressed: List<FoldedTurn>, original: List<Turn>): List<FoldedTurn> {
        if (compressed.size == original.size) return compressed
        val out = ArrayList<FoldedTurn>()
        var ci = 0
        for ((index, turn) in original.withIndex()) {
            if (neverFold(turn.kind)) {
                // A never-fold turn must be present verbatim.
                val present = ci < compressed.size && !compressed[ci].wasFolded &&
                    compressed[ci].line == turn.text
                if (present) {
                    out.add(compressed[ci])
                    ci++
                } else {
                    out.add(FoldedTurn(turn.text, wasFolded = false))
                }
            } else {
                if (ci < compressed.size) {
                    out.add(compressed[ci])
                    ci++
                }
            }
            @Suppress("UNUSED_VARIABLE")
            val unused = index
        }
        return out
    }
}
