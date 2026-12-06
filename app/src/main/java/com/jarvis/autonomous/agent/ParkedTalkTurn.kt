package com.jarvis.autonomous.agent

/**
 * 1.28.3 (B-F1): a TALK turn refused with the busy line, parked
 * instead of dropped. The busy line promises "uske baad tumhari
 * baat ka jawab dunga" — the park is what makes that promise
 * true: the engine auto-answers the parked turn when the running
 * work ends. Pure data — the engine owns the answering.
 */
data class ParkedTalkTurn(
    /** What the user said (the goal the TALK branch classified). */
    val goal: String,
    /** The doc context the TALK branch had already built. */
    val docContext: String,
    /** Recall-hit count the TALK branch had already computed. */
    val recallHitCount: Int,
    /** System.currentTimeMillis() when the turn was parked. */
    val parkedAtMs: Long
)

/**
 * 1.28.3 (B-F1): the one-deep parked-turn slot. One slot only —
 * a newer refused turn supersedes the parked one (the caller
 * says so in chat, once). A parked turn older than [ttlMs] is
 * dropped when taken, never answered late. Pure — unit-tested
 * in ParkedTalkTurnTest; the engine only calls park/takeIfFresh.
 */
class ParkedTurnSlot(private val ttlMs: Long = DEFAULT_TTL_MS) {

    companion object {
        /**
         * 1.32.0 (BUSY-1): ~15 min — a parked question must outlive
         * the task it waits on. The executor timeout is 15 min
         * ([TalkerExecutorProtocol.EXECUTOR_COMMAND_TIMEOUT_MS]) and
         * the loop watchdog is 15 min ([TaskBudget.WATCHDOG_TIMEOUT_MS]);
         * the old 5-min TTL expired while the task was still running,
         * so the parked turn was silently dropped (the busy-loop bug).
         */
        const val DEFAULT_TTL_MS: Long = 15 * 60 * 1000L
    }

    private var parked: ParkedTalkTurn? = null

    /**
     * Park [turn], replacing whatever is parked.
     * @return true when an older parked turn was superseded by this one.
     */
    fun park(turn: ParkedTalkTurn): Boolean {
        val superseded = parked != null
        parked = turn
        return superseded
    }

    /**
     * Take the parked turn if one is parked and still fresh.
     * An expired turn is dropped and null is returned. Taking
     * consumes the slot — a second take returns null.
     */
    fun takeIfFresh(nowMs: Long): ParkedTalkTurn? {
        val turn = parked ?: return null
        if (nowMs - turn.parkedAtMs > ttlMs) {
            parked = null
            return null
        }
        parked = null
        return turn
    }

    /**
     * 1.32.0 (BUSY-1): take the parked turn if it has EXPIRED.
     * The caller tells the user plainly why the answer never came
     * ([TalkerReplyPolicy.expiredParkedLine]) instead of dropping
     * the turn in silence. A fresh turn is left parked (null is
     * returned); taking consumes the slot.
     */
    fun takeExpired(nowMs: Long): ParkedTalkTurn? {
        val turn = parked ?: return null
        if (nowMs - turn.parkedAtMs > ttlMs) {
            parked = null
            return turn
        }
        return null
    }
}
