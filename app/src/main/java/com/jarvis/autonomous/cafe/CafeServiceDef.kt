package com.jarvis.autonomous.cafe

/**
 * Cafe 1 service definitions — data, not engines. Adding a
 * service later = a new def + a skill, no engine change.
 *
 * Facts from live research 2026-12-11 (work/CAFE1/
 * RESEARCH_PORTALS.md). Deadlines/fees that move are read live
 * from the portal at task start — defs carry the source, never a
 * cached promise.
 */
data class CafeServiceDef(
    val serviceId: String,
    val titleHinglish: String,
    val officialHosts: List<String>,
    val startUrl: String,
    val statusUrl: String = "",
    /** Expected govt fee ₹; 0 = free, -1 = read on portal only. */
    val feeExpectedInr: Int = 0,
    /** Working-day SLA for tracker next-check; 0 = deadline-driven. */
    val slaWorkingDays: Int = 0,
    val variants: List<String> = emptyList(),
    val requiredFields: List<String> = emptyList(),
    val requiredDocuments: List<String> = emptyList(),
    val humanOnlySteps: List<String> = emptyList(),
    val notesHinglish: String = ""
)

object CafeServices {

    val RTPS_CERTIFICATES = CafeServiceDef(
        serviceId = "rtps-certificates",
        titleHinglish = "Bihar certificate (aavaas/jaati/aay/NCL/EWS/charitra)",
        officialHosts = listOf(
            "serviceonline.bihar.gov.in", "biharone.bihar.gov.in",
            "rtpsappeal.bihar.gov.in"
        ),
        startUrl = "https://serviceonline.bihar.gov.in/resources/homePage/10/loginEnglish.htm",
        statusUrl = "https://serviceonline.bihar.gov.in/resources/homePage/10/loginEnglish.htm",
        feeExpectedInr = 0,
        slaWorkingDays = 10,
        variants = listOf("residence", "caste", "income", "ncl", "ews", "character"),
        requiredFields = listOf(
            "name", "father name", "mother name", "date of birth",
            "village", "block", "district", "state", "mobile", "email"
        ),
        requiredDocuments = listOf(
            "photo (<300 KB)", "aadhaar ya EC identity proof",
            "jaati ke liye: khatiyan/land paper/basgit parcha ya site-inspection",
            "aavaas ke liye: land paper ya ration/voter/bijli/telephone bill",
            "aay ke liye: salary/pension slip, ITR ya aay ka record"
        ),
        humanOnlySteps = listOf(
            "login/SSO OTP", "aadhaar OTP", "captcha",
            "ghoshna (declaration) aur submit click"
        ),
        notesHinglish = "Pehle kaam poochho (kis kaam ke liye chahiye) — level " +
            "(Circle/Sub-division/District) usi se tay hota hai. Pehle se valid " +
            "certificate hai to dobara apply mat karo. NCL/EWS 21 working days, " +
            "Tatkal 2 din (fee portal par hi padho). Appeal 30 din ke andar " +
            "rtpsappeal.bihar.gov.in par."
    )

    val NSP_SCHOLARSHIP = CafeServiceDef(
        serviceId = "nsp-scholarship",
        titleHinglish = "National Scholarship (NSP)",
        officialHosts = listOf("scholarships.gov.in"),
        startUrl = "https://scholarships.gov.in/All-Scholarships",
        statusUrl = "https://scholarships.gov.in/student-announcements",
        feeExpectedInr = 0,
        slaWorkingDays = 0,
        requiredFields = listOf(
            "name", "father name", "mother name", "date of birth",
            "school/college", "course", "district", "state", "mobile", "email"
        ),
        requiredDocuments = listOf(
            "aadhaar", "pichhli marksheet", "admission proof + fee receipt",
            "aay certificate", "jaati certificate (jahan lage)",
            "bank passbook (chhatra ke naam, aadhaar-seeded)", "photo"
        ),
        humanOnlySteps = listOf(
            "OTR face authentication (NSP OTR app me — browser me nahi hota)",
            "mobile/aadhaar OTP", "captcha", "ghoshna aur submit click",
            "college me institute verification karwana"
        ),
        notesHinglish = "Scheme ki last date portal ki All-Scholarships list se " +
            "usi din padho — date badhti rehti hai, yaad se mat bolo. Portal par " +
            "fee nil hai; CSC se karwane ka kul ₹30 fixed hai. Asli deadline " +
            "institute verification hai — college me INO se verify karwana yaad dilao."
    )

