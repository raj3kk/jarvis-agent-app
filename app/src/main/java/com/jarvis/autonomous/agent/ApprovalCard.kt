package com.jarvis.autonomous.agent

import java.security.MessageDigest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CompletableDeferred

/** 2.3.6 L4: ek ApprovalCard — consume-once token, actionHash
 * bandha, expiry, STOP cancel, queue. Model ka confirmed=true
 * akela kabhi kaafi nahi (paisa/PUBLIC/SEND/DELETE/LOGIN sab):
 * pending na ho tab bhi pehle card banta hai aur kaam rukta hai;
 * screen tap par approve() safal ho tabhi bandha kaam ek baar
 * chalta hai (checker F1 fix 2026-12-20). */
object ApprovalGate {
    enum class Kind { MONEY, DELETE, SEND, LOGIN, PUBLIC }
    enum class Via { SCREEN_TAP, VOICE_HAAN }

    data class Request(
        val id: String,
        val kind: Kind,
        val title: String,
        val kisko: String,
        val kyaHoga: String,
        val amountText: String? = null,
        val actionHash: String,
        val expiresAtMs: Long,
    )

    enum class Faisla236 { CHALAO, CARD_BANAO_ROKO }

    /** Pure gate faisla: sensitive kaam sirf tab chale jab isi
     * actionHash ka card screen tap se approve/consume ho chuka
     * ho. confirmedFlag (model/voice haan) akela kabhi nahi —
     * pehli call seedha confirmed=true aaye tab bhi roko. */
    @Suppress("UNUSED_PARAMETER") // confirmedFlag jaan-boojh kar be-asar
    fun faisla236(
        needsConfirm: Boolean,
        confirmedFlag: Boolean,
        approvalConsumedHash: String?,
        actionHash: String,
    ): Faisla236 = when {
        !needsConfirm -> Faisla236.CHALAO
        approvalConsumedHash != null &&
            approvalConsumedHash == actionHash -> Faisla236.CHALAO
        else -> Faisla236.CARD_BANAO_ROKO
    }

    fun hashOf(tool: String, canonicalArgs: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("$tool|$canonicalArgs".toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }.take(32)
    }

    private var pending: Request? = null
    private val queue = ArrayDeque<Request>()
    private var counter = 0L
    // Approve hone par ek baar chalne wala bandha kaam (id -> kaam).
    private val work = mutableMapOf<String, suspend () -> String>()
    // 2.3.9 checker B2/M1: plan handler (DELEGATE/HIDDEN risky)
    // screen-tap ka intezaar karta hai — approve par bandha kaam
    // waiter ko true karta hai; reject/expire/STOP par yahan se
    // false. Voice haan waiter ko kabhi nahi kholta.
    private val waiters = mutableMapOf<String, CompletableDeferred<Boolean>>()

    private val _pendingFlow = MutableStateFlow<Request?>(null)
    /** UI host isi ko dekhta hai — card screen par asal dikhe. */
    val pendingFlow: StateFlow<Request?> = _pendingFlow.asStateFlow()

    private fun publish() {
        _pendingFlow.value = pending
    }

    @Synchronized
    fun request(
        kind: Kind, title: String, kisko: String, kyaHoga: String,
        tool: String, canonicalArgs: String, amountText: String? = null,
        nowMs: Long = System.currentTimeMillis(), ttlMs: Long = 5 * 60_000L,
    ): Request {
        expire(nowMs)
        val hash = hashOf(tool, canonicalArgs)
        // Wahi kaam dobara maanga jaye (model retry) to wahi card
        // wapas — queue me nakal nahi, doosri haan ka chhed nahi.
        (listOfNotNull(pending) + queue)
            .firstOrNull { it.actionHash == hash && it.kind == kind }
            ?.let { return it }
        counter++
        val req = Request(
            id = "appr-$nowMs-$counter", kind = kind, title = title,
            kisko = kisko, kyaHoga = kyaHoga, amountText = amountText,
            actionHash = hash,
            expiresAtMs = nowMs + ttlMs,
        )
        if (pending == null) pending = req else queue.addLast(req)
        publish()
        return req
    }

    /** Card ke saath asal kaam bandho — approve safal hone par
     * host takeWork() se ek hi baar uthayega. */
    @Synchronized
    fun registerWork(id: String, kaam: suspend () -> String) {
        work[id] = kaam
    }

    /** Handler ke liye intezaar bandho: approve+bandha kaam
     * chale tabhi true (kaam khud waiter pura kare), reject/
     * expire/STOP par false. Ek card ek waiter. */
    @Synchronized
    fun waiter(id: String): CompletableDeferred<Boolean> =
        waiters.getOrPut(id) { CompletableDeferred() }

    private fun waiterNa(id: String) {
        waiters.remove(id)?.complete(false)
    }

    /** Bandha kaam ek baar uthao (consume) — dobara null. */
    @Synchronized
    fun takeWork(id: String): (suspend () -> String)? = work.remove(id)

    @Synchronized fun pending(nowMs: Long = System.currentTimeMillis()): Request? {
        expire(nowMs)
        publish()
        return pending
    }

    /** F5: expire loop — queue se utha request khud expired ho
     * to use bhi hatao, jab tak zinda pending na mile. Expired
     * approval kabhi approve nahi hoga. */
    private fun expire(nowMs: Long) {
        while (pending != null && pending!!.expiresAtMs < nowMs) {
            work.remove(pending!!.id)
            waiterNa(pending!!.id)
            pending = queue.removeFirstOrNull()
        }
        // Queue ke andar ke expired bhi saaf (beech wale bhi).
        val mare = queue.filter { it.expiresAtMs < nowMs }
        if (mare.isNotEmpty()) {
            mare.forEach { work.remove(it.id); waiterNa(it.id) }
            queue.removeAll(mare.toSet())
        }
    }

    /** Ek baar consume; galat id/hash/via/expired = mana.
     * Paisa/PUBLIC voice haan akela kabhi nahi. */
    @Synchronized
    fun approve(
        id: String, actionHash: String, via: Via,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean {
        expire(nowMs)
        val p = pending ?: run { publish(); return false }
        if (p.expiresAtMs < nowMs) { publish(); return false }
        if (p.id != id || p.actionHash != actionHash) return false
        // 2.3.8 L3: har sensitive kaam (paisa/send/delete/
        // login/public) screen tap se hi pakka — voice haan
        // ya model confirmed akela kabhi nahi. STOP stopAll().
        if (via != Via.SCREEN_TAP) return false
        pending = queue.removeFirstOrNull()
        expire(nowMs)
        publish()
        return true
    }

    /** Model confirmed=true akela kabhi kaafi nahi — hamesha false. */
    @Synchronized
    fun confirmedTrueKaafiHai(): Boolean = false

    @Synchronized fun reject(id: String): Boolean {
        if (pending?.id != id) return false
        work.remove(id)
        waiterNa(id)
        pending = queue.removeFirstOrNull()
        expire(System.currentTimeMillis())
        publish()
        return true
    }

    /** STOP = pending + queue + bandha kaam sab cancel. */
    @Synchronized fun stopAll() {
        pending = null
        queue.clear()
        work.clear()
        waiters.values.forEach { it.complete(false) }
        waiters.clear()
        publish()
    }

    @Synchronized fun resetForTest() = stopAll()
}
