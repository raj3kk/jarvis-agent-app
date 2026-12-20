package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — OpenPhoneUse §3.3: live re-check before
 * every act, for the PHONE path.
 *
 * The browser path already re-reads before acting
 * (JarvisJobEngine:815, :2016-2089). The phone path acted on
 * the sense-round tree — a tap could land on an element that
 * had already moved. The rule, same as the web `tap_element`
 * re-collection: before TAP_NODE / TAP_XY / TYPE_TEXT /
 * LONG_PRESS_XY on any display, re-capture the tree for that
 * display and re-find the target there. If the screen moved,
 * nothing is done and the fresh screen goes back to the model.
 *
 * Pure decision half: the engine re-captures (Android) and
 * calls [findTarget] / [pointInsideLiveElement] here. A stale
 * SoM number can never be tapped.
 *
 * Pure Kotlin — no Android imports.
 */
object LiveRecheck {

    /** One live element, from the fresh capture. */
    data class LiveElement(
        val id: Int,
        val label: String,
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        val centerX: Int get() = (left + right) / 2
        val centerY: Int get() = (top + bottom) / 2
        fun contains(x: Int, y: Int): Boolean = x in left..right && y in top..bottom
    }

    sealed interface Recheck {
        /** The target is live — act on this fresh element. */
        data class Found(val element: LiveElement) : Recheck
        /** The target is gone — STOP, no tap, fresh screen to the model. */
        data class Gone(val reason: String) : Recheck
    }

    /**
     * Re-find a tap target in the FRESH tree.
     * Preferred: the same node id (the sense round's numbering
     * is dense per capture, so the id is only stable within one
     * capture — the caller passes the fresh list, so the id is
     * the fresh id). Fallback: same label + overlapping bounds.
     * Anything else is [Recheck.Gone].
     */
    fun findTarget(
        fresh: List<LiveElement>,
        nodeId: Int,
        label: String,
        left: Int,
        top: Int,
        right: Int,
        bottom: Int
    ): Recheck {
        if (fresh.isEmpty()) return Recheck.Gone("fresh tree is empty — screen moved or went blank")
        fresh.firstOrNull { it.id == nodeId }?.let { return Recheck.Found(it) }
        if (label.isNotBlank()) {
            val byLabel = fresh.filter { it.label.equals(label, ignoreCase = true) }
            val overlap = byLabel.firstOrNull {
                it.left < right && it.right > left && it.top < bottom && it.bottom > top
            }
            if (overlap != null) return Recheck.Found(overlap)
        }
        return Recheck.Gone("target #$nodeId '$label' is gone from the fresh screen — no tap")
    }

    /**
     * PointRisk (§3.7): a coordinate tap (TAP_XY) must land
     * inside a LIVE element's bounds. Returns the element, or
     * null when the point is on empty space — a tap into the
     * void is refused, never coerced onto the nearest element.
     */
    fun pointInsideLiveElement(fresh: List<LiveElement>, x: Int, y: Int): LiveElement? {
        // Parent-blank chhed band: sabse chhota non-blank label
        // wala containing element (baccha "Pay" parent ke andar).
        val inside = fresh.filter { it.contains(x, y) }
        return inside.filter { it.label.isNotBlank() }
            .minByOrNull { (it.right - it.left).toLong() * (it.bottom - it.top) }
            ?: inside.minByOrNull {
                (it.right - it.left).toLong() * (it.bottom - it.top) }
    }

    /** True when the fresh tree's skeleton matches the sense-round tree (digits ignored). */
    fun sameScreen(
        beforeLabels: List<String>,
        afterLabels: List<String>
    ): Boolean {
        val norm: (String) -> String = { it.filterNot { c -> c.isDigit() }.trim() }
        val before = beforeLabels.map(norm).filter { it.isNotBlank() }
        val after = afterLabels.map(norm).filter { it.isNotBlank() }
        if (before.isEmpty() || after.isEmpty()) return false
        val shared = before.intersect(after.toSet()).size
        return shared.toDouble() / maxOf(before.size, after.size) >= 0.5
    }
}
