package com.jarvis.autonomous.cafe

import java.net.URI

/**
 * Cafe 1 guardrail policies — pure Kotlin, unit-tested.
 *
 * Strictest-first (C-D1 unanswered): consent per person+service,
 * no-storage-by-default for others' identifiers, official-domain
 * allow-list, fee-sanity. Correct for self, family, or neighbours.
 */
object CafeConsentPolicy {
    /** Default consent lifetime: the case lifetime, capped at 90 days. */
    const val DEFAULT_TTL_MS: Long = 90L * 24 * 60 * 60 * 1000

    sealed class Verdict {
        object Allowed : Verdict()
        data class Refused(val reasonHinglish: String) : Verdict()
    }

    fun check(
        consent: CafeConsent?,
        personId: String,
        serviceId: String,
        nowMs: Long
    ): Verdict {
        if (consent == null) {
            return Verdict.Refused(
                "Pehle us vyakti ki anumati chahiye — bina anumati ke koi detail " +
                    "nahi li jayegi aur portal nahi khulega."
            )
        }
        if (consent.personId != personId || consent.serviceId != serviceId) {
            return Verdict.Refused(
                "Ye anumati kisi aur vyakti/service ke liye hai — har vyakti aur " +
                    "har service ke liye alag anumati lagti hai."
            )
        }
        if (consent.revokedAtMs > 0L) {
            return Verdict.Refused("Anumati wapas le li gayi hai — kaam band hai.")
        }
        if (nowMs > consent.expiresAtMs) {
            return Verdict.Refused("Anumati ki samay-seema khatm ho gayi — dobara anumati lo.")
        }
        return Verdict.Allowed
    }

    fun newConsent(
        personId: String,
        serviceId: String,
        nowMs: Long,
        rememberDetails: Boolean = false
    ): CafeConsent = CafeConsent(
        personId = personId,
        serviceId = serviceId,
        grantedAtMs = nowMs,
        expiresAtMs = nowMs + DEFAULT_TTL_MS,
        rememberDetails = rememberDetails
    )
}

/**
 * Official-domain allow-list + fee-sanity guard (research
 * 2026-12-11). Only the exact host matters — "RTPS 2" labels and
 * lookalike guide sites (biharone.org/.net, rtps*bihar*.com) are
 * blocked with a warning before any credential/payment handoff.
 */
object CafePortalPolicy {

    val OFFICIAL_HOSTS: Set<String> = setOf(
        "serviceonline.bihar.gov.in",
        "biharone.bihar.gov.in",
        "rtpsappeal.bihar.gov.in",
        "rtps.bihar.gov.in",
        "scholarships.gov.in",
        "pmsonline.bihar.gov.in",
        "scstpmsonline.bihar.gov.in",
        "instpmsonline.bihar.gov.in",
        "medhasoft.bihar.gov.in",
        "locator.csccloud.in",
        // All-India central families (live research 2026-12-11).
        "onlineservices.proteantech.in", "pan.utiitsl.com",
        "incometax.gov.in", "myaadhaar.uidai.gov.in",
        "uidai.gov.in", "voters.eci.gov.in", "pmkisan.gov.in",
        "beneficiary.nha.gov.in", "digilocker.gov.in",
        "digitallocker.gov.in", "irctc.co.in",
        "passportindia.gov.in", "eshram.gov.in",
        "sarathi.parivahan.gov.in", "parivahan.gov.in",
        "unifiedportal-mem.epfindia.gov.in",
        "passbook.epfindia.gov.in", "epfindia.gov.in",
        "nfsa.gov.in", "dc.crsorgi.gov.in", "crsorgi.gov.in",
        // State citizen-service portals (research 2026-12-11;
        // host still re-verified live before detail entry).
        "edistrict.up.gov.in", "aaplesarkar.mahaonline.gov.in",
        "edistrict.wb.gov.in", "mpedistrict.gov.in",
        "emitra.rajasthan.gov.in", "sevasindhu.karnataka.gov.in",
        "nadakacheri.karnataka.gov.in", "digitalgujarat.gov.in",
        "meeseva.ap.gov.in", "ts.meeseva.telangana.gov.in",
        "tnesevai.tn.gov.in", "tnedistrict.tn.gov.in",
        "services.kerala.gov.in", "edistrict.kerala.gov.in",
        "odishaone.gov.in", "edistrict.odisha.gov.in",
        "jharsewa.jharkhand.gov.in", "edistrict.cgstate.gov.in",
        "saralharyana.gov.in", "connect.punjab.gov.in",
        "sewasetu.assam.gov.in", "edistrict.assam.gov.in",
        "edistrict.delhigovt.nic.in", "eservices.uk.gov.in",
        "edistrict.hp.gov.in", "goaonline.gov.in",
        "eunnat.jk.gov.in", "scholarship.up.gov.in",
        "mahadbt.maharashtra.gov.in", "ssp.karnataka.gov.in",
        "egrantz.kerala.gov.in", "oasis.wb.gov.in",
        // Cafe 2 verified additions (research 2026-12-11).
        "eservice.arunachal.gov.in", "eservicesmanipur.gov.in",
        "sso.sikkim.gov.in", "services.mp.gov.in"
    )

