package com.jarvis.autonomous.cafe

import java.util.Calendar
import java.util.TimeZone

/**
 * Cafe 2 (1.94.0) — central families deepening: PAN, Aadhaar,
 * voter, PM-Kisan, Ayushman (+ NSP priority) fill maps.
 *
 * A fill map is the ordered field plan for one portal family:
 * canonical key, portal label aliases (label matching, never
 * guessing), and whether the field is human-only. Identifier
 * fields (Aadhaar/PAN/account/OTP/password/PIN) are ALWAYS
 * human-only: Jarvis never auto-fills them, never puts their
 * values in an LLM prompt, log or hub sync — the plan the LLM
 * sees carries placeholders only (CafeFillResolver rule).
 *
 * Consent stays per person + per service (CafeConsentPolicy);
 * a fill plan is only computed for an existing consented case.
 * Fees/deadlines are read on the portal on the day; the NSP
 * dates below are the researched AY2026-27 cycle dates and the
 * card always says to confirm on the portal.
 */
object CafeCentral1940 {

    data class FillField(
        val key: String,
        val labelAliases: List<String>,
        val required: Boolean = true,
        /** Identifier/secret: the person types it, Jarvis never does. */
        val humanOnly: Boolean = false
    )

    data class FillMap(
        val serviceId: String,
        val titleHinglish: String,
        val fields: List<FillField>,
        val humanStops: List<String>,
        val feeTruthHinglish: String
    )

    private fun f(key: String, vararg aliases: String, req: Boolean = true) =
        FillField(key, listOf(key) + aliases.toList(), req)

    private fun h(key: String, vararg aliases: String, req: Boolean = true) =
        FillField(key, listOf(key) + aliases.toList(), req, humanOnly = true)

    val PAN = FillMap(
        "pan-card", "PAN card (naya / sudhaar)",
        listOf(
            f("name", "applicant name", "full name"),
            f("father name", "father's name"),
            f("date of birth", "dob", "birth date"),
            f("mobile", "mobile number", "phone"),
            f("email", "email id"),
            f("district"), f("state"),
            h("aadhaar", "aadhaar number", "uid"),
            h("otp", "e-kyc otp")
        ),
        listOf("aadhaar number + e-KYC OTP vyakti khud", "captcha", "payment vyakti khud"),
        "Fee portal par jo dikhe wahi hogi — dene se pehle khud padh kar confirm karo. " +
            "PAN ke naam par zyada paisa maangne wala dhokha hai."
    )

    val AADHAAR = FillMap(
        "aadhaar-services", "Aadhaar seva (download / appointment)",
        listOf(
            f("name"),
            f("mobile", "registered mobile"),
            h("aadhaar", "aadhaar number", "uid", "vid"),
            h("otp")
        ),
        listOf(
            "aadhaar number + OTP vyakti khud", "captcha",
            "biometric/naam badlav ke liye Aadhaar kendra jana hoga"
        ),
        "Download muft hai. Update ki fee kendra/portal par jo likhi ho wahi — " +
            "Aadhaar number Jarvis kabhi save nahi karta."
    )

    val VOTER = FillMap(
        "voter-id", "Voter ID (Form 6/8)",
        listOf(
            f("name", "applicant name"),
            f("father name", "relative name"),
            f("date of birth", "dob"),
            f("village", "address", "house no"),
            f("district"), f("state"),
            f("mobile", "mobile number"),
            h("aadhaar", "aadhaar number", req = false),
            h("otp")
        ),
        listOf("OTP vyakti khud", "captcha", "ghoshna + submit vyakti khud"),
        "Voter ID bilkul muft hai — paisa maangne wala dhokha hai. " +
            "BLO ghar aakar jaanch kar sakta hai."
    )

    val PM_KISAN = FillMap(
        "pm-kisan", "PM-Kisan (registration / status / e-KYC)",
        listOf(
            f("name", "farmer name"),
            f("mobile", "mobile number"),
            f("district"), f("state"),
            h("aadhaar", "aadhaar number"),
            h("account number", "bank account"),
            h("otp", "e-kyc otp")
        ),
        listOf("aadhaar + e-KYC OTP/biometric vyakti khud", "captcha"),
        "PM-Kisan muft hai. e-KYC vyakti khud karega; kist ke naam par paisa " +
            "maangne wala dhokha hai."
    )

    val AYUSHMAN = FillMap(
        "ayushman-card", "Ayushman card (PM-JAY)",
        listOf(
            f("name"),
            f("mobile", "mobile number"),
            f("district"), f("state"),
            h("aadhaar", "aadhaar number"),
            h("otp")
        ),
        listOf("aadhaar + OTP/e-KYC vyakti khud", "captcha"),
        "Ayushman card muft hai. Card download me madad hogi; ilaaj hospital me hoga."
    )

    val NSP = FillMap(
        "nsp-scholarship", "National Scholarship (NSP)",
        listOf(
            f("name", "student name"),
            f("father name"), f("mother name"),
            f("date of birth", "dob"),
            f("school/college", "institute"),
            f("course"), f("district"), f("state"),
            f("mobile"), f("email"),
            h("aadhaar", "aadhaar number"),
            h("account number", "bank account"),
            h("otp")
        ),
        listOf(
            "OTR face authentication (NSP OTR app me)", "OTP vyakti khud",
            "captcha", "ghoshna + submit chhatra khud",
            "college me institute verification karwana"
        ),
        "Portal par fee nil hai; CSC se karwane ka kul ₹30 fixed hai — isse zyada " +
            "maang dhokha hai."
    )

    val ALL: List<FillMap> = listOf(PAN, AADHAAR, VOTER, PM_KISAN, AYUSHMAN, NSP)

