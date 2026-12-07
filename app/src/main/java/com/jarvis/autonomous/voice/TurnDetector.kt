package com.jarvis.autonomous.voice

/**
 * S1 — Mic + turn detection (JarvisAgentApp 1.4.0).
 *
 * Turn end is decided HERE, by our own silence + completeness logic —
 * NEVER by the recognizer's onEndOfSpeech / onResults signal. The old
 * bug was exactly that: the system recognizer self-stops on a short
 * pause ("halt"), so Jarvis acted on a partial command. This class
 * only ever sees timestamps and text; it knows nothing about Android
 * recognizers, so it is unit-testable without a device.
 *
 * Thresholds (chosen per the S1 brief, all in milliseconds):
 * - SHORT_SILENCE_MS (1000): a pause shorter than this is just a
 *   breath / "halt" — always keep waiting, never end the turn.
 * - TURN_END_SILENCE_MS (1750, inside the 1.5–2s band): silence this
 *   long after the last partial AND a sentence that looks complete
 *   ends the turn.
 * - INCOMPLETE_EXTRA_WAIT_MS (5000): after an "incomplete" signal,
 *   the caller continues silently (1.4.18: no filler speak — the
 *   listening indicator only) and waits this long for continuation. If nothing more arrives, the buffered
 *   text is emitted as a Complete turn anyway — the mic loop must
 *   never hang forever on a fragment.
 *
 * Completeness is a heuristic, not a parser, and it is deliberately
 * conservative: a false "incomplete" costs one prompt; a false
 * "complete" costs acting on half a command. The 5s fallback bounds
 * the cost of either mistake.
 */
object TurnThresholds {
    const val SHORT_SILENCE_MS: Long = 1_000L
    const val TURN_END_SILENCE_MS: Long = 1_750L
    const val INCOMPLETE_EXTRA_WAIT_MS: Long = 5_000L
    const val TURN_CHECK_INTERVAL_MS: Long = 250L
    /** A-M5: a turn never runs longer than this, whatever its state. */
    const val MAX_TURN_DURATION_MS: Long = 60_000L
    /** A-M5: buffered transcript cap (head kept, tail dropped). */
    const val MAX_BUFFER_CHARS: Int = 2_000
    /** A-M5: long silence completes a turn even while an Incomplete
     * prompt is pending (replaces the old 15s wall-clock stall). */
    const val INCOMPLETE_LONG_SILENCE_MS: Long = 5_000L
    /** 1.27.0 (R2): a fed transcript equal to the just-completed
     * turn inside this window is the same utterance's late
     * onResults, not a new command — dropped, never dispatched. */
    const val COMPLETED_TURN_DEDUPE_WINDOW_MS: Long = 4_000L
}

/** Result of [TurnDetector.check]. Only one value per check call. */
sealed interface TurnOutcome {
    /** The turn is over; [text] is the full utterance to act on. */
    data class Complete(val text: String) : TurnOutcome

    /**
     * The utterance looks unfinished. The caller continues silently
     * (1.4.18: no filler speak) and calls [TurnDetector.markIncompletePromptSent].
     * This outcome is emitted at most once per turn.
     */
    data class Incomplete(val text: String, val reason: String) : TurnOutcome

    /** Keep listening; no decision yet. */
    data object Waiting : TurnOutcome
}

class TurnDetector {

    // ---- State: every field is declared above every function that
    // uses it (kotlin_prepush_checks: declaration order). ----
    private var buffer: String = ""
    private var lastPartialAtMs: Long = 0L
    private var turnActive: Boolean = false
    private var incompletePromptSent: Boolean = false
    private var continuationDeadlineMs: Long = 0L
    private var incompleteEmitted: Boolean = false
    private var incompleteEmittedAtMs: Long = 0L
    private var turnStartedAtMs: Long = 0L

    /** Current buffered transcript (trimmed), even mid-turn. */
    fun currentText(): String = buffer.trim()

    /** 1.28.0 (F0): wall-clock ms of the last partial/final fed
     * (the silence clock) — the manager's TURN_DISPATCHED
     * latency marker measures dispatch against this stamp. */
    fun lastPartialAtMs(): Long = lastPartialAtMs

    /**
     * A new partial result arrived. System partials are cumulative
     * WITHIN one recognizer session, so a same-session partial
     * REPLACES the buffer; a new-session partial (the recognizer
     * restarted after a pause) is a continuation and is APPENDED
     * unless it already starts with the buffer. [isNewSession]
     * tells the two cases apart — see AlwaysOnMicManager.
     */
    fun onPartial(text: String, nowMs: Long, isNewSession: Boolean) {
        val incoming = text.trim()
        if (incoming.isEmpty()) return
        if (!turnActive) {
            turnStartedAtMs = nowMs
        }
        buffer = if (!turnActive || buffer.isBlank()) {
            incoming
        } else if (isNewSession && !incoming.startsWith(buffer)) {
            "$buffer $incoming"
        } else {
            incoming
        }
        // A-M5 buffer cap: keep the head of the utterance, drop the
        // tail past the cap — never grow unbounded on a long ramble.
        if (buffer.length > TurnThresholds.MAX_BUFFER_CHARS) {
            buffer = buffer.take(TurnThresholds.MAX_BUFFER_CHARS)
        }
        lastPartialAtMs = nowMs
        turnActive = true
    }

