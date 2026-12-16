package com.jarvis.autonomous.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

/**
 * 2.0.9 J3 — kaam queue (user order 2026-12-16 10:52 IST):
 * "Kaam queue me ho — RAM kam use, overheating na ho, kaam
 * zyada ho ek saath queue me chale kram se."
 *
 * Jad: har Brain kaam apni coroutine me turant chal padta tha —
 * zyada kaam ek saath = kai WebView lane ek saath garam, RAM
 * aur heat dono badhte the, reply catch bhi atakta tha.
 *
 * Niyam: bhaari Brain kaam ek samay par EK, baaki FIFO queue
 * me kram se. Position status se dikhta hai. Queue bhari ho
 * (CAP) to saaf mana — kaam chup-chaap girta nahi.
 */
object BrainWorkQueue {

    const val CAP: Int = 20

    class QueueFull : Exception("queue_full")

    private val mutex = Mutex()
    private val waiting = AtomicInteger(0)
    private val running = AtomicInteger(0)

    /** Abhi kitne queue me khade hain (chal raha alag). */
    fun waitingCount(): Int = waiting.get()
    fun runningCount(): Int = running.get()

    fun positionLine(position: Int): String =
        "Queue me $position number par hai bhai — pehle wala " +
            "kaam khatm hote hi kram se chalega, phone garam " +
            "nahi hoga."

    /**
     * Kaam queue me lagao; baari aane par chalao. [onPosition]
     * ko queue position (1 = agla) milta hai jab intezaar ho.
     */
    suspend fun <T> enqueue(
        label: String,
        onPosition: ((Int) -> Unit)? = null,
        block: suspend () -> T
    ): T {
        if (waiting.get() >= CAP) throw QueueFull()
        val myTurn = waiting.incrementAndGet()
        var counted = true
        try {
            if (myTurn > 1 || running.get() > 0) {
                runCatching { onPosition?.invoke(myTurn) }
            }
            return mutex.withLock {
                waiting.decrementAndGet()
                counted = false
                running.incrementAndGet()
                try {
                    block()
                } finally {
                    running.decrementAndGet()
                }
            }
        } catch (ce: CancellationException) {
            // Cancel hua kaam queue ginati bigade nahi.
            if (counted && waiting.get() > 0) waiting.decrementAndGet()
            throw ce
        }
    }
}
