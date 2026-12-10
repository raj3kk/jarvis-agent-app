package com.jarvis.autonomous.data

import android.content.Context
import android.content.SharedPreferences
import com.jarvis.autonomous.agent.Outbox
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.65.0-PRO (vc 130) — Mika §2 ("送达"): the Outbox
 * persistence half. The pure record + policy half is
 * [Outbox]; this file is the thin Context wrapper over a
 * dedicated SharedPreferences file (the AutomationStore
 * pattern). Every write is one flush; a corrupt file reads as
 * empty, never a crash.
 *
 * The outbox is on-device only — never synced, never in a
 * training payload.
 */
object OutboxStore {

    private const val PREFS_NAME = "jarvis_outbox"
    private const val KEY_ENTRIES = "outbox_entries"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(context: Context): List<Outbox.Entry> {
        val raw = prefs(context).getString(KEY_ENTRIES, "[]") ?: "[]"
        val out = ArrayList<Outbox.Entry>()
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val state = runCatching {
                    Outbox.DeliveryState.valueOf(obj.optString("state", "PENDING"))
                }.getOrDefault(Outbox.DeliveryState.PENDING)
                out.add(
                    Outbox.Entry(
                        id = obj.optString("id", ""),
                        messageId = obj.optString("messageId", ""),
                        title = obj.optString("title", ""),
                        body = obj.optString("body", ""),
                        state = state,
                        attempts = obj.optInt("attempts", 0),
                        createdAtMs = obj.optLong("createdAtMs", 0L),
                        updatedAtMs = obj.optLong("updatedAtMs", 0L)
                    )
                )
            }
        }
        return out.filter { it.id.isNotBlank() }
    }

    fun save(context: Context, entries: List<Outbox.Entry>) {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(
                JSONObject().apply {
                    put("id", e.id)
                    put("messageId", e.messageId)
                    put("title", e.title)
                    put("body", e.body)
                    put("state", e.state.name)
                    put("attempts", e.attempts)
                    put("createdAtMs", e.createdAtMs)
                    put("updatedAtMs", e.updatedAtMs)
                }
            )
        }
        prefs(context).edit().putString(KEY_ENTRIES, arr.toString()).apply()
    }

    /** Record a delivery BEFORE sending (de-dupe by message id). Null when the message id was already sent. */
    fun record(
        context: Context,
        runId: String,
        sequence: Int,
        messageId: String,
        title: String,
        body: String,
        nowMs: Long = System.currentTimeMillis()
    ): Outbox.Entry? {
        val current = load(context)
        val (next, entry) = Outbox.record(current, runId, sequence, messageId, title, body, nowMs)
        if (entry == null) return null
        save(context, next)
        return entry
    }

    /** Apply a state change (attempting / delivered / failed / uncertain) and persist. */
    fun update(context: Context, id: String, newState: Outbox.DeliveryState, nowMs: Long = System.currentTimeMillis()) {
        val current = load(context)
        val next = when (newState) {
            Outbox.DeliveryState.ATTEMPTING -> Outbox.markAttempting(current, id, nowMs)
            Outbox.DeliveryState.DELIVERED -> Outbox.markDelivered(current, id, nowMs)
            Outbox.DeliveryState.FAILED -> Outbox.markFailed(current, id, nowMs)
            Outbox.DeliveryState.UNCERTAIN -> Outbox.markUncertain(current, id, nowMs)
            Outbox.DeliveryState.PENDING -> current
        }
        save(context, next)
    }
}
