package com.jarvis.autonomous.agent

/**
 * Talker router: classifies ONE user turn before any LLM call, any
 * network, or any phone action.
 *
 * DESIGN: ~/workspace/omnijarvis-implementation/expansion/talker-executor/DESIGN.md §1–§2, §7
 * Release 1.8.0-PRO (vc 44). Pure Kotlin — ZERO Android imports — so
 * this file unit-tests on a plain JVM.
 *
 * Deterministic by design: a classifier that needs the cloud to decide
 * whether to call the cloud has already lost the latency budget. An
 * ambiguous turn classifies TALK and falls through to today's cloud
 * loop, which is the safe direction (a chat reply instead of a wrong
 * action — never the reverse).
 *
 * Ordering matters: CANCEL first (a stop must win over everything),
 * then STATUS_QUERY (only meaningful while work runs), then EXECUTE,
 * else TALK. Single-step deterministic routines (YouTube / WhatsApp /
 * torch / volume / media / time-date) are NOT routed here — the engine
 * runs them on the Talker fast path before classification, because
 * they complete in <1 s and need no background worker (DESIGN.md §1.1).
 */
object TalkerDispatcher {

    enum class TalkerDecision {
        /** Pure chat — Talker answers via the cloud loop. */
        TALK,
        /** Multi-step work via the agent-mode plan executor. */
        EXECUTE_PLAN,
        /** Multi-step work via the autonomous loop. */
        EXECUTE_LOOP,
        /** "Ho gaya?" — instant templated answer from bus state. */
        STATUS_QUERY,
        /** Stop / cancel the running Executor command. */
        CANCEL_TASK
    }

    /** Exact-match stop turns (same list the engine's stop branch uses). */
    private val CANCEL_EXACT = setOf(
        "stop", "ruk ja", "ruko", "cancel", "jarvis stop", "bas kar"
    )

    /** A turn that cancels even as a prefix ("ruk ja, bas" / "cancel karo"). */
    private val CANCEL_PREFIXES = listOf(
        "ruk ja", "ruko", "bas kar", "cancel kar", "stop kar", "kaam rok"
    )

    /** Status questions — only a STATUS_QUERY while a command is pending. */
    private val STATUS_PATTERNS = listOf(
        "ho gaya", "ho gaya?", "hogaya", "ho gayi", "kitna hua", "kitna bacha",
        "status kya", "kya status", "kab hoga", "kab tak hoga",
        "progress", "kahan tak pahuncha", "kahan tak pahunche",
        "kaam ho gaya", "ban gaya", "ban gayi", "complete hua", "done hua"
    )

    /** Agent-mode triggers — the SAME frozen trigger as
     * JarvisAgentEngine.isAgentModeCommand (GitHub / Supabase / Vercel /
     * deploy / "agent mode"). Kept in sync by test, not by import: the
     * engine's trigger is private, so both lists must match. */
    private val AGENT_MODE_KEYWORDS = listOf(
        "github", "supabase", "vercel", "deploy", "agent mode"
    )

    /** Strong work verbs: a turn containing one is work, not chat.
     * Deliberately verb-first (not noun-first): "website banao" is work,
     * "website kya hai" is chat. */
    private val WORK_VERBS = listOf(
        "banao", "banado", "bana do", "bhej", "bhejo", "bhej do",
        "kholo", "khol do", "chalao", "chala do", "karo", "kar do",
        // 1.36.12 (A1): "kro" is the user's spelling of "karo" —
        // the PDF turns ("flow99 p setup kro login kr k", "tum kr
        // sahi apne browser se kro", "flow99 setup kro pura") all
        // carry "kro", none carries "karo", so they classified TALK
        // and the streamer refused them. "kr do" / "krde" / "karde"
        // are the same verb's other spellings.
        "kro", "kr do", "krde", "karde",
        "dhoondho", "dhoondh", "search karo", "likho", "likh do",
        "save karo", "set karo", "lagao", "laga do", "band karo",
        "call karo", "message karo", "book karo", "order karo",
        // 1.36.18 (Unrestricted C2): English call phrasings —
        // "call rahul", "call my friend", "phone karo" — the
        // user speaks English for calls ("call my friend" was
        // the 2026-12-09 refusal). "call lagao"/"phone lagao"
        // are the Hinglish lagao forms; "dial karo" is the
        // same intent.
        "call lagao", "call kar do", "call kar", "phone karo",
        "phone lagao", "dial karo",
        "download karo", "upload karo", "share karo", "edit karo",
        "delete karo", "hatao", "hata do", "change karo", "badlo",
        "play karo", "pause karo", "bajao", "sunao", "dikhao",
        "reminder", "alarm lagao"
    )