    /** Speech started (recognizer onBeginningOfSpeech). */
    fun onSpeechStarted(nowMs: Long) {
        if (!turnActive) {
            lastPartialAtMs = nowMs
            turnStartedAtMs = nowMs
        }
        turnActive = true
    }

    /**
     * A final result arrived. This does NOT end the turn — the
     * recognizer ending is not our turn signal. It only refreshes
     * the buffer and the silence clock; [check] still decides.
     */
    fun onFinal(text: String, nowMs: Long, isNewSession: Boolean) {
        onPartial(text, nowMs, isNewSession)
    }

    /**
     * Decide the turn state at [nowMs]. Callers poll this about
     * every [TurnThresholds.TURN_CHECK_INTERVAL_MS] while listening.
     */
    fun check(nowMs: Long): TurnOutcome {
        if (!turnActive || buffer.isBlank()) return TurnOutcome.Waiting
        val text = buffer.trim()
        val silenceMs = nowMs - lastPartialAtMs
        if (silenceMs < TurnThresholds.SHORT_SILENCE_MS) {
            return TurnOutcome.Waiting
        }
        // Mic-stop phrases complete the turn even when they look
        // like fragments ("mic off" has no verb): the user is not
        // mid-phrase, they are switching the mic off.
        if (isMicStopCommand(text)) {
            return TurnOutcome.Complete(text)
        }
        // A-M5 max turn duration: complete the buffered text
        // whatever the turn state — a turn never stalls forever.
        if (turnStartedAtMs > 0L &&
            nowMs - turnStartedAtMs >= TurnThresholds.MAX_TURN_DURATION_MS
        ) {
            return TurnOutcome.Complete(text)
        }
        // A-M5: if Incomplete was emitted but the caller never
        // called markIncompletePromptSent, complete on LONG
        // SILENCE (not a 15s wall-clock stall) — the user has
        // stopped talking, so the buffered text is the turn.
        if (incompleteEmitted && !incompletePromptSent) {
            if (silenceMs >= TurnThresholds.INCOMPLETE_LONG_SILENCE_MS) {
                return TurnOutcome.Complete(text)
            }
            return TurnOutcome.Waiting
        }
        if (incompletePromptSent) {
            // A-M5: long silence completes even while the
            // Incomplete prompt is pending and the text still
            // looks like a fragment — the user is not continuing.
            if (silenceMs >= TurnThresholds.INCOMPLETE_LONG_SILENCE_MS) {
                return TurnOutcome.Complete(text)
            }
            // After the "aur bolo" prompt: if the continuation now
            // looks complete and has had its own TURN_END silence,
            // end immediately — do not make the user wait out the
            // whole 5s window. The deadline is only the hard stop
            // when nothing (or only more fragments) arrives.
            if (incompleteReason(text) == null && silenceMs >= TurnThresholds.TURN_END_SILENCE_MS) {
                return TurnOutcome.Complete(text)
            }
            if (nowMs >= continuationDeadlineMs) {
                return TurnOutcome.Complete(text)
            }
            return TurnOutcome.Waiting
        }
        if (silenceMs < TurnThresholds.TURN_END_SILENCE_MS) {
            return TurnOutcome.Waiting
        }
        val reason = incompleteReason(text)
        if (reason != null) {
            incompleteEmitted = true
            incompleteEmittedAtMs = nowMs
            return TurnOutcome.Incomplete(text, reason)
        }
        return TurnOutcome.Complete(text)
    }

    /**
     * Call this when an Incomplete turn continues silently
     * (1.4.18: no filler speak — the caller continues silently).
     * Starts the ~5s continuation window;
     * [check] returns Complete (never a second Incomplete) once
     * the window expires, so a silent user still gets an answer.
     */
    fun markIncompletePromptSent(nowMs: Long) {
        incompletePromptSent = true
        continuationDeadlineMs = nowMs + TurnThresholds.INCOMPLETE_EXTRA_WAIT_MS
    }

    /** Clears all turn state for the next utterance. */
    fun reset() {
        buffer = ""
        lastPartialAtMs = 0L
        turnActive = false
        incompletePromptSent = false
        continuationDeadlineMs = 0L
        incompleteEmitted = false
        incompleteEmittedAtMs = 0L
        turnStartedAtMs = 0L
    }

