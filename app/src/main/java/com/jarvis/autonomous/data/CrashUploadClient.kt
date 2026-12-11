package com.jarvis.autonomous.data

import android.content.Context
import android.util.Base64
import com.jarvis.autonomous.agent.FailureCardData
import com.jarvis.autonomous.agent.NeverSilent1780
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * 1.78.0 (vc143 point 1) — consent-gated crash/failure upload to
 * hub POST /api/crash-report. The ONLY caller is the failure
 * card's explicit "Bhej do" tap; [NeverSilent1780.uploadPayload]
 * returns null without consent, so no silent upload path exists.
 * Payload is redacted kind/version/detail only.
 */
object CrashUploadClient {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun upload(context: Context, card: FailureCardData, consent: Boolean): Boolean {
        val payload = NeverSilent1780.uploadPayload(card, consent) ?: return false
        val body = JSONObject()
        payload.forEach { (k, v) -> body.put(k, v) }
        body.put("consent", true)
        val deviceId = runCatching { PairingManager.deviceId(context) }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: return false
        val nonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        val ts = System.currentTimeMillis()
        val canonical = "$deviceId\n$nonce\n$ts\n${DocConfirmClient.sortedJson(body)}"
        val sig = runCatching {
            Base64.encodeToString(
                PairingManager.sign(context, canonical.toByteArray(Charsets.UTF_8)),
                Base64.NO_WRAP
            )
        }.getOrNull() ?: return false
        return withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("${PairingManager.HUB_URL}/api/crash-report")
                    .addHeader("x-device-id", deviceId)
                    .addHeader("x-nonce", nonce)
                    .addHeader("x-ts", ts.toString())
                    .addHeader("x-signature", sig)
                    .post(body.toString().toRequestBody("application/json".toMediaType()))
                    .build()
                httpClient.newCall(request).execute().use { resp ->
                    val text = runCatching { resp.body?.string() ?: "" }.getOrDefault("")
                    resp.isSuccessful &&
                        runCatching { JSONObject(text).optBoolean("ok", false) }
                            .getOrDefault(false)
                }
            }.getOrDefault(false)
        }
    }
}