    /** Question words that mark a turn as chat even next to a work verb
     * ("youtube kaise chalate hain" is a question, not a command). */
    private val QUESTION_MARKERS = listOf(
        "kaise", "kya hai", "kya hota", "kyun", "kyon", "kab hota",
        "kaun sa", "kaunsi", "matlab", "samjhao", "explain"
    )

    /**
     * Classify one trimmed user turn.
     *
     * @param text the user's turn, trimmed (original casing kept by caller).
     * @param hasActiveCommand true when the bus holds a pending Executor
     *   command — only then can a status turn be answered from state.
     * @param matchText optional pre-transliterated lowercase form of
     *   [text] (Devanagari → Latin keywords, as the engine's stop
     *   check does) — keyword matching runs against this when given,
     *   so "गीथब" still routes to EXECUTE_PLAN. Null = match on [text].
     */
    fun classify(text: String, hasActiveCommand: Boolean, matchText: String? = null): TalkerDecision {
        val lower = (matchText ?: text.lowercase()).trim()
        if (lower.isEmpty()) return TalkerDecision.TALK

        // 1. CANCEL wins over everything — including a status question
        // that happens to contain "ruk" or a work turn that starts "stop".
        if (lower in CANCEL_EXACT) return TalkerDecision.CANCEL_TASK
        if (CANCEL_PREFIXES.any { lower.startsWith(it) }) return TalkerDecision.CANCEL_TASK

        // 2. STATUS_QUERY — only while work runs. Without an active
        // command "ho gaya?" is a chat turn ("kya ho gaya?" → TALK).
        if (hasActiveCommand && STATUS_PATTERNS.any { lower.contains(it) }) {
            return TalkerDecision.STATUS_QUERY
        }

        // 3. EXECUTE_PLAN — agent-mode trigger (frozen list, §3 above).
        if (AGENT_MODE_KEYWORDS.any { lower.contains(it) }) {
            return TalkerDecision.EXECUTE_PLAN
        }

        // 4. EXECUTE_LOOP — a strong work verb, unless the turn is
        // shaped as a question. F11 (1.28.0): "kaise + work verb"
        // ("website kaise banao" / "youtube kaise chalao") is a
        // command, not a question — the work verb wins over
        // "kaise" alone. Pure questions ("kaise … hai/hota hai",
        // "kyun", "matlab", "samjhao") stay TALK: they carry no
        // work verb ("youtube kaise chalate hain" has none —
        // "chalate" is not in WORK_VERBS).
        if (lower.contains("kaise") && WORK_VERBS.any { lower.contains(it) }) {
            return TalkerDecision.EXECUTE_LOOP
        }
        if (QUESTION_MARKERS.any { lower.contains(it) }) return TalkerDecision.TALK
        // 1.36.18 (Unrestricted C2): a "call <name>" / "phone
        // <name>" turn is work even without "karo/lagao" —
        // "call rahul", "call my friend". Placed AFTER the
        // question-marker check so "call kaise karte hain" stays
        // TALK, and before the WORK_VERBS check (which needs the
        // verb). The engine resolves "my friend"/"mere dost" to
        // the stored friend contact (prefs.friendContact).
        if (lower.startsWith("call ") || lower.startsWith("phone ")) {
            return TalkerDecision.EXECUTE_LOOP
        }
        if (WORK_VERBS.any { lower.contains(it) }) return TalkerDecision.EXECUTE_LOOP

        // 5. Everything else is talk.
        return TalkerDecision.TALK
    }

    /** True when the turn is a status question about running work. */
    fun isStatusQuestion(text: String): Boolean {
        val lower = text.lowercase().trim()
        return STATUS_PATTERNS.any { lower.contains(it) }
    }

