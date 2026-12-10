package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — OpenPhoneUse §3.8: ScreenJournal.
 *
 * The loop's context grows with every screen. Older screens
 * collapse to one-line digests; only the newest screen tree +
 * screenshot stay in full. A revisit is marked "Seen before"
 * when its skeleton matches an earlier one (digits ignored, so
 * live prices do not count as a change).
 *
 * Pure Kotlin — no Android imports.
 */
object ScreenJournal {

    /** One collapsed older screen. */
    data class Digest(
        val app: String,
        val labels: List<String>,
        val visitCount: Int
    ) {
        /** The one line the model reads: `[earlier screen: <app> · label | label …]`. */
        fun toLine(): String {
            val shown = labels.take(6).joinToString(" | ")
            val extra = if (labels.size > 6) " | …" else ""
            return "[earlier screen: $app · $shown$extra]"
        }
    }

    /** Max digests kept in the prompt (older ones drop first). */
    const val MAX_DIGESTS = 8

    /** Max labels per digest. */
    const val MAX_LABELS = 10

    /** Skeleton of a screen: sorted labels, digits stripped, blanks dropped, lowercased (a revisit must match regardless of case — "Buy" and "buy" are the same screen). */
    fun skeleton(labels: List<String>): List<String> =
        labels.map { it.filterNot { c -> c.isDigit() }.trim().lowercase() }
            .filter { it.isNotBlank() }
            .sorted()

    /** True when [labels] is a revisit of a screen with [skeleton]. */
    fun isRevisit(skeleton: List<String>, labels: List<String>): Boolean {
        if (skeleton.isEmpty()) return false
        val now = skeleton(labels)
        if (now.isEmpty()) return false
        val shared = skeleton.intersect(now.toSet()).size
        return shared.toDouble() / maxOf(skeleton.size, now.size) >= 0.6
    }

    /**
     * Fold [screens] (oldest first: app + labels each) into
     * digests, merging consecutive visits to the same skeleton
     * (visit count grows instead of a second line). The newest
     * screen is NOT folded — the caller keeps it in full.
     */
    fun fold(screens: List<Pair<String, List<String>>>): List<Digest> {
        val out = ArrayList<Digest>()
        for ((app, labels) in screens) {
            val clean = labels.map { it.trim() }.filter { it.isNotBlank() }.take(MAX_LABELS)
            if (clean.isEmpty()) continue
            val skel = skeleton(clean)
            val existing = out.indexOfLast { it.app == app && isRevisit(skeleton(it.labels), clean) }
            if (existing >= 0) {
                val old = out[existing]
                out[existing] = old.copy(visitCount = old.visitCount + 1)
            } else {
                out.add(Digest(app, clean, 1))
            }
        }
        return out.takeLast(MAX_DIGESTS)
    }

    /** The digests as prompt text, with "Seen before … N visits" markers. */
    fun toContextText(digests: List<Digest>): String {
        if (digests.isEmpty()) return ""
        return buildString {
            for (d in digests) {
                append(d.toLine())
                if (d.visitCount > 1) append(" — Seen before, ${d.visitCount} visits")
                appendLine()
            }
        }.take(3000)
    }
}
