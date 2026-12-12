package com.jarvis.autonomous.skills.commonservices

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Common-services top slice — intent/entity extraction tests
 * (JVM, no Android, no network). The classifier is the honesty
 * boundary: entities are validated in code, a missing entity
 * asks one question, and a PNR/plate can never reach a search
 * query.
 */
class CommonServicePolicyTest {

    @Test
    fun pnrWithContextClassifies() {
        val c = CommonServicePolicy.classify("PNR 1234567890 ka status batao")
        assertEquals("pnr-status", c.patternId)
        assertEquals("1234567890", c.entities.pnr)
        assertNull(c.missingQuestion)
    }

    @Test
    fun pnrWithoutNumberAsks() {
        val c = CommonServicePolicy.classify("mera PNR status batao")
        assertEquals("pnr-status", c.patternId)
        assertNotNull(c.missingQuestion)
    }

    @Test
    fun barePhoneNumberIsNotPnr() {
        // 10 digits without PNR context must not become a PNR lookup.
        val c = CommonServicePolicy.classify("1234567890 par call karo")
        assertFalse(c.patternId == "pnr-status")
        assertNull(c.entities.pnr)
    }

    @Test
    fun trainRunningNeedsNumber() {
        val withNumber = CommonServicePolicy.classify("train 12345 kahan hai, late hai kya")
        assertEquals("train-running", withNumber.patternId)
        assertEquals("12345", withNumber.entities.trainNumber)
        val without = CommonServicePolicy.classify("meri train kahan hai")
        assertEquals("train-running", without.patternId)
        assertNotNull(without.missingQuestion)
    }

    @Test
    fun trainBookingIsEnquiryPrepare() {
        // Slice 2 (1.94.0): booking intent is its own
        // book-to-payment-gate pattern, still prepare-only.
        val c = CommonServicePolicy.classify("Patna se Delhi train ticket book karna hai")
        assertEquals("train-booking", c.patternId)
        val pattern = ServicePatternRegistry.byId("train-booking")!!
        assertTrue(pattern.prepareOnly)
    }

    @Test
    fun plateExtractsAndNormalises() {
        assertEquals("BR11AB1234", CommonServicePolicy.extractPlate("gaadi BR11AB1234 details"))
        assertEquals("DL8CAF1234", CommonServicePolicy.extractPlate("DL 8C AF 1234 kiska hai"))
        assertEquals("22BH1234AA", CommonServicePolicy.extractPlate("22BH1234AA"))
        assertNull(CommonServicePolicy.extractPlate("BR11 sirf itna"))
    }

    @Test
    fun vehicleWordsWithoutPlateAsk() {
        val c = CommonServicePolicy.classify("meri gaadi ki insurance expiry check karo")
        assertEquals("vehicle-details", c.patternId)
        assertNotNull(c.missingQuestion)
        assertTrue(c.missingQuestion!!.contains("BR11AB1234"))
    }

    @Test
    fun flightStatusExtractsNumber() {
        val c = CommonServicePolicy.classify("flight 6E123 ka status batao")
        assertEquals("flight-status", c.patternId)
        assertEquals("6E123", c.entities.flightNumber)
        assertEquals(
            "flight 6E123 status today",
            CommonServicePolicy.searchQuery("flight-status", c.entities)
        )
    }

    @Test
    fun courierAwbAutoDetects() {
        val c = CommonServicePolicy.classify("parcel EE123456789IN kahan hai")
        assertEquals("courier-tracking", c.patternId)
        assertEquals("EE123456789IN", c.entities.awb)
    }

    @Test
    fun billClassifiesWithBillerAmountDate() {
        val c = CommonServicePolicy.classify("bijli bill 840 rupaye 20/12/2026 tak yaad dilao")
        assertEquals("bill-recharge", c.patternId)
        assertEquals("Bijli (electricity)", c.entities.biller)
        assertEquals(840.0, c.entities.amountRupees!!, 0.001)
        assertNotNull(c.entities.dateMs)
        assertTrue(c.entities.wantsWatch)
    }

    @Test
    fun pricesClassify() {
        assertEquals(
            "gold-price",
            CommonServicePolicy.classify("aaj sone ka bhav kya hai").patternId
        )
        val fuel = CommonServicePolicy.classify("Purnea me petrol ka rate batao")
        assertEquals("fuel-price", fuel.patternId)
        assertEquals("Purnea", fuel.entities.city)
        val mandi = CommonServicePolicy.classify("makka ka mandi bhav batao")
        assertEquals("mandi-price", mandi.patternId)
        assertEquals("makka", mandi.entities.crop)
    }

    @Test
    fun cricketCurrencyAqiClassify() {
        assertEquals(
            "cricket-score",
            CommonServicePolicy.classify("cricket score kya hai").patternId
        )
        val currency = CommonServicePolicy.classify("100 dollar kitne rupaye hoga")
        assertEquals("currency", currency.patternId)
        assertEquals("USD", currency.entities.currencyFrom)
        assertEquals("INR", currency.entities.currencyTo)
        assertEquals(
            "aqi",
            CommonServicePolicy.classify("Patna ka AQI batao").patternId
        )
    }