    /**
     * Why [text] looks incomplete, or null if it looks complete.
     * Rules, in order:
     * 0. 1.4.13 (F-L1): ends with '?' — a QUESTION, not a
     *    fragment. The old code stripped '?' before checking,
     *    so "aur price?" (no verb, no question word) paid the
     *    ~9 s "aur bolo" + 5 s-window penalty for asking a
     *    question. A trailing '?' now completes the turn
     *    outright, including follow-up shapes ("aur X?").
     * 1. Ends with a conjunction / preposition / subordinating word
     *    (Hinglish + English) — the sentence is mid-phrase.
     * 2. Two or more words, no verb token, and no question word —
     *    a fragment ("youtube par gaana") rather than a command or
     *    a question. Single words are NOT flagged here: "haan",
     *    "ruk", "bas" and greetings are complete replies (see
     *    COMPLETE_SINGLE_WORDS). Known question words ("kya",
     *    "kitne"...) also complete the turn without a verb.
     */
    fun incompleteReason(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.endsWith("?")) return null
        val tokens = trimmed.lowercase()
            .replace("?", " ")
            .replace("।", " ")
            .split(" ", ",", ";", ":")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        if (tokens.size == 1 && tokens[0] in COMPLETE_SINGLE_WORDS) return null
        val last = tokens.last()
        if (last in TRAILING_TOKENS) {
            return "ends with '$last' (mid-phrase)"
        }
        if (tokens.size >= 2 &&
            tokens.none { it in VERB_TOKENS } &&
            tokens.none { it in QUESTION_TOKENS }
        ) {
            return "no verb/object (fragment)"
        }
        return null
    }

    companion object {
        /**
         * The ONLY phrases that switch the mic loop itself off.
         * Checked against the final transcript BEFORE it is emitted
         * as a turn, so "mic band karo" never reaches the engine.
         * Note the deliberate difference from the engine's task-stop
         * words ("ruk", "bas", "stop"): those stop a TASK, not the
         * mic. During TTS, "ruk"/"bas" is a barge-in (see
         * BargeInDetector), not a mic stop.
         */
        val MIC_STOP_PHRASES: List<String> = listOf(
            "mic band karo",
            "mic band",
            "mic off",
            "microphone band karo",
            "mic stop karo"
        )

        /**
         * A-M4: mic-stop phrases, normalised — punctuation stripped,
         * filler words dropped, trailing "kar do" / "karo" allowed,
         * so "mic band kar do please", "please mic band karo" and
         * "mic band, yaar" all stop the mic. A phrase only counts
         * when the whole (normalised) utterance is the phrase plus
         * at most trailing action words — never a substring of a
         * longer command.
         */
        fun isMicStopCommand(text: String): Boolean {
            val tokens = normalizeTokens(text)
            if (tokens.isEmpty()) return false
            val joined = tokens.joinToString(" ")
            if (joined in MIC_STOP_PHRASES) return true
            for (phrase in MIC_STOP_PHRASES) {
                if (joined.startsWith("$phrase ")) {
                    val rest = tokens.drop(phrase.split(" ").size)
                    if (rest.all { it in ALLOWED_STOP_TRAILING }) return true
                }
            }
            return false
        }

        /**
         * 1.27.0 (R2) — true when [text] is the same turn as
         * [lastCompletedText] and [nowMs] is within [windowMs]
         * of [lastCompletedMs]. Compared on normalised tokens
         * (case / punctuation / Devanagari-keyword forms
         * collapse, fillers dropped), so a re-transcription of
         * the same words still matches. A blank last-completed
         * text never matches; a repeat after the window is a
         * genuine new turn (the user really said it twice).
         *
         * 1.28.0 (F6): exact token-list equality is GONE — the
         * completed turn's text comes from partials while the
         * late onResults final is a fresh transcription, so any
         * single-token difference (dropped / substituted /
         * inserted word) defeated the gate and dispatched a
         * second turn. The test is now the one-token-slack
         * subsequence test shared with [BargeInDetector.isEchoTranscript]:
         * either side's tokens (minus at most one, when it has
         * >= 3 tokens) must appear in order inside the other
         * side — a dropped word matches one way, an inserted
         * word the other, a substituted word either way. Short
         * commands stay strict: with 1-2 tokens there is no
         * slack, only exact subsequence containment, so a
         * single shared word can never make two short commands
         * the same turn.
         */
        fun isRepeatOfCompletedTurn(
            text: String,
            lastCompletedText: String?,
            lastCompletedMs: Long,
            nowMs: Long,
            windowMs: Long = TurnThresholds.COMPLETED_TURN_DEDUPE_WINDOW_MS
        ): Boolean {
            if (lastCompletedText.isNullOrBlank() || text.isBlank()) return false
            if (nowMs < lastCompletedMs) return false
            if (nowMs - lastCompletedMs > windowMs) return false
            // 1.28.0 (F6): one-token slack, both directions —
            // the late final may be shorter (dropped word),
            // longer (inserted word), or same-length with one
            // word swapped (substituted word) vs the completed
            // turn's partial-built text.
            return BargeInDetector.isEchoTranscript(text, lastCompletedText) ||
                BargeInDetector.isEchoTranscript(lastCompletedText, text)
        }

        /**
         * 1.4.19: wake-trigger matcher, MOVED here verbatim from
         * VoiceManager.matchWakeTrigger (ZERO behavior change —
         * same triggers, same object-marker veto, same
         * normalizeTokens) so the loop-ON path in
         * AlwaysOnMicManager can share the ONE matcher with the
         * loop-OFF wake session in VoiceManager (which now
         * delegates here). Returns (trigger, remainder) when
         * [text] is addressed to Jarvis, else null. Valid
         * forms, longest trigger first: "hey jarvis" /
         * "ok jarvis" / "sun jarvis" / "jarvis", either bare
         * or at the START followed by a command. A trigger in
         * the middle never matches, and a postposition right
         * after the trigger ("jarvis KO mat bulao" — Jarvis as
         * grammatical object, not addressee) never matches
         * either. "ok jarvis" / "sun jarvis" are KEPT: removing
         * them would be an unauthorized removal.
         */
        fun matchWakeTrigger(text: String): Pair<String, String>? {
            val tokens = normalizeTokens(text)
            if (tokens.isEmpty()) return null
            val joined = tokens.joinToString(" ")
            val triggers = listOf("hey jarvis", "ok jarvis", "sun jarvis", "jarvis")
            for (trigger in triggers) {
                if (joined == trigger) return trigger to ""
                if (joined.startsWith("$trigger ")) {
                    val remainderTokens = tokens.drop(trigger.split(" ").size)
                    // Talking ABOUT Jarvis, not TO Jarvis.
                    if (remainderTokens.firstOrNull() in WAKE_OBJECT_MARKERS) return null
                    return trigger to remainderTokens.joinToString(" ")
                }
            }
            return null
        }

        /** Postpositions marking Jarvis as object, not addressee. */
        private val WAKE_OBJECT_MARKERS: Set<String> = setOf(
            "ko", "ka", "ki", "ke", "se", "mein", "me", "par", "tak"
        )

        /** Lowercase, punctuation -> space, fillers dropped.
         *  1.4.3: Devanagari tokens are transliterated to Latin
         *  BEFORE keyword matching (see DEVANAGARI_KEYWORDS) — a
         *  Deepgram transcript in Devanagari script ("रुक",
         *  "दिखाओ") must hit the same keyword lists as the Latin
         *  form, or mic-stop / barge-in / wake / completeness
         *  checks silently break. Display text is never changed
         *  here; only the matching tokens are mapped. */
        fun normalizeTokens(text: String): List<String> {
            return text.lowercase()
                .replace(Regex("[.,!?;:'\"()\\[\\]।]+"), " ")
                .split(" ")
                .map { it.trim() }
                .map { DEVANAGARI_KEYWORDS[it] ?: it }
                .filter { it.isNotEmpty() && it !in STOP_FILLERS }
        }

        /**
         * Word-level Devanagari -> Latin map for COMMAND and STOP
         * keywords only (not a general transliterator). Unknown
         * Devanagari words pass through unchanged. Used by
         * [normalizeTokens] and by the engine's fast-path matcher
         * so a Devanagari transcript matches Latin keyword lists.
         */
        fun transliterateDevanagariKeywords(text: String): String {
            if (text.isEmpty()) return text
            return text.split(" ").joinToString(" ") { raw ->
                val token = raw.trim().trim('.', ',', '!', '?', ';', ':', '।')
                if (token.isEmpty()) raw else (DEVANAGARI_KEYWORDS[token] ?: raw)
            }
        }

        /** Devanagari / Latin / mixed, for Diagnostics verification. */
        fun scriptOf(text: String): String {
            var dev = false
            var lat = false
            for (ch in text) {
                if (ch in '\u0900'..'\u097F') dev = true
                if (ch in 'a'..'z' || ch in 'A'..'Z') lat = true
            }
            return when {
                dev && lat -> "mixed"
                dev -> "devanagari"
                else -> "latin"
            }
        }

        /**
         * WAVE-2 (ADD 1e): INVERTED Devanagari map for the
         * system-TTS fallback's bounded Roman→Devanagari step
         * (Latin token → Devanagari token). Single tokens ONLY:
         * multi-word Latin values (e.g. "ruk ja") are skipped,
         * filler entries mapped to "" are skipped, and on a
         * Latin collision (two Devanagari keys → one Latin
         * value, e.g. नहीं/नही → nahi) the FIRST Devanagari
         * form wins. Detection behaviour is untouched — this
         * only exposes the existing map read-only.
         */
        fun latinToDevanagariKeywords(): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for ((devanagari, latin) in DEVANAGARI_KEYWORDS) {
                if (latin.isBlank() || latin.contains(" ")) continue
                if (devanagari.isBlank() || devanagari.contains(" ")) continue
                out.putIfAbsent(latin, devanagari)
            }
            return out
        }

        private val DEVANAGARI_KEYWORDS: Map<String, String> = mapOf(
            // Stop / barge-in keywords
            "रुक" to "ruk", "रुको" to "ruko", "रुकजा" to "ruk ja",
            "जा" to "ja", "जाओ" to "jao", "बस" to "bas",
            "चुप" to "chup", "रोको" to "roko", "रोक" to "rok",
            "बंद" to "band", "स्टॉप" to "stop", "स्टार्ट" to "start",
            // Mic
            "माइक" to "mic", "माइक्रोफोन" to "microphone",
            // Commands / verbs
            "दिखाओ" to "dikhao", "दिखा" to "dikh",
            "भेजो" to "bhejo", "भेज" to "bhej", "भेजदो" to "bhejdo",
            "मत" to "mat", "नहीं" to "nahi", "नही" to "nahi",
            "करो" to "karo", "कर" to "kar", "करना" to "karna",
            "चलाओ" to "chalao", "चला" to "chala", "चालू" to "chalu",
            "बजाओ" to "bajao", "बज" to "baj", "सुनाओ" to "sunao",
            "खोलो" to "kholo", "खोल" to "khol",
            "बताओ" to "batao", "बता" to "bata",
            "लगाओ" to "lagao", "लगा" to "laga",
            "देखो" to "dekho", "देख" to "dekh",
            "लिखो" to "likho", "बनाओ" to "banao",
            "ढूंढो" to "dhoondho", "खेलो" to "khelo",
            "उठाओ" to "uthao", "गाओ" to "gao", "आओ" to "aao",
            "जलाओ" to "jalao", "बुझाओ" to "bujhao",
            "सर्च" to "search", "प्ले" to "play",
            // Nouns / apps / media
            "गाना" to "gaana", "गाने" to "gaane",
            "यूट्यूब" to "youtube", "व्हाट्सऐप" to "whatsapp",
            "मेसेज" to "message", "कॉल" to "call", "फोन" to "phone",
            "टॉर्च" to "torch", "फ्लैशलाइट" to "flashlight",
            "अगला" to "agla", "अगली" to "agli",
            "समय" to "samay", "तारीख" to "date", "बजे" to "baje",
            "मौसम" to "mausam",
            // Questions / replies
            "क्या" to "kya", "कितने" to "kitne", "कितना" to "kitna",
            "कब" to "kab", "कहाँ" to "kahan", "कहां" to "kahan",
            "कौन" to "kaun", "क्यों" to "kyun", "कैसे" to "kaise",
            "कौनसा" to "konsa", "कौनसी" to "kaunsi",
            "हाँ" to "haan", "हां" to "haan",
            "ठीक" to "theek", "अच्छा" to "acha",
            "शुक्रिया" to "shukriya", "धन्यवाद" to "shukriya",
            "हेलो" to "hello", "हाय" to "hi",
            // Conjunctions / postpositions (TRAILING_TOKENS)
            "और" to "aur", "लेकिन" to "lekin", "पर" to "par",
            "से" to "se", "का" to "ka", "की" to "ki",
            "के" to "ke", "को" to "ko", "तक" to "tak",
            "जब" to "jab", "अगर" to "agar", "फिर" to "phir",
            "इसलिए" to "isliye", "या" to "ya",
            "तो" to "to", "तोह" to "toh", "में" to "mein",
            "मे" to "me", "आज" to "aaj",
            // Fillers (dropped by normalizeTokens)
            "कृपया" to "", "यार" to "", "भाई" to "",
            "ज़रा" to "", "थोड़ा" to ""
        )

        private val STOP_FILLERS: Set<String> = setOf(
            "please", "pls", "yaar", "bhai", "zara", "kripya", "thoda"
        )

        private val ALLOWED_STOP_TRAILING: Set<String> = setOf(
            "kar", "do", "karo", "karna"
        )

        private val TRAILING_TOKENS: Set<String> = setOf(
            // Hindi conjunctions / postpositions / subordinators
            "aur", "lekin", "par", "pe", "me", "mein", "se", "ka",
            "ki", "ke", "ko", "tak", "jab", "agar", "phir", "fir",
            "isliye", "ya", "toh", "to",
            // English conjunctions / prepositions
            "and", "or", "but", "with", "for", "of", "to", "on",
            "in", "at", "then", "when", "if"
        )

        private val VERB_TOKENS: Set<String> = setOf(
            // Hindi verbs (imperative / common forms)
            "karo", "kar", "karna", "chalao", "chala", "bajao",
            "sunao", "dikhao", "dikh", "bhejo", "bhej", "kholo",
            "khol", "batao", "bata", "lagao", "laga", "band",
            "roko", "ruk", "dekho", "dekh", "likho", "banao",
            "dhoondho", "khelo", "uthao", "bhejdo", "chalu",
            // 1.4.7 (A3): imperative / request predicates that the
            // old list missed, so complete commands like "volume
            // badhao" were misjudged as fragments and paid the
            // ~9s "aur bolo" + 5s-window penalty before acting.
            "badhao", "ghatao", "badao", "kam", "zyada", "chahiye",
            // English verbs
            "play", "send", "open", "call", "set", "turn",
            "show", "tell", "start", "stop", "search", "find",
            "do", "make", "write", "create", "give", "bring",
            // 1.4.7 (A3): same false-fragment fix for English
            // ("volume up", "brightness increase" are complete).
            "increase", "decrease", "raise", "lower", "up", "down"
        )

        private val QUESTION_TOKENS: Set<String> = setOf(
            "kya", "kitne", "kitna", "kab", "kahan", "kaha",
            "kaun", "kis", "kyun", "kaise", "konsa", "kaunsi",
            "time", "date", "mausam", "weather", "what",
            "when", "where", "who", "how", "which"
        )

        private val COMPLETE_SINGLE_WORDS: Set<String> = setOf(
            "haan", "yes", "nahi", "no", "ruk", "ruko", "bas",
            "stop", "hello", "hi", "ok", "okay", "theek",
            "acha", "accha", "done", "thanks", "shukriya"
        )
    }
}

