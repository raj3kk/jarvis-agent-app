package com.jarvis.autonomous.agent

import android.view.Display
import com.jarvis.autonomous.browser.BrowserVision
import com.jarvis.autonomous.service.ScreenElement
import com.jarvis.autonomous.service.ScreenSnapshot

/**
 * 1.65.0-PRO (vc 130) — Mika §4.1: the sense round, extracted
 * and display-scoped.
 *
 * The engine's sense round was inline in runAutonomousLoop
 * (~400 lines): snapshot from the Accessibility tree, blank
 * handling, stuck detection. This file is the extraction — no
 * behaviour change on the main display: the same snapshot in,
 * the same numbered list + skeleton + blank/stuck signals out,
 * plus the displayId the snapshot came from.
 *
 * What is NEW here (the precondition for the hidden display):
 * - the snapshot is built for a DISPLAY ([displayId]);
 * - the phone-path SoM list is built from the snapshot's
 *   elements (TreeCompressor numbering, capped at
 *   PHONE_SOM_MAX_ELEMENTS = 120) so the model taps by number;
 * - the skeleton hash feeds ScreenJournal revisits + the
 *   AppScreenMap recogniser.
 *
 * The engine keeps its blindSteps / consecutiveSameScreenCount
 * logic — this file only builds the per-round view.
 */
object SenseRound {

    /** Which display the snapshot came from (0 = main display). */
    const val MAIN_DISPLAY_ID: Int = Display.DEFAULT_DISPLAY

    data class SenseResult(
        val displayId: Int,
        val packageName: String,
        /** Numbered, compressed tree lines for the prompt. */
        val compressed: TreeCompressor.CompressedTree,
        /** SoM elements (numbered, 0-1000 coords) for the frame + prompt. */
        val somElements: List<BrowserVision.SomElement>,
        /** Skeleton hash (digits ignored) for revisit / Screen Map matching. */
        val skeletonHash: String,
        /** True when the snapshot is blank (no elements / not connected). */
        val isBlank: Boolean,
        /** True when the Accessibility service is not connected at all. */
        val notConnected: Boolean,
        /** The formatted tree (the engine's existing prompt shape, unchanged). */
        val formattedTree: String
    )

    /** Build the per-round view from a display-scoped snapshot. */
    fun build(
        snapshot: ScreenSnapshot,
        displayId: Int = MAIN_DISPLAY_ID,
        screenW: Int = 1080,
        screenH: Int = 1920
    ): SenseResult {
        val notConnected = snapshot.packageName == "AccessibilityService_Not_Connected"
        val isBlank = snapshot.elements.isEmpty() || notConnected
        val nodes = snapshot.elements.map { el: ScreenElement ->
            TreeCompressor.TreeNode(
                id = el.id,
                text = el.text,
                contentDesc = el.contentDesc,
                className = el.className,
                clickable = el.isClickable,
                editable = el.isEditable,
                scrollable = el.isScrollable,
                centerX = el.centerX,
                centerY = el.centerY
            )
        }
        val compressed = TreeCompressor.compress(nodes)
        // SoM: the snapshot's bounds are screen pixels; the model
        // uses the 0-1000 space, so normalise by the display's
        // own size (the helper display reports its real size;
        // the main display is the phone's metrics). A bad size
        // never produces a coordinate outside 0-1000.
        val w = screenW.coerceAtLeast(1)
        val h = screenH.coerceAtLeast(1)
        val normX: (Int) -> Int = { px -> (px.coerceIn(0, w) * BrowserVision.COORD_MAX / w).coerceIn(0, BrowserVision.COORD_MAX) }
        val normY: (Int) -> Int = { py -> (py.coerceIn(0, h) * BrowserVision.COORD_MAX / h).coerceIn(0, BrowserVision.COORD_MAX) }
        val somElements = snapshot.elements
            .filter { it.isClickable || it.isEditable }
            .take(BrowserVision.PHONE_SOM_MAX_ELEMENTS)
            .mapIndexed { index, el ->
                val x = normX(el.bounds.left)
                val y = normY(el.bounds.top)
                val x2 = normX(el.bounds.right)
                val y2 = normY(el.bounds.bottom)
                BrowserVision.SomElement(
                    id = index + 1,
                    tag = el.className.take(20),
                    role = if (el.isEditable) "input" else "button",
                    label = (el.text.ifBlank { el.contentDesc }).take(60),
                    x = x,
                    y = y,
                    w = (x2 - x).coerceAtLeast(0),
                    h = (y2 - y).coerceAtLeast(0)
                )
            }
        val labels = snapshot.elements.mapNotNull {
            val label = it.text.ifBlank { it.contentDesc }
            if (label.isBlank()) null else label
        }
        val skeleton = ScreenJournal.skeleton(labels).joinToString("|")
        return SenseResult(
            displayId = displayId,
            packageName = snapshot.packageName,
            compressed = compressed,
            somElements = somElements,
            skeletonHash = skeleton.hashCode().toString(16),
            isBlank = isBlank,
            notConnected = notConnected,
            formattedTree = snapshot.formattedTree
        )
    }

    /** The sense result as prompt text (compressed tree + SoM list). */
    fun toContextText(result: SenseResult): String {
        val tree = TreeCompressor.toContextText(result.compressed)
        val som = BrowserVision.somContextText(result.somElements)
        return listOf(tree, som).filter { it.isNotBlank() }.joinToString("\n")
    }
}
