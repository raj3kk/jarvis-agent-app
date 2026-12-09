package com.jarvis.autonomous.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.18-PRO (vc 100) — WeatherClient pure-seam unit tests
 * (JVM, no Android, no network). N1 weather-news: Open-Meteo
 * JSON + Google News RSS parsing + the Hinglish report.
 */
class WeatherClientTest {

    @Test
    fun weatherCodeToHindiCoversCommonCodes() {
        assertEquals("bilkul saaf", WeatherClient.weatherCodeToHindi(0))
        assertEquals("barish", WeatherClient.weatherCodeToHindi(63))
        assertEquals("tez barish", WeatherClient.weatherCodeToHindi(65))
        assertEquals("kohra", WeatherClient.weatherCodeToHindi(45))
        assertEquals("aandhi-toofan (bijli ke saath)", WeatherClient.weatherCodeToHindi(95))
        assertEquals("mausam ki jaankari nahi", WeatherClient.weatherCodeToHindi(999))
        assertEquals("mausam ki jaankari nahi", WeatherClient.weatherCodeToHindi(-1))
    }

    @Test
    fun parseGeocodeTakesFirstHit() {
        val json = JSONObject(
            "{\"results\":[{\"name\":\"Patna\",\"country\":\"India\",\"latitude\":25.6,\"longitude\":85.1}," +
                "{\"name\":\"Patna City\",\"country\":\"India\",\"latitude\":25.6,\"longitude\":85.1}]}"
        )
        val geo = WeatherClient.parseGeocode(json)
        assertEquals("Patna", geo?.name)
        assertEquals("India", geo?.country)
        assertEquals(25.6, geo?.latitude ?: 0.0, 0.001)
    }

    @Test
    fun parseGeocodeReturnsNullWhenEmpty() {
        assertNull(WeatherClient.parseGeocode(JSONObject("{\"results\":[]}")))
        assertNull(WeatherClient.parseGeocode(JSONObject("{}")))
    }

    @Test
    fun parseForecastReadsCurrentAndNextDays() {
        val json = JSONObject(
            "{\"current\":{\"temperature_2m\":28.4,\"apparent_temperature\":30.1," +
                "\"relative_humidity_2m\":71,\"wind_speed_10m\":12.5,\"weather_code\":63}," +
                "\"daily\":{\"time\":[\"2026-12-09\",\"2026-12-10\",\"2026-12-11\",\"2026-12-12\"]," +
                "\"temperature_2m_max\":[31.0,32.0,30.0,29.0]," +
                "\"temperature_2m_min\":[19.0,20.0,18.0,17.0]," +
                "\"weather_code\":[63,0,2,61]}}"
        )
        val report = WeatherClient.parseForecast(json, "Patna", "India")
        assertEquals("Patna", report?.city)
        assertEquals(28.4, report?.tempC ?: 0.0, 0.001)
        assertEquals("barish", report?.condition)
        assertEquals(3, report?.nextDays?.size)
        assertEquals("2026-12-10", report?.nextDays?.get(0)?.date)
        assertEquals("bilkul saaf", report?.nextDays?.get(0)?.condition)
    }

    @Test
    fun parseForecastReturnsNullWhenShapeUnusable() {
        assertNull(WeatherClient.parseForecast(JSONObject("{}"), "Patna", "India"))
        assertNull(
            WeatherClient.parseForecast(
                JSONObject("{\"current\":{},\"daily\":{\"time\":[],\"temperature_2m_max\":[],\"temperature_2m_min\":[]}}"),
                "Patna", "India"
            )
        )
    }

    @Test
    fun parseRssHeadlinesReadsTitles() {
        val xml = "<?xml version=\"1.0\"?><rss><channel>" +
            "<item><title>Patna me barish - Dainik Bhaskar</title></item>" +
            "<item><title>India jeeta match - NDTV</title></item>" +
            "</channel></rss>"
        val headlines = WeatherClient.parseRssHeadlines(xml)
        assertEquals(2, headlines.size)
        assertTrue(headlines[0].contains("Patna me barish"))
        assertEquals(1, WeatherClient.parseRssHeadlines(xml, max = 1).size)
    }

    @Test
    fun parseRssHeadlinesNeverThrows() {
        assertTrue(WeatherClient.parseRssHeadlines("not xml at all").isEmpty())
        assertTrue(WeatherClient.parseRssHeadlines("").isEmpty())
        assertTrue(WeatherClient.parseRssHeadlines("<rss><channel><item><title>x</title></item>", max = 0).isEmpty())
    }

    @Test
    fun formatReportIsHinglishBlock() {
        val report = WeatherClient.WeatherReport(
            city = "Patna", country = "India", tempC = 28.4, feelsLikeC = 30.1,
            humidityPct = 71, windKmh = 12.5, condition = "barish",
            todayHighC = 31.0, todayLowC = 19.0,
            nextDays = listOf(
                WeatherClient.DayForecast("2026-12-10", 32.0, 20.0, "bilkul saaf")
            )
        )
        val text = WeatherClient.formatReport(report, listOf("Patna me barish - Dainik Bhaskar"))
        assertTrue(text.contains("Mausam — Patna, India:"))
        assertTrue(text.contains("28°C"))
        assertTrue(text.contains("barish"))
        assertTrue(text.contains("nami 71%"))
        assertTrue(text.contains("Aane wale din: 2026-12-10: 32°/20° (bilkul saaf)"))
        assertTrue(text.contains("Aaj ki khabrein:\n1. Patna me barish - Dainik Bhaskar"))
    }

    @Test
    fun formatReportWithoutHeadlinesOmitsNewsSection() {
        val report = WeatherClient.WeatherReport(
            city = "Patna", country = "", tempC = 28.0, feelsLikeC = 28.0,
            humidityPct = -1, windKmh = Double.NaN, condition = "bilkul saaf",
            todayHighC = Double.NaN, todayLowC = Double.NaN, nextDays = emptyList()
        )
        val text = WeatherClient.formatReport(report, emptyList())
        assertTrue(text.contains("Mausam — Patna:"))
        assertTrue(!text.contains("khabrein"))
    }
}
