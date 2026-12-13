package com.jarvis.autonomous.agent

import java.time.DayOfWeek
import java.time.LocalDateTime

/**
 * 2.0.4-PRO (vc169) — samajh+speed+HUD jad-fix.
 * User order 2026-12-13 11:43 IST; saboot chat PDF
 * Jarvis-Chat-2026-12-13-1142.pdf line-by-line:
 * resume loop zinda, plan print karke rukna, baar-baar puchhna,
 * bina-saboot daave, galat date, kamzor samajh, Instagram atka,
 * duplicate/gender mix, accessibility lecture, slow, HUD status nahi.
 *
 * Ye pure policy parat hai (zero Android import, JVM test):
 * deterministic samajh yahan, executor engine me. LLM ko in
 * aam baaton ke liye bulana hi jad thi — date/time/status/joke/
 * call-cut/screen ab shabdon se seedha hota hai, search kabhi nahi.
 */
object Samajh2040 {

    // ---- 9) Speed constants (latency budget) ----
    /** Swara SSML prosody rate % (pehle +10 tha — slow lagta tha). */
    const val TTS_RATE_PERCENT = 22
    /** System-TTS fallback rate (pehle 0.9 — ulta slow). */
    const val FALLBACK_TTS_RATE = 1.12f
    /** Per-model LLM timeout (pehle 8s). Fast model pehle, fail=agla. */
    const val LLM_PER_MODEL_TIMEOUT_MS = 5_000L
    /** Intent-router wait (pehle 9s — har turn atka rehta tha). */
    const val ROUTER_TIMEOUT_MS = 4_000L

    // ---- 1) Upgrade purge ----
    /**
     * vc169 par ek baar saaf hone wale adhure/resume section.
     * Chat/memory/skills/routines kabhi nahi — sirf atka kaam.
     * Jad: 2.0.1/2.0.2 gate ke baad bhi purana adhura store me
     * zinda tha, isliye archive me fake 'You:' 100+ baar aaya.
     */
    val PURGE_SECTIONS = listOf(
        "browser_tasks", "agent_plan", "loop_task", "run_inbox",
        "task_journal", "pending_browser_agent_need",
        "resume_card_notice", "website_plan", "loop_relaunch",
        "outbox"
    )
    const val PURGE_MARKER_SECTION = "purge_2040_done"

    private val PROCESS_PREFIXES = listOf(
        "Resume kar raha hoon", "Resume:", "Pichla kaam dobara",
        "Pichla kaam beech me", "Plan (rev", "Pehla kaam rok diya",
        "Browsing ruk gaya", "Adhure kaam (Force Stop",
        "Skill dobara shuru", "Screen off hai"
    )

    /**
     * Chat purge: process/resume line hatao, ek hi 'You:' line
     * baar-baar (fake injection ka nishan) ek rakho. User ki
     * asal alag baatein sab rehti hain.
     */
    fun purgeChatLines(
        lines: List<Pair<String, String>>
    ): List<Pair<String, String>> {
        val cleaned = lines.filter { (sender, message) ->
            val t = message.trim()
            t.isNotEmpty() &&
                !(sender != "You" && PROCESS_PREFIXES.any { t.startsWith(it) })
        }
        // Fake loop ka nishan: wahi 'You:' line 3+ baar kul —
        // use 1 par lao. 1-2 baar user khud bhi bol sakta hai.
        val youCounts = cleaned.filter { it.first == "You" }
            .groupingBy { norm(it.second) }.eachCount()
        val kept = mutableSetOf<String>()
        return cleaned.filter { (sender, message) ->
            if (sender != "You") return@filter true
            val key = norm(message)
            if ((youCounts[key] ?: 0) >= 3) {
                if (key in kept) false else { kept.add(key); true }
            } else true
        }
    }

    /** Resume sirf explicit bolne par; greeting/status/naya kaam kabhi nahi. */
    fun shouldResumeOn(text: String): Boolean =
        ResumeGate2010.explicitResumeRequested(text)

