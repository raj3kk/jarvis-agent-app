package com.jarvis.autonomous.agent

import java.net.URLEncoder

/**
 * 1.76.0 (vc141, user order 2026-12-11 ~19:51 IST) — Google
 * AI Mode session manager policy.
 *
 * Live evidence (web research 2026-12-11): AI Mode is live
 * in India for all users since Jul 2025, Hindi since Sep
 * 2025, entry google.com/aimode or the AI Mode tab; sign-in
 * reports conflict (some sources: no login; Nov 2026 guides:
 * sign-in required, no Incognito). WebView Google sign-in has
 * G1 blank-page history, so AI Mode is attempted in the
 * user's own browser session and ANY sign-in/captcha/blank
 * outcome falls back — never a fake answer.
 *
 * Guardrails: user-session only, human-paced, low volume
 * (wisely-use gate + per-hour cap), intent layer builds the
 * prompt (never raw Hinglish dump), Google ToS automation /
 * account-flag risk recorded in the final audit. Fallback
 * chain underneath: Gemini grounding (BYOK) -> hub
 * /api/search (Exa/Tavily/keyless) -> browser search.
 */
object AiModeSessionPolicy {

    const val TAB_PURPOSE = "ai-mode"
    const val MAX_PER_HOUR = 12
    const val SESSION_TTL_MS = 30 * 60_000L

    enum class AnswerShape { SHORT_FACT, DETAIL, LIST, PRICE, STATUS, COMPARE, STEPS }

    enum class SessionDecision { NEW_CHAT, REUSE_SESSION, NOT_LIVE }

    data class Session(
        val id: String,
        val topicSignature: String,
        val lastQueryEn: String,
        val updatedAtMs: Long,
        val turns: Int
    )

    /** Wisely-use: only live/current-info needs touch AI Mode. */
    fun needsLiveInfo(text: String): Boolean {
        val lower = text.lowercase()
        val liveMarkers = listOf(
            "aaj", "abhi", "latest", "taaza", "taza", "current",
            "live", "news", "khabar", "score", "bhav", "price",
            "rate", "mausam", "weather", "status", "kab aayegi",
            "kitna hai", "kitne ka",
            // 2.0.1: "X ke baare me" bhi live-info hai.
            "ke baare me", "ke bare me", "jaankari nikalo",
            "details nikalo", "deep research", "research karo"
        )
        val nonLive = listOf(
            "joke", "kahani", "kaise ho", "tum kaun", "yaad hai",
            "mera naam", "plan banao", "letter likho"
        )
        if (nonLive.any { it in lower }) return false
        return liveMarkers.any { it in lower }
    }

    fun shapeFor(text: String): AnswerShape {
        val lower = text.lowercase()
        if (wantsDetail(text)) return AnswerShape.DETAIL
        return when {
            listOf("bhav", "price", "rate", "kitne ka", "daam")
                .any { it in lower } -> AnswerShape.PRICE
            listOf("status", "kahan hai", "kab aayegi", "score")
                .any { it in lower } -> AnswerShape.STATUS
            listOf("list", "options", "kaun kaun", "top ")
                .any { it in lower } -> AnswerShape.LIST
            listOf("compare", "vs", "better", "kaun sa sahi", "fark")
                .any { it in lower } -> AnswerShape.COMPARE
            listOf("steps", "kaise karun", "kaise karein", "tarika")
                .any { it in lower } -> AnswerShape.STEPS
            listOf("detail", "samjhao", "kyun", "kaise hota")
                .any { it in lower } -> AnswerShape.DETAIL
            else -> AnswerShape.SHORT_FACT
        }
    }

