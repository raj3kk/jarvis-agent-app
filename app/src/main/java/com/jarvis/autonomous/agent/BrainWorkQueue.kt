package com.jarvis.autonomous.agent

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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
 *
 * 2.1.2 (D182 ek-kaam cancel gap): har entry registry me
 * (id/label/haalat) — queue me khada kaam cancel ho sakta
 * hai, chalta kaam bhi roka ja sakta hai. SDK me per-job
 * cancel nahi hai (killAll hi hai, D114) — chalta kaam
 * rokne par caller JarvisBrain.killAll() bhi chalata hai aur
 * seema user ko saaf boli jati hai (Gap212Policy.cancelLine).
 * Cancel hamesha child job par hota hai taaki parent
 * coroutine (Brain Test/chat) zinda rahe aur wajah wala
 * Failure mile — chuppi kabhi nahi.
 */
object BrainWorkQueue {

    const val CAP: Int = 20

    class QueueFull : Exception("queue_full")

    /** User ne ye kaam roka — adapter wajah wala Failure dega. */
    class QueueCancelled(val label: String) :
        CancellationException("queue_cancelled:$label")

    enum class EntryState { WAITING, RUNNING }

    data class Entry(
        val id: Long,
        val label: String,
        val state: EntryState,
        val startedAtMs: Long
    )

    private class Slot(
        val id: Long,
        val label: String,
        val startedAtMs: Long
    ) {
        @Volatile var state: EntryState = EntryState.WAITING
        @Volatile var job: Job? = null
        @Volatile var cancelRequested: Boolean = false
    }

    private val mutex = Mutex()
    private val waiting = AtomicInteger(0)
    private val running = AtomicInteger(0)
    private val nextId = AtomicLong(1L)
    private val slots = LinkedHashMap<Long, Slot>()

    /** Abhi kitne queue me khade hain (chal raha alag). */
    fun waitingCount(): Int = waiting.get()
    fun runningCount(): Int = running.get()

    /** Queue ki asal haalat — Brain Test/UI list ke liye. */
    fun snapshot(): List<Entry> = synchronized(slots) {
        slots.values.map { Entry(it.id, it.label, it.state, it.startedAtMs) }
    }

    /**
     * Ek kaam cancel karo (khada ho ya chalta). True = cancel
     * bheja gaya. Chalta kaam ho to caller ko SDK killAll bhi
     * chalana hai (per-job cancel SDK me nahi) — [cancel]
     * sirf app-parat coroutine rokta hai.
     */
    fun cancel(id: Long): Boolean {
        val slot = synchronized(slots) { slots[id] } ?: return false
        slot.cancelRequested = true
        val job = slot.job ?: return true
        job.cancel(QueueCancelled(slot.label))
        return true
    }

    /** Sabse taaza khada/chalta kaam cancel (UI ek button). */
    fun cancelLatest(): Entry? {
        val last = snapshot().lastOrNull() ?: return null
        return if (cancel(last.id)) last else null
    }

    fun isRunning(id: Long): Boolean = synchronized(slots) {
        slots[id]?.state == EntryState.RUNNING
    }