    /**
     * 1.36.18 (Unrestricted C2): extract the contact from a
     * call turn ("<name> ko call karo/lagao", "call <name>",
     * "call karo <name>", "phone karo <name>", "dial <name>").
     * Returns the contact (name, number, or a generic word like
     * "my friend"), "" when the turn is a call with NO one named
     * ("call karo" — the engine asks "kisko?"), or null when the
     * turn is not a call turn at all. Pure — unit-tested in
     * TalkerDispatcherTest.
     */
    fun extractCallContact(text: String): String? {
        val lower = text.lowercase().trim()
        // 1.36.18 (C2): a question about calling ("call kaise
        // karte hain") names no contact — the classifier routes
        // questions to TALK, but the extractor itself must not
        // misread one as a contact through the catch-all
        // ^call pattern below. Same markers as classify().
        if (QUESTION_MARKERS.any { lower.contains(it) } || lower.contains("?")) return null
        val patterns = listOf(
            Regex("(.+?)\\s+ko\\s+call\\s+(?:karo|lagao)\\s*$"),
            Regex("(.+?)\\s+ko\\s+phone\\s+(?:karo|lagao)\\s*$"),
            Regex("^call\\s+karo\\s+(.+?)\\s*$"),
            Regex("^call\\s+lagao\\s+(.+?)\\s*$"),
            Regex("^phone\\s+(?:karo|lagao)\\s+(.+?)\\s*$"),
            Regex("^dial\\s+(.+?)\\s*$"),
            Regex("^call\\s+(.+?)\\s*$")
        )
        for (pattern in patterns) {
            val match = pattern.find(lower) ?: continue
            val contact = match.groupValues[1].trim()
            // "call karo" alone names nobody — a bare verb is not
            // a contact; the engine asks "kisko call karun?".
            if (contact in setOf("karo", "lagao", "kar", "kar do", "kro")) return ""
            return contact
        }
        if (lower == "call" || lower == "phone") return ""
        return null
    }

    // ---- 1.9.0 (v2) explain-once / forget / list turns ----
    // Pure phrase helpers so the engine call site stays one line and
    // the phrases are unit-tested (DESIGN §5.8). Detection runs in
    // the engine BEFORE Talker classification, after macros — a
    // meta-turn about memory is not work, and must never dispatch.

    /** Trigger phrases that teach a standing instruction. The turn
     *  must also carry instruction text AFTER the trigger; a bare
     *  "yaad rakhna" is not an instruction (see [extractInstruction]). */
    private val EXPLAIN_TRIGGERS = listOf(
        "yaad rakhna", "yaad rakh", "note kar lo", "aage se", "hamesha"
    )

    /** True when the turn looks like an explain-once teaching turn. */
    fun isExplainOnceTurn(text: String): Boolean =
        extractInstruction(text) != null

    /**
     * The instruction text after the trigger phrase, or null when
     * there is none (bare trigger) or it is over-long (> 280 chars —
     * the Talker offers the document path instead of truncating).
     * Transliterated matching is the caller's job: pass the same
     * lowercased transliterated form the stop check uses.
     */
    fun extractInstruction(text: String): String? {
        val rest = triggerRemainder(text) ?: return null
        if (rest.isEmpty()) return null
        if (rest.length > 280) return null
        // "hamesha" alone is not a trigger ("hamesha aisa hota
        // hai" is chat) — DESIGN §5.8 wants "hamesha … karna"
        // shape. The V8 case ("hamesha pehle … poochhna") is
        // covered by the poochh- verb as well.
        if (triggerOf(text) == "hamesha") {
            val restLower = rest.lowercase()
            if (!restLower.contains("karna") && !restLower.contains("poochh") &&
                !restLower.contains("poochna")
            ) {
                return null
            }
        }
        return rest
    }

    /** True when a trigger phrase is present but nothing follows it
     *  ("yaad rakhna" alone) — the Talker asks what to remember. */
    fun isBareExplainOnceTurn(text: String): Boolean {
        val rest = triggerRemainder(text) ?: return false
        return rest.isEmpty()
    }

    /** True when a trigger phrase is present but the instruction is
     *  over-long (> 280 chars) — the Talker offers the document path. */
    fun isLongExplainOnceTurn(text: String): Boolean {
        val rest = triggerRemainder(text) ?: return false
        return rest.length > 280
    }

    /** Which trigger phrase matched first (longest-first order), or null. */
    private fun triggerOf(text: String): String? {
        val lower = text.lowercase().trim()
        for (trigger in EXPLAIN_TRIGGERS) {
            if (lower.contains(trigger)) return trigger
        }
        return null
    }

    /** Raw text after the first matching trigger phrase (trimmed of
     *  leading punctuation), or null when no trigger is present. */
    private fun triggerRemainder(text: String): String? {
        val lower = text.lowercase().trim()
        for (trigger in EXPLAIN_TRIGGERS) {
            val idx = lower.indexOf(trigger)
            if (idx < 0) continue
            return text.substring(idx + trigger.length)
                .trim()
                .trimStart(',', ':', '—', '-')
                .trim()
        }
        return null
    }

    /** "kya yaad rakha hai?" / "kya kya yaad hai?" — list remembered items. */
    fun isListMemoryTurn(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.contains("kya yaad rakha") || lower.contains("kya kya yaad hai") ||
            lower.contains("kya yaad hai")
    }

