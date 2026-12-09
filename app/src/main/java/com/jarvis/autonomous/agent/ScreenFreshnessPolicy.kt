package com.jarvis.autonomous.agent

/**
 * 1.43.0 (F-3) — snapshot / vision / OCR freshness rules (SPEED_PLAN
 * §4 Phase 2, P-2/P-3/P-4). Pure Kotlin — ZERO Android imports — so
 * this file unit-tests on a plain JVM.
 *
 * The planner loop re-captures the screen tree, the vision
 * screenshot and the live OCR frame on EVERY step today, even when
 * nothing on the screen changed since the last capture. The tree is
 * the slowest local step before the first LLM call; the screenshot
 * costs a full capture + base64 + vision tokens. These rules say
 * when the CACHED capture is still good:
 * - tree: reusable iff no UI-change event arrived since the capture
 *   ([lastUiEventMs] <= [capturedAtMs]) and the capture is < 30 s old.
 * - vision: same screen-unchanged rule, but < 5 s old (a screenshot
 *   goes stale faster than a tree).
 * - OCR: the live frame's text is dropped iff the (normalised) node
 *   tree already contains it — the planner already sees those words.
 * A REUSED snapshot must never count toward stuck detection (the
 * engine guards that at the call site, not here).
 */
object ScreenFreshnessPolicy {

    /** A cached tree is reusable for this long (screen unchanged). */
    const val TREE_MAX_AGE_MS = 30_000L

    /** A cached vision screenshot is reusable for this long. */
    const val VISION_MAX_AGE_MS = 5_000L

    fun shouldReuseTree(capturedAtMs: Long, lastUiEventMs: Long, nowMs: Long): Boolean =
        lastUiEventMs <= capturedAtMs && nowMs - capturedAtMs < TREE_MAX_AGE_MS

    fun shouldReuseVision(capturedAtMs: Long, lastUiEventMs: Long, nowMs: Long): Boolean =
        lastUiEventMs <= capturedAtMs && nowMs - capturedAtMs < VISION_MAX_AGE_MS

    /**
     * True when the OCR text adds nothing the tree does not already
     * say (case / whitespace-insensitive containment). Blank OCR is
     * always dropped — there is nothing to add.
     */
    fun shouldDropOcr(ocrText: String, treeText: String): Boolean {
        val ocr = normalize(ocrText)
        if (ocr.isBlank()) return true
        return normalize(treeText).contains(ocr)
    }

    /** Lower-case, collapse all whitespace runs to one space. */
    fun normalize(text: String): String =
        text.lowercase().replace(Regex("\\s+"), " ").trim()
}