/**
 * Barge-in during TTS playback (S1 echo amendment).
 *
 * While Jarvis is speaking, the mic still hears — including Jarvis's
 * own voice through the speaker. A barge-in is therefore NOT "any
 * speech during TTS". It is a loud, user-initiated stop keyword at
 * the START of the transcript, with an echo guard:
 * - the transcript must START with a stop keyword ("ruk", "ruko",
 *   "bas", "chup", "stop", "ruk ja") — an interrupting user starts
 *   with the stop word; Jarvis's own speech rarely does;
 * - if the text Jarvis is currently speaking itself contains that
 *   keyword (e.g. Jarvis saying "ruk gaya"), the transcript must
 *   start with the keyword while the spoken text does NOT — otherwise
 *   Jarvis would interrupt himself on his own echo;
 * - the keyword must also be louder than the listening baseline by
 *   [LOUD_MARGIN_DB] on KNOWN RMS values; unknown RMS never passes
 *   (B-C3) — the manager freezes RMS while speaking, so playback
 *   can never inflate the compared level. This is a best-effort
 *   heuristic, not a guarantee:
 *   a quiet user on a loud speaker can still be missed, and a loud
 *   echo that starts with "ruk" can still false-trigger. The
 *   remainder after the keyword is kept, so "ruk, youtube band karo"
 *   still yields the follow-up command.
 */