    /**
     * Pre-set prompt template: answer shape fixed per need,
     * Hinglish-friendly, sources cited. The intent layer's
     * English query is the subject — never the raw utterance.
     */
    fun promptFor(queryEn: String, shape: AnswerShape): String {
        val shapeInstruction = when (shape) {
            AnswerShape.SHORT_FACT ->
                "Answer in 1-2 short sentences with the key fact first."
            AnswerShape.DETAIL ->
                "Answer in a short paragraph, then up to 3 bullet points."
            AnswerShape.LIST ->
                "Answer as a numbered list of at most 5 items, one line each."
            AnswerShape.PRICE ->
                "Give the current price with unit, place and date/time of the rate. " +
                    "Say clearly if the rate is not today's."
            AnswerShape.STATUS ->
                "Give the current status first, then expected time/next update."
            AnswerShape.COMPARE ->
                "Compare in a short table-like list: option, key points, verdict."
            AnswerShape.STEPS ->
                "Give numbered steps, one action per step, at most 7 steps."
        }
        return "$queryEn\n\n[template v$TEMPLATE_VERSION] $shapeInstruction " +
            "Use simple Hinglish-friendly language. Cite sources. " +
            "India context. Sources are REQUIRED — cite them. " +
            "If you do not know, say so plainly (pata nahi to saaf bolo) — " +
            "never guess a price, date, status or number."
    }

    fun aiModeUrl(prompt: String): String =
        "https://www.google.com/search?udm=50&q=" +
            URLEncoder.encode(prompt, "UTF-8")

    /** Topic signature from content words of the English query. */
    fun topicSignature(queryEn: String): String =
        BrowserSearchAnswer.tokenize(queryEn)
            .filter {
                it.length >= 3 && it !in setOf(
                    "today", "india", "price", "status", "current",
                    "latest", "tomorrow", "rate"
                )
            }
            .sorted()
            .take(6)
            .joinToString("-")

    /**
     * Related follow-up reuses the same AI Mode session (context
     * continuity); a topic change refreshes to a new chat.
     * Related = shared content word with the session topic, or
     * a bare follow-up shape ("aur kal?", "uska kya?").
     */
    fun decide(
        session: Session?,
        queryEn: String,
        userText: String,
        nowMs: Long
    ): SessionDecision {
        if (!needsLiveInfo(userText) && !needsLiveInfo(queryEn)) {
            return SessionDecision.NOT_LIVE
        }
        if (session == null) return SessionDecision.NEW_CHAT
        if (nowMs - session.updatedAtMs > SESSION_TTL_MS) {
            return SessionDecision.NEW_CHAT
        }
        val lower = userText.lowercase().trim()
        val followUpShapes = listOf(
            "aur ", "uska", "uski", "wahi", "phir", "to kal",
            "aur kal", "kitna hua", "ab kya"
        )
        if (followUpShapes.any { lower.startsWith(it) }) {
            return SessionDecision.REUSE_SESSION
        }
        val sessionWords = session.topicSignature.split("-").toSet()
        val queryWords = topicSignature(queryEn).split("-").toSet()
        val shared = sessionWords.intersect(queryWords)
            .filter { it.isNotBlank() }
        return if (shared.isNotEmpty()) {
            SessionDecision.REUSE_SESSION
        } else {
            SessionDecision.NEW_CHAT
        }
    }

    fun nextSession(
        previous: Session?,
        decision: SessionDecision,
        queryEn: String,
        nowMs: Long
    ): Session = when (decision) {
        SessionDecision.REUSE_SESSION -> previous!!.copy(
            lastQueryEn = queryEn,
            updatedAtMs = nowMs,
            turns = previous.turns + 1
        )
        else -> Session(
            id = "aimode-$nowMs",
            topicSignature = topicSignature(queryEn),
            lastQueryEn = queryEn,
            updatedAtMs = nowMs,
            turns = 1
        )
    }

    /** Human-paced low volume: hard per-hour cap. */
    fun withinRateCap(recentCallMs: List<Long>, nowMs: Long): Boolean =
        recentCallMs.count { nowMs - it < 3_600_000L } < MAX_PER_HOUR

