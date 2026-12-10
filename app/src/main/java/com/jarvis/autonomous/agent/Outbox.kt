package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — Mika §2 ("送达"): Outbox delivery ledger.
 *
 * Every run result / notification is written to the outbox
 * BEFORE sending; the same delivery number is never sent twice;
 * an uncertain delivery is marked Uncertain and is NOT
 * auto-resent (the user is told). Channel results are sent once
 * with an acceptance ack; duplicates by message id are
 * de-duplicated.
 *
 * Pure record + policy half: [Outbox] holds the entries, the
 * [com.jarvis.autonomous.data.OutboxStore] persists them.
 *
 * Pure Kotlin — no Android imports.
 */
object Outbox {

    enum class DeliveryState { PENDING, ATTEMPTING, DELIVERED, FAILED, UNCERTAIN }

    data class Entry(
        /** Stable per delivery: run id + "|" + sequence. */
        val id: String,
        /** De-dupe key: the channel message id (or "" when none). */
        val messageId: String,
        val title: String,
        /** The delivery text — the outbox is on-device only, never synced. */
        val body: String,
        val state: DeliveryState,
        val attempts: Int,
        val createdAtMs: Long,
        val updatedAtMs: Long
    )

    /** Max entries kept (oldest terminal entries drop first). */
    const val MAX_ENTRIES = 50

    /** Stable delivery id. */
    fun entryId(runId: String, sequence: Int): String = "$runId|$sequence"

    /** Record a delivery BEFORE sending (Pending). A duplicate message id is refused (never sent twice). */
    fun record(
        entries: List<Entry>,
        runId: String,
        sequence: Int,
        messageId: String,
        title: String,
        body: String,
        nowMs: Long
    ): Pair<List<Entry>, Entry?> {
        if (messageId.isNotBlank() && entries.any { it.messageId == messageId }) {
            return entries to null
        }
        val entry = Entry(
            id = entryId(runId, sequence),
            messageId = messageId,
            title = title,
            body = body,
            state = DeliveryState.PENDING,
            attempts = 0,
            createdAtMs = nowMs,
            updatedAtMs = nowMs
        )
        val kept = (listOf(entry) + entries).take(MAX_ENTRIES)
        return kept to entry
    }

    /** Mark an attempt started (attempt count grows; the delivery number never changes). */
    fun markAttempting(entries: List<Entry>, id: String, nowMs: Long): List<Entry> =
        entries.map {
            if (it.id == id) it.copy(state = DeliveryState.ATTEMPTING, attempts = it.attempts + 1, updatedAtMs = nowMs)
            else it
        }

    /** Mark delivered (terminal). */
    fun markDelivered(entries: List<Entry>, id: String, nowMs: Long): List<Entry> =
        entries.map {
            if (it.id == id) it.copy(state = DeliveryState.DELIVERED, updatedAtMs = nowMs) else it
        }

    /** Mark failed (terminal — the user is told; a retry is a NEW delivery with a new id). */
    fun markFailed(entries: List<Entry>, id: String, nowMs: Long): List<Entry> =
        entries.map {
            if (it.id == id) it.copy(state = DeliveryState.FAILED, updatedAtMs = nowMs) else it
        }

    /**
     * Mark uncertain (the send may or may not have landed).
     * UNCERTAIN is NEVER auto-resent — the entry stays
     * uncertain until the user decides; a retry must be a new
     * delivery the user asked for.
     */
    fun markUncertain(entries: List<Entry>, id: String, nowMs: Long): List<Entry> =
        entries.map {
            if (it.id == id) it.copy(state = DeliveryState.UNCERTAIN, updatedAtMs = nowMs) else it
        }

    /** True when [id] may be (re)sent: only PENDING / FAILED entries, never DELIVERED / UNCERTAIN / ATTEMPTING. */
    fun maySend(entries: List<Entry>, id: String): Boolean {
        val entry = entries.firstOrNull { it.id == id } ?: return false
        return entry.state == DeliveryState.PENDING || entry.state == DeliveryState.FAILED
    }

    /** Deliveries still owed (pending or attempting). */
    fun pending(entries: List<Entry>): List<Entry> =
        entries.filter { it.state == DeliveryState.PENDING || it.state == DeliveryState.ATTEMPTING }
}
