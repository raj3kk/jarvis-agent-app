package com.jarvis.autonomous.cafe

import java.util.Locale

/**
 * Cafe 3 (1.99.0) — passport + driving licence deepening.
 *
 * CafeCentral1940 (Cafe 2) ke fill-map pattern par hi: taiyaar
 * field vs human-only identifier (aadhaar / passport number /
 * licence number / OTP — vyakti khud, Jarvis kabhi nahi bharta,
 * save nahi karta, LLM/log/hub me value kabhi nahi). Consent
 * per person + per service bina fill plan nahi (CafeEngine
 * pehle check karta hai). Fake-portal guard CafePortalPolicy
 * official list se (passportindia.gov.in,
 * sarathi.parivahan.gov.in). Fee portal par jo dikhe wahi,
 * paisa vyakti khud (SL-1), captcha human-assist (SL-4),
 * biometrics/test ke liye kendra/RTO jana hoga — bina uske
 * passport/licence ka vaada kabhi nahi.
 */
object CafePassportLicence1990 {

    private fun f(key: String, vararg aliases: String, req: Boolean = true) =
        CafeCentral1940.FillField(key, listOf(key) + aliases.toList(), req)

    private fun h(key: String, vararg aliases: String, req: Boolean = true) =
        CafeCentral1940.FillField(
            key, listOf(key) + aliases.toList(), req, humanOnly = true
        )

    val PASSPORT = CafeCentral1940.FillMap(
        "passport-seva", "Passport (apply / renewal / appointment)",
        listOf(
            f("name", "applicant name", "given name", "surname"),
            f("father name", "father's name"),
            f("mother name", "mother's name"),
            f("date of birth", "dob", "birth date"),
            f("district"), f("state"),
            f("mobile", "mobile number"),
            f("email", "email id"),
            h("aadhaar", "aadhaar number", "uid"),
            h("passport number", "old passport number", req = false),
            h("otp")
        ),
        listOf(
            "login/OTP vyakti khud", "captcha",
            "payment vyakti khud",
            "Passport Seva Kendra me biometrics — jana hoga",
            "ghoshna + submit vyakti khud"
        ),
        "Fee Passport Seva portal (passportindia.gov.in) par jo dikhe wahi hogi — " +
            "tatkal ka extra bhi official par hi. Agent zyada paisa maange to dhokha hai; " +
            "paisa aap khud official page par doge."
    )

    val DRIVING_LICENCE = CafeCentral1940.FillMap(
        "driving-licence", "Driving licence (Sarathi/Parivahan)",
        listOf(
            f("name", "applicant name"),
            f("father name", "father's name", "relative name"),
            f("date of birth", "dob"),
            f("district"), f("state"),
            f("mobile", "mobile number"),
            h("aadhaar", "aadhaar number", "uid"),
            h("licence number", "dl number", "learner licence number", req = false),
            h("otp")
        ),
        listOf(
            "OTP vyakti khud", "captcha",
            "payment vyakti khud",
            "test/biometrics ke liye RTO jana hoga",
            "ghoshna + submit vyakti khud"
        ),
        "Fee Sarathi (sarathi.parivahan.gov.in) par jo dikhe wahi hogi. " +
            "Bina test licence dilane ka vaada karne wala dhokha hai; " +
            "paisa aap khud official page par doge."
    )

    val ALL: List<CafeCentral1940.FillMap> = listOf(PASSPORT, DRIVING_LICENCE)

    fun byService(serviceId: String): CafeCentral1940.FillMap? =
        ALL.firstOrNull { it.serviceId == serviceId }

    enum class Variant(val titleHinglish: String) {
        NEW("Naya"), RENEWAL("Renewal / dobara jaari"),
        REISSUE("Reissue (kho gaya / kharab)"),
        TATKAL("Tatkal"), LEARNER("Learner licence"),
        PERMANENT("Permanent licence"),
        DUPLICATE("Duplicate licence"),
        ADDRESS_CHANGE("Pata badlav")
    }

    fun variantOf(serviceId: String, text: String): Variant {
        val lower = text.lowercase(Locale.ROOT)
        fun has(vararg w: String) = w.any { lower.contains(it) }
        return if (serviceId == "passport-seva") when {
            has("tatkal") -> Variant.TATKAL
            has("kho gaya", "kho gayi", "lost", "kharab", "reissue", "duplicate") ->
                Variant.REISSUE
            has("renew", "expire", "khatam ho gaya", "purana passport") ->
                Variant.RENEWAL
            else -> Variant.NEW
        } else when {
            has("learner", "seekhna", "ll ") -> Variant.LEARNER
            has("permanent", "pakka licence", "driving test") -> Variant.PERMANENT
            has("kho gaya", "lost", "duplicate") -> Variant.DUPLICATE
            has("pata badal", "address change", "address badal") ->
                Variant.ADDRESS_CHANGE
            has("renew", "expire", "khatam") -> Variant.RENEWAL
            else -> Variant.LEARNER
        }
    }

    /** Variant-wise document checklist — portal par usi din confirm. */
    fun documentsFor(serviceId: String, variant: Variant): List<String> =
        if (serviceId == "passport-seva") when (variant) {
            Variant.RENEWAL, Variant.REISSUE -> listOf(
                "purana passport (asli + copy)",
                "aadhaar", "pata saboot (bijli bill/bank passbook)",
                "janm saboot", "photo"
            )
            Variant.TATKAL -> listOf(
                "aadhaar", "janm saboot", "pata saboot", "photo",
                "tatkal ke liye portal par jo extra document likha ho wahi"
            )
            else -> listOf(
                "aadhaar", "janm saboot (janm praman patra / 10th marksheet)",
                "pata saboot (bijli bill/bank passbook)", "photo"
            )
        } else when (variant) {
            Variant.PERMANENT -> listOf(
                "learner licence", "aadhaar", "umar/pata saboot",
                "photo", "driving test ke liye gaadi/RTO slot"
            )
            Variant.RENEWAL -> listOf(
                "purana licence", "aadhaar", "photo",
                "medical certificate (umar ke hisaab se portal par confirm)"
            )
            Variant.DUPLICATE -> listOf(
                "aadhaar", "photo", "khoye licence ki jaankari (number khud daalna hoga)"
            )
            Variant.ADDRESS_CHANGE -> listOf(
                "licence", "naya pata saboot", "aadhaar", "photo"
            )
            else -> listOf(
                "aadhaar", "umar/pata saboot", "photo", "signature"
            )
        }

    fun checklistLine(serviceId: String, variantText: String): String {
        val map = byService(serviceId) ?: return ""
        val variant = variantOf(serviceId, variantText)
        val docs = documentsFor(serviceId, variant).joinToString("; ")
        return "${map.titleHinglish} — ${variant.titleHinglish}: documents taiyaar rakho: $docs. " +
            "Document list portal par usi din confirm karna. ${map.feeTruthHinglish} " +
            "Rukna hoga yahan: ${map.humanStops.joinToString(", ")}."
    }

    /** Fake-portal guard: official host hi detail/payment layak. */
    fun portalGuardLine(url: String): String {
        val verdict = CafePortalPolicy.verdictForUrl(url)
        return if (verdict == CafePortalPolicy.HostVerdict.OFFICIAL) {
            "Ye official sarkari portal hai."
        } else {
            CafePortalPolicy.warningHinglish(
                verdict, CafePortalPolicy.hostOf(url)
            )
        }
    }
}
