package com.jarvis.autonomous.cafe

/**
 * Cafe pattern engine — all-India by design (user correction
 * 2026-12-11: "all over india ka sara kuch karo; Jarvis ko
 * trained karo taaki sab kaam ka pattern samjhe, Jarvis pura
 * apne se kare").
 *
 * Jarvis learns the PATTERN of each work type once; a new
 * state/portal is then a pattern + small per-portal delta
 * (host, fee, SLA, field/document tweaks), never new code.
 * Bihar RTPS is the first concrete portal, not the scope.
 *
 * Pattern training rules (samajhdar): patterns are saved
 * WITHOUT personal details; a learned pattern is a template of
 * steps/labels, never a person's values. Cafe-origin flows are
 * excluded from automatic flow-skill filing (audit R-4) — a
 * pattern is authored/reviewed, not scraped from a case.
 */
enum class CafeWorkType {
    CERTIFICATE, SCHOLARSHIP, FORM, DOCUMENT_CREATE,
    STATUS_CHECK, DOWNLOAD
}

data class CafePattern(
    val workType: CafeWorkType,
    val titleHinglish: String,
    /** Ordered generic steps Jarvis follows on any portal. */
    val steps: List<String>,
    /** Canonical field keys this work type usually needs. */
    val fieldKeys: List<String>,
    /** Document keys usually required. */
    val documentKeys: List<String>,
    /** Steps only the person can do (SL-1/3/4). */
    val humanStops: List<String>,
    /** How the acknowledgement usually looks / where it appears. */
    val ackHints: List<String>,
    /** How status is usually checked. */
    val statusHints: List<String>
)

object CafePatterns {

    val CERTIFICATE = CafePattern(
        workType = CafeWorkType.CERTIFICATE,
        titleHinglish = "Certificate apply (kisi bhi rajya)",
        steps = listOf(
            "kaam poochho — kis kaam ke liye chahiye (level/purpose tay hota hai)",
            "pehle se valid certificate hai kya — hai to dobara apply mat karo",
            "vyakti + anumati confirm karo",
            "rajya ka official portal jaancho (allow-list / .gov.in + confirm)",
            "document checklist mila lo, naam/DOB consistency check",
            "portal par service chuno, form bharo (cascading jila/block dhyaan se)",
            "photo/annexure upload (chhoti saaf file), preview dikhao",
            "ghoshna + submit vyakti khud kare",
            "ack/reference number note karo, status reminder lagao",
            "taiyaar hone par download karke case me rakho"
        ),
        fieldKeys = listOf(
            "name", "father name", "mother name", "date of birth",
            "village", "block", "district", "state", "mobile", "email"
        ),
        documentKeys = listOf(
            "photo", "aadhaar ya identity proof",
            "pata/jaati/aay ka saboot (rajya ke niyam se)"
        ),
        humanStops = listOf("login/OTP", "captcha", "ghoshna + submit", "payment (agar lage)"),
        ackHints = listOf("application reference number", "SMS/email ack", "portal inbox"),
        statusHints = listOf("reference number + tareekh se track", "SMS link se download")
    )

    val SCHOLARSHIP = CafePattern(
        workType = CafeWorkType.SCHOLARSHIP,
        titleHinglish = "Scholarship apply (NSP / rajya)",
        steps = listOf(
            "scheme + last date portal se usi din padho — yaad se mat bolo",
            "eligibility mila lo (class, category, aay, institute)",
            "OTR/registration hai kya — nahi to pehle woh (face-auth app step)",
            "document checklist: marksheet, admission, aay/jaati certificate, bank",
            "bank account aadhaar-seeded hai kya jaancho",
            "form bharo, upload karo, preview dikhao",
            "ghoshna + submit chhatra khud kare",
            "ack note karo; institute verification ki deadline yaad dilao",
            "defective aaye to samay par sudharo"
        ),
        fieldKeys = listOf(
            "name", "father name", "mother name", "date of birth",
            "school/college", "course", "district", "state", "mobile", "email"
        ),
        documentKeys = listOf(
            "aadhaar", "marksheet", "admission proof + fee receipt",
            "aay certificate", "jaati certificate", "bank passbook", "photo"
        ),
        humanStops = listOf(
            "OTR face authentication (app)", "OTP", "captcha",
            "ghoshna + submit", "institute verification karwana"
        ),
        ackHints = listOf("application id", "institute ko bheja gaya status"),
        statusHints = listOf("portal login status", "institute/district verification stage")
    )

    val FORM = CafePattern(
        workType = CafeWorkType.FORM,
        titleHinglish = "Koi bhi sarkari form",
        steps = listOf(
            "form + official site pehchano, allow-list jaancho",
            "vyakti + anumati, document checklist",
            "page ke fields padho, label se mila kar bharo — andaza kabhi nahi",
            "cascading dropdown: pehle parent, phir child options ka intezaar",
            "upload taiyaar karo (size/format portal ke hisaab se)",
            "summary dikha kar review karwao",
            "ghoshna + submit vyakti khud kare",
            "ack note karo, status reminder lagao"
        ),
        fieldKeys = listOf("name", "mobile", "email", "district", "state"),
        documentKeys = listOf("portal ki list ke hisaab se"),
        humanStops = listOf("login/OTP", "captcha", "ghoshna + submit", "payment"),
        ackHints = listOf("acknowledgement number", "SMS/email"),
        statusHints = listOf("ack number se track page")
    )

