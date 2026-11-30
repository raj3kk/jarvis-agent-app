package com.jarvis.autonomous.data

import android.content.Context
import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * F16 (1.28.0) — EventSyncClient: ships the on-device event log to the
 * hub, redacted kinds ONLY. The log itself never leaves the phone
 * before this sender runs (JarvisEventLog.kt:51-56).
 *
 * Endpoint: POST /api/sync, the hub route that already exists
 * (hub.ts handleSync). Auth is the /api/sync
 * body-field scheme, NOT the MemoryClient header scheme: the JSON body
 * carries device_id / table / rows / last_seq / nonce / ts / sig, and
 * sig is Ed25519 over the canonical
 * `device_id\nnonce\nts\nrawRowsJson` where rawRowsJson is the exact
 * JSON string of the rows array (the server re-serializes the parsed
 * rows with JSON.stringify and verifies against that — so the rows
 * string signed here must be byte-identical to what the server
 * re-serializes; see syncPayloadRaw).
 *
 * Table: the plan (§4.5) names a D1 `jarvis_events` table, but NO
 * server code accepts an "events" table — sync.ts accepts
 * "traces" | "counters" only, and an unknown table would fall into
 * the counters branch. So events travel as `table: "traces"` rows
 * with kind "jarvis_event" and a detail object
 * {event_id, turn_id, action, result, verdict, screen_meaning, ts_ms}.
 * A server-side jarvis_events table is still owed if the hub wants
 * these rows in their own table; this sender does not invent one.
 *
 * Privacy (JarvisEventLog.kt:56-60 is the authority): the stored
 * events already carry NO command text, NO step args, NO doc content
 * and NO raw URLs with query strings — only the action kind, the
 * result code, the verdict code and a short screen meaning, all
 * already passed through SensitiveRedactor at log time. The sender
 * re-sanitizes every field on the way out anyway (eventToRow):
 * action/result/verdict/turn_id go through SensitiveRedactor.redact,
 * screen_meaning through sanitizeForLog (sensitive-word redact +
 * URL query strip). A field that turns sensitive is replaced, never
 * dropped silently — the event row still ships, redacted.
 *
 * Cursor (no resend): filesDir/event-sync-cursor.json holds
 * {lastTsMs, lastEventId} — the last event the hub accepted. The
 * file is written atomically (tmp + rename + fsync, same shape as
 * JarvisEventLog's own writes). A failed batch never advances the
 * cursor, so its lines stay pending for the next run. The cursor is
 * a plain file, not a Jarvis Store section, so sync works before
 * migration too; the Store holds only the log index, not sync state.
 *
 * Entry point: syncPendingEvents() — ONE public suspend fun, called
 * by the parent from the foreground service (Wi-Fi/idle trigger lives
 * there, not here). Sends in small batches (BATCH_SIZE); a batch the
 * hub accepts only partially (accepted < sent) is treated as failed
 * and stays pending.
 */
class EventSyncClient(private val context: Context) {

    sealed class SyncOutcome {
        data class Ok(val sent: Int) : SyncOutcome()
        data class Err(val reason: String, val sent: Int = 0) : SyncOutcome()
        object NothingPending : SyncOutcome()
    }

    data class Cursor(val lastTsMs: Long, val lastEventId: String)

    companion object {
        const val BATCH_SIZE = 20
        const val CURSOR_FILE_NAME = "event-sync-cursor.json"
        const val SYNC_TABLE = "traces"
        const val EVENT_KIND = "jarvis_event"

        /**
         * Pure: the canonical string the /api/sync signature covers.
         * Must be byte-identical to hub crypto.ts canonicalString
         * (device_id, nonce, ts, payloadRaw) with payloadRaw =
         * JSON.stringify(rows).
         */
        fun syncPayloadRaw(deviceId: String, nonce: String, ts: Long, rowsJson: String): String =
            "$deviceId\n$nonce\n$ts\n$rowsJson"

        /**
         * Pure: events still unsent after [cursor]. The log is
         * oldest-first. When the cursor id is still in the log, drop
         * everything up to and including it; when it was trimmed away
         * (500-event FIFO cap), fall back to the timestamp — anything
         * newer than the last accepted event is pending. Null cursor
         * (never synced) = everything is pending.
         */
        fun pendingEvents(
            allOldestFirst: List<JarvisEventLog.JarvisEvent>,
            cursor: Cursor?
        ): List<JarvisEventLog.JarvisEvent> {
            if (cursor == null) return allOldestFirst
            val idx = allOldestFirst.indexOfFirst { it.id == cursor.lastEventId }
            if (idx >= 0) return allOldestFirst.drop(idx + 1)
            return allOldestFirst.filter { it.tsMs > cursor.lastTsMs }
        }

        /**
         * Pure: one stored event -> one redacted sync row. Every field
         * is re-sanitized here even though JarvisEventLog already
         * redacted at write time — the sender must NEVER send
         * unredacted content, whatever the log holds.
         */
        fun eventToRow(event: JarvisEventLog.JarvisEvent): JSONObject {
            val detail = JSONObject().apply {
                put("event_id", event.id)
                put("turn_id", SensitiveRedactor.redact(event.turnId))
                put("action", SensitiveRedactor.redact(event.action))
                put("result", SensitiveRedactor.redact(event.result))
                put("verdict", SensitiveRedactor.redact(event.verdict))
                put("screen_meaning", SensitiveRedactor.sanitizeForLog(event.screenMeaning))
                put("ts_ms", event.tsMs)
            }
            return JSONObject().apply {
                put("kind", EVENT_KIND)
                put("detail", detail)
            }
        }

        /** Pure: a batch of events -> the rows array for one POST. */
        fun buildRows(events: List<JarvisEventLog.JarvisEvent>): JSONArray =
            JSONArray().apply { events.forEach { put(eventToRow(it)) } }
    }

    private val httpClient = OkHttpClient.Builder().build()
    private var lastSeq = 0L

    /**
     * ONE public entry point: send every pending event, oldest first,
     * in small batches. Returns Ok(sent) when all pending batches were
     * accepted, Err(reason, sent) when a batch failed (sent counts the
     * batches accepted before the failure — those lines are gone from
     * pending; the failed batch stays pending), NothingPending when
     * there was nothing to send. Never throws.
     */
    suspend fun syncPendingEvents(): SyncOutcome = withContext(Dispatchers.IO) {
        val deviceId = runCatching { PairingManager.deviceId(context) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return@withContext SyncOutcome.Err("device_not_paired")
        JarvisEventLog.init(context)
        val all = JarvisEventLog.recent(JarvisEventLog.MAX_EVENTS).reversed()
        if (all.isEmpty()) return@withContext SyncOutcome.NothingPending
        val pending = pendingEvents(all, loadCursor())
        if (pending.isEmpty()) return@withContext SyncOutcome.NothingPending
        var sent = 0
        for (batch in pending.chunked(BATCH_SIZE)) {
            when (val result = sendBatch(deviceId, batch)) {
                is SyncOutcome.Ok -> {
                    sent += result.sent
                    lastSeq += result.sent
                    val last = batch.last()
                    saveCursor(Cursor(last.tsMs, last.id))
                }
                is SyncOutcome.Err -> {
                    // Failed batch stays pending: cursor does not move
                    // past unsent lines.
                    return@withContext SyncOutcome.Err(result.reason, sent)
                }
                is SyncOutcome.NothingPending -> {
                    // Unreachable — batches are never empty.
                }
            }
        }
        SyncOutcome.Ok(sent)
    }

    /** One batch -> one POST /api/sync. Ok only when the hub accepted every row. */
    private fun sendBatch(deviceId: String, batch: List<JarvisEventLog.JarvisEvent>): SyncOutcome {
        val rows = buildRows(batch)
        val rowsJson = rows.toString()
        val nonceBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val nonce = nonceBytes.joinToString("") { "%02x".format(it) }
        val ts = System.currentTimeMillis()
        val canonical = syncPayloadRaw(deviceId, nonce, ts, rowsJson)
        val sig = runCatching {
            Base64.encodeToString(
                PairingManager.sign(context, canonical.toByteArray(Charsets.UTF_8)),
                Base64.NO_WRAP
            )
        }.getOrNull() ?: return SyncOutcome.Err("device_not_paired")
        val body = JSONObject().apply {
            put("device_id", deviceId)
            put("table", SYNC_TABLE)
            put("rows", rows)
            put("last_seq", lastSeq)
            put("nonce", nonce)
            put("ts", ts)
            put("sig", sig)
        }
        val request = Request.Builder()
            .url("${PairingManager.HUB_URL}/api/sync")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val json = runCatching {
            httpClient.newCall(request).execute().use { resp ->
                val text = runCatching { resp.body?.string() ?: "" }.getOrDefault("")
                runCatching { JSONObject(text) }.getOrNull()
            }
        }.getOrNull() ?: return SyncOutcome.Err("hub_no_reply")
        if (!json.optBoolean("ok", false)) {
            return SyncOutcome.Err(json.optString("error", "hub_error"))
        }
        val accepted = json.optInt("accepted", 0)
        if (accepted < batch.size) {
            // Partial accept: do NOT advance the cursor — the whole
            // batch stays pending and is re-sent next run.
            return SyncOutcome.Err("partial_accepted")
        }
        return SyncOutcome.Ok(accepted)
    }

    // ---- Cursor (filesDir/event-sync-cursor.json, atomic write) ----

    private fun cursorFile(): File =
        File(context.applicationContext.filesDir, CURSOR_FILE_NAME)

    private fun loadCursor(): Cursor? = runCatching {
        val file = cursorFile()
        if (!file.exists()) return null
        val obj = JSONObject(file.readText())
        val id = obj.optString("lastEventId", "")
        if (id.isBlank()) null else Cursor(obj.optLong("lastTsMs", 0L), id)
    }.getOrNull()

    private fun saveCursor(cursor: Cursor) {
        runCatching {
            val file = cursorFile()
            val tmp = File(file.parentFile, "$CURSOR_FILE_NAME.tmp")
            FileOutputStream(tmp).use { out ->
                val text = JSONObject().apply {
                    put("lastTsMs", cursor.lastTsMs)
                    put("lastEventId", cursor.lastEventId)
                }.toString()
                out.write(text.toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            tmp.renameTo(file)
        }
    }
}