    fun byService(serviceId: String): FillMap? = ALL.firstOrNull { it.serviceId == serviceId }

    data class Readiness(
        val readyKeys: List<String>,
        val missingKeys: List<String>,
        val humanKeys: List<String>
    ) {
        val canStart: Boolean get() = missingKeys.isEmpty()
    }

    /**
     * Readiness from the case's own fields only (per-person
     * separation: another person's values never count). Human-only
     * fields are never "ready" — they are listed for the person.
     */
    fun readiness(map: FillMap, caseFields: Map<String, String>): Readiness {
        val ready = ArrayList<String>(); val missing = ArrayList<String>()
        val human = ArrayList<String>()
        for (field in map.fields) {
            when {
                field.humanOnly -> human.add(field.key)
                caseFields[field.key]?.isNotBlank() == true -> ready.add(field.key)
                field.required -> missing.add(field.key)
            }
        }
        return Readiness(ready, missing, human)
    }

    /** Label match: exact alias (case/space-insensitive) or null — never a guess. */
    fun matchLabel(map: FillMap, portalLabel: String): FillField? {
        val norm = portalLabel.trim().lowercase().replace(Regex("[^a-z0-9 ]"), "")
            .replace(Regex("\\s+"), " ")
        if (norm.isBlank()) return null
        return map.fields.firstOrNull { field ->
            field.labelAliases.any { alias ->
                alias.lowercase().replace(Regex("[^a-z0-9 ]"), "")
                    .replace(Regex("\\s+"), " ") == norm
            }
        }
    }

    /** What the LLM may see: field keys + placeholders, never values. */
    fun llmSafePlan(map: FillMap, r: Readiness): String =
        "${map.titleHinglish} fill plan: taiyaar ${r.readyKeys.joinToString { CafeFillResolver.placeholder(it) }}; " +
            "baki chahiye ${r.missingKeys.joinToString()}; " +
            "vyakti khud bharega ${r.humanKeys.joinToString()}."

    fun readinessLine(map: FillMap, r: Readiness): String {
        val sb = StringBuilder()
        sb.append(map.titleHinglish).append(" — ")
        if (r.canStart) sb.append("form shuru karne layak detail taiyaar hai. ")
        else sb.append("pehle ye detail chahiye: ${r.missingKeys.joinToString(", ")}. ")
        sb.append("Ye aapko khud bharna hoga: ${r.humanKeys.joinToString(", ")} — ")
        sb.append("main ye kabhi nahi bharta aur save bhi nahi karta. ")
        sb.append(map.feeTruthHinglish)
        return sb.toString()
    }

    // ---- NSP AY2026-27 priority (researched 2026-12-11) ----
    // Student application most schemes till 31-12-2026; defective +
    // institute verification till 15-01-2027. Dates move — every
    // line says confirm on the portal the same day.

    private fun istMs(year: Int, month: Int, day: Int): Long {
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Kolkata"))
        cal.clear(); cal.set(year, month - 1, day, 23, 59, 59)
        return cal.timeInMillis
    }

    val NSP_STUDENT_DEADLINE_MS: Long = istMs(2026, 12, 31)
    val NSP_INSTITUTE_DEADLINE_MS: Long = istMs(2027, 1, 15)

    enum class NspUrgency { OPEN, LAST_WEEK, LAST_DAY, STUDENT_CLOSED, CYCLE_CLOSED }

    fun nspUrgency(nowMs: Long): NspUrgency = when {
        nowMs > NSP_INSTITUTE_DEADLINE_MS -> NspUrgency.CYCLE_CLOSED
        nowMs > NSP_STUDENT_DEADLINE_MS -> NspUrgency.STUDENT_CLOSED
        NSP_STUDENT_DEADLINE_MS - nowMs <= 24L * 60 * 60 * 1000 -> NspUrgency.LAST_DAY
        NSP_STUDENT_DEADLINE_MS - nowMs <= 7L * 24 * 60 * 60 * 1000 -> NspUrgency.LAST_WEEK
        else -> NspUrgency.OPEN
    }

    fun nspDaysLeft(nowMs: Long): Long =
        ((NSP_STUDENT_DEADLINE_MS - nowMs) / (24L * 60 * 60 * 1000)).coerceAtLeast(0)

    fun nspLine(nowMs: Long): String = when (nspUrgency(nowMs)) {
        NspUrgency.OPEN ->
            "NSP scholarship: zyadaatar scheme ki aakhri tareekh 31-12-2026 hai " +
                "(${nspDaysLeft(nowMs)} din bache) — scheme ki tareekh portal par " +
                "usi din confirm karna. OTR + documents pehle taiyaar rakho."
        NspUrgency.LAST_WEEK ->
            "NSP ki aakhri tareekh paas hai — 31-12-2026, sirf ${nspDaysLeft(nowMs)} " +
                "din bache. Aaj hi OTR/documents taiyaar karke form bharo; tareekh " +
                "portal par confirm karna."
        NspUrgency.LAST_DAY ->
            "NSP ka aaj aakhri din ho sakta hai (31-12-2026) — turant portal par " +
                "scheme ki tareekh confirm karke form jama karo."
        NspUrgency.STUDENT_CLOSED ->
            "NSP student application ki tareekh (31-12-2026) nikal gayi lagti hai — " +
                "portal par confirm karo. Form bhar diya hai to institute " +
                "verification 15-01-2027 tak college se karwana sabse zaroori hai."
        NspUrgency.CYCLE_CLOSED ->
            "NSP is cycle ki tareekhein nikal gayi lagti hain — portal par nayi " +
                "suchna dekho, apply ka vaada main nahi karunga."
    }
}