    val BIHAR_PMS = CafeServiceDef(
        serviceId = "bihar-pms",
        titleHinglish = "Bihar Post-Matric Scholarship (PMS)",
        officialHosts = listOf(
            "pmsonline.bihar.gov.in", "scstpmsonline.bihar.gov.in"
        ),
        startUrl = "https://pmsonline.bihar.gov.in/2026-27/pms/pms_online/CreateProfile.aspx",
        feeExpectedInr = 0,
        requiredFields = listOf("name", "school/college", "course", "mobile"),
        requiredDocuments = listOf(
            "NSP OTR number", "aadhaar", "marksheet",
            "aay/jaati certificate", "bank passbook (aadhaar-seeded)"
        ),
        humanOnlySteps = listOf("OTR face authentication (app)", "OTP", "captcha"),
        notesHinglish = "2026-27 ka application window band hai (aakhri reopening " +
            "12–30 Nov 2026 thi) — abhi sirf status check me madad karo, apply ka " +
            "vaada mat karo. BC/EBC aur SC/ST ke portal alag hain; galat portal = " +
            "reject. Nayi suchna portal par hi dekho."
    )

    val BIHAR_MEDHASOFT = CafeServiceDef(
        serviceId = "bihar-medhasoft",
        titleHinglish = "Bihar MedhaSoft protsaahan (Matric/Inter)",
        officialHosts = listOf("medhasoft.bihar.gov.in"),
        startUrl = "https://medhasoft.bihar.gov.in/",
        feeExpectedInr = 0,
        requiredFields = listOf("name", "date of birth", "mobile", "email"),
        requiredDocuments = listOf(
            "board roll/registration detail", "marksheet scan",
            "aadhaar scan (dono taraf)", "bank account (aadhaar-seeded DBT)"
        ),
        humanOnlySteps = listOf("OTP", "captcha", "ghoshna aur submit click"),
        notesHinglish = "Registration khula dikh raha hai lekin aakhri date ghoshit " +
            "nahi hai — browser me khula hai ya nahi, pehle confirm karo. Bank " +
            "account aadhaar-seeded hona chahiye (linking alag hai); user-id/password " +
            "SMS se aane me 10–15 din lag sakte hain — ye failure nahi hai."
    )

    val GENERIC_FORM = CafeServiceDef(
        serviceId = "generic-form",
        titleHinglish = "Koi bhi sarkari form/document",
        officialHosts = emptyList(),
        startUrl = "",
        feeExpectedInr = -1,
        requiredFields = listOf("name", "mobile"),
        requiredDocuments = listOf("service ke hisaab se — portal par list padho"),
        humanOnlySteps = listOf(
            "login/OTP", "captcha", "ghoshna aur submit click", "payment"
        ),
        notesHinglish = "Pehle official site jaancho (allow-list). Anjaan site par " +
            "login/OTP/paisa bilkul nahi. Form bharne ke baad summary dikha kar " +
            "vyakti khud submit kare. Document banana sirf sachchi jaankari se — " +
            "nakli sarkari document kabhi nahi."
    )


    val EPFO = CafeServiceDef(
        serviceId = "epfo-uan",
        titleHinglish = "EPFO / PF (passbook, claim, transfer)",
        officialHosts = listOf(
            "unifiedportal-mem.epfindia.gov.in", "passbook.epfindia.gov.in",
            "epfindia.gov.in"
        ),
        startUrl = "https://unifiedportal-mem.epfindia.gov.in/",
        feeExpectedInr = 0,
        requiredFields = listOf("name", "mobile"),
        requiredDocuments = listOf("UAN (vyakti khud bharega)", "aadhaar-seeded bank"),
        humanOnlySteps = listOf("login", "aadhaar OTP", "ghoshna + submit"),
        notesHinglish = "Muft hai — KYC update ke naam par paisa maangne wala dhokha hai. " +
            "UAN employer banata hai; claim ka submit vyakti khud karega."
    )

