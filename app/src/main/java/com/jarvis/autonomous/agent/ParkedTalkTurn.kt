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
 * 1.33.2 (B1): the parked-turn queue, 3 deep. A TALK turn refused
 * with the busy line is parked instead of dropped — the busy line
 * promises "uske baad tumhari baat ka jawab dunga", and the queue
 * makes it true: the engine auto-answers parked turns, oldest
 * first, when the running work ends. One slot lost the second
 * turn whenever a long task ran; three keeps the conversation.
 * A parked turn older than [ttlMs] is dropped when taken, never
 * answered late. Pure — unit-tested in ParkedTalkTurnTest; the
 * engine only calls park/takeIfFresh/takeExpired.
 */
class ParkedTurnQueue(private val ttlMs: Long = DEFAULT_TTL_MS) {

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

        /**
         * 1.33.2 (B1): three parked turns, not one. A fourth park
         * drops the OLDEST turn (the caller says so in chat, once)
         * — the newest turns are never the ones lost.
         */
        const val MAX_DEPTH: Int = 3
    }

    private val queued: ArrayDeque<ParkedTalkTurn> = ArrayDeque()

    /**
     * Park [turn] at the back of the queue.
     * @return true when the queue was full and the OLDEST parked
     * turn was dropped to make room (the caller announces the
     * supersede line once).
     */
    fun park(turn: ParkedTalkTurn): Boolean {
        val dropped = queued.size >= MAX_DEPTH
        if (dropped) queued.removeFirst()
        queued.addLast(turn)
        return dropped
    }

    /** Turns currently parked (test + diagnostics only). */
    fun depth(): Int = queued.size

    /** 1.36.12 (C1): drop every parked turn, unanswered — a user stop
     *  owes no answers. Called by cancelActiveTask before the
     *  CANCELLED report, so the outcome funnel cannot replay a
     *  parked turn after STOP. */
    fun clear() {
        queued.clear()
    }

    /**
     * Take the OLDEST parked turn if it is still fresh. Expired
     * heads are dropped first — but silently here: the caller
     * drains [takeExpired] before this call so an expired turn is
     * announced, never silently dropped. Taking consumes the
     * turn — a second take returns the next one, never the same.
     */
    fun takeIfFresh(nowMs: Long): ParkedTalkTurn? {
        while (queued.isNotEmpty()) {
            val head = queued.first()
            if (nowMs - head.parkedAtMs > ttlMs) {
                queued.removeFirst()
                continue
            }
            queued.removeFirst()
            return head
        }
        return null
    }

    /**
     * 1.32.0 (BUSY-1): take the OLDEST parked turn if it has
     * EXPIRED. The caller tells the user plainly why the answer
     * never came ([TalkerReplyPolicy.expiredParkedLine]) instead
     * of dropping it in silence. A fresh head is left queued
     * (null is returned); taking consumes the turn.
     */
    fun takeExpired(nowMs: Long): ParkedTalkTurn? {
        val head = queued.firstOrNull() ?: return null
        if (nowMs - head.parkedAtMs > ttlMs) {
            queued.removeFirst()
            return head
        }
        return null
    }
}
