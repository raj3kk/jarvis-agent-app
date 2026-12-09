package com.jarvis.autonomous.ui.overlay

/**
 * 1.38.0 — HUD stored-text view (pure policy, see-once-remember).
 *
 * Whatever Jarvis sees (a document, an image) becomes TEXT and stays in
 * memory: `TrainedIngestion` saves the full text on-device in
 * `DocumentMemoryStore` and pushes a redacted summary to the hub
 * (Jarvis Store / Qdrant semantic memory). The HUD exposes the
 * stored-text view: the title, how many characters were read, a snippet
 * of the stored text, and the hub-sync note — so the user can SEE what
 * Jarvis remembered, from the HUD itself.
 *
 * The recall/fill logic (Jarvis noticing a later detail request matches
 * a stored doc and filling it without asking) is the memory workstream
 * (work/MEMORY_TOOLS_PLAN_2026-12-09.md), not the HUD. Same for
 * screen-vision -> memory (the vision stills are transient; persisting
 * them as text needs the memory workstream's policy).
 *
 * Pure so the harness can test it: no Android imports.
 */
object HudMemoryPolicy {

    /** How much of the stored text the HUD card shows. */
    const val SNIPPET_CHARS: Int = 500

    /**
     * First [maxChars] of the stored text, trimmed, with an ellipsis
     * when truncated. A blank/empty text stays empty (never a
     * phantom snippet).
     */
    fun snippet(text: String, maxChars: Int = SNIPPET_CHARS): String {
        val clean = text.trim()
        if (clean.isEmpty() || clean.length <= maxChars) return clean
        return clean.take(maxChars).trimEnd() + "…"
    }

    /**
     * The card's header line — the SAME wording as the Trained tab's
     * ingest status line, so the HUD and the tab never disagree about
     * what was saved.
     */
    fun formatSavedLine(title: String, chars: Int, d1Note: String): String {
        return "✓ $title — $chars akshar padhe. $d1Note"
    }
}
