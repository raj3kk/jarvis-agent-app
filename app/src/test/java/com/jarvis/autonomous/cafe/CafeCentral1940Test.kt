package com.jarvis.autonomous.cafe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Cafe 2 (1.94.0): central fill maps + NSP priority + portals. */
class CafeCentral1940Test {

    @Test fun centralMapsCoverFiveFamiliesPlusNsp() {
        assertEquals(
            setOf("pan-card", "aadhaar-services", "voter-id", "pm-kisan",
                "ayushman-card", "nsp-scholarship"),
            CafeCentral1940.ALL.map { it.serviceId }.toSet()
        )
    }

    @Test fun identifierFieldsAlwaysHumanOnly() {
        for (map in CafeCentral1940.ALL) {
            for (field in map.fields) {
                if (field.key in setOf("aadhaar", "otp", "account number", "pan", "pin")) {
                    assertTrue("${map.serviceId}/${field.key}", field.humanOnly)
                }
            }
        }
    }

    @Test fun readinessMissingAndHumanSeparated() {
        val r = CafeCentral1940.readiness(
            CafeCentral1940.PAN,
            mapOf("name" to "Ramesh", "aadhaar" to "123456789012")
        )
        assertTrue("name" in r.readyKeys)
        assertTrue("father name" in r.missingKeys)
        assertTrue("aadhaar" in r.humanKeys)
        assertFalse("aadhaar" in r.readyKeys)
        assertFalse(r.canStart)
    }

    @Test fun llmPlanCarriesPlaceholdersNeverValues() {
        val fields = mapOf("name" to "Ramesh Kumar", "mobile" to "9876543210")
        val plan = CafeCentral1940.llmSafePlan(
            CafeCentral1940.PAN, CafeCentral1940.readiness(CafeCentral1940.PAN, fields)
        )
        assertFalse(plan.contains("Ramesh"))
        assertFalse(plan.contains("9876543210"))
        assertTrue(plan.contains("{{cafe:name}}"))
    }

    @Test fun labelMatchExactAliasOnly() {
        assertEquals("father name",
            CafeCentral1940.matchLabel(CafeCentral1940.PAN, "Father's Name")?.key)
        assertNull(CafeCentral1940.matchLabel(CafeCentral1940.PAN, "kuch bhi"))
        assertNull(CafeCentral1940.matchLabel(CafeCentral1940.PAN, ""))
    }

    @Test fun nspUrgencyTiers() {
        val day = 24L * 60 * 60 * 1000
        val deadline = CafeCentral1940.NSP_STUDENT_DEADLINE_MS
        assertEquals(CafeCentral1940.NspUrgency.OPEN,
            CafeCentral1940.nspUrgency(deadline - 19 * day))
        assertEquals(CafeCentral1940.NspUrgency.LAST_WEEK,
            CafeCentral1940.nspUrgency(deadline - 3 * day))
        assertEquals(CafeCentral1940.NspUrgency.LAST_DAY,
            CafeCentral1940.nspUrgency(deadline - 3600_000L))
        assertEquals(CafeCentral1940.NspUrgency.STUDENT_CLOSED,
            CafeCentral1940.nspUrgency(deadline + day))
        assertEquals(CafeCentral1940.NspUrgency.CYCLE_CLOSED,
            CafeCentral1940.nspUrgency(CafeCentral1940.NSP_INSTITUTE_DEADLINE_MS + day))
        assertTrue(CafeCentral1940.nspLine(deadline - 3 * day).contains("31-12-2026"))
        assertTrue(CafeCentral1940.nspLine(deadline + day).contains("15-01-2027"))
    }

    @Test fun cafe2StatePortalsVerifiedAndAllowlisted() {
        for (state in listOf("Arunachal Pradesh", "Manipur", "Sikkim")) {
            val portal = CafeStatePortals.verifiedFor(state)
            assertTrue(state, portal != null && portal.verified)
            assertEquals(
                CafePortalPolicy.HostVerdict.OFFICIAL,
                CafePortalPolicy.verdictForHost(portal!!.host)
            )
        }
        // Unlisted state stays a candidate, never official.
        val candidate = CafeStatePortals.candidateHostFor("Tripura")
        assertEquals(
            CafePortalPolicy.HostVerdict.GOV_UNLISTED,
            CafePortalPolicy.verdictForHost(candidate)
        )
        assertFalse(CafePortalPolicy.mayEnterDetails(candidate))
        assertFalse(CafePortalPolicy.mayPay("biharone.org"))
    }

    @Test fun feeTruthFreeServicesBlockDemand() {
        assertTrue(
            CafePortalPolicy.checkFee("voter-id", 0, 500)
                is CafePortalPolicy.FeeVerdict.Block
        )
        assertTrue(
            CafePortalPolicy.checkFee("nsp-scholarship", 0, 30, viaCsc = true)
                is CafePortalPolicy.FeeVerdict.Ok
        )
    }
}