    @Test
    fun everydayToolsClassify() {
        assertEquals(
            "everyday-tools",
            CommonServicePolicy.classify("250 guna 4 kitna hoga hisaab karo").patternId
        )
        assertEquals(
            "everyday-tools",
            CommonServicePolicy.classify("5 quintal kitne kg").patternId
        )
        assertEquals(
            "everyday-tools",
            CommonServicePolicy.classify("50000 loan 12% 24 mahine EMI kitni").patternId
        )
    }

    @Test
    fun unknownAsksInsteadOfGuessing() {
        val c = CommonServicePolicy.classify("kuch ajeeb sa kaam hai")
        assertNull(c.patternId)
        assertNotNull(c.missingQuestion)
    }

    @Test
    fun searchQueryNeverCarriesPnrOrPlate() {
        // OFFICIAL_PAGE patterns have no search query at all.
        val entities = CommonServicePolicy.Entities(pnr = "1234567890", plate = "BR11AB1234")
        assertNull(CommonServicePolicy.searchQuery("pnr-status", entities))
        assertNull(CommonServicePolicy.searchQuery("vehicle-details", entities))
        assertNull(CommonServicePolicy.searchQuery("train-running", entities))
        // And every BROWSER_SEARCH query is entity-built, not raw text.
        for (pattern in ServicePatternRegistry.PATTERNS) {
            if (pattern.sourceKind == ServicePatternRegistry.SourceKind.BROWSER_SEARCH) {
                val query = CommonServicePolicy.searchQuery(
                    pattern.id,
                    CommonServicePolicy.Entities(
                        flightNumber = "6E123", crop = "makka", city = "Purnea",
                        shop = ShopDaily1970.ShopEntities(product = "phone"),
                        slice4 = ResultsJobsNearby1990.Entities(
                            ResultsJobsNearby1990.Kind.NEARBY,
                            board = "CBSE", role = "Teacher",
                            category = "Hospital", city = "Purnea"
                        )
                    )
                )
                assertNotNull("${pattern.id} needs a query builder", query)
                assertFalse(query!!.contains("1234567890"))
                assertFalse(query.contains("BR11AB1234"))
            }
        }
    }

    @Test
    fun dateExtractionRejectsOverflow() {
        assertNotNull(CommonServicePolicy.extractDateMs("20/12/2026"))
        assertNull(CommonServicePolicy.extractDateMs("31/02/2026"))
        assertNull(CommonServicePolicy.extractDateMs("koi date nahi"))
    }

    @Test
    fun registryCoversSlicePatterns() {
        val ids = ServicePatternRegistry.PATTERNS.map { it.id }.toSet()
        for (expected in listOf(
            "pnr-status", "train-running", "train-enquiry", "flight-status",
            "courier-tracking", "vehicle-details", "gold-price", "fuel-price",
            "mandi-price", "currency", "aqi", "everyday-tools", "bill-recharge",
            "cricket-score"
        )) {
            assertTrue("missing pattern $expected", expected in ids)
        }
        // Every pattern names its extract schema + source (card honesty).
        for (pattern in ServicePatternRegistry.PATTERNS) {
            assertTrue(pattern.extractFields.isNotEmpty())
            assertTrue(pattern.sourceName.isNotBlank())
        }
    }

    @Test
    fun cardFormatCarriesSourceAndCheckedAt() {
        val card = ServicePatternRegistry.ResultCard(
            patternId = "currency",
            title = "Currency conversion",
            status = ServicePatternRegistry.CardStatus.OK,
            lines = listOf("1 USD = 92.78 INR"),
            source = "Frankfurter (ECB daily rates)",
            checkedAtMs = 1_766_000_000_000L,
            nextStep = "Rate date dekh lena."
        )
        val text = card.format()
        assertTrue(text.contains("Source: Frankfurter"))
        assertTrue(text.contains("check kiya:"))
        assertTrue(text.contains("Rate date dekh lena."))
    }

    @Test
    fun watchCommandReentersSamePattern() {
        val command = ServicePatternRegistry.watchCommand("pnr-status", "1234567890", "PNR")
        val reclassified = CommonServicePolicy.classify(command)
        assertEquals("pnr-status", reclassified.patternId)
        // A watch firing must not schedule another watch.
        assertFalse(reclassified.entities.wantsWatch)
        val billCommand = ServicePatternRegistry.watchCommand("bill-recharge", "123456", "Bijli")
        assertFalse(CommonServicePolicy.classify(billCommand).entities.wantsWatch)
    }

    @Test
    fun maskTailHidesConsumerId() {
        assertEquals("••••••3456", ServicePatternRegistry.maskTail("1234563456"))
        assertEquals("1234", ServicePatternRegistry.maskTail("1234"))
    }
}
