package com.jarvis.autonomous.agent

import kotlin.math.abs

/** 2.3.6 L2 pure frame-diff: chhote grayscale array par hisaab.
 * Animation verdict par dobara tap KABHI nahi. */
object FrameDiffPolicy {
    enum class Verdict { BADLA, WAHI, ANIMATION, NAHI_PATA }

    data class Diff(val meanAbs: Double, val changedPct: Double)

    fun diff(a: IntArray, b: IntArray, mask: BooleanArray? = null): Diff? {
        if (a.isEmpty() || a.size != b.size) return null
        var sum = 0L; var changed = 0; var n = 0
        for (i in a.indices) {
            if (mask != null && i < mask.size && mask[i]) continue
            val d = abs(a[i] - b[i])
            sum += d; n++
            if (d > 24) changed++
        }
        if (n == 0) return null
        return Diff(sum.toDouble() / n, changed * 100.0 / n)
    }

    fun isChanged(d: Diff?): Boolean =
        d != null && (d.changedPct > 1.5 || d.meanAbs > 6.0)

    /** pre1/pre2 tap se pehle ke do frame (animation pehchan),
     * post tap ke baad. HUD mask wala badlaav BADLA nahi. */
    fun verdict(
        pre1: IntArray?, pre2: IntArray?, post: IntArray?,
        mask: BooleanArray? = null,
    ): Verdict {
        if (pre2 == null || post == null) return Verdict.NAHI_PATA
        if (pre1 != null && isChanged(diff(pre1, pre2, mask))) {
            return Verdict.ANIMATION
        }
        val d = diff(pre2, post, mask) ?: return Verdict.NAHI_PATA
        return if (isChanged(d)) Verdict.BADLA else Verdict.WAHI
    }

    fun sachLine(v: Verdict): String = when (v) {
        Verdict.BADLA -> "Frame badla — tap laga lagta hai."
        Verdict.WAHI -> "Frame wahi hai — dobara tap nahi lagaya, agla kadam dekh kar."
        Verdict.ANIMATION -> "Screen khud hil rahi thi (animation) — badlaav game ka apna bhi ho sakta hai; dobara tap nahi lagaya."
        Verdict.NAHI_PATA -> "Frame verify nahi ho paya — dobara tap nahi lagaya."
    }

    /** Bitmap se aaya ARGB array -> grayscale (caller bitmap recycle kare). */
    fun toGray(argb: IntArray): IntArray = IntArray(argb.size) { i ->
        val c = argb[i]
        val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
        (r * 30 + g * 59 + b * 11) / 100
    }
}
