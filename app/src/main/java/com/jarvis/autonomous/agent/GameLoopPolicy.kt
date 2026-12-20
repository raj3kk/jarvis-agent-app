package com.jarvis.autonomous.agent

/** 2.3.6 L2 pure GameLoop budget/stuck/STOP hisaab.
 * Budget alag (TaskBudget 20/40 se nahi), extension khud nahi. */
object GameLoopPolicy {
    const val DEFAULT_MAX_KADAM = 60
    const val DEFAULT_MAX_MS = 10L * 60L * 1000L
    const val DECIDE_DEADLINE_MS = 15_000L

    data class Budget(val maxKadam: Int = DEFAULT_MAX_KADAM,
                      val maxMs: Long = DEFAULT_MAX_MS)

    fun budgetKhatm(kadam: Int, elapsedMs: Long, b: Budget = Budget()): String? = when {
        kadam >= b.maxKadam -> "${b.maxKadam} kadam pure bhai — aage bolo to aur kheloonga."
        elapsedMs >= b.maxMs -> "Game samay seema pure — aage bolo to aur."
        else -> null
    }

    /** 3 kadam WAHI + wahi action = stuck. */
    fun isStuck(history: List<Pair<String, FrameDiffPolicy.Verdict>>): Boolean {
        if (history.size < 3) return false
        val last = history.takeLast(3)
        return last.all { it.second == FrameDiffPolicy.Verdict.WAHI } &&
            last.map { it.first }.toSet().size == 1
    }

    enum class Phase { CAPTURE, DECIDE, ACT, VERIFY }

    /** STOP har phase me; decide ke baad STOP = act nahi. */
    fun mayProceed(phase: Phase, stopped: Boolean): Boolean = !stopped

    /** Live video pump: max 1fps, sensitive par frame nahi,
     * idle/consent-bina pump 0. */
    fun maySendFrame(
        nowMs: Long, lastSentMs: Long, liveZinda: Boolean,
        consent: Boolean, sensitive: Boolean, frameBadla: Boolean,
    ): Boolean = liveZinda && consent && !sensitive && frameBadla &&
        nowMs - lastSentMs >= 1000L

    val ACTIONS = listOf("tap", "swipe", "multi_tap", "joystick", "wait", "done", "stuck")
}
