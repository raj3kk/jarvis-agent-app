package com.jarvis.autonomous.data

import java.io.StringReader
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.w3c.dom.Element
import org.xml.sax.InputSource

/**
 * 1.36.18 (P0, N1 weather-news) — no-key weather + headlines.
 *
 * Sources (all free, no key, no account, no permission):
 * - Open-Meteo geocoding API — city name → lat/lon.
 * - Open-Meteo forecast API — current conditions + 4-day forecast.
 * - Google News RSS (India, Hindi) — top headlines.
 *
 * The model has no HTTP tool, so a playbook-only weather skill
 * could only hallucinate — N1 MUST run through this deterministic
 * client (planner action WEATHER_NEWS). The city the user names
 * is stored by the caller ([JarvisPreferences.weatherCity]) and
 * reused when the next request names no city. Never throws: every
 * public call returns null / empty on failure, and the caller
 * says so honestly.
 */
object WeatherClient {

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    data class GeoResult(
        val name: String,
        val country: String,
        val latitude: Double,
        val longitude: Double
    )

    data class DayForecast(
        val date: String,
        val highC: Double,
        val lowC: Double,
        val condition: String
    )

    data class WeatherReport(
        val city: String,
        val country: String,
        val tempC: Double,
        val feelsLikeC: Double,
        val humidityPct: Int,
        val windKmh: Double,
        val condition: String,
        val todayHighC: Double,
        val todayLowC: Double,
        /** The next 3 days after today. */
        val nextDays: List<DayForecast>
    )

    // ---- Pure seams (JVM unit test seam — no Android, no network) ----

    /** WMO weather code → short Hinglish label. Unknown codes read as "mausam ki jaankari nahi". */
    fun weatherCodeToHindi(code: Int): String = when (code) {
        0 -> "bilkul saaf"
        1 -> "lagbhag saaf"
        2 -> "halke badal"
        3 -> "badal chhaye hue"
        45, 48 -> "kohra"
        51, 53, 55 -> "halki boondabandi"
        56, 57 -> "jamne wali boondabandi"
        61 -> "halki barish"
        63 -> "barish"
        65 -> "tez barish"
        66, 67 -> "jamne wali barish"
        71, 73, 75 -> "barf"
        77 -> "barf ke dane"
        80 -> "halki baarish (showers)"
        81 -> "baarish (showers)"
        82 -> "tez baarish (showers)"
        85, 86 -> "barf ke showers"
        95 -> "aandhi-toofan (bijli ke saath)"
        96, 99 -> "aandhi-toofan (ole ke saath)"
        else -> "mausam ki jaankari nahi"
    }

    /** First geocoding hit, or null when the API found no place. */
    fun parseGeocode(json: JSONObject): GeoResult? {
        val results = json.optJSONArray("results") ?: return null
        if (results.length() == 0) return null
        val first = results.optJSONObject(0) ?: return null
        val name = first.optString("name", "").trim()
        if (name.isBlank()) return null
        return GeoResult(
            name = name,
            country = first.optString("country", "").trim(),
            latitude = first.optDouble("latitude", Double.NaN),
            longitude = first.optDouble("longitude", Double.NaN)
        ).takeIf { !it.latitude.isNaN() && !it.longitude.isNaN() }
    }

    /** Open-Meteo forecast JSON → report, or null when the shape is unusable. */
    fun parseForecast(json: JSONObject, city: String, country: String): WeatherReport? {
        val current = json.optJSONObject("current") ?: return null
        val daily = json.optJSONObject("daily") ?: return null
        val temp = current.optDouble("temperature_2m", Double.NaN)
        if (temp.isNaN()) return null
        val dates = daily.optJSONArray("time") ?: return null
        val maxArr = daily.optJSONArray("temperature_2m_max") ?: return null
        val minArr = daily.optJSONArray("temperature_2m_min") ?: return null
        val codeArr = daily.optJSONArray("weather_code")
        if (dates.length() == 0 || maxArr.length() == 0 || minArr.length() == 0) return null
        val nextDays = ArrayList<DayForecast>()
        for (i in 1 until minOf(dates.length(), 4)) {
            nextDays += DayForecast(
                date = dates.optString(i, ""),
                highC = maxArr.optDouble(i, Double.NaN),
                lowC = minArr.optDouble(i, Double.NaN),
                condition = weatherCodeToHindi(codeArr?.optInt(i, -1) ?: -1)
            )
        }
        return WeatherReport(
            city = city,
            country = country,
            tempC = temp,
            feelsLikeC = current.optDouble("apparent_temperature", temp),
            humidityPct = current.optInt("relative_humidity_2m", -1),
            windKmh = current.optDouble("wind_speed_10m", Double.NaN),
            condition = weatherCodeToHindi(current.optInt("weather_code", -1)),
            todayHighC = maxArr.optDouble(0, Double.NaN),
            todayLowC = minArr.optDouble(0, Double.NaN),
            nextDays = nextDays
        )
    }

