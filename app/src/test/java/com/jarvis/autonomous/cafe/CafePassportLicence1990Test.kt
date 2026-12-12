package com.jarvis.autonomous.cafe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cafe 3 (1.99.0): passport + driving licence deepening. */
class CafePassportLicence1990Test {

    @Test fun passportFillMapIdentifierHumanOnly() {
        val map = CafePassportLicence1990.byService("passport-seva")
        assertNotNull(map)
        val human = map!!.fields.filter { it.humanOnly }.map { it.key }
        assertTrue(human.containsAll(listOf("aadhaar", "passport number", "otp")))
        val ready = CafeCentral1940.readiness(
            map,
            mapOf(
                "name" to "Test", "father name" to "F", "mother name" to "M",
                "date of birth" to "01/01/2000", "district" to "Purnea",
                "state" to "Bihar", "mobile" to "9000000000",
                "email" to "a@b.in", "aadhaar" to "123412341234"
            )
        )
        assertTrue(ready.canStart)
        // Aadhaar value ke hote hue bhi human list me hi rahega.
        assertTrue(ready.humanKeys.contains("aadhaar"))
        assertFalse(ready.readyKeys.contains("aadhaar"))
        val plan = CafeCentral1940.llmSafePlan(map, ready)
        assertFalse(plan.contains("123412341234"))
    }

    @Test fun licenceFillMapIdentifierHumanOnly() {
        val map = CafePassportLicence1990.byService("driving-licence")
        assertNotNull(map)
        val human = map!!.fields.filter { it.humanOnly }.map { it.key }
        assertTrue(human.containsAll(listOf("aadhaar", "licence number", "otp")))
        assertTrue(map.humanStops.joinToString().contains("RTO"))
        assertTrue(map.feeTruthHinglish.contains("sarathi.parivahan.gov.in"))
        assertTrue(map.feeTruthHinglish.contains("dhokha"))
    }

    @Test fun variantsAndDocuments() {
        assertEquals(
            CafePassportLicence1990.Variant.TATKAL,
            CafePassportLicence1990.variantOf("passport-seva", "tatkal passport chahiye")
        )
        assertEquals(
            CafePassportLicence1990.Variant.REISSUE,
            CafePassportLicence1990.variantOf("passport-seva", "passport kho gaya")
        )
        assertEquals(
            CafePassportLicence1990.Variant.LEARNER,
            CafePassportLicence1990.variantOf("driving-licence", "learner licence banana hai")
        )
        assertEquals(
            CafePassportLicence1990.Variant.PERMANENT,
            CafePassportLicence1990.variantOf("driving-licence", "permanent licence driving test")
        )
        val line = CafePassportLicence1990.checklistLine("passport-seva", "renewal")
        assertTrue(line.contains("purana passport"))
        assertTrue(line.contains("biometrics"))
        assertTrue(line.contains("dhokha"))
    }

    @Test fun fakePortalGuard() {
        assertTrue(
            CafePassportLicence1990.portalGuardLine(
                "https://passportindia.gov.in/"
            ).contains("official")
        )
        assertTrue(
            CafePassportLicence1990.portalGuardLine(
                "https://sarathi.parivahan.gov.in/"
            ).contains("official")
        )
        val fake = CafePassportLicence1990.portalGuardLine(
            "https://passport-seva-fast.com/"
        )
        assertFalse(fake.contains("official sarkari portal hai"))
        assertTrue(fake.contains("nahi"))
    }
}
