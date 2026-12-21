package com.jarvis.autonomous.data

import android.content.Context
import android.util.Base64
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Google client (Track E #27) — signed calls to the hub's direct
 * Google OAuth routes (oauth/google/start, api/google/...).
 *
 * Auth mirrors DocConfirmClient / docs.ts `authorizeDocsRequest`:
 * headers x-device-id / x-nonce / x-ts / x-signature, signature
 * covers `device_id + "\n" + nonce + "\n" + ts + "\n" + payloadRaw`.
 * GET routes sign the path + query string; POST routes sign the
 * sorted-keys JSON of the body (DocConfirmClient.sortedJson).
 *
 * The app NEVER holds Google tokens: the hub stores them encrypted
 * in D1 (google_tokens) and calls Google. No token value is ever
 * logged or returned to the UI — status carries email + scopes only.
 * No new Android permission: INTERNET already declared; the consent
 * URL opens in the browser via ACTION_VIEW / openUrlOrDeepLink
 * (existing pattern, no WebView).
 */
object GoogleClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    sealed interface StatusResult {
        data class Ok(val connected: Boolean, val configured: Boolean, val email: String?, val scopes: String?) : StatusResult
        data class Err(val message: String) : StatusResult
    }

    sealed interface SendResult {
        data class Ok(val messageId: String) : SendResult
        data class Err(val message: String) : SendResult
    }

    data class GmailMessage(val id: String, val subject: String, val from: String, val date: String, val snippet: String, val body: String)

    sealed interface ReadResult {
        data class Ok(val messages: List<GmailMessage>) : ReadResult
        data class Err(val message: String) : ReadResult
    }

    data class DriveFile(val id: String, val name: String, val mimeType: String, val text: String?, val contentNote: String?)

    sealed interface DriveResult {
        data class Ok(val file: DriveFile) : DriveResult
        data class Err(val message: String) : DriveResult
    }

    // R4.8 (U27) — Drive upload + Calendar results. The hub returns
    // {ok, file: {id, name, mimeType}} and {ok, event(s)} with
    // CalendarEventSummary {id, summary, start, end, htmlLink?}
    // (google.ts). The app never holds Google tokens — same
    // device-signed pattern as the rest of this file.
    data class DriveUploadFile(val id: String, val name: String, val mimeType: String)

    sealed interface DriveUploadResult {
        data class Ok(val file: DriveUploadFile) : DriveUploadResult
        data class Err(val message: String) : DriveUploadResult
    }

    data class CalendarEvent(val id: String, val summary: String, val start: String, val end: String, val htmlLink: String?)

    sealed interface CalendarListResult {
        data class Ok(val events: List<CalendarEvent>) : CalendarListResult
        data class Err(val message: String) : CalendarListResult
    }

    sealed interface CalendarCreateResult {
        data class Ok(val event: CalendarEvent) : CalendarCreateResult
        data class Err(val message: String) : CalendarCreateResult
    }

    /**
     * R4.6 (D-R18) — content idempotency key: SHA-256 hex of
     * "to\nsubject\nbody" — byte-identical to the hub's
     * contentIdempotencyKey (src/idempotency.ts). A double-tap on
     * the same mail is the same key, so the hub dedupes it; a
     * retry reuses the same key trivially. A random UUID per tap
     * would NOT dedupe (two taps = two UUIDs) — that is why the
     * brief's UUID letter was deviated from (BUILD_NOTES §6).
     */
    fun idempotencyKey(to: String, subject: String, body: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest("$to\n$subject\n$body".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    /** R4.8 — server Drive upload cap (google.ts DRIVE_UPLOAD_MAX_BYTES). */
    const val DRIVE_UPLOAD_MAX_BYTES = 1024 * 1024

    private fun signedHeaders(context: Context, payloadRaw: String): Map<String, String>? {
        val deviceId = runCatching { PairingManager.deviceId(context) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        val nonceBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val nonce = nonceBytes.joinToString("") { "%02x".format(it) }
        val ts = System.currentTimeMillis()
        val canonical = "$deviceId\n$nonce\n$ts\n$payloadRaw"
        val sig = runCatching {
            Base64.encodeToString(
                PairingManager.sign(context, canonical.toByteArray(Charsets.UTF_8)),
                Base64.NO_WRAP
            )
        }.getOrNull() ?: return null
        return mapOf(
            "x-device-id" to deviceId,
            "x-nonce" to nonce,
            "x-ts" to ts.toString(),
            "x-signature" to sig
        )
    }

    private fun deviceIdOrNull(context: Context): String? =
        runCatching { PairingManager.deviceId(context) }.getOrNull()?.takeIf { it.isNotBlank() }

    private suspend fun getSigned(context: Context, pathAndQuery: String): JSONObject? {
        val headers = signedHeaders(context, pathAndQuery) ?: return null
        val request = Request.Builder()
            .url("${PairingManager.HUB_URL}$pathAndQuery")
            .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
            .get()
            .build()
        return withContext(Dispatchers.IO) {
            runCatching {
                httpClient.newCall(request).execute().use { resp ->
                    val text = runCatching { resp.body?.string() ?: "" }.getOrDefault("")
                    runCatching { JSONObject(text) }.getOrNull()
                }
            }.getOrNull()
        }
    }

    private suspend fun postSigned(context: Context, path: String, body: JSONObject, extraHeaders: Map<String, String> = emptyMap()): JSONObject? {
        val headers = signedHeaders(context, DocConfirmClient.sortedJson(body)) ?: return null
        val request = Request.Builder()
            .url("${PairingManager.HUB_URL}$path")
            .apply {
                headers.forEach { (k, v) -> addHeader(k, v) }
                extraHeaders.forEach { (k, v) -> addHeader(k, v) }
            }
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        return withContext(Dispatchers.IO) {
            runCatching {
                httpClient.newCall(request).execute().use { resp ->
                    val text = runCatching { resp.body?.string() ?: "" }.getOrDefault("")
                    runCatching { JSONObject(text) }.getOrNull()
                }
            }.getOrNull()
        }
    }

    private fun hubError(json: JSONObject?): String {
        if (json == null) return "Hub se jawab nahi mila — pairing ya network check karo."
        return when (val err = json.optString("error", "")) {
            "google_not_connected" -> "Google connect nahi hai — AI Brain > Google — Gmail & Drive me Connect dabao."
            "google_oauth_not_configured" -> "Hub par Google OAuth configure nahi hai — abhi setup baaki hai."
            "google_token_decrypt_failed" -> "Google tokens dobara connect karne honge — AI Brain > Google me Connect dabao."
            // R4.8 — scope trap, live-proven: the old token is
            // drive.readonly, so Drive write / Calendar need a NEW
            // consent. The hub's detail already says this; the
            // mapping keeps the line short and actionable.
            "google_reconnect_required" -> "Google dobara connect karna hoga (naya permission) — AI Brain > Google me Connect dabao, purana token read-only chalta rahega."
            "" -> json.optString("detail", "Google call fail hua.")
            else -> json.optString("detail", err).take(200)
        }
    }

    /** GET /api/google/status — connected state for the consent card. */
    suspend fun getStatus(context: Context): StatusResult {
        val deviceId = deviceIdOrNull(context) ?: return StatusResult.Err("Device paired nahi hai — pehle pairing karo.")
        val json = getSigned(context, "/api/google/status?device_id=$deviceId")
            ?: return StatusResult.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        if (!json.optBoolean("ok", false)) return StatusResult.Err(hubError(json))
        return StatusResult.Ok(
            connected = json.optBoolean("connected", false),
            configured = json.optBoolean("configured", false),
            email = json.optString("email", "").takeIf { it.isNotBlank() },
            scopes = json.optString("scopes", "").takeIf { it.isNotBlank() }
        )
    }

    /** GET /oauth/google/start — returns the Google consent URL to open in the browser. */
    suspend fun getStartUrl(context: Context): String? {
        val deviceId = deviceIdOrNull(context) ?: return null
        val json = getSigned(context, "/oauth/google/start?device_id=$deviceId") ?: return null
        if (!json.optBoolean("ok", false)) return null
        return json.optString("auth_url", "").takeIf { it.isNotBlank() }
    }

    sealed interface NativeCodeResult {
        data class Ok(val email: String?) : NativeCodeResult
        data class Err(val message: String) : NativeCodeResult
    }

    /**
     * POST /api/google/native-code (1.36.4) — exchanges an
     * Android-issued server auth code (Credential Manager +
     * Authorization API) for the hub-stored tokens. The hub variant
     * exchanges WITHOUT `redirect_uri` (Android codes are exchanged
     * with it omitted — sending the web callback URI returns
     * `redirect_uri_mismatch`); see BUILD_NOTES §4 for the hub
     * contract. A `not_found` error means the hub endpoint is not
     * deployed yet — reported honestly, never faked as connected.
     * The app never holds Google tokens (same as the web flow).
     */
    suspend fun postNativeCode(context: Context, code: String): NativeCodeResult {
        val deviceId = deviceIdOrNull(context)
            ?: return NativeCodeResult.Err("Device paired nahi hai — pehle pairing karo.")
        val body = JSONObject().put("device_id", deviceId).put("code", code)
        val json = postSigned(context, "/api/google/native-code", body)
            ?: return NativeCodeResult.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        if (!json.optBoolean("ok", false)) {
            if (json.optString("error", "") == "not_found") {
                return NativeCodeResult.Err("Hub update baaki hai — server par native sign-in endpoint abhi live nahi hua (hub v38). Browser se connect karo.")
            }
            return NativeCodeResult.Err(hubError(json))
        }
        return NativeCodeResult.Ok(json.optString("email", "").takeIf { it.isNotBlank() })
    }

    /** POST /api/google/revoke — disconnects (hub revokes at Google + deletes the stored row). */
    suspend fun revoke(context: Context): Boolean {
        val deviceId = deviceIdOrNull(context) ?: return false
        val body = JSONObject().put("device_id", deviceId)
        val json = postSigned(context, "/api/google/revoke", body) ?: return false
        return json.optBoolean("ok", false)
    }

    /** POST /api/google/gmail/send (agent step GMAIL_SEND). */
    suspend fun gmailSend(context: Context, to: String, subject: String, body: String): SendResult {
        val deviceId = deviceIdOrNull(context)
            ?: return SendResult.Err("Device paired nahi hai — pehle pairing karo.")
        val jsonBody = JSONObject()
            .put("device_id", deviceId)
            .put("to", to)
            .put("subject", subject)
            .put("body", body)
        // R4.6 — Idempotency-Key: the content hash (same canonical
        // form as the hub). A double-tap sends the same key, so the
        // hub returns the first send (deduped:true) and sends no
        // second mail. The key is a hash, never the mail content.
        val json = postSigned(
            context,
            "/api/google/gmail/send",
            jsonBody,
            mapOf("Idempotency-Key" to idempotencyKey(to, subject, body))
        )
            ?: return SendResult.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        if (!json.optBoolean("ok", false)) return SendResult.Err(hubError(json))
        return SendResult.Ok(json.optString("id", ""))
    }

    /** GET /api/google/gmail/messages (agent step GMAIL_READ). */
    suspend fun gmailRead(context: Context, q: String?, maxResults: Int): ReadResult {
        val deviceId = deviceIdOrNull(context)
            ?: return ReadResult.Err("Device paired nahi hai — pehle pairing karo.")
        val query = buildString {
            append("/api/google/gmail/messages?device_id=$deviceId")
            if (!q.isNullOrBlank()) append("&q=${java.net.URLEncoder.encode(q, "UTF-8")}")
            append("&max_results=$maxResults")
        }
        val json = getSigned(context, query)
            ?: return ReadResult.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        if (!json.optBoolean("ok", false)) return ReadResult.Err(hubError(json))
        val messages = mutableListOf<GmailMessage>()
        val arr = json.optJSONArray("messages") ?: return ReadResult.Ok(messages)
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            messages.add(
                GmailMessage(
                    id = m.optString("id", ""),
                    subject = m.optString("subject", ""),
                    from = m.optString("from", ""),
                    date = m.optString("date", ""),
                    snippet = m.optString("snippet", ""),
                    body = m.optString("body", "")
                )
            )
        }
        return ReadResult.Ok(messages)
    }

    /** GET /api/google/drive/files/:id (agent step DRIVE_READ). */
    suspend fun driveRead(context: Context, fileId: String): DriveResult {
        val deviceId = deviceIdOrNull(context)
            ?: return DriveResult.Err("Device paired nahi hai — pehle pairing karo.")
        val encoded = java.net.URLEncoder.encode(fileId, "UTF-8")
        val json = getSigned(context, "/api/google/drive/files/$encoded?device_id=$deviceId")
            ?: return DriveResult.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        if (!json.optBoolean("ok", false)) return DriveResult.Err(hubError(json))
        val f = json.optJSONObject("file") ?: return DriveResult.Err("Drive file ka jawab adhoora aaya.")
        return DriveResult.Ok(
            DriveFile(
                id = f.optString("id", fileId),
                name = f.optString("name", fileId),
                mimeType = f.optString("mimeType", ""),
                text = f.optString("text", "").takeIf { f.has("text") && !f.isNull("text") },
                contentNote = f.optString("content_note", "").takeIf { it.isNotBlank() }
            )
        )
    }

    // ---- 1.90.0 (vc155) — Drive list/search + billing ready ----

    data class DriveFileSummary(
        val id: String, val name: String, val mimeType: String,
        val modifiedTime: String, val size: Long?
    )

    sealed interface DriveListResult {
        data class Ok(val files: List<DriveFileSummary>) : DriveListResult
        data class Err(val message: String) : DriveListResult
    }

    /**
     * GET /api/google/drive/files — user ke apne OAuth token se
     * list/search (hub v63). Google juda na ho to imaandaar
     * error; fake connected/list kabhi nahi.
     */
    suspend fun driveList(context: Context, q: String?, maxResults: Int): DriveListResult {
        val deviceId = deviceIdOrNull(context)
            ?: return DriveListResult.Err("Device paired nahi hai — pehle pairing karo.")
        val clean = GmailDriveActivity.cleanQuery(q ?: "")
        val query = buildString {
            append("/api/google/drive/files?device_id=$deviceId")
            if (clean.isNotBlank()) append("&q=${java.net.URLEncoder.encode(clean, "UTF-8")}")
            append("&max_results=${GmailDriveActivity.clampDriveResults(maxResults)}")
        }
        val json = getSigned(context, query)
            ?: return DriveListResult.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        if (!json.optBoolean("ok", false)) return DriveListResult.Err(hubError(json))
        val files = mutableListOf<DriveFileSummary>()
        val arr = json.optJSONArray("files") ?: return DriveListResult.Ok(files)
        for (i in 0 until arr.length()) {
            val f = arr.optJSONObject(i) ?: continue
            files.add(
                DriveFileSummary(
                    id = f.optString("id", ""),
                    name = f.optString("name", ""),
                    mimeType = f.optString("mimeType", ""),
                    modifiedTime = f.optString("modifiedTime", ""),
                    size = if (f.has("size") && !f.isNull("size")) f.optLong("size") else null
                )
            )
        }
        return DriveListResult.Ok(files.filter { it.id.isNotBlank() })
    }

    sealed interface BillingReadyResult {
        data class Ok(val ready: GmailDriveActivity.BillingReady) : BillingReadyResult
        data class Err(val message: String) : BillingReadyResult
    }

    /**
     * GET /api/billing/ready-state — VPA value kabhi nahi aati,
     * sirf configured hai ya nahi; activation gated imaandaar.
     */
    suspend fun billingReadyState(context: Context): BillingReadyResult {
        val deviceId = deviceIdOrNull(context)
            ?: return BillingReadyResult.Err("Device paired nahi hai — pehle pairing karo.")
        val json = getSigned(context, "/api/billing/ready-state?device_id=$deviceId")
            ?: return BillingReadyResult.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        if (!json.optBoolean("ok", false)) {
            return BillingReadyResult.Err(json.optString("detail", "Billing haalat nahi mili."))
        }
        // 2.4.6: field gayab = unknown (Err), false jhooth nahi.
        if (!json.has("vpa_configured") ||
            json.isNull("vpa_configured") ||
            json.opt("vpa_configured") !is Boolean) {
            return BillingReadyResult.Err(
                "Billing haalat adhoori aayi — vpa_configured gayab.")
        }
        val gates = mutableListOf<Pair<String, String>>()
        val arr = json.optJSONArray("gates")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val g = arr.optJSONObject(i) ?: continue
                gates.add(g.optString("gate", "") to g.optString("status", ""))
            }
        }
        return BillingReadyResult.Ok(
            GmailDriveActivity.BillingReady(
                vpaConfigured = json.optBoolean("vpa_configured", false),
                activation = json.optString("activation", "gated"),
                launch = json.optString("launch", "GATED"),
                note = json.optString("note", ""),
                gates = gates.filter { it.first.isNotBlank() }
            )
        )
    }

    // ---- R4.8 (U27) — Drive write + Calendar (device-signed) ----

    /**
     * POST /api/google/drive/upload — multipart upload via the hub.
     * Scope trap: needs the drive.file scope; the old drive.readonly
     * token gets google_reconnect_required (hubError maps it to the
     * re-consent line). The 1 MB cap is enforced here too, before
     * any bytes leave the phone — the hub enforces the same cap.
     * A reconnect failure is reported honestly, never faked as a
     * successful upload.
     */
    suspend fun driveUpload(context: Context, name: String, mimeType: String, content: ByteArray): DriveUploadResult {
        val deviceId = deviceIdOrNull(context)
            ?: return DriveUploadResult.Err("Device paired nahi hai — pehle pairing karo.")
        if (name.isBlank() || name.length > 255) {
            return DriveUploadResult.Err("File ka naam chahiye (max 255 chars).")
        }
        if (content.size > DRIVE_UPLOAD_MAX_BYTES) {
            return DriveUploadResult.Err("File bahut badi hai — Drive upload max 1 MB hai.")
        }
        val body = JSONObject()
            .put("device_id", deviceId)
            .put("name", name)
            .put("mime_type", mimeType.ifBlank { "application/octet-stream" })
            .put("content_base64", Base64.encodeToString(content, Base64.NO_WRAP))
        val json = postSigned(context, "/api/google/drive/upload", body)
            ?: return DriveUploadResult.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        if (!json.optBoolean("ok", false)) return DriveUploadResult.Err(hubError(json))
        val f = json.optJSONObject("file") ?: return DriveUploadResult.Err("Drive upload ka jawab adhoora aaya.")
        return DriveUploadResult.Ok(
            DriveUploadFile(
                id = f.optString("id", ""),
                name = f.optString("name", name),
                mimeType = f.optString("mimeType", mimeType)
            )
        )
    }

    private fun parseCalendarEvent(o: JSONObject): CalendarEvent {
        return CalendarEvent(
            id = o.optString("id", ""),
            summary = o.optString("summary", "(no title)"),
            start = o.optString("start", ""),
            end = o.optString("end", ""),
            htmlLink = o.optString("htmlLink", "").takeIf { it.isNotBlank() }
        )
    }

    /** GET /api/google/calendar/events — upcoming events, soonest first. */
    suspend fun calendarList(context: Context, maxResults: Int = 10): CalendarListResult {
        val deviceId = deviceIdOrNull(context)
            ?: return CalendarListResult.Err("Device paired nahi hai — pehle pairing karo.")
        val json = getSigned(context, "/api/google/calendar/events?device_id=$deviceId&max_results=$maxResults")
            ?: return CalendarListResult.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        if (!json.optBoolean("ok", false)) return CalendarListResult.Err(hubError(json))
        val events = mutableListOf<CalendarEvent>()
        val arr = json.optJSONArray("events") ?: return CalendarListResult.Ok(events)
        for (i in 0 until arr.length()) {
            val m = arr.optJSONObject(i) ?: continue
            events.add(parseCalendarEvent(m))
        }
        return CalendarListResult.Ok(events)
    }

    /**
     * POST /api/google/calendar/events — create an event. start/end
     * are RFC 3339 date-times (the hub validates them). Needs the
     * calendar.events scope — old token → re-consent line (hubError).
     */
    suspend fun calendarCreate(context: Context, summary: String, start: String, end: String, description: String? = null): CalendarCreateResult {
        val deviceId = deviceIdOrNull(context)
            ?: return CalendarCreateResult.Err("Device paired nahi hai — pehle pairing karo.")
        if (summary.isBlank() || summary.length > 500) {
            return CalendarCreateResult.Err("Event ka title chahiye (max 500 chars).")
        }
        val body = JSONObject()
            .put("device_id", deviceId)
            .put("summary", summary)
            .put("start", start)
            .put("end", end)
        if (!description.isNullOrBlank()) body.put("description", description)
        val json = postSigned(context, "/api/google/calendar/events", body)
            ?: return CalendarCreateResult.Err("Hub se jawab nahi mila — pairing ya network check karo.")
        if (!json.optBoolean("ok", false)) return CalendarCreateResult.Err(hubError(json))
        val e = json.optJSONObject("event") ?: return CalendarCreateResult.Err("Calendar event ka jawab adhoora aaya.")
        return CalendarCreateResult.Ok(parseCalendarEvent(e))
    }
}
