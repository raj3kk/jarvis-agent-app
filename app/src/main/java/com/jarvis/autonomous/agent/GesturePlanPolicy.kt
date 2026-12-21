package com.jarvis.autonomous.agent

/** 2.3.6 L2 pure: multi-touch/joystick plan validation.
 * Coord 0-1000 bahar = reject (chipkana nahi). */
object GesturePlanPolicy {
    data class Stroke(
        val pointsNorm: List<Pair<Int, Int>>,
        val startDelayMs: Long = 0L,
        val durationMs: Long = 120L,
    )
    sealed class Verdict {
        object Go : Verdict()
        data class Stop(val wajah: String) : Verdict()
    }
    const val MAX_STROKES = 4
    const val MAX_TOTAL_MS = 5000L

    fun validate(strokes: List<Stroke>, sensitive: Boolean, confirmed: Boolean): Verdict {
        if (strokes.isEmpty()) return Verdict.Stop("koi stroke nahi")
        if (strokes.size > MAX_STROKES) return Verdict.Stop("zyada stroke (max $MAX_STROKES)")
        for (s in strokes) {
            if (s.pointsNorm.isEmpty()) return Verdict.Stop("stroke me point nahi")
            if (s.durationMs !in 50..3000) return Verdict.Stop("duration seema bahar")
            if (s.startDelayMs < 0) return Verdict.Stop("start delay galat")
            for ((x, y) in s.pointsNorm) {
                if (x !in 0..1000 || y !in 0..1000) return Verdict.Stop("coord 0-1000 bahar")
            }
        }
        val total = strokes.maxOf { it.startDelayMs + it.durationMs }
        if (total > MAX_TOTAL_MS) return Verdict.Stop("kul gesture 5s se bada — STOP asar dheema hoga")
        if (sensitive && !confirmed) return Verdict.Stop("CONFIRM_NEEDED: sensitive point — poora gesture roka, aadha kabhi nahi")
        return Verdict.Go
    }

    /** Scripted joystick: centre se disha me hold. */
    fun joystickStroke(cx: Int, cy: Int, dx: Int, dy: Int, holdMs: Long): Stroke {
        val ex = (cx + dx).coerceIn(0, 1000)
        val ey = (cy + dy).coerceIn(0, 1000)
        return Stroke(listOf(cx to cy, ex to ey), 0L, holdMs.coerceIn(50, 3000))
    }

    /** Checker C-M2: segment ke beech-point asal
     *  interpolation sample (sirf endpoints nahi) — kul
     *  9 point (har ~12.5%), endpoints sahit, dohra
     *  point hata kar. Beech me sensitive button ke
     *  upar se drag guzre to gate use dekhega. */
    fun segmentSample248(
        x1: Int, y1: Int, x2: Int, y2: Int
    ): List<Pair<Int, Int>> {
        val out = mutableListOf<Pair<Int, Int>>()
        for (i in 0..8) {
            val p = (x1 + (x2 - x1) * i / 8) to
                (y1 + (y2 - y1) * i / 8)
            if (out.lastOrNull() != p) out.add(p)
        }
        return out
    }

    /** Stroke ke har segment ka sample (multi-point
     *  stroke me beech segment bhi jaancha jaye). */
    fun strokeSample248(
        points: List<Pair<Int, Int>>
    ): List<Pair<Int, Int>> {
        if (points.size < 2) return points
        val out = mutableListOf<Pair<Int, Int>>()
        for ((a, b) in points.zipWithNext()) {
            for (p in segmentSample248(
                a.first, a.second, b.first, b.second)) {
                if (out.lastOrNull() != p) out.add(p)
            }
        }
        return out
    }

    /** Reactive joystick segment kram (pure hisaab): har segment
     * ka start pichhle end se exact, aakhri willContinue=false. */
    data class Segment(val from: Pair<Int, Int>, val to: Pair<Int, Int>,
                       val durationMs: Long, val willContinue: Boolean)

    fun reactiveSegments(points: List<Pair<Int, Int>>, segMs: Long = 100L): List<Segment> {
        if (points.size < 2) return emptyList()
        val seg = segMs.coerceIn(80, 120)
        return points.zipWithNext().mapIndexed { i, (a, b) ->
            Segment(a, b, seg, willContinue = i < points.size - 2)
        }
    }

    const val REFLEX_SACH =
        "Turn-based/puzzle/menu game chalega bhai; tez reflex/FPS/MOBA/racing nahi — " +
        "ek kadam 2-8 second lagta hai aur Live screen max 1 frame/second dekhta hai. " +
        "Ranked/online competitive me bot-tap nahi khelega; kuch game bot-tap par account rok sakte hain."
}