    val DOCUMENT_CREATE = CafePattern(
        workType = CafeWorkType.DOCUMENT_CREATE,
        titleHinglish = "Document banana (sachchi jaankari se)",
        steps = listOf(
            "kya document chahiye aur kis kaam ke liye — saaf karo",
            "sirf vyakti ki di sachchi jaankari lo",
            "template se draft banao (self-declaration, application letter)",
            "vyakti ko padh kar sunao/dikhao, sudhaar karo",
            "PDF banao; hastakshar vyakti khud kare",
            "nakli sarkari document/seal/hastakshar kabhi nahi"
        ),
        fieldKeys = listOf("name", "father name", "village", "district", "state"),
        documentKeys = listOf("pehchan saboot (naam milan ke liye)"),
        humanStops = listOf("hastakshar", "ghoshna ki sachchai ki zimmedari"),
        ackHints = listOf("taiyaar PDF case me"),
        statusHints = listOf("jama kiya to ack note karo")
    )

    val STATUS_CHECK = CafePattern(
        workType = CafeWorkType.STATUS_CHECK,
        titleHinglish = "Status check",
        steps = listOf(
            "case/ack number pehchano",
            "official track page kholo",
            "ack + tareekh/naam bharo",
            "captcha/OTP aaye to vyakti bhare",
            "status padh kar batao, agli tareekh note karo"
        ),
        fieldKeys = listOf("name"),
        documentKeys = emptyList(),
        humanStops = listOf("captcha", "OTP"),
        ackHints = listOf("status page ka result"),
        statusHints = listOf("tracker me next-check update")
    )

    val DOWNLOAD = CafePattern(
        workType = CafeWorkType.DOWNLOAD,
        titleHinglish = "Certificate/document download",
        steps = listOf(
            "taiyaar hone ka saboot (SMS/status) jaancho",
            "official download page kholo",
            "ack/reference se download karo",
            "PDF case me rakho, naam/number mila lo",
            "vyakti ko batao; print chahiye to dukaan/CSC ka rasta batao"
        ),
        fieldKeys = listOf("name"),
        documentKeys = emptyList(),
        humanStops = listOf("OTP", "captcha"),
        ackHints = listOf("download hua PDF"),
        statusHints = listOf("case DONE mark karo")
    )

    val ALL: List<CafePattern> = listOf(
        CERTIFICATE, SCHOLARSHIP, FORM, DOCUMENT_CREATE,
        STATUS_CHECK, DOWNLOAD
    )

    fun forWorkType(type: CafeWorkType): CafePattern =
        ALL.first { it.workType == type }

    /** Work type for a catalogue service id. */
    fun workTypeForService(serviceId: String): CafeWorkType = when {
        serviceId.contains("certificate") || serviceId == "rtps-certificates" ->
            CafeWorkType.CERTIFICATE
        serviceId.contains("scholarship") || serviceId.contains("pms") ||
            serviceId.contains("medhasoft") -> CafeWorkType.SCHOLARSHIP
        serviceId.contains("document") -> CafeWorkType.DOCUMENT_CREATE
        else -> CafeWorkType.FORM
    }
}

/**
 * State portal registry — verified entries only. A state not in
 * the registry is handled by pattern: candidate ServicePlus host
 * is proposed, verified live (.gov.in + user confirm), and only
 * then used. Never hard-code an unverified host as official.
 */
data class CafeStatePortal(
    val state: String,
    val host: String,
    val startUrl: String,
    val kind: String,
    val verified: Boolean
)

object CafeStatePortals {

