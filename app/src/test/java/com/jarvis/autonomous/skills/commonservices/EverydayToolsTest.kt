package com.jarvis.autonomous.skills.commonservices

import com.jarvis.autonomous.data.CommonServiceStore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Common-services top slice — everyday tools + client parse
 * seams + saved-entity JSON round-trip (JVM, no network).
 */
class EverydayToolsTest {

    @Test
    fun calculatorExactArithmetic() {
        assertEquals(1000.0, EverydayTools.calculate("250*4")!!, 0.001)
        assertEquals(14.0, EverydayTools.calculate("2+3*4")!!, 0.001)
        assertEquals(20.0, EverydayTools.calculate("(2+3)*4")!!, 0.001)
        assertEquals(2.5, EverydayTools.calculate("10/4")!!, 0.001)
        assertNull(EverydayTools.calculate("10/0"))
        assertNull(EverydayTools.calculate("hello"))
        assertNull(EverydayTools.calculate("2+"))
        assertNull(EverydayTools.calculate(""))
    }

    @Test
    fun percentOfExact() {
        assertEquals(30.0, EverydayTools.percentOf(15.0, 200.0)!!, 0.001)
        assertEquals(0.0, EverydayTools.percentOf(0.0, 200.0)!!, 0.001)
    }

    @Test
    fun unitConversionExact() {
        assertEquals(500.0, EverydayTools.convert(5.0, "quintal", "kg")!!, 0.001)
        assertEquals(1000.0, EverydayTools.convert(1.0, "km", "m")!!, 0.001)
        assertEquals(212.0, EverydayTools.convert(100.0, "celsius", "fahrenheit")!!, 0.001)
        assertEquals(0.0, EverydayTools.convert(32.0, "f", "c")!!, 0.001)
        // Cross-family and unknown units never guess.
        assertNull(EverydayTools.convert(5.0, "kg", "km"))
        assertNull(EverydayTools.convert(5.0, "parsec", "km"))
    }

    @Test
    fun bighaKatthaNeverAssumed() {
        assertNull(EverydayTools.convert(1.0, "bigha", "sqft"))
        assertNull(EverydayTools.convert(1000.0, "sqft", "kattha"))
        assertTrue("bigha" in EverydayTools.AMBIGUOUS_UNITS)
    }

    @Test
    fun emiReportsTotalInterest() {
        val result = EverydayTools.emi(50000.0, 12.0, 24)!!
        // Known value: 50k @12% x24 -> EMI ~2353.67, interest ~6488.
        assertEquals(2353.67, result.monthlyEmi, 1.0)
        assertEquals(6488.0, result.totalInterest, 30.0)
        assertEquals(result.monthlyEmi * 24, result.totalPayable, 0.01)
        assertNull(EverydayTools.emi(0.0, 12.0, 24))
        assertNull(EverydayTools.emi(50000.0, 12.0, 0))
        val zeroRate = EverydayTools.emi(12000.0, 0.0, 12)!!
        assertEquals(1000.0, zeroRate.monthlyEmi, 0.001)
        assertEquals(0.0, zeroRate.totalInterest, 0.001)
    }

    @Test
    fun rupeesIndianGrouping() {
        assertEquals("₹840", EverydayTools.formatRupees(840.0))
        assertEquals("₹1,23,456", EverydayTools.formatRupees(123456.0))
        assertEquals("₹9,278", EverydayTools.formatRupees(9278.0))
        assertEquals("₹1,000.50", EverydayTools.formatRupees(1000.5))
    }

    @Test
    fun currencyParseSeam() {
        val json = JSONObject(
            """{"amount":1.0,"base":"USD","date":"2026-12-10","rates":{"INR":92.78}}"""
        )
        val rate = CommonServiceClient.parseCurrencyRate(json, "INR")!!
        assertEquals("USD", rate.base)
        assertEquals(92.78, rate.rate, 0.001)
        assertEquals("2026-12-10", rate.rateDate)
        assertNull(CommonServiceClient.parseCurrencyRate(json, "EUR"))
        assertNull(CommonServiceClient.parseCurrencyRate(JSONObject("{}"), "INR"))
    }

    @Test
    fun aqiParseSeamAndBand() {
        val json = JSONObject(
            """{"current":{"time":"2026-12-11T09:00","us_aqi":202,"pm2_5":72.6}}"""
        )
        val report = CommonServiceClient.parseAqi(json, "Purnea")!!
        assertEquals(202, report.usAqi)
        assertEquals(72.6, report.pm25!!, 0.001)
        assertEquals("bahut kharab (very unhealthy)", CommonServiceClient.aqiBand(202))
        assertEquals("achhi (good)", CommonServiceClient.aqiBand(42))
        assertNull(CommonServiceClient.parseAqi(JSONObject("{}"), "Purnea"))
    }

    @Test
    fun savedEntityJsonRoundTrip() {
        val entities = listOf(
            ServicePatternRegistry.SavedEntity(
                patternId = "pnr-status", entityKey = "1234567890",
                label = "PNR ••••••7890", lastSummary = "chart pending",
                lastCheckedMs = 1000L, watchJobId = "local-1", expiryMs = 2000L
            ),
            ServicePatternRegistry.SavedEntity(
                patternId = "vehicle-details", entityKey = "BR11AB1234",
                label = "Gaadi BR11AB1234", lastSummary = "insurance 2027 tak",
                lastCheckedMs = 3000L
            )
        )
        val parsed = CommonServiceStore.parseEntities(
            CommonServiceStore.entitiesToJson(entities)
        )
        assertEquals(2, parsed.size)
        // Newest first.
        assertEquals("BR11AB1234", parsed[0].entityKey)
        assertEquals("local-1", parsed[1].watchJobId)
        assertEquals(2000L, parsed[1].expiryMs)
        assertTrue(CommonServiceStore.parseEntities("not json").isEmpty())
        assertTrue(CommonServiceStore.parseEntities("[]").isEmpty())
    }
}
