package com.jarvis.autonomous.live

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant

/**
 * 2.3.6 L1: liveBroadcasts/liveStreams client (pure JVM).
 * streamName = stream key (SECRET): wrapper ke toString me kabhi
 * nahi, caller seedha LiveStreamKeyStore me daale. Token log nahi.
 * Broadcast banana confirm-gate ke peeche hai (LiveScreen dialog);
 * ye client khud kabhi nahi chalata.
 */
/** 2.3.7 L1: transition driver ka seam — asal client yahi
 * implement karta hai, test fake se caller-wiring sabit karta hai. */
interface BroadcastApi {
    fun streamStatus(streamId: String): YouTubeBroadcastClient.Result<String>
    fun transition(broadcastId: String, to: String): YouTubeBroadcastClient.Result<Boolean>
    fun broadcastStatus(broadcastId: String): YouTubeBroadcastClient.Result<String>
}

class YouTubeBroadcastClient(private val tokenProvider: () -> String?) : BroadcastApi {

    class SecretKey internal constructor(private val value: String) {
        fun revealForStore(): String = value
        override fun toString(): String = "SecretKey(***)"
    }

    sealed class Result<out T> {
        data class Ok<T>(val value: T) : Result<T>()
        object NoToken : Result<Nothing>()
        data class HttpError(val code: Int, val reason: String) : Result<Nothing>()
        data class NetworkError(val kind: String) : Result<Nothing>()
    }

    data class BroadcastInfo(val id: String, val liveChatId: String, val status: String)
    data class CreatedBroadcast(val broadcastId: String, val liveChatId: String)
    data class CreatedStream(val streamId: String, val key: SecretKey, val rtmpsAddress: String)

    fun listBroadcasts(status: String): Result<List<BroadcastInfo>> {
        val path = "liveBroadcasts?part=snippet,status&broadcastStatus=$status&maxResults=5"
        return call("GET", path, null) { parseBroadcasts(it) }
    }

    /** Active pehle, phir upcoming ka pehla — liveChatId auto. */
    fun resolveLiveChatId(): Result<String?> {
        when (val active = listBroadcasts("active")) {
            is Result.Ok -> active.value.firstOrNull { it.liveChatId.isNotBlank() }
                ?.let { return Result.Ok(it.liveChatId) }
            is Result.NoToken -> return active
            // Checker-fix: active HTTP/network galti nigal
            // kar upcoming khaali par "broadcast live nahi"
            // jhooth tha. Galti sach turant lautao; upcoming
            // sirf active khaali (Ok) par.
            is Result.HttpError -> return active
            is Result.NetworkError -> return active
        }
        return when (val upcoming = listBroadcasts("upcoming")) {
            is Result.Ok -> Result.Ok(
                upcoming.value.firstOrNull { it.liveChatId.isNotBlank() }?.liveChatId
            )
            is Result.NoToken -> upcoming
            is Result.HttpError -> upcoming
            is Result.NetworkError -> upcoming
        }
    }

    fun createBroadcast(plan: YouTubeOAuthPolicy.BroadcastPlan): Result<CreatedBroadcast> {
        val valid = plan.validated()
            ?: return Result.NetworkError("plan-invalid")
        val body = broadcastBody(valid, Instant.now().plusSeconds(120).toString())
        return call(
            "POST",
            "liveBroadcasts?part=snippet,status,contentDetails",
            body,
        ) { json ->
            val o = JSONObject(json)
            CreatedBroadcast(
                o.optString("id"),
                o.optJSONObject("snippet")?.optString("liveChatId").orEmpty(),
            )
        }
    }

    fun createStream(title: String): Result<CreatedStream> {
        val body = JSONObject().apply {
            put("snippet", JSONObject().put("title", title.take(80)))
            put("cdn", JSONObject().apply {
                put("ingestionType", "rtmp")
                put("resolution", "variable")
                put("frameRate", "30fps")
            })
        }.toString()
        return call("POST", "liveStreams?part=snippet,cdn", body) { json ->
            val o = JSONObject(json)
            val info = o.optJSONObject("cdn")?.optJSONObject("ingestionInfo")
            CreatedStream(
                streamId = o.optString("id"),
                key = SecretKey(info?.optString("streamName").orEmpty()),
                rtmpsAddress = info?.optString("rtmpsIngestionAddress").orEmpty(),
            )
        }
    }

    fun bind(broadcastId: String, streamId: String): Result<Boolean> =
        call("POST", "liveBroadcasts/bind?id=$broadcastId&streamId=$streamId&part=id", "") { true }

