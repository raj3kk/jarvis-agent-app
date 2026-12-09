package com.jarvis.autonomous.skills.smarthome

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 1.42.0 (N4 smart-home — cat-smart-home): the thin Home
 * Assistant REST client. GET /api/states (list entities) and POST
 * /api/services/<domain>/<service> (drive one). Bearer auth with
 * the user's long-lived token (stored encrypted via AgentSecrets
 * — the token is passed in here, never read, logged, or stored
 * by this client). A thin client only — the Companion app is NOT
 * embedded (plan §3.3).
 *
 * The JSON helpers are pure (org.json) so they unit-test on a
 * plain JVM; only [fetchStates] / [callService] (network) need
 * Android. Google Home has no REST path in this release — it
 * goes through the browser (engine branch), not this client.
 */
class HomeAssistantClient(
    private val baseUrl: String,
    private val token: String,
    private val httpClient: OkHttpClient = defaultClient()
) {

    /** One entity's state (entity id + friendly name + state string). */
    data class EntityState(val entityId: String, val friendlyName: String, val state: String)

    sealed interface StatesResult {
        data class Ok(val states: List<EntityState>) : StatesResult
        data class Error(val message: String) : StatesResult
    }

    sealed interface ServiceResult {
        /** The state Home Assistant reported after the call. */
        data class Ok(val state: String) : ServiceResult
        data class Error(val message: String) : ServiceResult
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()

        /** Parse a GET /api/states response into entity states. Pure — unit-tested. */
        fun parseStatesJson(json: String): List<EntityState> {
            val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
            val out = ArrayList<EntityState>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val entityId = obj.optString("entity_id", "")
                if (entityId.isBlank()) continue
                val friendly = obj.optJSONObject("attributes")?.optString("friendly_name", "") ?: ""
                out.add(EntityState(entityId, friendly, obj.optString("state", "")))
            }
            return out
        }

        /**
         * Build a service-call body. `set_temperature` carries a
         * temperature number; every other service carries only
         * the entity id. Pure — unit-tested. Returns null when the
         * value is not a number for a service that needs one.
         */
        fun buildServiceJson(entityId: String, service: String, value: String): String? {
            val body = JSONObject().put("entity_id", entityId)
            if (SmartHomePolicy.normalizeService(service) == "set_temperature") {
                val temp = value.trim().toDoubleOrNull() ?: return null
                body.put("temperature", temp)
            }
            return body.toString()
        }

        /**
         * Parse a POST /api/services response (a JSON array of the
         * affected entities' states) into the first state string.
         * Null when the response has no state. Pure — unit-tested.
         */
        fun parseServiceStateJson(json: String): String? {
            val arr = runCatching { JSONArray(json) }.getOrNull() ?: return null
            for (i in 0 until arr.length()) {
                val state = arr.optJSONObject(i)?.optString("state", "") ?: ""
                if (state.isNotBlank()) return state
            }
            return null
        }
    }

    private fun authed(url: String): Request.Builder =
        Request.Builder().url(url).addHeader("Authorization", "Bearer $token")

    /** List every entity + state from the instance. Fails honestly on a bad URL/token (never an empty guess). */
    suspend fun fetchStates(): StatesResult {
        if (!SmartHomePolicy.isConfigured(baseUrl, token)) {
            return StatesResult.Error(SmartHomePolicy.notConfiguredLine())
        }
        val url = SmartHomePolicy.normalizeUrl(baseUrl) + "/api/states"
        val text = withContext(Dispatchers.IO) {
            runCatching {
                httpClient.newCall(authed(url).get().build()).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) return@runCatching "HTTP_${response.code}"
                    body
                }
            }.getOrNull()
        } ?: return StatesResult.Error("Home Assistant se jawab nahi mila — URL ya network check karo.")
        if (text.startsWith("HTTP_")) {
            val code = text.substringAfter("HTTP_")
            return StatesResult.Error(
                if (code == "401") "Home Assistant ne token mana kar diya (401) — token dobara daalo."
                else "Home Assistant se jawab nahi mila (HTTP $code) — URL check karo."
            )
        }
        return StatesResult.Ok(parseStatesJson(text))
    }

    /**
     * Call a service on one entity. The entity is resolved by the
     * caller (SmartHomePolicy.resolveEntity against [fetchStates])
     * — this client never guesses a device. Returns the state
     * Home Assistant reported, or an honest error.
     */
    suspend fun callService(domain: String, service: String, entityId: String, value: String): ServiceResult {
        if (!SmartHomePolicy.isConfigured(baseUrl, token)) {
            return ServiceResult.Error(SmartHomePolicy.notConfiguredLine())
        }
        val bodyJson = buildServiceJson(entityId, service, value)
            ?: return ServiceResult.Error("Temperature samajh nahi aaya ('$value') — number me do, jaise 24.")
        val url = SmartHomePolicy.normalizeUrl(baseUrl) + SmartHomePolicy.servicePath(domain, service)
        val request = authed(url)
            .post(bodyJson.toRequestBody("application/json".toMediaType()))
            .build()
        val text = withContext(Dispatchers.IO) {
            runCatching {
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) return@runCatching "HTTP_${response.code}"
                    body
                }
            }.getOrNull()
        } ?: return ServiceResult.Error("Home Assistant se jawab nahi mila — URL ya network check karo.")
        if (text.startsWith("HTTP_")) {
            val code = text.substringAfter("HTTP_")
            return ServiceResult.Error(
                if (code == "401") "Home Assistant ne token mana kar diya (401) — token dobara daalo."
                else if (code == "404") "Wo service/device Home Assistant me nahi mila (404) — naam check karo."
                else "Home Assistant se jawab nahi mila (HTTP $code)."
            )
        }
        val state = parseServiceStateJson(text) ?: "unknown"
        return ServiceResult.Ok(state)
    }
}
