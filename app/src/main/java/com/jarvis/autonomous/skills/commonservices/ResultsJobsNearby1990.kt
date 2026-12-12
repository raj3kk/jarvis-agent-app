package com.jarvis.autonomous.skills.commonservices

import java.util.Locale

/**
 * Common-services slice 4 (1.99.0) — exam result / job / nearby.
 *
 * Pattern: entity samjho -> official-source search taiyaari ->
 * prepare card -> PARK at the human gate. Roll number / DOB /
 * registration id identifier hai: human-only, search query, log
 * ya LLM me kabhi nahi — official page par vyakti khud daalta
 * hai. Result pass/fail/marks, naukri milna, nearby doori/
 * rating/khula-band — bina page saboot koi daava nahi. Naukri/
 * result ke naam par paisa maang dhokha hai; sarkari form fee
 * sirf official portal par aur user khud deta hai (SL-1 paisa
 * user, SL-3 OTP human, SL-4 captcha human-assist). Nearby me
 * exact location/GPS search me kabhi nahi — sirf user ka
 * bataya sheher/area.
 *
 * Pure Kotlin — JVM unit-testable.
 */
object ResultsJobsNearby1990 {

    enum class Kind(val patternId: String, val title: String) {
        EXAM_RESULT("exam-result", "Exam result taiyaari"),
        JOB("job-search", "Naukri / job khoj taiyaari"),
        NEARBY("nearby-places", "Paas me jagah khoj")
    }

    data class Entities(
        val kind: Kind,
        val board: String? = null,
        val examClass: String? = null,
        val year: String? = null,
        val role: String? = null,
        val qualification: String? = null,
        val sarkari: Boolean = false,
        val category: String? = null,
        val city: String? = null
    )

    private fun has(lower: String, vararg w: String) = w.any { lower.contains(it) }

    // ---- Exam result -------------------------------------------------

    private val BOARDS = listOf(
        "cbse" to "CBSE", "icse" to "ICSE", "cisce" to "CISCE",
        "bseb" to "Bihar Board (BSEB)", "bihar board" to "Bihar Board (BSEB)",
        "up board" to "UP Board (UPMSP)", "upmsp" to "UP Board (UPMSP)",
        "mp board" to "MP Board", "rajasthan board" to "Rajasthan Board (RBSE)",
        "rbse" to "Rajasthan Board (RBSE)", "ssc" to "SSC",
        "upsc" to "UPSC", "bpsc" to "BPSC", "uppsc" to "UPPSC",
        "neet" to "NEET", "jee" to "JEE", "ctet" to "CTET",
        "railway" to "Railway (RRB)", "rrb" to "Railway (RRB)",
        "bank" to "Bank exam (IBPS/SBI)", "ibps" to "IBPS",
        "police" to "Police bharti", "army" to "Army bharti"
    )

    fun extractBoard(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return BOARDS.firstOrNull {
            Regex("\\b${Regex.escape(it.first)}\\b").containsMatchIn(lower)
        }?.second
    }