    /**
     * 2.3.3 Lane-3 parallel baant: tukde ek saath, har tukda
     * alag slot+job (registry me naam se dikhe, [cancel] se ek
     * roko to baki na mare — supervisorScope). Ek tukda fail/
     * cancel ho to wajah wala result, baki ka result pakka
     * milega; checker jod [ParallelBaant233.checkerJod] karega.
     * Ye bhaari-queue mutex se bahar hai: caller sach rakhe —
     * bhaari Brain kaam andar queue se kram se hoga, halka
     * kaam asal parallel chalega (BrainAdapter.runParallel).
     * Tab chhodne par caller scope zinda rahe to tukde nahi
     * marte; parent cancel ho to sab rukega, wajah result me.
     */
    suspend fun enqueueParallel(
        tukde: List<Pair<String, suspend () -> String>>
    ): List<ParallelBaant233.TukdaResult> {
        val baante = ParallelBaant233.baant(tukde.map { it.first })
        // baant dedupe/cap karta hai — label se asal block jodo.
        val blockByLabel = LinkedHashMap<String, suspend () -> String>()
        for ((label, block) in tukde) {
            blockByLabel.putIfAbsent(label.trim(), block)
        }
        return supervisorScope {
            val jobs = baante.map { tukda ->
                val slot = Slot(nextId.getAndIncrement(), tukda.label,
                    System.currentTimeMillis())
                slot.state = EntryState.RUNNING
                synchronized(slots) { slots[slot.id] = slot }
                val deferred = async {
                    try {
                        val text = blockByLabel.getValue(tukda.label)()
                        ParallelBaant233.TukdaResult(
                            tukda.id, tukda.label, true, text)
                    } catch (ce: CancellationException) {
                        ParallelBaant233.TukdaResult(
                            tukda.id, tukda.label, false,
                            if (slot.cancelRequested)
                                "ye tukda roka gaya tha"
                            else "ye tukda cancel ho gaya")
                    } catch (e: Exception) {
                        ParallelBaant233.TukdaResult(
                            tukda.id, tukda.label, false,
                            e.message ?: "tukda fail ho gaya")
                    } finally {
                        synchronized(slots) { slots.remove(slot.id) }
                    }
                }
                slot.job = deferred
                if (slot.cancelRequested) {
                    deferred.cancel(QueueCancelled(tukda.label))
                }
                tukda to (slot to deferred)
            }
            // Cancelled async ka await CE phenkta hai chahe andar
            // catch ho — parent zinda ho to wajah wala result
            // banao, parent hi cancel ho to CE aage jaye.
            jobs.map { (tukda, slotAndDeferred) ->
                val (slot, deferred) = slotAndDeferred
                try {
                    deferred.await()
                } catch (ce: CancellationException) {
                    if (!currentCoroutineContext().isActive) throw ce
                    ParallelBaant233.TukdaResult(
                        tukda.id, tukda.label, false,
                        if (slot.cancelRequested) "ye tukda roka gaya tha"
                        else "ye tukda cancel ho gaya")
                }
            }
        }
    }

    /** 2.1.1: saaf ek line, intezaar na ho to khaali. */
    fun positionLine(running: Int, waitingBefore: Int): String =
        Brain211Policy.positionLine(running, waitingBefore)

    /** 2.1.0 F-08: queue ke andar queue deadlock jad fix —
     *  chal rahe kaam ke andar ka nested enqueue usi lane me
     *  inline chalta hai (Mutex dobara nahi pakadta). */
    private class InQueue : AbstractCoroutineContextElement(Key) {
        companion object Key : CoroutineContext.Key<InQueue>
    }

    /**
     * Kaam queue me lagao; baari aane par chalao. [onPosition]
     * ko aage khade kaam ki ginati milti hai (0 = agla).
     * User-cancel par [QueueCancelled] aata hai — caller
     * wajah wala Failure banayega, chup nahi rahega.
     */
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
        val slot = Slot(nextId.getAndIncrement(), label,
            System.currentTimeMillis())
        synchronized(slots) { slots[slot.id] = slot }
        val counted = java.util.concurrent.atomic.AtomicBoolean(true)
        try {
            if (running.get() > 0 || waitingBefore > 0) {
                runCatching { onPosition?.invoke(waitingBefore) }
            }
            // Child job: user-cancel sirf is kaam ko roke,
            // parent (chat/Brain Test) zinda rahe.
            return coroutineScope {
                val child = async {
                    mutex.withLock {
                        waiting.decrementAndGet()
                        counted.set(false)
                        running.incrementAndGet()
                        slot.state = EntryState.RUNNING
                        try {
                            withContext(InQueue()) { block() }
                        } finally {
                            running.decrementAndGet()
                        }
                    }
                }
                slot.job = child
                if (slot.cancelRequested) {
                    child.cancel(QueueCancelled(label))
                }
                child.await()
            }
        } catch (ce: CancellationException) {
            // Cancel hua kaam queue ginati bigade nahi.
            if (counted.get() && waiting.get() > 0) waiting.decrementAndGet()
            if (slot.cancelRequested) throw QueueCancelled(label)
            throw ce
        } finally {
            synchronized(slots) { slots.remove(slot.id) }
        }
    }
}
