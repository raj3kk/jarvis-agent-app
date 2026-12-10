package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — Mika §8: PhoneSeats.
 *
 * Seats = 1 in 1.65.0 (the hidden display). A run takes the
 * seat on first phone touch and holds it until the run ends
 * (even while waiting for the user). A second run waits FIFO
 * with the honest status line ("<doosra kaam> phone use kar
 * raha hai — wait kar raha hoon"), cancellable, no timeout.
 * The seat is released on run end / cancel / pause; a stale
 * seat (process died mid-run) is reclaimed by the backstop
 * tick. Multi-seat (2–3) is 1.57.0 — the count is a CONSTANT,
 * not a hardcoded 1.
 *
 * Pure Kotlin — no Android imports. The holder is a run id
 * (String); the engine maps it to a conversation.
 */
object PhoneSeats {

    /** Seats in 1.65.0: one hidden display. 1.57.0 raises this constant. */
    const val SEAT_COUNT = 1

    /** A seat is stale when its holder has not heartbeated within this long. */
    const val STALE_SEAT_MS = 15L * 60L * 1000L

    data class SeatState(
        /** Run id holding the seat, or "" when free. */
        val holderRunId: String = "",
        /** Human name of the holder's work (for the waiting line). */
        val holderLabel: String = "",
        val holderSinceMs: Long = 0L,
        val holderHeartbeatMs: Long = 0L,
        /** Waiting run ids, FIFO. */
        val queue: List<String> = emptyList()
    ) {
        val isFree: Boolean get() = holderRunId.isBlank()
    }

    sealed interface TakeResult {
        /** The run holds the seat now. */
        data object Held : TakeResult
        /** The run waits behind [position] others (1-based). */
        data class Waiting(val position: Int) : TakeResult
        /** The run already holds the seat (idempotent re-take). */
        data object AlreadyHeld : TakeResult
    }

    /** Take the seat for [runId] (or join the queue). Pure — the caller persists the returned state. */
    fun take(state: SeatState, runId: String, label: String, nowMs: Long): Pair<SeatState, TakeResult> {
        if (state.holderRunId == runId) return state to TakeResult.AlreadyHeld
        if (state.isFree) {
            return state.copy(
                holderRunId = runId, holderLabel = label,
                holderSinceMs = nowMs, holderHeartbeatMs = nowMs
            ) to TakeResult.Held
        }
        if (runId in state.queue) {
            return state to TakeResult.Waiting(state.queue.indexOf(runId) + 1)
        }
        val queue = state.queue + runId
        return state.copy(queue = queue) to TakeResult.Waiting(queue.size)
    }

    /** Release the seat. The next queued run (if any) takes it immediately. */
    fun release(state: SeatState, runId: String, nowMs: Long): SeatState {
        val queue = state.queue.filter { it != runId }
        if (state.holderRunId != runId) return state.copy(queue = queue)
        if (queue.isEmpty()) return SeatState()
        return SeatState(
            holderRunId = queue.first(), holderLabel = "",
            holderSinceMs = nowMs, holderHeartbeatMs = nowMs,
            queue = queue.drop(1)
        )
    }

    /** Cancel a waiting run (it leaves the queue; the holder is untouched). */
    fun cancelWaiting(state: SeatState, runId: String): SeatState =
        state.copy(queue = state.queue.filter { it != runId })

    /** Heartbeat from the holder (the engine calls this each sense round). */
    fun heartbeat(state: SeatState, runId: String, nowMs: Long): SeatState =
        if (state.holderRunId == runId) state.copy(holderHeartbeatMs = nowMs) else state

    /** Reclaim a stale seat (holder died mid-run): the next queued run takes it, or it goes free. */
    fun reclaimStale(state: SeatState, nowMs: Long): SeatState {
        if (state.isFree) return state
        if (nowMs - state.holderHeartbeatMs < STALE_SEAT_MS) return state
        if (state.queue.isEmpty()) return SeatState()
        return SeatState(
            holderRunId = state.queue.first(), holderLabel = "",
            holderSinceMs = nowMs, holderHeartbeatMs = nowMs,
            queue = state.queue.drop(1)
        )
    }

    /** The honest waiting line for a queued run. */
    fun waitingLine(state: SeatState, runId: String): String {
        val pos = state.queue.indexOf(runId) + 1
        val holder = state.holderLabel.ifBlank { "doosra kaam" }
        return if (pos <= 1) "$holder phone use kar raha hai — wait kar raha hoon"
        else "$holder phone use kar raha hai — queue mein $pos number par hoon"
    }
}
