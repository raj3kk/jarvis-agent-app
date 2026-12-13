package com.jarvis.autonomous.agent

/**
 * 1.79.0-PRO (vc144) — root fixes for the 2026-12-11 chat export
 * (work/CHAT_ANALYSIS_2026-12-11.md). Pure Kotlin, no Android
 * imports — every class regression-tests on a plain JVM.
 *
 * The export's core disease: old work hijacked every new turn.
 * The adhure-kaam card re-posted ~59 times, greetings were
 * "resumed" as tasks 44 times, one follow-up notice spammed 164
 * times. Each policy here bounds one loop: expiry, dedupe,
 * notice-once, and a surface shaper at the single chat choke
 * point (JarvisStateRepository.addChatMessage) so no path can
 * leak raw errors / internals / credential asks to the user.
 */
object ChatLoopGuard {

    // ---- P2: greeting / chat is never a resumable task ----

    private val GREETING_WORDS = setOf(
        "hello", "helo", "hlo", "hi", "hii", "hey", "namaste", "namaskar",
        "हेलो", "हैलो", "नमस्ते", "jarvis", "जावस", "जार्विस", "जावर्स", "जा", "वस", "जाव", "स"
    )
    private val ACK_WORDS = setOf(
        "ok", "okay", "hn", "hnn", "haan", "ha", "h", "j", "theek", "thik",
        "acha", "achha", "sahi", "anumati", "nhi", "nahi", "dikha", "dikh",
        "video", "kon", "kaun", "sa", "kya", "kyu", "kyun", "batao", "bata", "he", "hai", "kl", "kal", "aaj", "ka", "ki", "se",
        "हां", "हाँ", "ठीक", "अच्छा", "नहीं", "दिखा", "क्या", "कौन"
    )
    /** Words that make a turn real work even when short. */
    private val ACTION_WORDS = setOf(
        "kro", "karo", "kar", "kholo", "khol", "chalao", "chala", "bhejo",
        "call", "login", "setup", "search", "dhundo", "banao", "likho",
        "padho", "sunao", "dikhao", "band", "on", "off", "hide", "resume",
        "discard", "book", "ticket", "form", "apply", "download", "photo",
        "करो", "खोलो", "चलाओ", "भेजो", "बताओ", "दिखाओ", "बनाओ", "पढ़ो"
    )

    fun normalize(text: String): String =
        text.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    /**
     * True when [goal] is a greeting / ack / chat fragment that must
     * never be persisted, resumed, or listed as unfinished work
     * ("हेलो जा वस", "ok", "nhi dikha", "kon sa video", "anumati h").
     * A turn with a real action word is work, however short
     * ("hud hide kro", "login kro", "camera kholo").
     */
    fun isNonResumableGoal(goal: String): Boolean {
        val norm = normalize(goal)
        if (norm.isBlank()) return true
        val words = norm.split(" ")
        if (words.any { it in ACTION_WORDS }) return false
        if (words.all { it in GREETING_WORDS }) return true
        if (words.size <= 3 && words.all { it in GREETING_WORDS || it in ACK_WORDS || it.all { c -> c.isDigit() } }) return true
        // Pure question fragment with no action ("kon sa video",
        // "10 he", single stray token) — chat, not a task.
        if (words.size == 1) return true
        // Date fragment ("Patna kl ka") — chat continuation, not work.
        if (words.size <= 3 && words.any { it in setOf("kl", "kal", "aaj") } &&
            words.any { it in setOf("ka", "ki", "se") }
        ) return true
        return false
    }

    // ---- P1: resume-card lifecycle ----

    /** FAILED/PARKED browser tasks leave the card after this age. */
    const val CARD_EXPIRY_MS = 24L * 60L * 60L * 1000L

    /** A card entry is expired when terminal-ish and older than [CARD_EXPIRY_MS]. */
    fun isCardEntryExpired(status: String, updatedAtMs: Long, nowMs: Long): Boolean {
        if (status != "FAILED" && status != "PARKED") return false
        if (updatedAtMs <= 0L) return true // no timestamp = ancient record
        return nowMs - updatedAtMs > CARD_EXPIRY_MS
    }

    /** Stable hash of the card's task set — same set, same notice. */
    fun cardSetHash(taskIds: List<String>): String =
        taskIds.sorted().joinToString(",").hashCode().toString()

    /** Notice-once: post the card only when the set changed. */
    fun shouldPostCard(previousHash: String?, currentHash: String): Boolean =
        previousHash != currentHash