    /** "bhool jao …" / "ye mat yaad rakhna" — delete a stored instruction or pattern. */
    fun isForgetTurn(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.contains("bhool jao") || lower.contains("bhool ja") ||
            lower.contains("mat yaad rakhna")
    }

    /** True when the forget turn targets a learned PATTERN, not an instruction. */
    fun isForgetPatternTurn(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.contains("tareeka") || lower.contains("seekha hua")
    }

    /** "ye tareeka mat use karo" — disable the applied pattern for this command. */
    fun isDisablePatternTurn(text: String): Boolean {
        val lower = text.lowercase().trim()
        return (lower.contains("tareeka") && lower.contains("mat use karo")) ||
            lower.contains("dobara mat use karna")
    }

    /** True when the disable is permanent ("dobara mat use karna"). */
    fun isPermanentDisableTurn(text: String): Boolean =
        text.lowercase().contains("dobara mat use karna")

    /** "seekha hua phir se use karo" — re-enable a disabled pattern. */
    fun isReenablePatternTurn(text: String): Boolean {
        val lower = text.lowercase().trim()
        return lower.contains("phir se use karo")
    }

    // ---- 1.28.5 (W4): "purana plan wapas lao" ----
    // Pure phrase helper so the engine call site stays one line
    // and the phrases are unit-tested (same shape as the memory
    // meta-turns above). Detection runs in the engine BEFORE
    // Talker classification, after macros — a restore turn is
    // not work, and must never dispatch as a new plan.
    private val RESTORE_BAK_PLAN_PHRASES = listOf(
        "purana plan wapas lao", "purana plan wapas chahiye",
        "puraana plan wapas lao", "puraana plan wapas chahiye",
        "old plan wapas lao", "backup plan wapas lao",
        "pichla plan wapas lao", "pehla wala plan wapas lao"
    )

    /** True when the turn asks for the backed-up unfinished plan
     *  ("purana plan wapas lao"). Question-shaped turns ("purana
     *  plan wapas kya hota hai") are chat, not a restore. */
    fun isRestoreBakPlanTurn(text: String): Boolean {
        val lower = text.lowercase().trim()
        if (lower.isEmpty()) return false
        if (QUESTION_MARKERS.any { lower.contains(it) }) return false
        return RESTORE_BAK_PLAN_PHRASES.any { lower.contains(it) }
    }

    // ---- 1.30.0 (A1): "mere kaam" ----
    // The user's view of everything Jarvis owes him: running /
    // queued / parked plans, scheduled jobs, escalations. A
    // meta-turn, not work — handled in the engine before
    // classification. NO question-marker guard here: "mere kaam
    // kya hain" contains "kya hai" but IS the view request, so
    // the marker rule would misroute it to chat.
    private val MY_WORK_PHRASES = listOf(
        "mere kaam", "mere kaam dikhao", "kaam ki list",
        "mere scheduled kaam", "mere reminders", "mere alarms",
        "my work", "mere pending kaam", "mere tasks"
    )

    /** True when the turn asks for the "mere kaam" view. */
    fun isMyWorkTurn(text: String): Boolean {
        val lower = text.lowercase().trim()
        if (lower.isEmpty()) return false
        return MY_WORK_PHRASES.any { lower.contains(it) }
    }

    // ---- 1.36.12 (A1): bare affirmations ----
    // A turn that is ONLY an affirmation verb ("kro" = do it) names
    // no new command — it is an answer ("go ahead") to whatever is
    // pending (a parked question, a browser approval). The caller
    // uses this to keep such a turn TALK when a question is parked:
    // the "kro" verb would otherwise classify EXECUTE_LOOP and the
    // parked-question block would drop the park as "a new command".
    // (1.33.0 already treats "kro"/"karo"/"kar do" as approvals in
    // isAffirmativeReply; this is the classifier-side twin.)
    private val BARE_AFFIRMATIONS = setOf(
        "kro", "karo", "kar do", "kr do", "krde", "karde",
        "kar lo", "kr lo", "karo na", "kro na", "kar do na",
        "haan", "ha", "yes", "ok", "okay", "theek hai", "thik hai",
        "haan kro", "haan karo", "yes kro", "haan kar do"
    )

    /** True when the turn is just an affirmation verb/word, no object. */
    fun isBareAffirmation(text: String): Boolean {
        val lower = text.lowercase().trim().trimEnd('.', '!', '?', ',').trim()
        return lower in BARE_AFFIRMATIONS
    }
}