    fun extractClass(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            has(lower, "10th", "class 10", "dasvi", "matric", "10vi") -> "Class 10"
            has(lower, "12th", "class 12", "barahvi", "inter", "12vi") -> "Class 12"
            has(lower, "graduation", "ba ", "bsc", "bcom", "degree") -> "Graduation"
            else -> Regex("\\bclass\\s*([1-9]|1[0-2])\\b").find(lower)
                ?.let { "Class ${it.groupValues[1]}" }
        }
    }

    fun extractYear(text: String): String? =
        Regex("\\b(202[4-9]|2030)\\b").find(text)?.value

    fun isResultIntent(lower: String): Boolean =
        has(
            lower, "result", "parinaam", "parinam", "marks", "marksheet",
            "pass hua", "pass hui", "pass ho gaya", "score card",
            "merit list", "cut off", "cutoff"
        ) && !has(lower, "cricket", "match", "ipl")

    // ---- Job -----------------------------------------------------------

    private val ROLES = listOf(
        "teacher", "shikshak", "constable", "sipahi", "clerk", "bank",
        "railway", "driver", "nurse", "anganwadi", "patwari", "lekhpal",
        "peon", "chowkidar", "helper", "operator", "engineer",
        "delivery", "sales", "data entry", "security guard", "cook",
        "electrician", "plumber", "fitter", "welder", "accountant"
    )

    fun extractRole(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return ROLES.firstOrNull {
            Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(lower)
        }?.replaceFirstChar { it.uppercase(Locale.ROOT) }
    }

    fun extractQualification(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            has(lower, "10th pass", "matric pass", "dasvi pass") -> "10th pass"
            has(lower, "12th pass", "inter pass", "barahvi pass") -> "12th pass"
            has(lower, "graduate", "graduation", "ba pass", "degree") -> "Graduate"
            has(lower, "iti") -> "ITI"
            has(lower, "diploma") -> "Diploma"
            has(lower, "btech", "b.tech") -> "B.Tech"
            has(lower, "anpadh", "padha likha nahi") -> "kam padhai"
            else -> null
        }
    }

    fun isJobIntent(lower: String): Boolean =
        has(
            lower, "naukri", "naukari", "job", "vacancy", "bharti",
            "rojgar", "rozgar", "kaam chahiye", "job chahiye",
            "naukri chahiye", "apply karna hai", "form bharna hai naukri"
        ) && !has(lower, "result")

    // ---- Nearby --------------------------------------------------------

    private val CATEGORIES = listOf(
        "hospital" to "Hospital", "aspatal" to "Hospital",
        "dawai" to "Medical / dawai ki dukaan",
        "medical store" to "Medical / dawai ki dukaan",
        "pharmacy" to "Medical / dawai ki dukaan",
        "atm" to "ATM", "bank" to "Bank",
        "petrol pump" to "Petrol pump", "petrol" to "Petrol pump",
        "mechanic" to "Mechanic / garage", "garage" to "Mechanic / garage",
        "dhaba" to "Dhaba / khana", "restaurant" to "Restaurant",
        "khana" to "Dhaba / khana", "hotel" to "Hotel",
        "csc" to "CSC / Jan Seva Kendra",
        "jan seva" to "CSC / Jan Seva Kendra",
        "post office" to "Post office", "dak ghar" to "Post office",
        "railway station" to "Railway station", "station" to "Railway station",
        "bus stand" to "Bus stand", "bus stop" to "Bus stand",
        "police station" to "Police station", "thana" to "Police station",
        "school" to "School", "college" to "College",
        "mobile repair" to "Mobile repair", "repair" to "Repair dukaan",
        "kirana" to "Kirana dukaan", "dukaan" to "Dukaan",
        "doctor" to "Doctor / clinic", "clinic" to "Doctor / clinic",
        "pathology" to "Pathology / jaanch kendra",
        "aadhaar kendra" to "Aadhaar kendra", "rto" to "RTO",
        "passport seva" to "Passport Seva Kendra"
    )

    fun extractCategory(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return CATEGORIES.firstOrNull { lower.contains(it.first) }?.second
    }

    fun isNearbyIntent(lower: String): Boolean =
        has(
            lower, "paas me", "paas mein", "aas paas", "nearby", "nazdeek",
            "najdeek", "sabse paas", "kahan hai paas", "near me"
        ) && extractCategory(lower) != null

    /** Sheher/area: "Purnea me", "Patna ke paas" — user-bataya hi. */
    fun extractArea(text: String): String? {
        val stop = setOf(
            "paas", "aas", "sabse", "mere", "mera", "meri", "yahan",
            "wahan", "hospital", "bank", "hotel", "school", "station"
        )
        val m = Regex(
            "\\b([A-Za-z]{3,})\\s+(?:me|mein|ke paas|me paas)\\b",
            RegexOption.IGNORE_CASE
        ).findAll(text).firstOrNull {
            it.groupValues[1].lowercase(Locale.ROOT) !in stop
        } ?: return null
        return m.groupValues[1].replaceFirstChar { it.uppercase(Locale.ROOT) }
    }

    fun entities(kind: Kind, text: String): Entities = when (kind) {
        Kind.EXAM_RESULT -> Entities(
            kind, board = extractBoard(text),
            examClass = extractClass(text), year = extractYear(text)
        )
        Kind.JOB -> Entities(
            kind, role = extractRole(text),
            qualification = extractQualification(text),
            sarkari = text.lowercase(Locale.ROOT).contains("sarkari") ||
                text.lowercase(Locale.ROOT).contains("government"),
            city = extractArea(text)
        )
        Kind.NEARBY -> Entities(
            kind, category = extractCategory(text), city = extractArea(text)
        )
    }

    fun missingQuestion(e: Entities): String? = when (e.kind) {
        Kind.EXAM_RESULT -> if (e.board == null && e.examClass == null)
            "Kis exam ka result hai — board/exam ka naam batao (jaise Bihar Board 10th, CBSE 12th, SSC). " +
                "Roll number mujhe mat do — wo official page par aap khud daaloge."
        else null
        Kind.JOB -> if (e.role == null && e.qualification == null)
            "Kaisi naukri chahiye — kaam ka naam ya apni padhai batao (jaise 12th pass, teacher, constable), " +
                "aur sarkari ya private?"
        else null
        Kind.NEARBY -> when {
            e.category == null -> "Paas me kya khojna hai — hospital, dawai, ATM, petrol pump?"
            e.city == null ->
                "${e.category} kis sheher/area ke paas khojun? Sirf sheher ka naam batao — " +
                    "aapki exact location main search me kabhi nahi daalta."
            else -> null
        }
    }

    /**
     * Entity-built search query. Identifier (roll/DOB/phone) yahan
     * aa hi nahi sakta — entities me identifier field hai hi nahi.
     */
    fun searchQuery(e: Entities): String? {
        return when (e.kind) {
        Kind.EXAM_RESULT -> {
            val what = listOfNotNull(e.board, e.examClass, e.year)
                .joinToString(" ")
            if (what.isBlank()) null else "$what result official website gov.in"
        }
        Kind.JOB -> {
            val what = listOfNotNull(
                if (e.sarkari) "sarkari" else null, e.role,
                e.qualification, "naukri vacancy", e.city
            ).joinToString(" ")
            "$what latest official notification last date eligibility"
        }
        Kind.NEARBY -> {
            val cat = e.category
            val city = e.city
            if (cat == null || city == null) null
            else "$cat near $city address phone timing"
        }
        }
    }

    /** Official host pehchan: .gov.in/.nic.in hi sarkari saboot. */
    fun isOfficialHost(host: String?): Boolean {
        val h = host?.lowercase(Locale.ROOT)?.removePrefix("www.")?.trim().orEmpty()
        return h.endsWith(".gov.in") || h.endsWith(".nic.in") ||
            h == "gov.in" || h == "nic.in"
    }

    fun prepareCardLines(e: Entities): List<String> = when (e.kind) {
        Kind.EXAM_RESULT -> listOf(
            "${listOfNotNull(e.board, e.examClass, e.year).joinToString(" ")}" +
                " result ki official site khoj raha hun.",
            "Roll number / janm tareekh official page par aap khud daaloge — " +
                "ye identifier main kabhi nahi maangta, save nahi karta, search me nahi daalta.",
            "Result sirf sarkari site (.gov.in / .nic.in ya board ki official site) par hi sach hai. " +
                "Paisa ya OTP maangne wali result site dhokha hai — wahan kuch mat daalo.",
            "Captcha aaye to wo aapka step hai (main captcha kabhi auto-solve nahi karta). " +
                "Pass/marks ka daava official page dikhne par hi karunga, andaza nahi."
        )
        Kind.JOB -> listOf(
            "${listOfNotNull(if (e.sarkari) "Sarkari" else null, e.role, e.qualification, e.city).joinToString(" ")}" +
                " naukri ki taza suchna khoj raha hun.",
            "Eligibility aur aakhri tareekh official notification se confirm karna — " +
                "guide site ki tareekh par bharosa mat karo.",
            "Naukri ke naam par paisa/registration fee maangna dhokha hai. Sarkari form ki fee " +
                "sirf official portal par hoti hai aur aap khud doge — main paisa/PIN kabhi nahi daalta.",
            "Taiyaar rakho: photo, signature, padhai ke certificate, aadhaar (khud daalna hoga). " +
                "Apply/submit/OTP aapka step hai; naukri milne ka vaada main kabhi nahi karta."
        )
        Kind.NEARBY -> listOf(
            "${e.category} ${e.city} ke paas khoj raha hun — sirf sheher ke naam se, " +
                "aapki exact location search me nahi gayi.",
            "Doori, rating aur khula/band page jo dikhayega wahi bataunga — invented nahi.",
            "Jaane se pehle phone karke confirm kar lena (samay/seva badal sakti hai), " +
                "khaas karke hospital/dawai ke liye."
        )
    }
}