    val RATION_CARD = CafeServiceDef(
        serviceId = "ration-card",
        titleHinglish = "Ration card (rajya portal)",
        officialHosts = listOf("nfsa.gov.in"),
        startUrl = "https://nfsa.gov.in/",
        feeExpectedInr = -1,
        requiredFields = listOf("name", "district", "state", "mobile"),
        requiredDocuments = listOf(
            "parivar ke sab sadasyon ka aadhaar", "pata saboot", "photo"
        ),
        humanOnlySteps = listOf("OTP", "captcha", "ghoshna + submit"),
        notesHinglish = "Ration card rajya ki list se banta hai — apply se pehle " +
            "eligibility jaancho, vaada mat karo. Jaanch ke liye inspector aa sakta hai."
    )

    val BIRTH_DEATH = CafeServiceDef(
        serviceId = "birth-death-certificate",
        titleHinglish = "Janm / mrityu certificate (CRS)",
        officialHosts = listOf("dc.crsorgi.gov.in", "crsorgi.gov.in"),
        startUrl = "https://dc.crsorgi.gov.in/",
        feeExpectedInr = -1,
        slaWorkingDays = 21,
        variants = listOf("birth", "death"),
        requiredFields = listOf(
            "name", "father name", "mother name", "date of birth",
            "district", "state", "mobile"
        ),
        requiredDocuments = listOf(
            "hospital discharge / Form 1", "mata-pita ka aadhaar", "pata saboot"
        ),
        humanOnlySteps = listOf("OTP", "captcha", "ghoshna + submit", "late fee payment"),
        notesHinglish = "21 din ke andar muft; der ho to late fee/permission lagti hai. " +
            "Jurisdiction ghatna ki jagah se tay hota hai, rehne ki jagah se nahi."
    )

    private val CERTIFICATE_FIELDS = listOf(
        "name", "father name", "mother name", "date of birth",
        "village", "block", "district", "state", "mobile", "email"
    )

    // ---- All-India central families (pattern + delta) ----
    // Hosts from live research; fee/deadline read on portal.
    // In-person/biometric steps are honest stops, never bypassed.

    val STATE_CERTIFICATES = CafeServiceDef(
        serviceId = "state-certificates",
        titleHinglish = "Rajya certificate (kisi bhi rajya ka e-District/ServicePlus)",
        officialHosts = emptyList(),
        startUrl = "",
        feeExpectedInr = -1,
        slaWorkingDays = 10,
        variants = listOf("residence", "caste", "income", "ncl", "ews", "character"),
        requiredFields = CERTIFICATE_FIELDS,
        requiredDocuments = listOf(
            "photo", "aadhaar ya identity proof",
            "rajya ke niyam se pata/jaati/aay saboot"
        ),
        humanOnlySteps = listOf("login/OTP", "captcha", "ghoshna + submit", "payment (agar lage)"),
        notesHinglish = "Rajya batao — official portal pattern se pehchana jayega, " +
            "live jaanch + aapki pushti ke baad hi detail bhari jayegi."
    )

    val PAN_CARD = CafeServiceDef(
        serviceId = "pan-card",
        titleHinglish = "PAN card (naya / sudhaar)",
        officialHosts = listOf(
            "onlineservices.proteantech.in", "pan.utiitsl.com", "incometax.gov.in"
        ),
        startUrl = "https://onlineservices.proteantech.in/",
        feeExpectedInr = -1,
        requiredFields = listOf("name", "father name", "date of birth", "mobile", "email"),
        requiredDocuments = listOf("aadhaar", "photo", "hastakshar"),
        humanOnlySteps = listOf("OTP", "captcha", "payment", "e-KYC/biometric (agar lage)"),
        notesHinglish = "Fee portal par jo dikhe wahi. e-KYC OTP vyakti khud bharega."
    )

