package com.jarvis.autonomous.agent

import com.jarvis.autonomous.skills.commonservices.CommonServicePolicy
import java.util.Locale

/**
 * 2.0.3-PRO (vc168) jad-fix — deterministic pre-route.
 *
 * Kaam-test 2026-12-13 ki sabse badi jad: train/booking/cafe/
 * video/mausam/scrape sirf autonomous loop ke LLM AgentDecision
 * se chalte the. LLM timeout/galat decision = Jarvis chup
 * (Purnea->Patna train par no-reaction). Policy parat mazboot
 * thi, par user ke shabdon se seedha action nahi banta tha.
 *
 * Ye policy user ke shabdon se seedha route tay karti hai —
 * LLM ko action chunna hi nahi padta. Executor wahi purane
 * deterministic hain (CommonServiceExecutor, CafeEngine,
 * ScrapeExecutor1950, WeatherClient, YouTube routine,
 * runSubagentTeam); ye sirf un tak pahunchne ka raasta hai.
 *
 * Hijack guard: chat-mention ("train me safar pasand hai",
 * "kal mausam acha tha") route NAHI hota — action/question cue
 * lazmi hai. Negation ("mat book karo") route NAHI hota.
 * LLM/executor fail par [fallbackLine] saaf jawab deta hai —
 * Jarvis chup kabhi nahi.
 *
 * Pure Kotlin — zero Android imports — JVM unit-testable.
 */
object PreRoute2030 {

    enum class Route {
        COMMON_SERVICE, CAFE, SCRAPE, VIDEO, WEATHER,
        CAPTION_ATTACH, TEAM_AUTO, BRAIN_IMAGE, BRAIN_VIDEO, NONE
    }

    data class Decision(
        val route: Route,
        val reason: String = "",
        /** CommonServicePolicy pattern id (COMMON_SERVICE/WEATHER). */
        val patternId: String = "",
        /** CafeEngine op: intake|services|list. */
        val cafeOp: String = "",
        val cafeServiceId: String = "",
        val cafePerson: String = "",
        val cafeRelation: String = "",
        /** Video search query (VIDEO). */
        val query: String = "",
        /** Mausam sheher (WEATHER), khaali = saved/poochho. */
        val city: String = ""
    )

    private fun has(lower: String, vararg words: String): Boolean =
        words.any { lower.contains(it) }

    private fun hasWord(lower: String, vararg words: String): Boolean =
        words.any { Regex("\\b${Regex.escape(it)}\\b").containsMatchIn(lower) }

    /** "mat ... karo" / "nahi chahiye" — kaam rokne ki baat hai. */
    fun isNegated(lower: String): Boolean =
        hasWord(lower, "mat") || has(lower, "nahi chahiye", "nahi karna",
            "rehne do", "chhod do", "band karo ye")

    // ---- Cafe service mapping (CafeServices ids) -------------------

    private val CAFE_SERVICES: List<Pair<List<String>, String>> = listOf(
        listOf("scholarship", "chhatravritti", "nsp") to "nsp-scholarship",
        listOf("medhasoft", "protsaahan", "protsahan") to "bihar-medhasoft",
        listOf("jaati", "jati praman", "caste certificate", "aay praman",
            "aavaas", "awas praman", "nivas praman", "charitra praman",
            "ews certificate", "obc certificate", "income certificate",
            "domicile") to "rtps-certificates",
        listOf("janm praman", "birth certificate", "mrityu praman",
            "death certificate") to "birth-death-certificate",
        listOf("ration card") to "ration-card",
        listOf("pan card") to "pan-card",
        listOf("aadhaar", "aadhar card") to "aadhaar-services",
        listOf("voter id", "voter card", "matdata") to "voter-id",
        listOf("pm kisan", "pm-kisan", "kisan samman") to "pm-kisan",
        listOf("ayushman") to "ayushman-card",
        listOf("digilocker") to "digilocker",
        listOf("passport") to "passport-seva",
        listOf("e-shram", "eshram", "e shram") to "e-shram",
        listOf("driving licence", "driving license", "dl banana",
            "licence banana", "license banana") to "driving-licence",
        listOf("epfo", "pf passbook", "pf claim", "uan") to "epfo-uan",
        listOf("certificate banana", "praman patra", "sarkari form",
            "online form bhar", "aavedan karna", "application form") to
            "generic-form"
    )

