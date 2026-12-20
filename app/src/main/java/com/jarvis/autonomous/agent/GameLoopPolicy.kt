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

    /** 2.3.7 sach seema: capture+decide+act ek kadam sekandon
     * me hota hai (max ~1 kadam/1.5s) — turn-based/slow game
     * chalega, reflex/FPS game NAHI. Vaada isse zyada nahi. */
    const val REFLEX_SACH =
        "Game loop slow hai bhai — ek kadam me kuch sekand lagte " +
            "hain, isliye turn-based/slow game chalega, reflex/FPS " +
            "game nahi chalega."

    /** 2.3.7: decide ka jawab ek line action. Coord 0-1000
     * normalized (LiveHaathPolicy.toPx se pixel banta hai).
     * Format: "tap x y" / "swipe x1 y1 x2 y2 [ms]" /
     * "multi_tap x,y;x,y [hold_ms]" / "joystick cx cy dx dy [hold_ms]"
     * / "wait" / "done" / "stuck". Galat format = null (act nahi). */
    sealed interface GameAction {
        data class Tap(val x: Int, val y: Int) : GameAction
        data class Swipe(val x1: Int, val y1: Int, val x2: Int,
                         val y2: Int, val ms: Long) : GameAction
        data class MultiTap(val points: List<Pair<Int, Int>>,
                            val holdMs: Long) : GameAction
        data class Joystick(val cx: Int, val cy: Int, val dx: Int,
                            val dy: Int, val holdMs: Long) : GameAction
        data object Wait : GameAction
        data object Done : GameAction
        data object Stuck : GameAction
    }

    private fun norm(v: Int?): Int? = v?.takeIf { it in 0..1000 }

    fun parseAction(raw: String?): GameAction? {
        val t = raw?.trim()?.lowercase().orEmpty()
        if (t.isEmpty()) return null
        val p = t.split(Regex("\\s+"))
        fun n(i: Int) = norm(p.getOrNull(i)?.toIntOrNull())
        return when (p[0]) {
            "done" -> GameAction.Done
            "stuck" -> GameAction.Stuck
            "wait" -> GameAction.Wait
            "tap" -> {
                val x = n(1); val y = n(2)
                if (x == null || y == null) null else GameAction.Tap(x, y)
            }
            "swipe" -> {
                val a = n(1); val b = n(2); val c = n(3); val d = n(4)
                if (a == null || b == null || c == null || d == null) null
                else GameAction.Swipe(a, b, c, d,
                    (p.getOrNull(5)?.toLongOrNull() ?: 350L)
                        .coerceIn(80L, 2000L))
            }
            "multi_tap" -> {
                val hisse = p.getOrNull(1).orEmpty().split(";")
                val pts = hisse
                    .mapNotNull { s ->
                        val xy = s.split(",")
                        val x = norm(xy.getOrNull(0)?.toIntOrNull())
                        val y = norm(xy.getOrNull(1)?.toIntOrNull())
                        if (x == null || y == null) null else x to y
                    }
                // Ek bhi galat point = pura action null
                // (chupke gir ke baki par act nahi).
                if (pts.isEmpty() || pts.size > 4 ||
                    pts.size != hisse.size) null
                else GameAction.MultiTap(pts,
                    (p.getOrNull(2)?.toLongOrNull() ?: 120L)
                        .coerceIn(50L, 3000L))
            }
            "joystick" -> {
                val cx = n(1); val cy = n(2)
                val dx = p.getOrNull(3)?.toIntOrNull()
                    ?.takeIf { it in -1000..1000 }
                val dy = p.getOrNull(4)?.toIntOrNull()
                    ?.takeIf { it in -1000..1000 }
                if (cx == null || cy == null || dx == null || dy == null ||
                    (dx == 0 && dy == 0)) null
                else GameAction.Joystick(cx, cy, dx, dy,
                    (p.getOrNull(5)?.toLongOrNull() ?: 800L)
                        .coerceIn(100L, 5000L))
            }
            else -> null
        }
    }

    /** Gate ke liye action ke saare normalized point (hit-label
     * paisa gate har point par lagega). */
    fun pointsOf(a: GameAction): List<Pair<Int, Int>> = when (a) {
        is GameAction.Tap -> listOf(a.x to a.y)
        is GameAction.Swipe -> listOf(a.x1 to a.y1, a.x2 to a.y2)
        is GameAction.MultiTap -> a.points
        is GameAction.Joystick -> listOf(
            a.cx to a.cy,
            (a.cx + a.dx).coerceIn(0, 1000) to
                (a.cy + a.dy).coerceIn(0, 1000))
        else -> emptyList()
    }
}