    override fun streamStatus(streamId: String): Result<String> =
        call("GET", "liveStreams?part=status&id=$streamId", null) { json ->
            JSONObject(json).optJSONArray("items")?.optJSONObject(0)
                ?.optJSONObject("status")?.optString("streamStatus").orEmpty()
        }

    /** Ek broadcast ka lifeCycleStatus (ready/live/complete...). */
    override fun broadcastStatus(broadcastId: String): Result<String> =
        call("GET", "liveBroadcasts?part=status&id=$broadcastId", null) { json ->
            JSONObject(json).optJSONArray("items")?.optJSONObject(0)
                ?.optJSONObject("status")?.optString("lifeCycleStatus").orEmpty()
        }

    /** 2.3.7 streamList: mere streams (title+status). cdn/
     * ingestionInfo manga hi nahi — stream key jawab me aati hi
     * nahi, isiliye show/log ka sawaal hi nahi. */
    data class StreamInfo(val id: String, val title: String, val status: String)

    fun listStreams(): Result<List<StreamInfo>> =
        call("GET", "liveStreams?part=snippet,status&mine=true&maxResults=10", null) {
            parseStreams(it)
        }

    /** live/complete transition. Complete ulta nahi hota. */
    override fun transition(broadcastId: String, to: String): Result<Boolean> {
        require(to in setOf("live", "complete", "testing"))
        return call(
            "POST",
            "liveBroadcasts/transition?broadcastStatus=$to&id=$broadcastId&part=id,status",
            "",
        ) { true }
    }

    private fun <T> call(
        method: String, path: String, body: String?, parse: (String) -> T,
    ): Result<T> {
        val token = tokenProvider()?.takeIf { it.isNotBlank() } ?: return Result.NoToken
        return runCatching {
            val conn = URL("$BASE/$path").openConnection() as HttpURLConnection
            conn.requestMethod = method
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = runCatching {
                stream?.bufferedReader(Charsets.UTF_8)?.readText() ?: ""
            }.getOrDefault("")
            if (code !in 200..299) {
                Result.HttpError(code, YouTubeOAuthPolicy.parseReason(resp))
            } else {
                Result.Ok(parse(resp))
            }
        }.getOrElse { e -> Result.NetworkError(e.javaClass.simpleName) }
    }

    companion object {
        const val BASE = "https://www.googleapis.com/youtube/v3"

        fun broadcastBody(plan: YouTubeOAuthPolicy.BroadcastPlan, startIso: String): String {
            val valid = plan.validated() ?: plan
            return JSONObject().apply {
                put("snippet", JSONObject().apply {
                    put("title", valid.title)
                    put("description", valid.description)
                    put("scheduledStartTime", startIso)
                })
                put("status", JSONObject().put("privacyStatus", valid.privacy))
                put("contentDetails", JSONObject().apply {
                    // autoStart OFF: encoder judte hi public hona
                    // confirm-gate todta hai. Monitor OFF: seedha
                    // live, preview nahi — dialog ye sach bolta hai.
                    put("enableAutoStart", false)
                    put("enableMonitorStream", false)
                    put("enableAutoStop", false)
                })
            }.toString()
        }

        fun parseBroadcasts(json: String): List<BroadcastInfo> = runCatching {
            val items = JSONObject(json).optJSONArray("items") ?: return emptyList()
            (0 until items.length()).mapNotNull { i ->
                val o = items.optJSONObject(i) ?: return@mapNotNull null
                BroadcastInfo(
                    id = o.optString("id"),
                    liveChatId = o.optJSONObject("snippet")
                        ?.optString("liveChatId").orEmpty(),
                    status = o.optJSONObject("status")
                        ?.optString("lifeCycleStatus").orEmpty(),
                )
            }
        }.getOrDefault(emptyList())

        /** Streams parse — sirf id/title/status. Jawab me
         * streamName ho bhi to yahan padha hi nahi jata. */
        fun parseStreams(json: String): List<StreamInfo> = runCatching {
            val items = JSONObject(json).optJSONArray("items") ?: return emptyList()
            (0 until items.length()).mapNotNull { i ->
                val o = items.optJSONObject(i) ?: return@mapNotNull null
                StreamInfo(
                    id = o.optString("id"),
                    title = o.optJSONObject("snippet")?.optString("title").orEmpty(),
                    status = o.optJSONObject("status")
                        ?.optString("streamStatus").orEmpty(),
                )
            }
        }.getOrDefault(emptyList())

        /** Active pehle, warna upcoming pehla; dono khaali = null. */
        fun pickChatId(active: List<BroadcastInfo>, upcoming: List<BroadcastInfo>): String? =
            active.firstOrNull { it.liveChatId.isNotBlank() }?.liveChatId
                ?: upcoming.firstOrNull { it.liveChatId.isNotBlank() }?.liveChatId
    }
}
