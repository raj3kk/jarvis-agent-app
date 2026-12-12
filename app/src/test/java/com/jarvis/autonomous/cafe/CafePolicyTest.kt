package com.jarvis.autonomous.cafe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Cafe 1 guardrails: consent, separation, masking, domain/fee
 * guard, TTL purge, service definitions, redaction.
 */
class CafePolicyTest {

    private fun case(
        relation: CafeRelation = CafeRelation.OTHER,
        fields: Map<String, String> = emptyMap(),
        consent: CafeConsent? = CafeConsentPolicy.newConsent(
            "person-1", "rtps-certificates", 1_000L
        ),
        createdAtMs: Long = 1_000L,
        closedAtMs: Long = 0L
    ) = CafeCase(
        caseId = "cafe-1",
        personId = "person-1",
        personDisplayName = "Ramesh",
        relation = relation,
        serviceId = "rtps-certificates",
        portalHost = "serviceonline.bihar.gov.in",
        consent = consent,
        fields = fields,
        createdAtMs = createdAtMs,
        updatedAtMs = createdAtMs,
        closedAtMs = closedAtMs
    )

    @Test
    fun consentRequiredPerPersonAndService() {
        val now = 2_000L
        assertTrue(
            CafeConsentPolicy.check(null, "person-1", "rtps-certificates", now)
                is CafeConsentPolicy.Verdict.Refused
        )
        val consent = CafeConsentPolicy.newConsent("person-1", "rtps-certificates", 1_000L)
        assertTrue(
            CafeConsentPolicy.check(consent, "person-2", "rtps-certificates", now)
                is CafeConsentPolicy.Verdict.Refused
        )
        assertTrue(
            CafeConsentPolicy.check(consent, "person-1", "nsp-scholarship", now)
                is CafeConsentPolicy.Verdict.Refused
        )
        assertEquals(
            CafeConsentPolicy.Verdict.Allowed,
            CafeConsentPolicy.check(consent, "person-1", "rtps-certificates", now)
        )
        val revoked = consent.copy(revokedAtMs = 1_500L)
        assertTrue(
            CafeConsentPolicy.check(revoked, "person-1", "rtps-certificates", now)
                is CafeConsentPolicy.Verdict.Refused
        )
        assertTrue(
            CafeConsentPolicy.check(
                consent, "person-1", "rtps-certificates",
                consent.expiresAtMs + 1
            ) is CafeConsentPolicy.Verdict.Refused
        )
    }

    @Test
    fun officialDomainAllowListAndLookalikes() {
        assertEquals(
            CafePortalPolicy.HostVerdict.OFFICIAL,
            CafePortalPolicy.verdictForUrl(
                "https://serviceonline.bihar.gov.in/resources/homePage/10/loginEnglish.htm"
            )
        )
        assertEquals(
            CafePortalPolicy.HostVerdict.OFFICIAL,
            CafePortalPolicy.verdictForHost("biharone.bihar.gov.in")
        )
        assertEquals(
            CafePortalPolicy.HostVerdict.LOOKALIKE,
            CafePortalPolicy.verdictForHost("biharone.org")
        )
        assertEquals(
            CafePortalPolicy.HostVerdict.LOOKALIKE,
            CafePortalPolicy.verdictForHost("rtps4bihar.com")
        )
        assertEquals(
            CafePortalPolicy.HostVerdict.FORBIDDEN,
            CafePortalPolicy.verdictForHost("instpmsonline.bihar.gov.in")
        )
        assertFalse(CafePortalPolicy.mayPay("biharone.net"))
        assertFalse(CafePortalPolicy.mayEnterDetails("example.com"))
        assertTrue(CafePortalPolicy.mayPay("scholarships.gov.in"))
    }