    private fun cafeDecision(lower: String, text: String): Decision? {
        if (has(lower, "cafe") && has(lower, "service", "list", "kya kya")) {
            return Decision(Route.CAFE, "cafe services list",
                cafeOp = "services")
        }
        if (has(lower, "cafe case", "mere case", "form ka status",
                "application ka status", "aavedan ka status")) {
            return Decision(Route.CAFE, "cafe case list", cafeOp = "list")
        }
        val service = CAFE_SERVICES.firstOrNull { (words, _) ->
            words.any { lower.contains(it) }
        }?.second ?: return null
        // Action cue lazmi: sirf zikr ("scholarship achhi cheez
        // hai") cafe intake nahi kholega.
        if (!has(lower, "bhar", "apply", "banana", "banwana", "chahiye",
                "karna hai", "kar do", "karo", "status", "sudhaar",
                "sudhar", "correction", "renew", "download", "nikalna",
                "shuru", "form")) return null
        val self = has(lower, "mera", "meri", "mere liye", "mujhe",
            "main ", "khud")
        val named = Regex("(?i)\\b([A-Z][a-z]+(?:\\s[A-Z][a-z]+)?)\\s+ke liye\\b")
            .find(text)?.groupValues?.get(1)?.trim().orEmpty()
        return Decision(
            Route.CAFE, "cafe service shabdon se",
            cafeOp = "intake", cafeServiceId = service,
            cafePerson = when {
                named.isNotBlank() && !self -> named
                self -> "Main"
                else -> ""
            },
            cafeRelation = if (self) "self" else "family"
        )
    }

    // ---- Video ------------------------------------------------------

    private fun videoDecision(lower: String): Decision? {
        if (!has(lower, "video", "gaana", "gana", "song", "youtube",
                "reel chalao", "film chalao")) return null
        if (!has(lower, "chalao", "chala do", "play", "bajao", "baja do",
                "dikhao", "sunao", "laga do")) return null
        // "caption lagao" video play nahi hai (upar handle hota hai).
        var q = lower
        for (w in listOf("youtube par", "youtube pe", "youtube me",
            "youtube", "video", "gaana", "gana", "song", "reel", "film",
            "chalao", "chala do", "play karo", "play", "bajao",
            "baja do", "dikhao", "sunao", "laga do", "mujhe", "mere liye",
            "ek", "koi", "wala", "wali")) {
            q = q.replace(Regex("\\b${Regex.escape(w)}\\b"), " ")
        }
        q = q.replace(Regex("\\s+"), " ").trim()
        if (q.isBlank()) q = "popular video"
        return Decision(Route.VIDEO, "video shabdon se", query = q)
    }

    // ---- Team auto-trigger ------------------------------------------

    /** Role-domain signals; 2+ alag domain = multi-step team kaam. */
    private val TEAM_DOMAINS: List<Pair<String, List<String>>> = listOf(
        "research" to listOf("jaankari pata", "pata karo", "research",
            "maloom karo", "dhoondho", "khojo"),
        "content" to listOf("caption likho", "caption banao", "post likho",
            "script likho", "content banao"),
        "builder" to listOf("website banao", "app banao", "code likho",
            "landing page"),
        "browser" to listOf("site kholo", "website kholo", "login karo",
            "browser me kholo", "price check", "rate dekho"),
        "cafe" to listOf("form bhar", "scholarship", "certificate",
            "aavedan"),
        "automation" to listOf("automation", "routine banao", "roz subah",
            "har din", "schedule kar"),
        "triage" to listOf("notification chhant", "message chhant",
            "inbox saaf", "triage"),
        "memory" to listOf("yaad rakho", "yaad karo", "memory me save")
    )

    fun teamDomains(text: String): List<String> {
        val lower = text.lowercase(Locale.ROOT)
        return TEAM_DOMAINS.filter { (_, words) ->
            words.any { lower.contains(it) }
        }.map { it.first }
    }

    private fun teamDecision(lower: String, text: String): Decision? {
        if (has(lower, "compare") && has(lower, " vs ", "versus", "aur")) {
            return Decision(Route.TEAM_AUTO, "compare = parallel team")
        }
        val domains = teamDomains(text)
        val sequenced = has(lower, " aur ", " phir ", " pehle ", ";",
            "ek saath", "parallel", "dono kaam")
        if (domains.size >= 2 && sequenced) {
            return Decision(Route.TEAM_AUTO,
                "multi-step domains=${domains.joinToString(",")}")
        }
        return null
    }

    // ---- Common service / weather ------------------------------------

    private val ACTION_CUES = listOf(
        "batao", "bata do", "dekho", "check", "kitna", "kitne", "kab",
        "kahan", "kaha hai", "status", "book", "ticket", "chahiye",
        "rate", "bhav", "price", "score", "kya hai", "kaisa", "kaise",
        "kar do", "karo", "nikalo", "dhoondho", "seat", "fare",
        "available", "hoga", "milega", "convert", "hisaab", "calculate"
    )