    // ---- P4: follow-up queue + waiting-run bounds ----

    const val FOLLOW_UP_MAX = 5
    const val FOLLOW_UP_EXPIRY_MS = 2L * 60L * 60L * 1000L
    const val WAITING_RUN_EXPIRY_MS = 30L * 60L * 1000L

    fun isWaitingRunExpired(updatedAtMs: Long, nowMs: Long): Boolean =
        updatedAtMs <= 0L || nowMs - updatedAtMs > WAITING_RUN_EXPIRY_MS

    // ---- P5: per-action dependency map ----

    private val NO_SCREEN_PATTERNS = listOf(
        "torch", "flashlight", "टॉर्च", "time bata", "samay", "waqt",
        "kitne baje", "aaj ki date", "tarikh", "volume", "battery",
        "charge kitna", "gaana band", "music band", "pause karo",
        // 2.0.1: website/browser/research kaam apne browser se hota
        // hai — Accessibility lecture is par kabhi nahi (export:
        // deep research + login + chai website par lecture repeat).
        "website", "browser", "login", "deep research", "research karo",
        "search karo", "google", "flow99", ".in", ".com", "http",
        "jaankari nikalo", "details nikalo", "bhav", "price bata"
    )

    /**
     * False when the goal needs no screen perception at all —
     * torch, time/date, volume, battery, media pause, or a call
     * to a bare number. Such turns must never be blocked by
     * "Accessibility band hai" (export [20:50] torch).
     */
    fun goalNeedsScreen(goal: String): Boolean {
        val lower = goal.lowercase()
        if (NO_SCREEN_PATTERNS.any { lower.contains(it) }) return false
        // Call to a bare phone number needs no screen.
        if (lower.contains("call") && lower.count { it.isDigit() } >= 7) return false
        if (lower.contains("hud hide") || lower.contains("hud band") ||
            lower.contains("एचडी को हाइड")
        ) return false // own overlay — no Accessibility needed
        return true
    }

    // ---- P6/P7/P9/P10: surface shaping at the chat choke ----

    // 1.91.0: the old VAULT_LINE ended "Page khol diya hai, wahan
    // enter karo" — a hard-coded fake claim: every credential-ask
    // replacement lied that a page was open (2026-12-12 export,
    // x2, page never opened). The line now claims nothing about
    // any page; page-open claims pass the evidence gate below.
    const val VAULT_LINE =
        "Bhai, password/OTP chat me kabhi mat do — login page par khud daal do, " +
            "ya Jarvis ke vault me save kar do, main wahin se bhar dunga."
    const val NO_EVIDENCE_LINE =
        "Bhai, page khulna abhi confirm nahi hua hai — main dobara koshish karke " +
            "evidence (page ka naam/URL) ke saath bataunga."
    const val BUSY_LINE =
        "Bhai, model abhi busy hai — thodi der me main khud dobara koshish karunga, " +
            "tumhe dobara bolne ki zaroorat nahi."
    const val ERROR_LINE =
        "Bhai, jawab laane me dikkat aa gayi — main khud dobara koshish kar raha hoon."

    private val CREDENTIAL_ASK = Regex(
        "(password|otp|pin)\\b[^.\\n]{0,60}\\b(batao|bata|bhej|bhejo|do|de do|daal|dal|chahiye|share)",
        RegexOption.IGNORE_CASE
    )
    private val CREDENTIAL_CLAIM = Regex(
        "(password|otp)\\b[^.\\n]{0,40}(pehle hi de diya|de diya tha|mil gaya)",
        RegexOption.IGNORE_CASE
    )
    private val INTERNAL_PATTERNS = listOf(
        Regex("question not spoken", RegexOption.IGNORE_CASE),
        Regex("Browser step fail", RegexOption.IGNORE_CASE),
        Regex("Ruk gaya — kiya:", RegexOption.IGNORE_CASE),
        Regex("Step \\d+:\\s*(SHOW_SCREEN|BROWSER_AGENT|CAFE|FILE_READ|TAP_NODE|batch)"),
        Regex("com\\.jarvis\\.autonomous|com\\.android\\.chrome"),
        Regex("querySelectorAll|function\\(\\)\\{"),
        Regex("Bahari actions: \\d+"),
        Regex("^Step \\d+: (link click|page khola|batch)"),
        Regex("click_link not found|tap_element failed|js timeout", RegexOption.IGNORE_CASE)
    )
    // 2.0.4: bina-saboot daave (chess 'e2-e4 chal diya', Instagram
    // 'khol diya/post kar rahi', video 'chala di') — evidence
    // marker (screen node/package/pause button/URL) na ho to
    // imaandaar line. Claim sirf evidence par.
    private val ACTION_CLAIM_PATTERNS = listOf(
        Regex("khol diya|khol di hai|khul gaya hai", RegexOption.IGNORE_CASE),
        Regex("chala di|chala diya|chal raha hai video|video chal", RegexOption.IGNORE_CASE),
        Regex("post kar (raha|rahi|diya|di hai)|post ho gaya", RegexOption.IGNORE_CASE),
        Regex("chal diya|move kar diya|tap kar diya", RegexOption.IGNORE_CASE),
        Regex("call laga di|message bhej diya", RegexOption.IGNORE_CASE)
    )
    private val EVIDENCE_MARKERS = listOf(
        "http://", "https://", "screen par", "pause button",
        "com.", "dikha raha hai", "dikh raha hai", "node",
        "foreground", "evidence", "saboot", "confirm ho gaya",
        "title dikh", "player"
    )
    const val NO_EVIDENCE_ACTION_LINE =
        "Bhai, ye kaam hona abhi confirm nahi hua — screen par saboot " +
            "nahi mila, isliye pakka nahi bolunga. Main dusre tareeke se " +
            "koshish karke saboot ke saath bataunga."