    /**
     * Google News RSS XML → headline titles (the " - Source"
     * suffix is kept — it says where the headline came from).
     * JDK DOM parsing (no Android API), so this is JVM-testable.
     * Malformed XML returns empty, never throws.
     */
    fun parseRssHeadlines(xml: String, max: Int = 5): List<String> {
        if (xml.isBlank() || max <= 0) return emptyList()
        return runCatching {
            val factory = DocumentBuilderFactory.newInstance()
            // RSS from Google News is trusted-ish, but never let an
            // XML bomb or external entity through: no DTDs, no
            // external entities, no expansion.
            factory.isExpandEntityReferences = false
            runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            val builder = factory.newDocumentBuilder()
            val doc = builder.parse(InputSource(StringReader(xml)))
            val items = doc.getElementsByTagName("item")
            val out = ArrayList<String>()
            for (i in 0 until items.length) {
                if (out.size >= max) break
                val item = items.item(i) as? Element ?: continue
                val titles = item.getElementsByTagName("title")
                if (titles.length == 0) continue
                val title = titles.item(0)?.textContent?.trim() ?: continue
                if (title.isNotBlank()) out += title.take(160)
            }
            out
        }.getOrDefault(emptyList())
    }

    /** One spoken+written Hinglish block: weather first, headlines after. Pure. */
    fun formatReport(report: WeatherReport, headlines: List<String>): String {
        val where = if (report.country.isNotBlank()) "${report.city}, ${report.country}" else report.city
        val humidity = if (report.humidityPct >= 0) ", nami ${report.humidityPct}%" else ""
        val wind = if (!report.windKmh.isNaN()) ", hawa ${"%.0f".format(report.windKmh)} km/h" else ""
        val today = if (!report.todayHighC.isNaN() && !report.todayLowC.isNaN()) {
            " Aaj: ${"%.0f".format(report.todayHighC)}°/${"%.0f".format(report.todayLowC)}°."
        } else ""
        val days = report.nextDays.joinToString(" ") { d ->
            val hi = if (!d.highC.isNaN()) "${"%.0f".format(d.highC)}°" else "?"
            val lo = if (!d.lowC.isNaN()) "${"%.0f".format(d.lowC)}°" else "?"
            "${d.date}: $hi/$lo (${d.condition})"
        }
        val forecast = if (days.isNotBlank()) "\nAane wale din: $days" else ""
        val news = if (headlines.isNotEmpty()) {
            "\n\nAaj ki khabrein:\n" + headlines.mapIndexed { i, h -> "${i + 1}. $h" }.joinToString("\n")
        } else ""
        return "Mausam — $where: abhi ${"%.0f".format(report.tempC)}°C " +
            "(lag raha ${"%.0f".format(report.feelsLikeC)}°C), ${report.condition}$humidity$wind.$today$forecast$news"
    }

    // ---- Network (suspending, Dispatchers.IO, never throws) ----

    /** City name → first geocoding hit, or null (unknown city / no network). */
    suspend fun geocode(city: String): GeoResult? = withContext(Dispatchers.IO) {
        runCatching {
            val q = URLEncoder.encode(city.trim(), Charsets.UTF_8.name())
            val url = "https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1&language=en&format=json"
            val text = get(url) ?: return@runCatching null
            parseGeocode(JSONObject(text))
        }.getOrNull()
    }

    /** Current + 4-day forecast for a geocoded place, or null on any failure. */
    suspend fun fetchWeather(geo: GeoResult): WeatherReport? = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.open-meteo.com/v1/forecast?latitude=${geo.latitude}&longitude=${geo.longitude}" +
                "&current=temperature_2m,relative_humidity_2m,apparent_temperature,weather_code,wind_speed_10m" +
                "&daily=weather_code,temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=4"
            val text = get(url) ?: return@runCatching null
            parseForecast(JSONObject(text), geo.name, geo.country)
        }.getOrNull()
    }

    /** Top India headlines (Hindi Google News RSS), or empty on any failure. */
    suspend fun fetchHeadlines(max: Int = 5): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val text = get("https://news.google.com/rss?hl=hi&gl=IN&ceid=IN:hi") ?: return@runCatching emptyList()
            parseRssHeadlines(text, max)
        }.getOrDefault(emptyList())
    }

    private fun get(url: String): String? {
        return runCatching {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Jarvis/1.36.18 (weather-news; Open-Meteo + Google News RSS)")
                .get()
                .build()
            httpClient.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return null
                resp.body?.string()?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()
    }
}