    /** Hosts Jarvis must never use for a citizen case. */
    val FORBIDDEN_HOSTS: Set<String> = setOf(
        "instpmsonline.bihar.gov.in" // institute side, never students
    )

    private val LOOKALIKE_PATTERNS: List<Regex> = listOf(
        Regex("""^biharone\.(org|net|com|in)$"""),
        Regex("""rtps.*bihar.*\.(com|in|org|net)$"""),
        Regex("""serviceplusbihar.*\.(com|in|org|net)$"""),
        Regex("""castecertificate.*\.(com|in|org|net)$"""),
        Regex("""scholarships?-?gov.*\.(com|in|org|net)$""")
    )

    fun hostOf(url: String): String? = runCatching {
        URI(url.trim()).host?.lowercase()?.removePrefix("www.")
    }.getOrNull()

    enum class HostVerdict { OFFICIAL, GOV_UNLISTED, LOOKALIKE, UNKNOWN, FORBIDDEN }

    fun verdictForHost(host: String?): HostVerdict {
        val h = host?.lowercase()?.removePrefix("www.")?.trim().orEmpty()
        if (h.isBlank()) return HostVerdict.UNKNOWN
        if (h in FORBIDDEN_HOSTS) return HostVerdict.FORBIDDEN
        if (OFFICIAL_HOSTS.any { it.removePrefix("www.") == h }) {
            return HostVerdict.OFFICIAL
        }
        if (LOOKALIKE_PATTERNS.any { it.matches(h) }) return HostVerdict.LOOKALIKE
        if (h.endsWith(".gov.in") || h.endsWith(".nic.in")) return HostVerdict.GOV_UNLISTED
        return HostVerdict.UNKNOWN
    }

    fun verdictForUrl(url: String): HostVerdict = verdictForHost(hostOf(url))

    /** May Jarvis fill credentials/details on this host for a case? */
    fun mayEnterDetails(host: String?): Boolean =
        verdictForHost(host) == HostVerdict.OFFICIAL

    /** May a payment handoff happen on this host? Official only. */
    fun mayPay(host: String?): Boolean =
        verdictForHost(host) == HostVerdict.OFFICIAL

    fun warningHinglish(verdict: HostVerdict, host: String?): String = when (verdict) {
        HostVerdict.OFFICIAL -> ""
        HostVerdict.FORBIDDEN ->
            "Ye sansthan (institute) wala portal hai, chhatra ke liye nahi — ruk gaya."
        HostVerdict.LOOKALIKE ->
            "Savdhaan: ${host ?: "ye site"} sarkari portal jaisi dikhne wali nakli/guide " +
                "site lagti hai. Yahan koi detail ya paisa nahi diya jayega."
        HostVerdict.GOV_UNLISTED ->
            "Ye .gov.in site hai lekin Cafe ki jaanchi hui list me nahi hai — " +
                "aage badhne se pehle aap confirm karo."
        HostVerdict.UNKNOWN ->
            "Ye site sarkari list me nahi hai — yahan login, OTP ya paisa bilkul nahi."
    }

    sealed class FeeVerdict {
        object Ok : FeeVerdict()
        data class Warn(val reasonHinglish: String) : FeeVerdict()
        data class Block(val reasonHinglish: String) : FeeVerdict()
    }

    /**
     * Fee-sanity: certificates/scholarships are free on the portal
     * (NSP CSC-assisted total is fixed ₹30). Any other demand is
     * fraud until proven otherwise. Tatkal fee is prescribed on the
     * portal only — expected -1 means "read it there, confirm first".
     */
    fun checkFee(
        serviceId: String,
        expectedInr: Int,
        demandedInr: Int,
        viaCsc: Boolean = false
    ): FeeVerdict {
        if (demandedInr < 0) return FeeVerdict.Block("Fee samajh nahi aayi — ruk gaya.")
        if (expectedInr == 0) {
            if (demandedInr == 0) return FeeVerdict.Ok
            if (viaCsc && serviceId == "nsp-scholarship" && demandedInr == 30) {
                return FeeVerdict.Ok
            }
            return FeeVerdict.Block(
                "Ye service sarkari portal par muft hai — ₹$demandedInr ki maang " +
                    "dhokha ho sakti hai. Paisa mat do."
            )
        }
        if (expectedInr < 0) {
            return FeeVerdict.Warn(
                "Fee portal par jo dikhe wahi hogi — ₹$demandedInr dene se pehle " +
                    "portal par likhi fee khud padh kar confirm karo."
            )
        }
        return if (demandedInr == expectedInr) FeeVerdict.Ok
        else FeeVerdict.Warn(
            "Umeed ₹$expectedInr thi, maang ₹$demandedInr hai — pehle confirm karo."
        )
    }
}

