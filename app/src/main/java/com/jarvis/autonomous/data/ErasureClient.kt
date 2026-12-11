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

/**
 * 1.82.0-PRO (vc147) — hub half of unified erasure. Device-signed
 * exactly like MemoryClient. Preview returns counts (shown before
 * confirm, SL-13); erase sends confirm:"ERASE" and returns the
 * per-table counts + Qdrant status. A hub failure is reported
 * honestly — the phone half never claims a hub delete that did
 * not happen.
 */
class ErasureClient(private val context: Context) {

    sealed class Result {
        data class Ok(
            val counts: Map<String, Int>, val total: Int,
            val retained: List<String>, val qdrant: String
        ) : Result()
        data class Err(val reason: String) : Result()
    }

    companion object {
        /** Pure: parse a preview/erase response. Unit-tested. */
        fun parse(json: JSONObject): Result {
            if (!json.optBoolean("ok", false)) {
                return Result.Err(json.optString("error", "hub_error"))
            }
            val countsObj = json.optJSONObject("counts") ?: JSONObject()
            val counts = countsObj.keys().asSequence()
                .associateWith { countsObj.optInt(it, 0) }
            val retainedArr = json.optJSONArray("retained")
            val retained = if (retainedArr == null) emptyList()
                else (0 until retainedArr.length()).map { retainedArr.optString(it) }
            val qdrant = when {
                json.has("qdrant_deleted") -> json.opt("qdrant_deleted").toString()
                else -> json.optString("qdrant", "unknown")
            }
            return Result.Ok(counts, json.optInt("total", counts.values.sum()), retained, qdrant)
        }
    }

    private val httpClient = OkHttpClient.Builder().build()

    private fun signedHeaders(payloadRaw: String): Map<String, String>? {
        val deviceId = runCatching { PairingManager.deviceId(context) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return null
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        val ts = System.currentTimeMillis()
        val canonical = "$deviceId\n$nonce\n$ts\n$payloadRaw"
        val sig = runCatching {
            Base64.encodeToString(
                PairingManager.sign(context, canonical.toByteArray(Charsets.UTF_8)),
                Base64.NO_WRAP
            )
        }.getOrNull() ?: return null
        return mapOf(
            "x-device-id" to deviceId, "x-nonce" to nonce,
            "x-ts" to ts.toString(), "x-signature" to sig
        )
    }

    private suspend fun post(path: String, extra: JSONObject.() -> Unit): Result {
        val deviceId = runCatching { PairingManager.deviceId(context) }.getOrNull()
            ?.takeIf { it.isNotBlank() } ?: return Result.Err("device_not_paired")
        val body = JSONObject().apply {
            put("device_id", deviceId); put("tenant_id", ""); extra()
        }
        val headers = signedHeaders(DocConfirmClient.sortedJson(body))
            ?: return Result.Err("device_not_paired")
        val request = Request.Builder()
            .url("${PairingManager.HUB_URL}$path")
            .apply { headers.forEach { (k, v) -> addHeader(k, v) } }
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val json = withContext(Dispatchers.IO) {
            runCatching {
                httpClient.newCall(request).execute().use { resp ->
                    val text = runCatching { resp.body?.string() ?: "" }.getOrDefault("")
                    runCatching { JSONObject(text) }.getOrNull()
                }
            }.getOrNull()
        } ?: return Result.Err("hub_no_reply")
        return parse(json)
    }

    suspend fun preview(): Result = post("/api/erasure/preview") {}
    suspend fun erase(): Result = post("/api/erasure/erase") { put("confirm", "ERASE") }
}