    // ---- 2+3) Authorization: puchhna band, khud karo ----
    private val AUTH_PHRASES = listOf(
        "koi bhi", "hn kro", "haan karo", "ha karo", "hn karo",
        "confirm karta", "confirm karti", "confirm hai", "confirm kar diya",
        "jo bole the", "jo bola tha", "wahi karo", "tum khud",
        "khud se karo", "khud chun", "khud decide", "jo sahi lage",
        "chalega", "theek hai karo", "thik hai karo", "kar do",
        "kro na", "kar na", "bina puche", "mat puchho", "mat poochho"
    )

    /**
     * 'koi bhi / hn kro / confirm / jo bole the / tum khud se karo'
     * = pura authorization. Iske baad dobara sawaal jad hai
     * (comedy par 5 baar 'sunani hai ya video?').
     */
    fun isFullAuthorization(text: String): Boolean {
        val n = norm(text)
        if (n.isBlank()) return false
        if (n.contains("nahi karo") || n.contains("mat karo") ||
            n.contains("nahi karna") || n.contains("rehne do")) return false
        return AUTH_PHRASES.any { n.contains(it) }
    }

    /** Chhota jawab pehle (speed): pehla vakya, detail baad me chat me. */
    fun shortFirst(text: String, maxChars: Int = 110): String {
        val t = text.trim()
        if (t.length <= maxChars) return t
        val first = t.split(Regex("(?<=[.!?।])\\s+")).firstOrNull()?.trim().orEmpty()
        return if (first.isNotBlank() && first.length <= maxChars) first
        else t.take(maxChars).trimEnd() + "…"
    }

    // ---- 5) Samajh pre-route ----
    enum class Kind {
        DATE, TIME, DAY, SCREEN, STATUS, CALL_CUT,
        JOKE, STORY, INSTAGRAM_POST, NONE
    }

    fun norm(text: String): String =
        text.lowercase()
            .replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private fun has(n: String, vararg w: String) = w.any { n.contains(it) }

    fun classify(text: String): Kind {
        val n = norm(text)
        if (n.isBlank()) return Kind.NONE
        // Call cut pehle — 'call' shabd contact-search me na jaye.
        if (has(n, "call cut", "call kaat", "call kat", "phone kaat",
                "phone cut", "call band karo", "call khatm", "call disconnect"))
            return Kind.CALL_CUT
        if (has(n, "instagram") && has(n, "post", "photo daal", "photo dal",
                "upload", "share karo", "lagao"))
            return Kind.INSTAGRAM_POST
        if (has(n, "screen par kya", "screen pe kya", "screen me kya",
                "kya show ho raha", "kya dikh raha", "screen batao",
                "screen par hai kya"))
            return Kind.SCREEN
        // Date/time/day: local clock, search/LLM kabhi nahi.
        // Jad: sirf 'date kya' match hota tha, 'date kon sa hai'
        // common-service menu + mausam sawaal ban jata tha.
        if (has(n, "kaun sa din", "kon sa din", "kaunsa din", "konsa din",
                "aaj din kya", "din kon sa", "din kaun sa", "day kya hai",
                "aaj kya din"))
            return Kind.DAY
        if (has(n, "date", "tarikh", "tareekh", "तारीख") &&
            has(n, "kya", "kon", "kaun", "konsa", "kaunsa", "bata", "hai", "aaj"))
            return Kind.DATE
        if (has(n, "time kya", "samay kya", "waqt kya", "kitne baje",
                "time bata", "samay bata", "abhi time", "time kon", "time kaun") ||
            n == "time")
            return Kind.TIME
        if (n in setOf("kya hua", "kya hua hai", "kya ho raha hai",
                "kya kar rahe ho", "status batao", "status kya hai",
                "hua kya", "kaam hua", "ho gaya kya"))
            return Kind.STATUS
        if (has(n, "joke", "comedy", "chutkula", "hasao", "hansao") &&
            has(n, "sunao", "suna", "batao", "kar", "chahiye", "ek"))
            return Kind.JOKE
        if (has(n, "kahani", "story") && has(n, "sunao", "suna", "batao", "ek"))
            return Kind.STORY
        return Kind.NONE
    }

    /**
     * Raw utterance kabhi search nahi: status/adhura-sawaal
     * ('to kya karna hai abhi flow99 login') Google me gaya tha.
     */
    fun neverRawSearch(text: String): Boolean {
        val n = norm(text)
        return classify(text) != Kind.NONE ||
            has(n, "kya karna hai", "ab kya", "to kya", "kya karun",
                "kaise karun", "login karo", "login kro") ||
            isFullAuthorization(text)
    }