    private val PAGE_CLAIM_PATTERNS = listOf(
        Regex("page khol diya|page khul gaya|page khula hai", RegexOption.IGNORE_CASE),
        Regex("login page screen par|page screen par hai", RegexOption.IGNORE_CASE),
        Regex("cookie banner accept kar diya", RegexOption.IGNORE_CASE),
        Regex("form dikha diya|page open karke .* dikha diya", RegexOption.IGNORE_CASE),
        Regex("otp wala option khol rahi|otp wala option khol raha", RegexOption.IGNORE_CASE)
    )
    private val ACK_ONLY = setOf(
        "ho raha hai bhai", "haan bhai ho raha hai", "ho raha hai",
        "haan bhai soch raha hoon", "soch raha hoon", "theek hai aage badh raha hoon",
        "pehla model busy hai doosra try kar raha hoon",
        "jawab adhoora aaya ek baar dobara koshish kar raha hoon",
        "jawab adhoora aaya — ek baar dobara koshish kar raha hoon"
    )

    /**
     * Shape one Jarvis chat line. Returns the line to post, or
     * null to suppress it entirely (bare ack/process lines).
     * Raw API errors, credential asks/claims and internal
     * leakage are replaced with one plain honest line.
     */
    fun shapeChatLine(message: String): String? {
        val trimmed = message.trim()
        if (trimmed.isBlank()) return null
        val norm = normalize(trimmed)
        if (norm in ACK_ONLY) return null
        // 2.0.4: mic error chat me kabhi nahi ('sun nahi paya'
        // beech me ghusta tha) — background log me rahe.
        if (trimmed.contains("sun nahi paya", ignoreCase = true) ||
            trimmed.contains("sun nahi paaya", ignoreCase = true) ||
            trimmed.contains("awaaz nahi aayi, dobara", ignoreCase = true)
        ) return null
        // 2.0.4: 'dobara koshish karun?' puchh kar rukna band —
        // fail par khud dusra route (engine), chat me sawaal nahi.
        if (trimmed.contains("dobara koshish karun", ignoreCase = true) ||
            trimmed.contains("phir se koshish karun", ignoreCase = true) ||
            trimmed.contains("koshish karun?", ignoreCase = true)
        ) return null
        // 2.0.1 (vc166): resume/process narration chat me kabhi
        // nahi — "Resume kar raha", generic Plan, "Pehla kaam rok
        // diya", "Browsing ruk gaya", adhure card khud-se. Result
        // hi dikhega. Background log me rehta hai (choke caller).
        if (ResumeGate2010.isProcessNarration(trimmed)) return null
        // 2.0.1: accessibility lecture ke saare variant ek hi
        // chhoti line — dedupe exact-match se kaam kare, lecture
        // baar-baar nahi (export me har resume par repeat tha).
        if (ResumeGate2010.isAccessibilityLecture(trimmed)) {
            return ResumeGate2010.ACCESSIBILITY_LINE
        }
        // Credential safety first (SL-15): never ask, never claim.
        if (CREDENTIAL_ASK.containsMatchIn(trimmed) ||
            CREDENTIAL_CLAIM.containsMatchIn(trimmed)
        ) return VAULT_LINE
        // Raw provider errors never reach the user verbatim.
        if (trimmed.contains("API error", ignoreCase = true) ||
            trimmed.contains("HTTP 503") || trimmed.contains("HTTP 429") ||
            trimmed.contains("high demand", ignoreCase = true)
        ) {
            return if (trimmed.contains("503") || trimmed.contains("429") ||
                trimmed.contains("busy", ignoreCase = true) ||
                trimmed.contains("timeout", ignoreCase = true) ||
                trimmed.contains("high demand", ignoreCase = true)
            ) BUSY_LINE else ERROR_LINE
        }
        // Internal mechanics never user-visible.
        if (INTERNAL_PATTERNS.any { it.containsMatchIn(trimmed) }) {
            // 2.0.1: pehle ye "wo step pura nahi ho paya" line
            // ban jati thi jo har retry par repeat hoti thi.
            // Ab chup — asal fail final ho to result line aayegi.
            return null
        }
        // 1.91.0 claim-gate: a page-open / page-shown claim with
        // NO evidence in the line itself (no URL) is exactly the
        // export's fake "Page khol diya hai" / "login page screen
        // par hai" / "cookie banner accept kar diya hai". Lines
        // carrying the URL they claim ("Page dikha raha hoon:
        // https://…") pass untouched.
        if (!trimmed.contains("http://") && !trimmed.contains("https://") &&
            PAGE_CLAIM_PATTERNS.any { it.containsMatchIn(trimmed) }
        ) return NO_EVIDENCE_LINE
        // 2.0.4 evidence gate: action-claim bina evidence marker
        // ke imaandaar line banta hai, jhootha daava nahi.
        val lower = trimmed.lowercase()
        if (ACTION_CLAIM_PATTERNS.any { it.containsMatchIn(trimmed) } &&
            EVIDENCE_MARKERS.none { lower.contains(it) } &&
            !trimmed.contains("nahi", ignoreCase = true)
        ) return NO_EVIDENCE_ACTION_LINE
        // 2.0.4: ek persona/gender har line me.
        return Samajh2040.normalizePersona(trimmed)
    }