    val VERIFIED: List<CafeStatePortal> = listOf(
        CafeStatePortal(
            "Bihar", "serviceonline.bihar.gov.in",
            "https://serviceonline.bihar.gov.in/resources/homePage/10/loginEnglish.htm",
            "ServicePlus/RTPS", verified = true
        ),
        CafeStatePortal(
            "Bihar", "biharone.bihar.gov.in",
            "https://biharone.bihar.gov.in/home",
            "BiharOne single-window", verified = true
        ),
        // Major-state citizen portals (live research 2026-12-11,
        // DARPG census + corroboration). Host is re-verified live
        // before any detail entry; states rename portals.
        CafeStatePortal("Uttar Pradesh", "edistrict.up.gov.in",
            "https://edistrict.up.gov.in/", "e-District", true),
        CafeStatePortal("Maharashtra", "aaplesarkar.mahaonline.gov.in",
            "https://aaplesarkar.mahaonline.gov.in/", "Aaple Sarkar", true),
        CafeStatePortal("West Bengal", "edistrict.wb.gov.in",
            "https://edistrict.wb.gov.in/", "e-District", true),
        CafeStatePortal("Madhya Pradesh", "mpedistrict.gov.in",
            "https://mpedistrict.gov.in/", "MP e-District", true),
        CafeStatePortal("Rajasthan", "emitra.rajasthan.gov.in",
            "https://emitra.rajasthan.gov.in/", "e-Mitra + RajSSO", true),
        CafeStatePortal("Karnataka", "sevasindhu.karnataka.gov.in",
            "https://sevasindhu.karnataka.gov.in/", "Seva Sindhu", true),
        CafeStatePortal("Gujarat", "digitalgujarat.gov.in",
            "https://digitalgujarat.gov.in/", "Digital Gujarat", true),
        CafeStatePortal("Andhra Pradesh", "meeseva.ap.gov.in",
            "https://meeseva.ap.gov.in/", "MeeSeva", true),
        CafeStatePortal("Telangana", "ts.meeseva.telangana.gov.in",
            "https://ts.meeseva.telangana.gov.in/", "MeeSeva", true),
        CafeStatePortal("Tamil Nadu", "tnesevai.tn.gov.in",
            "https://tnesevai.tn.gov.in/", "e-Sevai", true),
        CafeStatePortal("Kerala", "services.kerala.gov.in",
            "https://services.kerala.gov.in/", "e-Sevanam", true),
        CafeStatePortal("Odisha", "odishaone.gov.in",
            "https://odishaone.gov.in/", "OdishaOne", true),
        CafeStatePortal("Jharkhand", "jharsewa.jharkhand.gov.in",
            "https://jharsewa.jharkhand.gov.in/", "JharSewa", true),
        CafeStatePortal("Chhattisgarh", "edistrict.cgstate.gov.in",
            "https://edistrict.cgstate.gov.in/", "e-District", true),
        CafeStatePortal("Haryana", "saralharyana.gov.in",
            "https://saralharyana.gov.in/", "Saral Haryana", true),
        CafeStatePortal("Punjab", "connect.punjab.gov.in",
            "https://connect.punjab.gov.in/", "Punjab Connect", true),
        CafeStatePortal("Assam", "sewasetu.assam.gov.in",
            "https://sewasetu.assam.gov.in/", "SewaSetu", true),
        CafeStatePortal("Delhi", "edistrict.delhigovt.nic.in",
            "https://edistrict.delhigovt.nic.in/", "e-District Delhi", true),
        CafeStatePortal("Uttarakhand", "eservices.uk.gov.in",
            "https://eservices.uk.gov.in/", "ServicePlus", true),
        CafeStatePortal("Himachal Pradesh", "edistrict.hp.gov.in",
            "https://edistrict.hp.gov.in/", "e-District", true),
        CafeStatePortal("Goa", "goaonline.gov.in",
            "https://goaonline.gov.in/", "Goa Online", true),
        CafeStatePortal("Jammu and Kashmir", "eunnat.jk.gov.in",
            "https://eunnat.jk.gov.in/", "e-UNNAT", true),
        // Cafe 2 additions (DARPG census + corroboration research
        // 2026-12-11; host re-verified live before detail entry).
        CafeStatePortal("Arunachal Pradesh", "eservice.arunachal.gov.in",
            "https://eservice.arunachal.gov.in/", "ServicePlus", true),
        CafeStatePortal("Manipur", "eservicesmanipur.gov.in",
            "https://eservicesmanipur.gov.in/", "ServicePlus", true),
        CafeStatePortal("Sikkim", "sso.sikkim.gov.in",
            "https://sso.sikkim.gov.in/", "Sikkim SSO", true),
        CafeStatePortal("Madhya Pradesh", "services.mp.gov.in",
            "https://services.mp.gov.in/", "MP services", true),
        CafeStatePortal("Karnataka", "nadakacheri.karnataka.gov.in",
            "https://nadakacheri.karnataka.gov.in/", "Nadakacheri revenue", true),
        CafeStatePortal("Tamil Nadu", "tnedistrict.tn.gov.in",
            "https://tnedistrict.tn.gov.in/", "e-District TN", true),
        CafeStatePortal("Kerala", "edistrict.kerala.gov.in",
            "https://edistrict.kerala.gov.in/", "e-District Kerala", true),
        CafeStatePortal("Odisha", "edistrict.odisha.gov.in",
            "https://edistrict.odisha.gov.in/", "e-District Odisha", true),
        CafeStatePortal("Assam", "edistrict.assam.gov.in",
            "https://edistrict.assam.gov.in/", "e-District Assam", true)
    )

    fun verifiedFor(state: String): CafeStatePortal? =
        VERIFIED.firstOrNull { it.state.equals(state.trim(), ignoreCase = true) }

    /**
     * Candidate host by the common ServicePlus pattern. This is a
     * hypothesis to verify live, NOT an official claim: the
     * portal guard treats it as GOV_UNLISTED (warn + confirm)
     * until research/phone proof promotes it to VERIFIED.
     */
    fun candidateHostFor(state: String): String {
        val slug = state.trim().lowercase()
            .replace(Regex("[^a-z ]"), "")
            .replace(" ", "")
        return "serviceonline.$slug.gov.in"
    }
}