    private val MONTHS = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )
    private val DAYS_HI = mapOf(
        DayOfWeek.MONDAY to "Somvaar", DayOfWeek.TUESDAY to "Mangalvaar",
        DayOfWeek.WEDNESDAY to "Budhvaar", DayOfWeek.THURSDAY to "Guruvaar",
        DayOfWeek.FRIDAY to "Shukravaar", DayOfWeek.SATURDAY to "Shanivaar",
        DayOfWeek.SUNDAY to "Ravivaar"
    )

    /** Date/time/day sirf local clock se — saal galat hona namumkin. */
    fun dateTimeAnswer(kind: Kind, now: LocalDateTime): String = when (kind) {
        Kind.DATE -> "Aaj ki date hai ${now.dayOfMonth} " +
            "${MONTHS[now.monthValue - 1]} ${now.year}, " +
            "${DAYS_HI[now.dayOfWeek]}."
        Kind.DAY -> "Aaj ${DAYS_HI[now.dayOfWeek]} hai " +
            "(${now.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}), " +
            "${now.dayOfMonth} ${MONTHS[now.monthValue - 1]} ${now.year}."
        else -> {
            val h12 = when {
                now.hour == 0 -> 12
                now.hour > 12 -> now.hour - 12
                else -> now.hour
            }
            val ampm = if (now.hour < 12) "subah" else if (now.hour < 17) "dopahar" else "shaam"
            "Abhi $ampm ke $h12 baj kar ${now.minute} minute hue hain."
        }
    }

    /** Screen ka saaf varnan asal node-labels se; khaali = imaandaar. */
    fun screenSummary(packageName: String, labels: List<String>): String {
        val clean = labels.map { it.trim() }.filter { it.isNotBlank() }
            .distinct().take(8)
        if (clean.isEmpty() || packageName == "unknown") {
            return "Bhai, screen abhi nahi dekh pa raha hoon — " +
                "Accessibility on ho to screen par jo hai wahi bata dunga."
        }
        val app = appNameForPackage(packageName)
        return "Screen par $app khula hai. Dikh raha hai: " +
            clean.joinToString(", ") + "."
    }

    fun appNameForPackage(pkg: String): String = when {
        pkg.contains("instagram") -> "Instagram"
        pkg.contains("youtube") -> "YouTube"
        pkg.contains("whatsapp") -> "WhatsApp"
        pkg.contains("chrome") -> "Chrome"
        pkg.contains("dialer") || pkg.contains("telecom") -> "Phone/Call"
        pkg.contains("jarvis") -> "Jarvis"
        else -> pkg.substringAfterLast(".").replaceFirstChar { it.uppercase() }
    }

    /**
     * Contact fuzzy: emoji/case/partial/slash-garbage sab chale.
     * Jad: 'Mummy 💝' screen par dikha, phir bhi 'Mummy/Home a'
     * match nahi hua. Token-score: pura token > prefix > hissa.
     */
    fun matchContact(query: String, names: List<String>): String? {
        val qTokens = norm(query).split(" ").filter { it.length >= 2 }
        if (qTokens.isEmpty() || names.isEmpty()) return null
        var best: String? = null
        var bestScore = 0
        for (name in names) {
            val nTokens = norm(name).split(" ").filter { it.isNotBlank() }
            var score = 0
            for (q in qTokens) {
                score += when {
                    nTokens.any { it == q } -> 10
                    nTokens.any { it.startsWith(q) || q.startsWith(it) } -> 6
                    nTokens.any { it.contains(q) || q.contains(it) } -> 3
                    else -> 0
                }
            }
            if (score > bestScore) { bestScore = score; best = name }
        }
        return if (bestScore >= 6) best else null
    }

    /**
     * Multi-step sequence: 'phir' par todo, ek-ek karke chalao.
     * 'YouTube kholo video chalao phir back phir mummy ko call'
     */
    fun splitSequence(text: String): List<String> {
        val parts = text.split(Regex("(?i)\\s+(?:phir|fir|uske baad|baad me)\\s+"))
            .map { it.trim() }.filter { it.isNotBlank() }
        return if (parts.size >= 2) parts else listOf(text.trim())
    }

    // ---- 6) Instagram ----
    const val INSTAGRAM_PACKAGE = "com.instagram.android"

    fun isCreateNode(text: String, desc: String): Boolean {
        val l = "${text.trim()} ${desc.trim()}".lowercase()
        return l == "+" || l.contains("create") || l.contains("new post") ||
            l.contains("add post") || l.contains("nayi post")
    }

    fun isShareNode(text: String, desc: String): Boolean {
        val l = "${text.trim()} ${desc.trim()}".lowercase()
        return l == "share" || l.startsWith("share ") || l.contains("post karo")
    }

    fun isNextNode(text: String, desc: String): Boolean {
        val l = "${text.trim()} ${desc.trim()}".lowercase()
        return l == "next" || l.startsWith("next ") || l == "aage"
    }

    fun defaultCaption(topic: String): String {
        val t = topic.trim()
        return if (t.isBlank()) "Aaj ka din, apni kahani. ✨ #Jarvis #DailyPost"
        else "$t ✨ #Jarvis #DailyPost"
    }

    // ---- 7) Persona/gender ek ----
    /** Ek awaaz, ek persona: 'kar rahi' kabhi nahi. */
    fun normalizePersona(text: String): String = text
        .replace(Regex("(?i)\\bkar rahi (hun|hoon)\\b"), "kar raha hoon")
        .replace(Regex("(?i)\\bkar rahi\\b"), "kar raha")
        .replace(Regex("(?i)\\bbata rahi (hun|hoon)\\b"), "bata raha hoon")
        .replace(Regex("(?i)\\bsuna rahi (hun|hoon)\\b"), "suna raha hoon")
        .replace(Regex("(?i)\\bde rahi (hun|hoon)\\b"), "de raha hoon")
        .replace(Regex("(?i)\\baayi hun\\b"), "aaya hoon")

    // ---- Joke/story seedha (puchhna nahi) ----
    private val JOKES = listOf(
        "Ek aadmi doctor ke paas gaya, bola: doctor sahab, mujhe bhoolne ki bimari hai. " +
            "Doctor ne puchha: kab se hai? Aadmi bola: kya kab se hai?",
        "Teacher: Pappu, batao sabse tez kya hota hai? Pappu: bijli ka bill — " +
            "aata bhi tez hai, aur hosh bhi tez udata hai!",
        "Ek dost dusre se: yaar meri biwi kho gayi. Dusra: police me report karo. " +
            "Pehla: pichhli baar bhi khoyi thi, police ne dhoondh di thi — is baar nahi karunga!"
    )
    private val STORIES = listOf(
        "Ek chhote se gaon me ek buddha kisan rehta tha. Uske paas ek purana aam ka ped tha " +
            "jo saalon se phal nahi de raha tha. Log kehte, kaat do. Kisan roz subah ped ko paani deta " +
            "aur kehta, sabr ka phal meetha hota hai. Ek saal baarish achhi hui, aur ped aamon se lad gaya. " +
            "Poora gaon aam kha kar bola — mehnat aur sabr kabhi bekaar nahi jaate. Kahani khatm, bhai."
    )
    fun jokeFor(seed: Int): String = JOKES[((seed % JOKES.size) + JOKES.size) % JOKES.size]
    fun storyFor(seed: Int): String = STORIES[((seed % STORIES.size) + STORIES.size) % STORIES.size]

    // ---- 10) HUD live status ----
    /**
     * HUD ke niche live linein: current step + subagent kaun kya
     * kar raha. Khali/idle = khaali list = bar chhupa.
     */
    fun hudLines(
        state: String,
        stepInfo: String,
        subagentLines: List<String>
    ): List<String> {
        val busy = state.uppercase() !in setOf("IDLE", "READY", "")
        val step = stepInfo.trim()
        val stepUseful = step.isNotBlank() &&
            !step.startsWith("Ready", ignoreCase = true)
        if (!busy && !stepUseful && subagentLines.isEmpty()) return emptyList()
        val out = mutableListOf<String>()
        if (stepUseful) out.add("▶ " + shortFirst(step, 80))
        else if (busy) out.add("▶ Kaam chal raha hai…")
        subagentLines.map { it.trim() }.filter { it.isNotBlank() }
            .distinct().take(4)
            .forEach { out.add("• " + shortFirst(it, 80)) }
        return out
    }
}