    @Test
    fun feeSanityBlocksFreeServiceCharges() {
        assertEquals(
            CafePortalPolicy.FeeVerdict.Ok,
            CafePortalPolicy.checkFee("rtps-certificates", 0, 0)
        )
        assertTrue(
            CafePortalPolicy.checkFee("rtps-certificates", 0, 200)
                is CafePortalPolicy.FeeVerdict.Block
        )
        assertEquals(
            CafePortalPolicy.FeeVerdict.Ok,
            CafePortalPolicy.checkFee("nsp-scholarship", 0, 30, viaCsc = true)
        )
        assertTrue(
            CafePortalPolicy.checkFee("nsp-scholarship", 0, 500, viaCsc = true)
                is CafePortalPolicy.FeeVerdict.Block
        )
        assertTrue(
            CafePortalPolicy.checkFee("generic-form", -1, 100)
                is CafePortalPolicy.FeeVerdict.Warn
        )
    }

    @Test
    fun ownerValuesNeverResolveForAnotherPerson() {
        val other = case(fields = mapOf("name" to "Ramesh Kumar"))
        assertEquals(
            "Ramesh Kumar",
            CafeFillResolver.resolve(other, "name") { "Owner Name" }
        )
        // Field absent in case: owner lookup must NOT leak in.
        assertNull(CafeFillResolver.resolve(other, "district") { "Purnea" })
        val self = case(relation = CafeRelation.SELF)
        assertEquals(
            "Purnea",
            CafeFillResolver.resolve(self, "district") { "Purnea" }
        )
    }

    @Test
    fun secretFieldsNeverAutoFillAndIdentifiersMasked() {
        val c = case(
            fields = mapOf(
                "aadhaar" to "123456789012",
                "pan" to "ABCDE1234F",
                "name" to "Ramesh"
            )
        )
        assertNull(CafeFillResolver.resolve(c, "aadhaar"))
        assertNull(CafeFillResolver.resolve(c, "pan"))
        assertEquals("••••9012", CafeFillResolver.mask("123456789012"))
        val summary = CafeFillResolver.llmSafeSummary(c)
        assertFalse(summary.contains("123456789012"))
        assertFalse(summary.contains("ABCDE1234F"))
        val (text, blocked) = CafeFillResolver.substitute(
            "Naam {{cafe:name}}, aadhaar {{cafe:aadhaar}}", c
        )
        assertTrue(text.contains("Ramesh"))
        assertFalse(text.contains("123456789012"))
        assertEquals(listOf("aadhaar"), blocked)
    }

    @Test
    fun ttlPurgeRemovesIdentifiersOnly() {
        val c = case(
            fields = mapOf(
                "name" to "Ramesh", "aadhaar" to "123456789012",
                "mobile" to "9876543210", "district" to "Purnea"
            ),
            createdAtMs = 0L
        )
        val before = CafeTtlPolicy.purgeIfExpired(c, 1_000L)
        assertFalse(before.identifiersPurged)
        val after = CafeTtlPolicy.purgeIfExpired(
            c, CafeTtlPolicy.IDENTIFIER_TTL_MS + 1
        )
        assertTrue(after.identifiersPurged)
        assertEquals("Ramesh", after.fields["name"])
        assertEquals("Purnea", after.fields["district"])
        assertNull(after.fields["aadhaar"])
        assertNull(after.fields["mobile"])
        // Remember-consent keeps fields.
        val remembered = c.copy(
            consent = CafeConsentPolicy.newConsent(
                "person-1", "rtps-certificates", 0L, rememberDetails = true
            )
        )
        assertFalse(
            CafeTtlPolicy.purgeIfExpired(
                remembered, CafeTtlPolicy.IDENTIFIER_TTL_MS + 1
            ).identifiersPurged
        )
    }

    @Test
    fun auditAndRedactionCarryNoIdentifiers() {
        val c = case().withAudit("aadhaar 1234 5678 9012 pan ABCDE1234F noted", 5_000L)
        val event = c.audit.last().event
        assertFalse(CafeRedaction.containsIdentifier(event))
        assertFalse(event.contains("9012"))
    }

