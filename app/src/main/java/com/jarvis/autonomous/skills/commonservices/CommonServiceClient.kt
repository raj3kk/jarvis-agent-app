package com.jarvis.autonomous.skills.commonservices

import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Common-services TOP SLICE — keyless API client.
 *
 * Only genuinely keyless, licence-clean routes live here:
 * - Frankfurter currency (MIT code, ECB/central-bank daily
 *   rates, no key, no quota published) — verified live
 *   2026-12-11. Daily fixing only; the card always shows the
 *   rate date, never claims a live trading rate.
 * - Open-Meteo air quality (modelled AQI, no key). LICENCE NOTE:
 *   Open-Meteo's free tier is non-commercial; Jarvis already uses
 *   Open-Meteo for WEATHER_NEWS under the same posture. This is
 *   NOT a hard dependency — on failure the pattern answers
 *   honestly unavailable, and the commercial-licence decision
 *   (D-CS1) is recorded in the slice SPEC.
 *
 * Deliberately NOT here: AviationStack/OpenSky (non-commercial
 * flight data), unofficial rail APIs (PNR privacy + ToS),
 * gold/fuel/mandi feeds (no keyless official API; mandi needs a
 * data.gov.in key — decision D-CS2). Those patterns use the
 * official-page / browser-search routes instead.
 *
 * Never throws: every call returns null on failure and the
 * caller says so honestly.
 */
object CommonServiceClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    data class CurrencyRate(
        val base: String,
        val target: String,
        val rate: Double,
        /** ECB fixing date from the API (yyyy-MM-dd) — shown on the card. */
        val rateDate: String
    )

    data class AqiReport(
        val city: String,
        val usAqi: Int,
        val pm25: Double?,
        /** Model observation time from the API (ISO, GMT). */
        val observedAt: String
    )

    // ---- Pure parse seams (JVM-testable, no network) -------------------

    fun parseCurrencyRate(json: JSONObject, target: String): CurrencyRate? {
        val base = json.optString("base", "").trim()
        val date = json.optString("date", "").trim()
        val rates = json.optJSONObject("rates") ?: return null
        val rate = rates.optDouble(target, Double.NaN)
        if (base.isBlank() || date.isBlank() || rate.isNaN() || rate <= 0.0) return null
        return CurrencyRate(base, target, rate, date)
    }

    fun parseAqi(json: JSONObject, city: String): AqiReport? {
        val current = json.optJSONObject("current") ?: return null
        if (!current.has("us_aqi") || current.isNull("us_aqi")) return null
        val aqi = current.optInt("us_aqi", -1)
        if (aqi < 0) return null
        val pm25 = current.optDouble("pm2_5", Double.NaN)
        return AqiReport(
            city = city,
            usAqi = aqi,
            pm25 = pm25.takeIf { !it.isNaN() },
            observedAt = current.optString("time", "")
        )
    }

    /** US AQI band in Hinglish. */
    fun aqiBand(usAqi: Int): String = when {
        usAqi <= 50 -> "achhi (good)"
        usAqi <= 100 -> "theek-thaak (moderate)"
        usAqi <= 150 -> "sensitive logo ke liye kharab"
        usAqi <= 200 -> "kharab (unhealthy)"
        usAqi <= 300 -> "bahut kharab (very unhealthy)"
        else -> "khatarnak (hazardous)"
    }

    // ---- Network calls ---------------------------------------------------

    suspend fun fetchCurrencyRate(from: String, to: String): CurrencyRate? =
        withContext(Dispatchers.IO) {
            val base = URLEncoder.encode(from, "UTF-8")
            val symbols = URLEncoder.encode(to, "UTF-8")
            val body = get("https://api.frankfurter.dev/v1/latest?base=$base&symbols=$symbols")
                ?: return@withContext null
            runCatching { parseCurrencyRate(JSONObject(body), to) }.getOrNull()
        }

    suspend fun fetchAqi(city: String, latitude: Double, longitude: Double): AqiReport? =
        withContext(Dispatchers.IO) {
            val url = "https://air-quality-api.open-meteo.com/v1/air-quality" +
                "?latitude=$latitude&longitude=$longitude&current=us_aqi,pm2_5"
            val body = get(url) ?: return@withContext null
            runCatching { parseAqi(JSONObject(body), city) }.getOrNull()
        }

    private fun get(url: String): String? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "JarvisAndroid/1.0 (common-services lookup)")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) null else response.body?.string()
        }
    }.getOrNull()
}
