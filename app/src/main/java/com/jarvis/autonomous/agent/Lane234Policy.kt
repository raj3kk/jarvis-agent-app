package com.jarvis.autonomous.agent

/**
 * 2.3.4 Lane-3 — subagent team parallel asal jod ke pure
 * faisle. Wiring SubagentSystem.runTeam me hai (supervisor
 * isolation: ek worker cancel/fail ho to baki na mare,
 * phone-exclusive serial rahe); yahan cap + sach status line.
 */
object TeamParallel234 {

    /** Ek saath parallel worker cap — baant wala hi cap. */
    const val MAX_PARALLEL = ParallelBaant233.MAX_PARALLEL

    /**
     * Parallel worker index batches cap ke hisaab se: batch ke
     * andar saath, batch kram se. Plan aaj max 3 worker deta
     * hai, par cap code me pakka hai — plan badhe to bhi
     * ek saath zyada nahi chalenge (RAM/heat).
     */
    fun batches(total: Int): List<IntRange> {
        if (total <= 0) return emptyList()
        return (0 until total step MAX_PARALLEL).map { start ->
            start until minOf(start + MAX_PARALLEL, total)
        }
    }

    /**
     * Har worker khatm hote hi sach status: kaun, ho gaya ya
     * nahi, kitne bache. Partial ko sab-ho-gaya kabhi nahi.
     */
    fun statusLine(
        label: String, ok: Boolean, done: Int, total: Int
    ): String {
        val baki = (total - done).coerceAtLeast(0)
        val haalat = if (ok) "ho gaya" else "nahi hua"
        return if (baki == 0)
            "$label $haalat bhai ($done/$total) — sab worker khatm, checker jodega."
        else
            "$label $haalat bhai ($done/$total) — baki $baki chal rahe hain."
    }
}
