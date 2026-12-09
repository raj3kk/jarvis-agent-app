package com.jarvis.autonomous.agent

/**
 * 1.41.0-PRO (vc 106) — perception cascade: the PURE policy.
 *
 * The user order is: Jarvis must SEE without Accessibility, from the
 * background, and understand the UI pattern. The cascade is the
 * ordering rule for where the agent's "eyes" come from — cheapest
 * first, and NEVER a blank reading:
 *
 *   1. a11y tree  (AccessibilityService — the full node tree)
 *   2. Shizuku dump (uiautomator via the shell — the same tree,
 *      read without Accessibility, when hands are allowed + Ready)
 *   3. OCR (live screen text — a frame the model reads)
 *   4. vision (BrowserVision bitmap / Shizuku screencap — the still
 *      the model sees)
 *
 * A BLANK reading is not perception at all: it never counts toward
 * "stuck" and never satisfies the planner. Before this release the
 * loop treated the blank snapshot's constant hash as evidence of
 * being stuck and fired the D2 blind-loop exit on it — the loop was
 * "stuck" although nothing ever moved. The D2 fail-fast is preserved
 * by a `blindSteps` counter in the loop (2 consecutive blind steps →
 * FAILED, same guidance), driven by [isBlind] here.
 *
 * Pure Kotlin — no Android, no Shizuku API — so it compiles and
 * runs in the local harness as well as in CI.
 */
object PerceptionCascade {

    /** Where one sense round's perception came from. */
    enum class PerceptionSource {
        /** AccessibilityService node tree. */
        A11Y_TREE,
        /** Shizuku `uiautomator dump` tree (no Accessibility). */
        SHIZUKU_DUMP,
        /** Live screen OCR text (no tree at all). */
        OCR,
        /** A vision still only (no tree, no OCR). */
        VISION,
        /** Nothing — the blank snapshot. NOT perception. */
        BLANK
    }

    /**
     * The cascade order, cheapest first. The loop takes the first
     * source that is available and non-empty.
     */
    val ORDER: List<PerceptionSource> = listOf(
        PerceptionSource.A11Y_TREE,
        PerceptionSource.SHIZUKU_DUMP,
        PerceptionSource.OCR,
        PerceptionSource.VISION
    )

    /**
     * Pick the source for a sense round. [a11yAvailable] is true when
     * the Accessibility service is bound; [shizukuDumpAvailable] is
     * true when the Shizuku dump produced a usable tree; [ocrAvailable]
     * when live OCR text exists; [visionAvailable] when a vision
     * frame exists. The first available source in cascade order wins.
     */
    fun pickSource(
        a11yAvailable: Boolean,
        shizukuDumpAvailable: Boolean,
        ocrAvailable: Boolean,
        visionAvailable: Boolean
    ): PerceptionSource = when {
        a11yAvailable -> PerceptionSource.A11Y_TREE
        shizukuDumpAvailable -> PerceptionSource.SHIZUKU_DUMP
        ocrAvailable -> PerceptionSource.OCR
        visionAvailable -> PerceptionSource.VISION
        else -> PerceptionSource.BLANK
    }

    /** True when the source is no perception at all. */
    fun isBlind(source: PerceptionSource): Boolean = source == PerceptionSource.BLANK

    /**
     * True when a sense round from this source counts toward the
     * "stuck" counter. A BLANK reading never counts — its constant
     * hash is not evidence that the screen stopped moving.
     */
    fun countsTowardStuck(source: PerceptionSource): Boolean =
        source != PerceptionSource.BLANK
}
