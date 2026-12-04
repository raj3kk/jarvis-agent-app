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
        /** ~5 min: a parked question older than this is stale. */
        const val DEFAULT_TTL_MS: Long = 5 * 60 * 1000L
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
}
