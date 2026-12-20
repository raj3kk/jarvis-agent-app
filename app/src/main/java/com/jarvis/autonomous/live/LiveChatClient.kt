package com.jarvis.autonomous.live

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.Instant

/**
 * 1.53.0 (Live L2) — YouTube Live Chat client (Data API v3).
 * Pure JVM: HttpURLConnection + org.json, no Android imports, so
 * the parsing + request building compile in the local JVM harness.
 * The network calls themselves are only exercised on the phone
 * (CI + phone checks); the harness tests [parseListResponse] and
 * the request shapes.
 *
 * Endpoints (2.3.5 Audit C G2 fix — official path):
 * - list: GET liveChat/messages?liveChatId&part=snippet,authorDetails
 *   — 5 quota units per page, maxResults 200 (range 200-2000).
 * - insert: POST liveChat/messages?part=snippet with
 *   snippet{liveChatId, type:textMessageEvent,
 *   textMessageDetails{messageText}} — 20 units.
 *
 * Auth: OAuth 2.0 access token with the `youtube` scope, from
 * [tokenProvider]. There is NO token provider wired yet — the hub
 * has no YouTube scope and the GCP project has no YouTube Data
 * API enabled (see LiveChatPolicy). Until the L0 user step lands,
 * every call returns [ListResult.NoToken] / [PostResult.NoToken]
 * and the Live tab says so honestly. The token is NEVER logged.
 */
class LiveChatClient(private val tokenProvider: () -> String?) {

    sealed class ListResult {
        data class Success(
            val messages: List<LiveChatMessage>,
            val nextPageToken: String?,
            /** Server ka pollingIntervalMillis (0 = nahi aaya). */
            val pollingIntervalMs: Long = 0L,
        ) : ListResult()
        /** No OAuth token (YouTube scope not granted yet). */
        object NoToken : ListResult()
        data class HttpError(val code: Int, val detail: String) : ListResult()
        data class NetworkError(val message: String) : ListResult()
    }

    sealed class PostResult {
        object Success : PostResult()
        /** No OAuth token (YouTube scope not granted yet). */
        object NoToken : PostResult()
        data class HttpError(val code: Int, val detail: String) : PostResult()
        data class NetworkError(val message: String) : PostResult()
    }

    fun listMessages(chatId: String, pageToken: String? = null): ListResult {
        val token = tokenProvider() ?: return ListResult.NoToken
        if (token.isBlank()) return ListResult.NoToken
        val query = StringBuilder()
            .append("liveChatId=").append(enc(chatId))
            .append("&part=snippet,authorDetails")
            .append("&maxResults=").append(LiveChatPolicy.PAGE_SIZE)
        if (!pageToken.isNullOrBlank()) {
            query.append("&pageToken=").append(enc(pageToken))
        }
        return runCatching {
            val conn = URL("$BASE_URL/${LiveChatPolicy.LIST_PATH}?$query").openConnection()
                as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            val code = conn.responseCode
            val body = readBody(conn, code)
            if (code != HttpURLConnection.HTTP_OK) {
                return ListResult.HttpError(code, body.take(200))
            }
            val (messages, next) = parseListResponse(body)
            ListResult.Success(messages, next, parsePollingIntervalMs(body))
        }.getOrElse { e ->
            ListResult.NetworkError(e.javaClass.simpleName)
        }
    }

    /** Posts [text] as a chat message (SL-13: only ever called
     *  after the user's per-message approval in the Live tab). */
    fun postReply(chatId: String, text: String): PostResult {
        val token = tokenProvider() ?: return PostResult.NoToken
        if (token.isBlank()) return PostResult.NoToken
        val clean = LiveChatPolicy.sanitizeReply(text)
        if (clean.isEmpty()) return PostResult.NetworkError("empty reply")
        return runCatching {
            val body = JSONObject().apply {
                put("snippet", JSONObject().apply {
                    put("liveChatId", chatId)
                    put("type", "textMessageEvent")
                    put("textMessageDetails", JSONObject().apply {
                        put("messageText", clean)
                    })
                })
            }.toString()
            val conn = URL("$BASE_URL/${LiveChatPolicy.INSERT_PATH}?part=snippet").openConnection()
                as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val respBody = readBody(conn, code)
            if (code != HttpURLConnection.HTTP_OK) {
                return PostResult.HttpError(code, respBody.take(200))
            }
            PostResult.Success
        }.getOrElse { e ->
            PostResult.NetworkError(e.javaClass.simpleName)
        }
    }

    private fun readBody(conn: HttpURLConnection, code: Int): String {
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        return runCatching { stream?.bufferedReader(Charsets.UTF_8)?.readText() ?: "" }
            .getOrDefault("")
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, Charsets.UTF_8.name())

    companion object {
        const val BASE_URL = "https://www.googleapis.com/youtube/v3"
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 15_000

        /** Server pollingIntervalMillis — galat/absent par 0. */
        fun parsePollingIntervalMs(json: String): Long =
            runCatching {
                JSONObject(json).optLong("pollingIntervalMillis", 0L)
            }.getOrDefault(0L)

        /** Parses a liveChat/messages.list response into messages +
         *  nextPageToken. Never throws on a malformed body — a bad
         *  page yields an empty list (the poller retries next
         *  round). Message text is viewer content: never logged
         *  here; the caller decides what to show. */
        fun parseListResponse(json: String): Pair<List<LiveChatMessage>, String?> {
            val out = ArrayList<LiveChatMessage>()
            val next = runCatching {
                val root = JSONObject(json)
                val nextToken = root.optString("nextPageToken", "").ifBlank { null }
                val items = root.optJSONArray("items") ?: return@runCatching Pair(out, nextToken)
                for (i in 0 until items.length()) {
                    val item = items.optJSONObject(i) ?: continue
                    val id = item.optString("id", "")
                    if (id.isBlank()) continue
                    val snippet = item.optJSONObject("snippet") ?: continue
                    val author = item.optJSONObject("authorDetails")
                    val text = snippet.optString("displayMessage", "")
                    if (text.isBlank()) continue
                    val publishedAt = snippet.optString("publishedAt", "")
                    val atMs = runCatching {
                        Instant.parse(publishedAt).toEpochMilli()
                    }.getOrDefault(0L)
                    out += LiveChatMessage(
                        id = id,
                        author = author?.optString("displayName", "")?.ifBlank { "Viewer" } ?: "Viewer",
                        text = text,
                        publishedAtMs = atMs,
                    )
                }
                Pair(out, nextToken)
            }.getOrDefault(Pair(out, null))
            return next
        }
    }
}
