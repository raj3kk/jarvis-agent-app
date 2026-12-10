package com.jarvis.autonomous.data

import com.jarvis.autonomous.agent.RunInbox
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.65.0-PRO (vc 130) — the persisted RunInbox (§4.1).
 * One record per steered/parked/waiting run, kept in a JarvisStore
 * section. Pure JSON encode/decode — the engine owns the Store
 * IO, this object only encodes, decodes, and caps the list.
 */
object RunInboxStore {

    /** The inbox keeps at most this many records (oldest terminal records drop first). */
    const val MAX_RECORDS = 20

    /** Encode an inbox to its Store JSON ("" when empty). */
    fun toJson(inbox: RunInbox.Inbox): String {
        if (inbox.runs.isEmpty()) return ""
        return JSONObject().apply {
            put("runs", JSONArray().apply {
                for (record in inbox.runs) {
                    put(JSONObject().apply {
                        put("id", record.id)
                        put("goal", record.goal)
                        put("origin", record.origin)
                        put("state", record.state.name)
                        put("createdAtMs", record.createdAtMs)
                        put("updatedAtMs", record.updatedAtMs)
                        if (record.answer != null) put("answer", record.answer)
                        if (record.reason != null) put("reason", record.reason)
                    })
                }
            })
        }.toString()
    }

    /** Decode Store JSON back to an inbox (empty inbox on blank/malformed — never throws). */
    fun fromJson(json: String?): RunInbox.Inbox {
        if (json.isNullOrBlank()) return RunInbox.Inbox()
        return runCatching {
            val root = JSONObject(json)
            val arr = root.optJSONArray("runs") ?: return RunInbox.Inbox()
            val runs = ArrayList<RunInbox.RunRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val state = runCatching {
                    RunInbox.RunState.valueOf(obj.optString("state", "PAUSED"))
                }.getOrDefault(RunInbox.RunState.PAUSED)
                runs.add(
                    RunInbox.RunRecord(
                        id = obj.optString("id", ""),
                        goal = obj.optString("goal", ""),
                        origin = obj.optString("origin", "ui"),
                        state = state,
                        createdAtMs = obj.optLong("createdAtMs", 0L),
                        updatedAtMs = obj.optLong("updatedAtMs", 0L),
                        answer = if (obj.has("answer")) obj.optString("answer") else null,
                        reason = if (obj.has("reason")) obj.optString("reason") else null
                    )
                )
            }
            RunInbox.Inbox(runs.filter { it.id.isNotBlank() })
        }.getOrDefault(RunInbox.Inbox())
    }

    /** Cap the inbox (terminal records drop first, oldest first). */
    fun cap(inbox: RunInbox.Inbox): RunInbox.Inbox {
        if (inbox.runs.size <= MAX_RECORDS) return inbox
        val live = inbox.runs.filter { it.state in setOf(RunInbox.RunState.RUNNING, RunInbox.RunState.WAITING_USER, RunInbox.RunState.PAUSED) }
        val terminal = inbox.runs.filter { it !in live }
        val keepTerminal = terminal.takeLast((MAX_RECORDS - live.size).coerceAtLeast(0))
        return RunInbox.Inbox(live + keepTerminal)
    }
}