/**
 * Person-bound fill resolution. The planner/LLM sees placeholders
 * ({{cafe:aadhaar}}), never values; substitution happens here at
 * fill time, bound to the active case. Owner FieldStore values
 * never resolve into another person's case (audit R-1), and
 * secret-class fields are never auto-filled at all.
 */
object CafeFillResolver {

    /** Canonical keys that are never auto-filled by Jarvis. */
    val NEVER_AUTOFILL: Set<String> = setOf(
        "aadhaar", "pan", "password", "otp", "pin", "cvv",
        "account number", "card"
    )

    /** Canonical keys treated as identifiers (masked + TTL-purged). */
    val IDENTIFIER_KEYS: Set<String> = setOf(
        "aadhaar", "pan", "account number", "card", "passport",
        "voter id", "mobile", "email", "date of birth", "dob"
    )

    fun placeholder(key: String): String = "{{cafe:$key}}"

    fun mask(value: String): String {
        val v = value.trim()
        if (v.length <= 4) return "••••"
        return "••••" + v.takeLast(4)
    }

    fun isSecretLabel(label: String): Boolean {
        val l = label.lowercase()
        return listOf("otp", "password", "pin", "cvv", "captcha")
            .any { l.contains(it) }
    }

    /**
     * Resolve one field for the active case. Returns null when the
     * field must not be auto-filled (secret class) or is unknown —
     * never a guessed value, never another person's value.
     * [ownerLookup] is consulted only for the owner's own case.
     */
    fun resolve(
        cafeCase: CafeCase,
        canonicalKey: String,
        ownerLookup: (String) -> String? = { null }
    ): String? {
        val key = canonicalKey.lowercase().trim()
        if (key in NEVER_AUTOFILL) return null
        cafeCase.fields[key]?.takeIf { it.isNotBlank() }?.let { return it }
        if (cafeCase.isSelf) {
            return ownerLookup(key)?.takeIf { it.isNotBlank() }
        }
        return null
    }

    /** Substitute {{cafe:key}} placeholders; unresolved stay visible. */
    fun substitute(
        text: String,
        cafeCase: CafeCase,
        ownerLookup: (String) -> String? = { null }
    ): Pair<String, List<String>> {
        val blocked = ArrayList<String>()
        val out = Regex("""\{\{cafe:([a-z0-9 _-]+)\}\}""").replace(text) { m ->
            val key = m.groupValues[1].trim()
            val value = resolve(cafeCase, key, ownerLookup)
            if (value == null) {
                blocked.add(key)
                "[${key} — vyakti khud bharega]"
            } else value
        }
        return out to blocked
    }

    /**
     * What the LLM may see about a case: names of fields present,
     * masked identifiers, never raw values.
     */
    fun llmSafeSummary(cafeCase: CafeCase): String {
        val parts = cafeCase.fields.entries.sortedBy { it.key }.map { (k, v) ->
            if (k in IDENTIFIER_KEYS) "$k=${mask(v)}" else "$k=${placeholder(k)}"
        }
        return "Cafe case: ${cafeCase.personDisplayName} ke liye " +
            "${cafeCase.serviceId}, status ${cafeCase.status}. Fields: " +
            parts.joinToString(", ")
    }

    /** Name/DOB consistency across documents — mismatch warns pre-submit. */
    fun consistencyWarnings(valuesByDoc: Map<String, Map<String, String>>): List<String> {
        val warnings = ArrayList<String>()
        for (key in listOf("name", "date of birth", "dob", "gender")) {
            val seen = valuesByDoc.entries
                .mapNotNull { (doc, fields) ->
                    fields[key]?.trim()?.lowercase()?.takeIf { it.isNotBlank() }
                        ?.let { doc to it }
                }
            val distinct = seen.map { it.second }.distinct()
            if (distinct.size > 1) {
                warnings.add(
                    "$key alag-alag document me alag hai (${seen.joinToString { it.first }}) — " +
                        "portal reject kar sakta hai, pehle mila lo."
                )
            }
        }
        return warnings
    }
}


/** Identifier TTL rule — pure, unit-tested without Android. */
object CafeTtlPolicy {
    const val IDENTIFIER_TTL_MS: Long = 7L * 24 * 60 * 60 * 1000
    const val CLOSE_GRACE_MS: Long = 24L * 60 * 60 * 1000

    fun purgeIfExpired(c: CafeCase, nowMs: Long): CafeCase {
        if (c.identifiersPurged) return c
        if (c.consent?.rememberDetails == true) return c
        val intakeDeadline = c.createdAtMs + IDENTIFIER_TTL_MS
        val closeDeadline = if (c.closedAtMs > 0L) c.closedAtMs + CLOSE_GRACE_MS
        else Long.MAX_VALUE
        if (nowMs < minOf(intakeDeadline, closeDeadline)) return c
        val kept = c.fields.filterKeys { it !in CafeFillResolver.IDENTIFIER_KEYS }
        return c.copy(
            fields = kept,
            identifiersPurged = true,
            updatedAtMs = nowMs
        ).withAudit("identifier fields TTL-purged", nowMs)
    }
}
