package com.jarvis.autonomous.data

import android.content.Context
import android.util.Base64
import com.jarvis.autonomous.agent.HubSearchPolicy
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
 * 1.76.0 (vc141 point 8, app side) — hub POST /api/search
 * (hub v56). Device-signed exactly like CaptchaSolveClient
 * (x-device-id/x-nonce/x-ts/x-signature over sortedJson(body)).
 * The query MUST be the intent layer's English query —
 * HubSearchPolicy rejects raw Hinglish before anything is
 * sent. Provider order hub-side: Exa -> Tavily -> keyless
 * (DDG Instant Answer + Wikipedia, limited, labelled) ->
 * honest-unavailable. Results are never faked here either:
 * any failure is Failed with the hub's honest reason.
 */
object HubSearchClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    data class Hit(val title: String, val url: String, val snippet: String)

    sealed interface Result {
        data class Ok(
            val provider: String,
            val coverage: String,
            val hits: List<Hit>,
            val cached: Boolean
        ) : Result

        data class Failed(val reason: String) : Result
    }

    suspend fun search(
        context: Context,
        queryEn: String,
        topic: String = "general"
    ): Result {
        val query = HubSearchPolicy.acceptQuery(queryEn)
            ?: return Result.Failed("query_not_english")
        val body = JSONObject()
            .put("query", query)
            .put("country", "IN")
            .put("topic", topic.take(40))
        val deviceId = runCatching { PairingManager.deviceId(context) }
            .getOrNull()?.takeIf { it.isNotBlank() }
            ?: return Result.Failed("not_paired")
        val nonceBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val nonce = nonceBytes.joinToString("") { "%02x".format(it) }
        val ts = System.currentTimeMillis()
        val canonical =
            "$deviceId\n$nonce\n$ts\n${DocConfirmClient.sortedJson(body)}"
        val sig = runCatching {
            Base64.encodeToString(
                PairingManager.sign(context, canonical.toByteArray(Charsets.UTF_8)),
                Base64.NO_WRAP
            )
        }.getOrNull() ?: return Result.Failed("not_paired")
        val json = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("${PairingManager.HUB_URL}/api/search")
                    .addHeader("x-device-id", deviceId)
                    .addHeader("x-nonce", nonce)
                    .addHeader("x-ts", ts.toString())
                    .addHeader("x-signature", sig)
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(request).execute().use { resp ->
                    val text = runCatching { resp.body?.string() ?: "" }
                        .getOrDefault("")
                    runCatching { JSONObject(text) }.getOrNull()
                }
            }.getOrNull()
        } ?: return Result.Failed("network")
        if (!json.optBoolean("ok", false)) {
            return Result.Failed(
                json.optString("error", "search_unavailable")
                    .ifBlank { "search_unavailable" }
            )
        }
        val hits = mutableListOf<Hit>()
        val arr = json.optJSONArray("results")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val h = arr.optJSONObject(i) ?: continue
                val title = h.optString("title", "").trim()
                val url = h.optString("url", "").trim()
                if (title.isBlank() && url.isBlank()) continue
                hits += Hit(
                    title = title.take(200),
                    url = url.take(500),
                    snippet = h.optString("snippet", "").trim().take(500)
                )
            }
        }
        if (hits.isEmpty()) return Result.Failed("no_results")
        return Result.Ok(
            provider = json.optString("provider", "unknown"),
            coverage = json.optString("coverage", "full"),
            hits = hits,
            cached = json.optBoolean("cached", false)
        )
    }
}