object BargeInDetector {

    const val LOUD_MARGIN_DB: Float = 3.0f

    private val LEADING_KEYWORDS: Set<String> = setOf(
        "ruk", "ruko", "bas", "chup", "stop"
    )

    /**
     * A-M3 + B-C3: a barge-in is ONLY a FINAL transcript (the
     * caller must never pass partials here) that starts with a
     * stop keyword, passes the echo guard against the FULL spoken
     * text, and passes a KNOWN loud gate. Unknown RMS never
     * passes: the old "keyword alone decides when RMS is
     * unknown" path let Jarvis's own playback barge-in on itself.
     * The manager freezes RMS while speaking (see
     * AlwaysOnMicManager.onRmsChanged), so a playback-dominated
     * RMS can never satisfy this gate — only the pre-TTS user
     * level is ever compared. Delegates to [isBargeInCore], the
     * same core [isPartialBargeIn] uses for the 1.28.0 (F18)
     * partial fast path.
     */
    fun isBargeIn(
        transcript: String,
        isSpeaking: Boolean,
        spokenText: String,
        rmsDb: Float?,
        rmsBaselineDb: Float?
    ): Boolean {
        return isBargeInCore(transcript, isSpeaking, spokenText, rmsDb, rmsBaselineDb)
    }

    /**
     * 1.28.0 (F18): PARTIAL-keyword barge-in fast path — same
     * leading-keyword + echo-guard + loud-gate as [isBargeIn],
     * but for a PARTIAL transcript during speak. The finals path
     * only fires after the recognizer's own end-of-speech, so
     * "ruk ja" mid-reply waited out the whole utterance; a
     * partial that already leads with a stop keyword cuts speech
     * immediately. The caller fires once (speakStopping) and
     * never seeds a remainder from a partial — partials are
     * revised as speech continues, so the follow-up command
     * forms from the finals that arrive after the speak stops.
     * The finals path stays the confirmed trigger.
     */
    fun isPartialBargeIn(
        transcript: String,
        isSpeaking: Boolean,
        spokenText: String,
        rmsDb: Float?,
        rmsBaselineDb: Float?
    ): Boolean {
        return isBargeInCore(transcript, isSpeaking, spokenText, rmsDb, rmsBaselineDb)
    }