    val AADHAAR_SERVICES = CafeServiceDef(
        serviceId = "aadhaar-services",
        titleHinglish = "Aadhaar seva (download / update appointment)",
        officialHosts = listOf("myaadhaar.uidai.gov.in", "uidai.gov.in"),
        startUrl = "https://myaadhaar.uidai.gov.in/",
        feeExpectedInr = -1,
        requiredFields = listOf("name", "mobile"),
        requiredDocuments = listOf("aadhaar number (vyakti khud bharega)"),
        humanOnlySteps = listOf(
            "aadhaar number + OTP vyakti khud", "captcha",
            "biometric update ke liye kendra jana hoga"
        ),
        notesHinglish = "Aadhaar number Jarvis kabhi save nahi karta. " +
            "Naam/pata/biometric badlav kendra par hota hai — appointment me madad hogi."
    )

    val VOTER_ID = CafeServiceDef(
        serviceId = "voter-id",
        titleHinglish = "Voter ID (naya / sudhaar — Form 6/8)",
        officialHosts = listOf("voters.eci.gov.in"),
        startUrl = "https://voters.eci.gov.in/",
        feeExpectedInr = 0,
        requiredFields = listOf(
            "name", "father name", "date of birth",
            "village", "district", "state", "mobile"
        ),
        requiredDocuments = listOf("photo", "umar saboot", "pata saboot"),
        humanOnlySteps = listOf("OTP", "captcha", "ghoshna + submit"),
        notesHinglish = "Muft hai. BLO ghar aakar jaanch kar sakta hai."
    )

    val PM_KISAN = CafeServiceDef(
        serviceId = "pm-kisan",
        titleHinglish = "PM-Kisan (registration / status / e-KYC)",
        officialHosts = listOf("pmkisan.gov.in"),
        startUrl = "https://pmkisan.gov.in/",
        feeExpectedInr = 0,
        requiredFields = listOf("name", "mobile", "district", "state"),
        requiredDocuments = listOf("aadhaar", "bank passbook", "zameen kagaz"),
        humanOnlySteps = listOf("OTP", "captcha", "e-KYC (OTP/biometric)"),
        notesHinglish = "Muft hai. e-KYC vyakti khud karega."
    )

    val AYUSHMAN = CafeServiceDef(
        serviceId = "ayushman-card",
        titleHinglish = "Ayushman card (PM-JAY)",
        officialHosts = listOf("beneficiary.nha.gov.in"),
        startUrl = "https://beneficiary.nha.gov.in/",
        feeExpectedInr = 0,
        requiredFields = listOf("name", "mobile", "district", "state"),
        requiredDocuments = listOf("aadhaar", "ration card / parivar pehchan"),
        humanOnlySteps = listOf("OTP", "captcha", "e-KYC"),
        notesHinglish = "Muft hai. Card download me madad hogi; ilaaj hospital me hoga."
    )

    val DIGILOCKER = CafeServiceDef(
        serviceId = "digilocker",
        titleHinglish = "DigiLocker (document nikalna)",
        officialHosts = listOf("digilocker.gov.in", "digitallocker.gov.in"),
        startUrl = "https://digilocker.gov.in/",
        feeExpectedInr = 0,
        requiredFields = listOf("name", "mobile"),
        requiredDocuments = listOf("aadhaar-linked mobile"),
        humanOnlySteps = listOf("login OTP/PIN vyakti khud", "captcha"),
        notesHinglish = "Login vyakti khud karega; document nikalne me madad hogi."
    )

    val IRCTC = CafeServiceDef(
        serviceId = "irctc-ticket",
        titleHinglish = "Train ticket (IRCTC)",
        officialHosts = listOf("irctc.co.in"),
        startUrl = "https://irctc.co.in/",
        feeExpectedInr = -1,
        requiredFields = listOf("name", "mobile"),
        requiredDocuments = listOf("yaatri detail"),
        humanOnlySteps = listOf("login", "captcha", "payment vyakti khud"),
        notesHinglish = "Ticket ka paisa vyakti khud dega — Jarvis payment nahi karta."
    )