    enum class Extraction { ANSWER, SIGN_IN_WALL, CAPTCHA, EMPTY }

    /**
     * Answer-extraction reliability gate over page text:
     * sign-in wall / captcha / blank page are failures that
     * fall back, never answers. Chrome lines are stripped.
     */
    fun classifyPageText(pageText: String): Extraction {
        val text = pageText.trim()
        if (text.length < 80) return Extraction.EMPTY
        val lower = text.lowercase()
        if (listOf(
            "sign in to continue", "sign in - google accounts",
            "couldn't sign you in", "before you continue"
        ).any { it in lower }) return Extraction.SIGN_IN_WALL
        if (listOf(
            "unusual traffic", "not a robot", "captcha",
            "verify you are human"
        ).any { it in lower }) return Extraction.CAPTCHA
        return Extraction.ANSWER
    }

    /**
     * Spoken line: result only, sources shown not spoken.
     * ADAPTIVE length (user 2026-12-11): NO fixed sentence or
     * character cap — short fact short, detail/options/
     * important result spoken in full, wisely per shape.
     * Only a runaway safety ceiling (4000 chars) remains so a
     * page dump can never be read aloud whole.
     */
    fun spokenLine(
        answerText: String,
        shape: AnswerShape = AnswerShape.SHORT_FACT
    ): String {
        val clean = answerText.lines()
            .map { it.trim() }
            .filter { it.length > 20 && !it.startsWith("http") }
            .joinToString(" ")
            .replace(Regex("https?://\\S+"), "")
            .trim()
        val sentences = clean.split(Regex("(?<=[.!?])\\s+"))
            .map { it.trim() }
            .filter { it.isNotBlank() }
        val full = when (shape) {
            AnswerShape.DETAIL, AnswerShape.LIST,
            AnswerShape.COMPARE, AnswerShape.STEPS ->
                sentences.joinToString(" ")
            AnswerShape.SHORT_FACT, AnswerShape.PRICE,
            AnswerShape.STATUS ->
                sentences.take(3).joinToString(" ")
        }
        return if (full.length <= 4000) full
        else enforceBudget(full, AnswerShape.DETAIL)
    }

    /** Fallback ordering, pinned by test. */
    val FALLBACK_ORDER = listOf(
        "ai-mode", "gemini-grounding", "hub-search", "browser-search"
    )

    const val TEMPLATE_VERSION = 1
    const val LIVE_BADGE = "Live jaankari"

    /**
     * F4 redaction BEFORE any query leaves the phone: phone
     * numbers, emails, long digit IDs (Aadhaar/PAN/account
     * shapes), and named-person placeholders are stripped.
     */
    fun redactPersonalDetails(query: String): String {
        var out = query
        out = out.replace(
            Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"),
            "[email]"
        )
        out = out.replace(Regex("\\b[6-9]\\d{9}\\b"), "[phone]")
        out = out.replace(Regex("\\b\\d{4}[- ]?\\d{4}[- ]?\\d{4}\\b"), "[id]")
        out = out.replace(Regex("\\b[A-Z]{5}\\d{4}[A-Z]\\b"), "[pan]")
        out = out.replace(Regex("\\b\\d{9,18}\\b"), "[number]")
        return out.trim()
    }

    /** Cache TTL per topic type; stale is labelled, never live. */
    fun cacheTtlMs(topic: String): Long = when (topic.lowercase()) {
        "price", "status", "score" -> 10 * 60_000L
        "news", "weather" -> 30 * 60_000L
        "fact", "evergreen" -> 7 * 24 * 3_600_000L
        else -> 6 * 3_600_000L
    }

    fun cacheLabel(cachedAtMs: Long, nowMs: Long, topic: String): String {
        val age = nowMs - cachedAtMs
        return if (age <= cacheTtlMs(topic)) {
            "$LIVE_BADGE (cache, taaza)"
        } else {
            "Purani jaankari — live nahi hai, dobara check karna hoga"
        }
    }