    /**
     * Shared barge-in core for [isBargeIn] (finals) and
     * [isPartialBargeIn] (partials): leading stop keyword,
     * echo guard against the FULL spoken text, KNOWN loud gate.
     */
    private fun isBargeInCore(
        transcript: String,
        isSpeaking: Boolean,
        spokenText: String,
        rmsDb: Float?,
        rmsBaselineDb: Float?
    ): Boolean {
        if (!isSpeaking) return false
        val tokens = TurnDetector.normalizeTokens(transcript)
        if (tokens.isEmpty()) return false
        val first = tokens[0]
        val keywordLen = when {
            first in LEADING_KEYWORDS -> 1
            first == "ruk" && tokens.size > 1 && tokens[1] == "ja" -> 2
            else -> return false
        }
        val keyword = tokens.take(keywordLen).joinToString(" ")
        val remainderTokens = tokens.drop(keywordLen)
        // Echo guard against the FULL spoken text (not just its
        // start): if Jarvis's own words contain this transcript,
        // it is echo, not the user. A bare keyword is also echo
        // when Jarvis's text contains that keyword anywhere as a
        // token ("ruk gaya" echo must not barge-in). A keyword +
        // follow-up command is only echo when the whole
        // transcript sits inside Jarvis's spoken text.
        // 1.4.13 (F-E2): this guard is the SHARED echo test
        // ([isEchoTranscript]) — the quarantine flush and the
        // live-transcript echo gate use the same test, so a
        // mistranscribed echo cannot pass one gate and fail the
        // other.
        val spokenTokens = TurnDetector.normalizeTokens(spokenText)
        if (isEchoTranscript(transcript, spokenText)) return false
        if (remainderTokens.isEmpty() && keyword in spokenTokens) return false
        // Loud gate: KNOWN values only, never skipped on unknown.
        if (rmsDb == null || rmsBaselineDb == null) return false
        if (rmsDb < rmsBaselineDb + LOUD_MARGIN_DB) return false
        return true
    }