    val PASSPORT = CafeServiceDef(
        serviceId = "passport-seva",
        titleHinglish = "Passport (apply / appointment)",
        officialHosts = listOf("passportindia.gov.in"),
        startUrl = "https://passportindia.gov.in/",
        feeExpectedInr = -1,
        requiredFields = listOf(
            "name", "father name", "mother name", "date of birth",
            "district", "state", "mobile", "email"
        ),
        requiredDocuments = listOf("aadhaar", "janm saboot", "pata saboot"),
        humanOnlySteps = listOf(
            "login/OTP", "captcha", "payment",
            "Passport Seva Kendra me biometrics — jana hoga"
        ),
        notesHinglish = "Form + appointment me madad; biometrics ke liye kendra jana hoga."
    )

    val E_SHRAM = CafeServiceDef(
        serviceId = "e-shram",
        titleHinglish = "e-Shram card",
        officialHosts = listOf("eshram.gov.in"),
        startUrl = "https://eshram.gov.in/",
        feeExpectedInr = 0,
        requiredFields = listOf("name", "mobile", "district", "state"),
        requiredDocuments = listOf("aadhaar-linked mobile", "bank detail"),
        humanOnlySteps = listOf("aadhaar OTP vyakti khud", "captcha"),
        notesHinglish = "Muft hai."
    )

    val DRIVING_LICENCE = CafeServiceDef(
        serviceId = "driving-licence",
        titleHinglish = "Driving licence (Sarathi/Parivahan)",
        officialHosts = listOf("sarathi.parivahan.gov.in", "parivahan.gov.in"),
        startUrl = "https://sarathi.parivahan.gov.in/",
        feeExpectedInr = -1,
        requiredFields = listOf("name", "date of birth", "district", "state", "mobile"),
        requiredDocuments = listOf("aadhaar", "umar/pata saboot", "photo"),
        humanOnlySteps = listOf(
            "OTP", "captcha", "payment",
            "test/biometrics ke liye RTO jana hoga"
        ),
        notesHinglish = "Form + slot me madad; test RTO par hoga."
    )

    val ALL: List<CafeServiceDef> = listOf(
        RTPS_CERTIFICATES, STATE_CERTIFICATES,
        NSP_SCHOLARSHIP, BIHAR_PMS, BIHAR_MEDHASOFT,
        PAN_CARD, AADHAAR_SERVICES, VOTER_ID, PM_KISAN,
        AYUSHMAN, DIGILOCKER, IRCTC, PASSPORT, E_SHRAM,
        DRIVING_LICENCE, EPFO, RATION_CARD,
        BIRTH_DEATH, GENERIC_FORM
    )

    fun byId(serviceId: String): CafeServiceDef? =
        ALL.firstOrNull { it.serviceId == serviceId }

    /**
     * District -> portal router for Bihar certificates. BiharOne
     * migration is district-wise (Jehanabad GAD services moved
     * 5–18 Nov 2026); ServicePlus remains the working portal
     * elsewhere. The ServicePlus homepage notice governs — the
     * router answer is a starting point, re-checked at runtime.
     */
    fun certificatePortal(district: String): Pair<String, String> {
        return if (district.trim().equals("jehanabad", ignoreCase = true)) {
            "biharone.bihar.gov.in" to "https://biharone.bihar.gov.in/home"
        } else {
            "serviceonline.bihar.gov.in" to
                "https://serviceonline.bihar.gov.in/resources/homePage/10/loginEnglish.htm"
        }
    }

    /** Appeal-by date: ack date + SLA + 30-day appeal window. */
    fun appealByMs(appliedAtMs: Long, slaWorkingDays: Int): Long {
        val calendarDays = (slaWorkingDays * 7 / 5) + 30
        return appliedAtMs + calendarDays * 24L * 60 * 60 * 1000
    }

    fun nextCheckMs(appliedAtMs: Long, slaWorkingDays: Int, nowMs: Long): Long {
        if (appliedAtMs <= 0L) return nowMs + 24L * 60 * 60 * 1000
        val due = appliedAtMs + (slaWorkingDays * 7 / 5).coerceAtLeast(1) *
            24L * 60 * 60 * 1000
        return if (due > nowMs) due else nowMs + 24L * 60 * 60 * 1000
    }
}