    @Test
    fun serviceDefinitionsCompleteAndRouterWorks() {
        for (def in CafeServices.ALL) {
            assertTrue(def.serviceId.isNotBlank())
            assertTrue(def.titleHinglish.isNotBlank())
            assertTrue(def.humanOnlySteps.isNotEmpty())
            if (def.serviceId !in setOf("generic-form", "state-certificates")) {
                assertTrue(def.officialHosts.isNotEmpty())
                assertTrue(def.startUrl.startsWith("https://"))
                assertEquals(
                    CafePortalPolicy.HostVerdict.OFFICIAL,
                    CafePortalPolicy.verdictForUrl(def.startUrl)
                )
            }
        }
        assertEquals(
            "biharone.bihar.gov.in",
            CafeServices.certificatePortal("Jehanabad").first
        )
        assertEquals(
            "serviceonline.bihar.gov.in",
            CafeServices.certificatePortal("Purnea").first
        )
    }

    @Test
    fun consistencyWarningsFlagMismatch() {
        val warnings = CafeFillResolver.consistencyWarnings(
            mapOf(
                "aadhaar" to mapOf("name" to "Ramesh Kumar"),
                "marksheet" to mapOf("name" to "Ramesh Kr")
            )
        )
        assertEquals(1, warnings.size)
        assertTrue(
            CafeFillResolver.consistencyWarnings(
                mapOf(
                    "aadhaar" to mapOf("name" to "Ramesh Kumar"),
                    "marksheet" to mapOf("name" to "ramesh kumar")
                )
            ).isEmpty()
        )
    }

    @Test
    fun allIndiaPatternsAndStateRegistry() {
        // Every work type has a pattern with human stops.
        assertEquals(6, CafePatterns.ALL.size)
        for (pattern in CafePatterns.ALL) {
            assertTrue(pattern.steps.isNotEmpty())
            assertTrue(pattern.humanStops.isNotEmpty())
        }
        assertEquals(
            CafeWorkType.CERTIFICATE,
            CafePatterns.workTypeForService("state-certificates")
        )
        assertEquals(
            CafeWorkType.SCHOLARSHIP,
            CafePatterns.workTypeForService("nsp-scholarship")
        )
        // Verified registry: Bihar only until research promotes more.
        assertEquals(
            "serviceonline.bihar.gov.in",
            CafeStatePortals.verifiedFor("Bihar")?.host
        )
        assertEquals(
            "edistrict.up.gov.in",
            CafeStatePortals.verifiedFor("Uttar Pradesh")?.host
        )
        assertEquals("sso.sikkim.gov.in", CafeStatePortals.verifiedFor("Sikkim")?.host) // Cafe 2 verified
        // Candidate by pattern is GOV_UNLISTED, never OFFICIAL.
        val candidate = CafeStatePortals.candidateHostFor("Tripura")
        assertEquals(
            CafePortalPolicy.HostVerdict.GOV_UNLISTED,
            CafePortalPolicy.verdictForHost(candidate)
        )
        assertFalse(CafePortalPolicy.mayEnterDetails(candidate))
        // Central families present in catalogue.
        val ids = CafeServices.ALL.map { it.serviceId }.toSet()
        for (id in listOf(
            "pan-card", "aadhaar-services", "voter-id", "pm-kisan",
            "ayushman-card", "digilocker", "irctc-ticket",
            "passport-seva", "e-shram", "driving-licence",
            "state-certificates"
        )) assertTrue("missing $id", id in ids)
    }

    @Test
    fun caseJsonRoundTrip() {
        val c = case(
            fields = mapOf("name" to "Ramesh"),
            consent = CafeConsentPolicy.newConsent("person-1", "rtps-certificates", 1_000L)
        ).copy(
            ackNumber = "BR123",
            pendingStep = CafePendingStep(
                CafeParkKind.OTP, "person-1",
                "serviceonline.bihar.gov.in", "OTP daalna hai", 2_000L
            )
        )
        val back = CafeCase.fromJson(c.toJson())
        assertEquals(c.caseId, back.caseId)
        assertEquals("BR123", back.ackNumber)
        assertEquals(CafeParkKind.OTP, back.pendingStep?.kind)
        assertEquals("Ramesh", back.fields["name"])
    }
}
