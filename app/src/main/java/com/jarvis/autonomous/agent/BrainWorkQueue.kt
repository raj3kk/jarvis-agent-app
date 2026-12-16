package com.jarvis.autonomous.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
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

    /** 2.1.1: saaf ek line, intezaar na ho to khaali. */
    fun positionLine(running: Int, waitingBefore: Int): String =
        Brain211Policy.positionLine(running, waitingBefore)

    /**
     * Kaam queue me lagao; baari aane par chalao. [onPosition]
     * ko aage khade kaam ki ginati milti hai (0 = agla).
     */
    /** 2.1.0 F-08: queue ke andar queue deadlock jad fix —
     *  chal rahe kaam ke andar ka nested enqueue usi lane me
     *  inline chalta hai (Mutex dobara nahi pakadta). */
    private class InQueue : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<InQueue>
    }

    suspend fun <T> enqueue(
        label: String,
        onPosition: ((Int) -> Unit)? = null,
        block: suspend () -> T
    ): T {
        if (currentCoroutineContext()[InQueue] != null) {
            return block()
        }
        // Atomic CAP: CAS loop, cap paar nahi hoga.
        while (true) {
            val cur = waiting.get()
            if (cur >= CAP) throw QueueFull()
            if (waiting.compareAndSet(cur, cur + 1)) break
        }
        val waitingBefore = (waiting.get() - 1).coerceAtLeast(0)
        var counted = true
        try {
            if (running.get() > 0 || waitingBefore > 0) {
                runCatching { onPosition?.invoke(waitingBefore) }
            }
            return mutex.withLock {
                waiting.decrementAndGet()
                counted = false
                running.incrementAndGet()
                try {
                    withContext(InQueue()) { block() }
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