    /**
     * 1.4.13 (F-E2) — the ONE shared echo test, used by the
     * barge-in guard above, by the quarantine flush, and by the
     * live-transcript echo gate (AlwaysOnMicManager). True when
     * the transcript's normalised tokens are contained as a
     * string in the spoken text OR appear inside the spoken
     * tokens IN ORDER but not necessarily adjacent (the 1.4.3
     * fuzzy echo check: a mistranscribed echo — "bus karo" for
     * spoken "bas karo" — still sits inside Jarvis's words in
     * order where contains() cannot see it). Normalisation is
     * [TurnDetector.normalizeTokens]: lowercase, punctuation
     * stripped, Devanagari keywords mapped, fillers dropped.
     * Content-gated only — never a timer, never a grace window.
     *
     * 1.27.0 (R3): one-token slack — STT drops, swaps or
     * inserts a single word of Jarvis's own line ("ho raha
     * main yahin hoon" for spoken "ho raha hai, main yahin
     * hoon"). With >= 3 tokens, removing any ONE transcript
     * token must leave a subsequence of the spoken tokens;
     * that single-token slack covers a dropped, substituted
     * or inserted word (removing the odd token out leaves the
     * rest in order either way). Short transcripts stay
     * strict: with 1-2 tokens a one-token slack would match
     * any single shared word ("ho gaya" would echo-match "ho
     * raha hai") and swallow genuine short commands.
     */
    fun isEchoTranscript(transcript: String, spokenText: String): Boolean {
        val tokens = TurnDetector.normalizeTokens(transcript)
        val spokenTokens = TurnDetector.normalizeTokens(spokenText)
        if (tokens.isEmpty() || spokenTokens.isEmpty()) return false
        val spokenJoined = spokenTokens.joinToString(" ")
        val transcriptJoined = tokens.joinToString(" ")
        if (spokenJoined.contains(transcriptJoined)) return true
        if (isTokenSubsequence(tokens, spokenTokens)) return true
        if (tokens.size >= 3) {
            for (i in tokens.indices) {
                val reduced = tokens.toMutableList().apply { removeAt(i) }
                if (isTokenSubsequence(reduced, spokenTokens)) return true
            }
        }
        // 1.34.1 (E1): TWO-token slack for >= 4-token transcripts
        // — STT routinely mishears two words of Jarvis's own line
        // ("hi/seen" for "hii/scene"). Bounded pair removal, same
        // subsequence test — O(n²). Three or more mismatches still
        // fail, so genuine speech stays safe.
        if (tokens.size >= 4) {
            for (i in tokens.indices) {
                for (j in i + 1 until tokens.size) {
                    val reduced = tokens.toMutableList().apply { removeAt(j); removeAt(i) }
                    if (isTokenSubsequence(reduced, spokenTokens)) return true
                }
            }
        }
        // 1.34.1 (E1): SHORT transcripts (1-2 tokens) get the
        // drop-one retry ONLY when the dropped token is a near-miss
        // of a spoken token (same first letter or edit distance 1)
        // — "bus karo" → "bas karo" and "thik hai" → "Theek hai"
        // drop, while a genuine "ho gaya" never echo-matches
        // "ho raha hai".
        if (tokens.size <= 2) {
            for (i in tokens.indices) {
                val dropped = tokens[i]
                val reduced = tokens.toMutableList().apply { removeAt(i) }
                if (reduced.isNotEmpty() && isTokenSubsequence(reduced, spokenTokens) &&
                    spokenTokens.any { isNearMissToken(dropped, it) }
                ) return true
            }
        }
        return false
    }