    /**
     * Duplicate/loop breaker at the surface: suppress a Jarvis
     * line identical to one posted within [windowMs] (the
     * 164× follow-up notice, double saves, triple shutter lines).
     * The adhure-kaam card and blind line get a long window.
     */
    fun duplicateWindowMs(message: String): Long = when {
        message.startsWith("Adhure kaam") -> 24L * 60L * 60L * 1000L
        message.contains("follow-up queue me daal diya") -> 24L * 60L * 60L * 1000L
        ResumeGate2010.isAccessibilityLecture(message) -> 24L * 60L * 60L * 1000L
        message.contains("Queued follow-up bhi kar raha hoon") -> 24L * 60L * 60L * 1000L
        message.contains("Pichla kaam dobara shuru") -> 24L * 60L * 60L * 1000L
        message.contains("wo step pura nahi ho paya") -> 24L * 60L * 60L * 1000L
        message.contains("Browsing ruk gaya") -> 24L * 60L * 60L * 1000L
        message.contains("Screen off hai") -> 24L * 60L * 60L * 1000L
        message.contains("Pehla kaam rok diya") -> 24L * 60L * 60L * 1000L
        message.contains("Kaam khatm hua par result nahi mila") -> 60L * 60L * 1000L
        // 2.0.4: ek hi jawab 3-6 baar aata tha — default window
        // 60s se 5 min. Asal naya jawab alag shabdon me aayega.
        else -> 5L * 60L * 1000L
    }

    /** 2.0.1: category key - variant lines bhi ek hi baat ginni jayein. */
    fun duplicateKey(message: String): String = when {
        ResumeGate2010.isAccessibilityLecture(message) -> "cat:accessibility"
        message.contains("wo step pura nahi ho paya") -> "cat:step-fail"
        message.contains("Browsing ruk gaya") -> "cat:browsing-ruk"
        message.contains("Screen off hai") -> "cat:screen-off"
        message.contains("Pehla kaam rok diya") -> "cat:preempt"
        // 2.0.4: case/punct variant bhi ek hi baat.
        else -> "norm:" + normalize(Samajh2040.normalizePersona(message))
    }

    fun isDuplicate(
        message: String,
        lastPostedAtMs: Map<String, Long>,
        nowMs: Long
    ): Boolean {
        val last = lastPostedAtMs[duplicateKey(message)] ?: lastPostedAtMs[message] ?: return false
        return nowMs - last < duplicateWindowMs(message)
    }
}