    private fun commonDecision(lower: String, text: String): Decision? {
        val c = CommonServicePolicy.classify(text)
        val pattern = c.patternId ?: return null
        if (pattern == "weather-hook") {
            // Past-tense zikr hijack nahi: "kal mausam acha tha".
            if (hasWord(lower, "tha", "thi", "the") &&
                !has(lower, "kaisa", "kya hai", "batao", "hoga")) return null
            if (!has(lower, "kaisa", "kya hai", "batao", "hoga",
                    "barish", "baarish", "temperature", "aaj", "kal",
                    "abhi")) return null
            return Decision(Route.WEATHER, "mausam shabdon se",
                patternId = pattern, city = c.entities.city.orEmpty())
        }
        if (pattern == "translate-hook") return null // purana raasta
        // Entity-strong pattern (PNR/plate/AWB number ke saath)
        // bina cue ke bhi seedha chale — number hi cue hai.
        val entityStrong =
            (pattern == "pnr-status" && c.entities.pnr != null) ||
            (pattern == "vehicle-details" && c.entities.plate != null) ||
            (pattern == "courier-tracking" && c.entities.awb != null) ||
            (pattern == "train-running" && c.entities.trainNumber != null)
        if (!entityStrong && !ACTION_CUES.any { lower.contains(it) }) {
            return null
        }
        return Decision(Route.COMMON_SERVICE, "common pattern=$pattern",
            patternId = pattern)
    }

    // ---- Main decide --------------------------------------------------

    fun decide(rawText: String): Decision {
        val text = rawText.trim()
        if (text.isBlank()) return Decision(Route.NONE, "khaali")
        val lower = text.lowercase(Locale.ROOT)
        if (isNegated(lower)) return Decision(Route.NONE, "negation")
        // Caption lagana sabse pehle: "video par caption lagao"
        // video-play me nahi fasna chahiye.
        if (has(lower, "caption") &&
            has(lower, "lagao", "laga do", "lagana", "jodo", "attach",
                "burn")) {
            return Decision(Route.CAPTION_ATTACH, "caption lagana")
        }
        if (Scrape1950.isScrapeCommand(text)) {
            return Decision(Route.SCRAPE, "scrape shabdon+URL se")
        }
        // 2.0.7 bada order: "image generate karo"/"video banao"
        // text auto catch — LLM decision ka intezaar nahi, seedha
        // Brain provider (image Gemini/ChatGPT, video Flow).
        when (BrainMediaPolicy.catchWork(text)) {
            BrainWork.IMAGE -> return Decision(
                Route.BRAIN_IMAGE, "image generate shabdon se", query = text)
            BrainWork.VIDEO -> return Decision(
                Route.BRAIN_VIDEO, "video generate shabdon se", query = text)
            else -> Unit
        }
        teamDecision(lower, text)?.let { return it }
        cafeDecision(lower, text)?.let { return it }
        videoDecision(lower)?.let { return it }
        commonDecision(lower, text)?.let { return it }
        return Decision(Route.NONE, "koi deterministic route nahi")
    }

    /** UiContracts wiring: app sections ka sawal. */
    fun isAppSectionsQuestion(rawText: String): Boolean {
        val lower = rawText.lowercase(Locale.ROOT)
        return (has(lower, "app me kya", "app mein kya", "sections batao",
            "section batao", "kya kya hai app", "tabs batao",
            "app ke hisse")) ||
            (has(lower, "jarvis app") && has(lower, "kya kya", "sections"))
    }

    /**
     * LLM/executor fail par saaf jawab — chuppi kabhi nahi.
     * Route ke hisaab se agla kadam bhi batata hai.
     */
    fun fallbackLine(rawText: String): String =
        when (decide(rawText).route) {
            Route.COMMON_SERVICE ->
                "Bhai, ye jaankari abhi nahi mil payi — site/network atka hai. " +
                "Dobara bolo, ya train number/PNR/route saaf bata do to " +
                "official page se seedha check karunga."
            Route.WEATHER ->
                "Bhai, mausam abhi nahi mil paya — network atka hai. " +
                "Sheher ka naam bolkar dobara bolo, turant bata dunga."
            Route.CAFE ->
                "Bhai, Cafe kaam abhi aage nahi badh paya. Dobara bolo — " +
                "service aur kiske liye hai, ye saaf bata do, wahi se shuru karunga."
            Route.VIDEO ->
                "Bhai, video abhi nahi chal paya. Dobara bolo — " +
                "kaunsi video/gaana chahiye, naam saaf bata do."
            Route.SCRAPE ->
                "Bhai, page se data abhi nahi nikal paya — site atki hai ya " +
                "robots ne roka hai. Link dobara bhejkar bolo, phir koshish karunga."
            Route.CAPTION_ATTACH ->
                "Bhai, caption abhi video par nahi lag paya. Creator tab me " +
                "video chuno aur caption lines likho, phir dobara bolo."
            Route.TEAM_AUTO ->
                "Bhai, team ka kaam atka hai. Dobara bolo — kaam ko do hisso " +
                "me saaf bata do, team phir se chalegi."
            Route.BRAIN_IMAGE ->
                "Bhai, image abhi nahi ban payi — dobara bolo, " +
                "kaisi image chahiye saaf bata do."
            Route.BRAIN_VIDEO ->
                "Bhai, video abhi nahi ban payi — dobara bolo, " +
                "kaisi video chahiye saaf bata do."
            Route.NONE ->
                "Bhai, jawab abhi nahi mil paya — model/network atka hai. " +
                "Dobara bolo, main phir koshish karunga, chup nahi rahunga."
        }
}