    /**
     * 1.34.1 (E1): two tokens are a near-miss when they share a
     * first letter or differ by one edit (insert/delete/substitute).
     * Only used by the echo gate's short-transcript slack.
     */
    private fun isNearMissToken(a: String, b: String): Boolean {
        if (a.isEmpty() || b.isEmpty()) return false
        if (a[0] == b[0]) return true
        return editDistance(a, b) <= 1
    }

    /** Classic Levenshtein distance — tokens are short. */
    private fun editDistance(a: String, b: String): Int {
        val m = a.length
        val n = b.length
        if (m == 0) return n
        if (n == 0) return m
        var prev = IntArray(n + 1) { it }
        var curr = IntArray(n + 1)
        for (i in 1..m) {
            curr[0] = i
            for (j in 1..n) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                curr[j] = minOf(prev[j] + 1, curr[j - 1] + 1, prev[j - 1] + cost)
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[n]
    }

    /** True when [needle] appears inside [haystack] in order
     *  (not necessarily adjacent) — the 1.4.3 fuzzy echo check. */
    private fun isTokenSubsequence(
        needle: List<String>,
        haystack: List<String>
    ): Boolean {
        if (needle.isEmpty()) return false
        var j = 0
        for (token in haystack) {
            if (token == needle[j]) {
                j++
                if (j == needle.size) return true
            }
        }
        return false
    }

    /** Text after the leading stop keyword(s), or "" if none. */
    fun remainderAfterKeyword(transcript: String): String {
        val tokens = TurnDetector.normalizeTokens(transcript)
        if (tokens.isEmpty()) return ""
        val first = tokens[0]
        if (first in LEADING_KEYWORDS) {
            return tokens.drop(1).joinToString(" ").trim()
        }
        if (first == "ruk" && tokens.size > 1 && tokens[1] == "ja") {
            return tokens.drop(2).joinToString(" ").trim()
        }
        return tokens.joinToString(" ").trim()
    }
}

/**
 * 1.34.1 (E2) — pure hold/release decision for suspect TTS-tail
 * finals (S1). The two-strike retire rule used to gate only the
 * STACK: the first non-echo final within the tail window still
 * fed a turn unconditionally, and the TTS tail became a turn.
 * The rule now gates the FEED: a first tail final is HELD, not
 * fed. A lone held final followed by silence is the TTS tail
 * and drops; it feeds only when more non-echo speech follows.
 * The manager owns the timing (speak-end stamp, tail window);
 * this class owns only the hold state, so the rule is
 * unit-testable without the recognizer.
 */
internal class TailFinalHold {
    private var held: Pair<String, Long>? = null

    /** Hold [text] as a suspect tail final, stamped at [ms]. */
    fun hold(text: String, ms: Long) {
        held = text to ms
    }

    /** The held (text, hold-time) pair, if any — released when
     *  more non-echo speech follows. Clears the hold. */
    fun release(): Pair<String, Long>? {
        val text = held
        held = null
        return text
    }

    /** Drop the held text without feeding it. */
    fun clear() {
        held = null
    }

    fun hasHeld(): Boolean = held != null
}

/**
 * 1.34.1 (E2): true when this non-echo final is the FIRST tail
 * final of the current speak — i.e. it must be HELD, not fed.
 * Same condition the retire rule already used for the first
 * strike (final, no segment boundary pending, zero consecutive
 * non-echo finals, inside the tail window after speak end).
 */
internal fun isFirstTailFinal(
    isFinal: Boolean,
    boundaryPending: Boolean,
    consecutiveNonEchoFinals: Int,
    msSinceSpeakEnd: Long,
    tailWindowMs: Long
): Boolean = isFinal && !boundaryPending && consecutiveNonEchoFinals == 0 &&
    msSinceSpeakEnd <= tailWindowMs
