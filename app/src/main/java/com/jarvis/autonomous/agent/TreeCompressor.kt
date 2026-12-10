package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — OpenPhoneUse §3.1: phone-path tree compression.
 *
 * OpenPhoneUse reads the screen two ways: an Accessibility tree
 * compressed to one numbered line per element
 * (`[3] Button "Search" clickable (540,212)`) plus a Set-of-Mark
 * screenshot. Jarvis had the tree (JarvisAccessibilityService)
 * and the web-only SoM (BrowserVision) — the phone path had
 * neither a compressed numbered list nor a numbered frame.
 *
 * This file is the pure half: fold children's text into the
 * actionable parent, keep visible elements with text or an
 * action, emit `more-above` / `more-below` from the node's
 * scrollable state, one line per element with its SoM number +
 * centre. The Android half (building [TreeNode]s from
 * ScreenElement, numbering, painting) lives in SenseRound +
 * BrowserVision.captureMarkedForDisplay.
 *
 * Pure Kotlin — no Android imports — so it unit-tests on a
 * plain JVM, exactly like PerceptionCascade.
 */
object TreeCompressor {

    /** One element the compressor may keep, in screen order. */
    data class TreeNode(
        val id: Int,
        val text: String,
        val contentDesc: String,
        val className: String,
        val clickable: Boolean,
        val editable: Boolean,
        val scrollable: Boolean,
        val centerX: Int,
        val centerY: Int
    ) {
        /** The label the model reads: text first, then content description. */
        val label: String get() = text.ifBlank { contentDesc }
        /** Actionable = the model can do something with it. */
        val actionable: Boolean get() = clickable || editable || scrollable
    }

    /** One compressed line: its SoM number + the text for the prompt. */
    data class CompressedLine(val number: Int, val line: String)

    data class CompressedTree(
        val lines: List<CompressedLine>,
        /** True when a scrollable container can scroll up (more above). */
        val moreAbove: Boolean,
        /** True when a scrollable container can scroll down (more below). */
        val moreBelow: Boolean
    )

    /** Max elements the prompt carries (OPU uses 120 for the phone path). */
    const val MAX_ELEMENTS = 120

    /** Max label chars per line (a long paragraph is a label, not a novel). */
    const val MAX_LABEL = 80

    /**
     * Compress [nodes] (screen order) into numbered lines.
     * Rules (OPU §3.1, Jarvis-shaped):
     * - keep an element when it is actionable or has a label;
     *   a bare container with neither is dropped (its children's
     *   text is folded into the nearest actionable ancestor by
     *   the caller — here: a non-actionable labelled node is kept
     *   as a plain line with no action verb);
     * - children text is already folded by the caller (the
     *   Accessibility snapshot folds a parent's descendants into
     *   the parent's text); this function never invents text;
     * - numbers are dense (1..N in screen order) so the model
     *   taps by number, never by coordinates;
     * - `more-above` / `more-below` come from any scrollable
     *   node in the list (the caller refines direction per node;
     *   here: scrollable present = both directions possible
     *   unless the caller says otherwise via [scrollUp]/[scrollDown]).
     */
    fun compress(
        nodes: List<TreeNode>,
        scrollUp: Boolean = false,
        scrollDown: Boolean = false
    ): CompressedTree {
        val kept = nodes.filter { it.actionable || it.label.isNotBlank() }
            .take(MAX_ELEMENTS)
        val lines = kept.mapIndexed { index, node ->
            val number = index + 1
            val kind = when {
                node.editable -> "Input"
                node.clickable -> "Button"
                node.scrollable -> "Scroll"
                else -> "Text"
            }
            val label = node.label.replace("\n", " ").trim().take(MAX_LABEL)
            val text = if (label.isBlank()) "[$number] $kind (${node.centerX},${node.centerY})"
            else "[$number] $kind \"$label\" (${node.centerX},${node.centerY})"
            CompressedLine(number, text)
        }
        val moreAbove = scrollUp || kept.any { it.scrollable }
        val moreBelow = scrollDown || kept.any { it.scrollable }
        return CompressedTree(lines, moreAbove, moreBelow)
    }

    /** The compressed tree as the model reads it in the prompt. */
    fun toContextText(tree: CompressedTree): String {
        if (tree.lines.isEmpty()) return ""
        return buildString {
            if (tree.moreAbove) appendLine("more-above")
            for (line in tree.lines) appendLine(line.line)
            if (tree.moreBelow) appendLine("more-below")
        }.take(6000)
    }
}