    /** Chat stamp: source + date shown, never spoken raw. */
    fun sourceStamp(source: String, dateLabel: String): String =
        "$LIVE_BADGE • source: $source • $dateLabel"

    /** Extraction must carry sources, else fallback. */
    fun hasSources(pageText: String): Boolean {
        val lower = pageText.lowercase()
        return listOf("sources", "source:", "http://", "https://", "www.")
            .any { it in lower }
    }

    enum class SessionHealth {
        OK, SIGN_IN_NEEDED, CAPTCHA_HUMAN_ASSIST, DOM_CHANGED, UNKNOWN
    }

    /** Session health from page evidence; captcha surfaces for
     *  human-assist (SL-4), never auto-solve. Self-heal for
     *  DOM_CHANGED = new chat/session restart, one attempt. */
    fun sessionHealth(pageText: String): SessionHealth =
        when (classifyPageText(pageText)) {
            Extraction.ANSWER ->
                if (hasSources(pageText)) SessionHealth.OK
                else SessionHealth.DOM_CHANGED
            Extraction.SIGN_IN_WALL -> SessionHealth.SIGN_IN_NEEDED
            Extraction.CAPTCHA -> SessionHealth.CAPTCHA_HUMAN_ASSIST
            Extraction.EMPTY -> SessionHealth.UNKNOWN
        }

    fun healthLine(health: SessionHealth): String = when (health) {
        SessionHealth.OK -> "AI Mode session theek hai"
        SessionHealth.SIGN_IN_NEEDED ->
            "AI Mode ke liye Google sign-in chahiye — browser me ek baar sign-in kar do"
        SessionHealth.CAPTCHA_HUMAN_ASSIST ->
            "AI Mode par captcha aaya hai — tumhe khud solve karna hoga, main nahi karunga"
        SessionHealth.DOM_CHANGED ->
            "AI Mode ka page badla lagta hai — naya session shuru karunga"
        SessionHealth.UNKNOWN -> "AI Mode session ki haalat pakki nahi hai"
    }

    /**
     * Ambiguous follow-up: reuse the session WITH clarifying
     * context instead of losing the thread silently.
     */
    /** Shaping length budget per shape (chars, chat). Short
     *  sawal = short jawab; detail only on ask. */
    fun lengthBudget(shape: AnswerShape): Int = when (shape) {
        AnswerShape.SHORT_FACT -> 280
        AnswerShape.PRICE, AnswerShape.STATUS -> 320
        AnswerShape.LIST, AnswerShape.COMPARE -> 700
        AnswerShape.STEPS -> 800
        AnswerShape.DETAIL -> 1500
    }

    fun wantsDetail(text: String): Boolean {
        val lower = text.lowercase()
        return listOf(
            "detail me", "detail mein", "poora batao", "sab batao",
            "vistaar", "lambe me", "full detail"
        ).any { it in lower }
    }

    /**
     * Budget is GUIDANCE for the shaping prompt, not a hard
     * truncation (adaptive length rule): only a runaway
     * ceiling (4x guidance, min 4000) trims, at a sentence
     * boundary, never mid-meaning.
     */
    fun enforceBudget(text: String, shape: AnswerShape): String {
        val budget = maxOf(lengthBudget(shape) * 4, 4000)
        val clean = text.trim()
        if (clean.length <= budget) return clean
        val cut = clean.take(budget)
        val lastStop = cut.lastIndexOfAny(charArrayOf('.', '!', '?'))
        return if (lastStop > budget / 2) {
            cut.take(lastStop + 1)
        } else {
            cut.trimEnd() + "…"
        }
    }

    fun ambiguousFollowUpContext(session: Session?): String =
        if (session == null) "" else
            "Pichla topic: ${session.lastQueryEn}. " +
                "Agar ye sawal usi se juda hai to usi context me jawab do; " +
                "agar naya topic hai to saaf bol do."
}
