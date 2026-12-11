package com.jarvis.autonomous.agent

/**
 * Talker reply wording + latency budget.
 *
 * DESIGN: ~/workspace/omnijarvis-implementation/expansion/talker-executor/DESIGN.md §2, §5, §6
 * Release 1.8.0-PRO (vc 44). Pure Kotlin — ZERO Android imports — so
 * this file unit-tests on a plain JVM.
 *
 * Every function here is a pure function of its inputs: no LLM, no
 * network, no disk, no clock reads except through the parameters the
 * caller passes. That is the whole latency guarantee — an ack or a
 * status answer cannot be slow, because there is nothing in it that
 * CAN be slow.
 *
 * Wording rules (from the existing engine voice): Hinglish, short,
 * one claim per spoken line. Completion ("ho gaya") is spoken ONLY for
 * a DONE result — never for an ack, never for a timeout, never for a
 * failure. Details go to chat, never to speech.
 */
object TalkerReplyPolicy {

    /** Ack must reach speak-start within this budget (templated, no I/O). */
    const val TALKER_ACK_TARGET_MS = 300L

    /** Status answers use the same budget as acks (bus state only). */
    const val TALKER_STATUS_TARGET_MS = 300L

    // 1.20.0: TALKER_REPLY_TARGET_MS + TALKER_LOCAL_REPLY_TIMEOUT_MS
    // (the on-device Gemma first-reply budget + hard bound) are
    // deleted with the model — a TALK turn goes straight to the
    // cloud loop now, with no local attempt to bound.

    /**
     * Instant ack for a dispatched EXECUTE command. Templated —
     * and, since 1.27.0 (R1), NEVER repeats the goal: hearing
     * your own words back from Jarvis is the repeat bug (the
     * user hears the command twice — once from their own mouth,
     * once from Jarvis). Short lines only; the goal stays
     * visible in the chat "You" line, never in the spoken ack.
     * 1.36.18 (Unrestricted S-A): the lines MUST pass
     * [isThinkingOrProcessLine] — the old lines ("Ho raha hai,
     * main yahin hoon.", "Plan bana raha hoon.", "Kar raha
     * hoon.") were all swallowed by the speak() choke point, so
     * the user heard silence for ~22 s. These lines say the
     * work is underway ("ho raha hai" — a state of the world,
     * not Jarvis acting) and promise nothing about completion.
     */
    fun ackFor(command: ExecutorCommand): String {
        return when (command.workKind) {
            ExecutorWorkKind.PLAN -> "Plan ban raha hai."
            ExecutorWorkKind.LOOP -> "Ho raha hai bhai."
            ExecutorWorkKind.ROUTINE -> "Kaam ho raha hai."
        }
    }

    /**
     * Instant status answer while a command runs. Reads only bus state
     * passed in by the caller — no LLM, no Executor query.
     *
     * 1.27.0 (R1): the SPOKEN line never names the goal (same echo
     * class as the ack) — [statusChatLine] is the chat variant
     * that names it. The engine speaks this and posts that.
     *
     * @param command the running command (null when nothing runs).
     * @param currentActivity the Executor's current activity line
     *   (may be blank — the answer degrades to elapsed time only,
     *   never invents an activity).
     * @param elapsedMs time since the command was issued.
     */
    fun statusLine(
        command: ExecutorCommand?,
        currentActivity: String?,
        elapsedMs: Long
    ): String {
        if (command == null) return "Abhi koi kaam chal nahi raha — kuch karwana ho to bolo."
        val minutes = elapsedMs / 60_000L
        val elapsed = when {
            minutes <= 0 -> "abhi-abhi shuru hua hai"
            minutes == 1L -> "1 minute se chal raha hai"
            else -> "$minutes minute se chal raha hai"
        }
        val activity = currentActivity?.trim()?.take(100).orEmpty()
        return if (activity.isBlank()) {
            "Abhi ban raha hai, $elapsed."
        } else {
            "Abhi chal raha hai, $elapsed. $activity"
        }
    }

    /**
     * 1.27.0 (R1): the CHAT variant of [statusLine] — same answer,
     * but the goal IS named (chat is where the goal lives; speech
     * never repeats it). The engine posts this to chat and speaks
     * [statusLine].
     */
    fun statusChatLine(
        command: ExecutorCommand?,
        currentActivity: String?,
        elapsedMs: Long
    ): String {
        if (command == null) return "Abhi koi kaam chal nahi raha — kuch karwana ho to bolo."
        val minutes = elapsedMs / 60_000L
        val elapsed = when {
            minutes <= 0 -> "abhi-abhi shuru hua hai"
            minutes == 1L -> "1 minute se chal raha hai"
            else -> "$minutes minute se chal raha hai"
        }
        val activity = currentActivity?.trim()?.take(100).orEmpty()
        val goal = command.goal.trim().take(80).ifBlank { "kaam" }
        return if (activity.isBlank()) {
            "Abhi ban raha hai — $goal, $elapsed."
        } else {
            "Abhi chal raha hai — $goal, $elapsed. $activity"
        }
    }

    /**
     * 1.9.0 (v2): status answer from the freshest structured
     * progress (DESIGN §3.5). Stale progress (older than
     * [TalkerProgressPolicy.PROGRESS_STALE_MS]) is never quoted as
     * current: the answer degrades to elapsed-only plus the stalled
     * line when the job looks stalled. ETA is spoken only when
     * `etaSeconds > 0` — loops never carry one.
     *
     * 1.27.0 (R1): the SPOKEN line never names the goal —
     * [statusChatLine] (the overload below) is the chat variant
     * that names it.
     */
    fun statusLine(
        command: ExecutorCommand?,
        progress: ExecutorProgress?,
        elapsedMs: Long,
        stalled: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (command == null) return "Abhi koi kaam chal nahi raha — kuch karwana ho to bolo."
        val minutes = elapsedMs / 60_000L
        val elapsed = when {
            minutes <= 0 -> "abhi-abhi shuru hua hai"
            minutes == 1L -> "1 minute se chal raha hai"
            else -> "$minutes minute se chal raha hai"
        }
        val stalledSuffix = if (stalled) " ${TalkerProgressPolicy.stalledLine()}" else ""
        if (progress == null || TalkerProgressPolicy.isStale(progress, nowMs)) {
            return "Abhi ban raha hai, $elapsed.$stalledSuffix"
        }
        // R1 (no-step): plain-words status only — the label is the
        // current activity, never a "Step N/M" count.
        val label = progress.stepLabel.trim().take(80)
        val eta = TalkerProgressPolicy.etaClause(progress.etaSeconds)
        return "Abhi chal raha hai, $elapsed. Abhi $label chal raha hai.$eta$stalledSuffix"
    }

    /**
     * 1.27.0 (R1): the CHAT variant of the progress [statusLine] —
     * same answer, but the goal IS named. The engine posts this
     * to chat and speaks [statusLine].
     */
    fun statusChatLine(
        command: ExecutorCommand?,
        progress: ExecutorProgress?,
        elapsedMs: Long,
        stalled: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): String {
        if (command == null) return "Abhi koi kaam chal nahi raha — kuch karwana ho to bolo."
        val minutes = elapsedMs / 60_000L
        val elapsed = when {
            minutes <= 0 -> "abhi-abhi shuru hua hai"
            minutes == 1L -> "1 minute se chal raha hai"
            else -> "$minutes minute se chal raha hai"
        }
        val goal = command.goal.trim().take(80).ifBlank { "kaam" }
        val stalledSuffix = if (stalled) " ${TalkerProgressPolicy.stalledLine()}" else ""
        if (progress == null || TalkerProgressPolicy.isStale(progress, nowMs)) {
            return "Abhi ban raha hai — $goal, $elapsed.$stalledSuffix"
        }
        // R1 (no-step): plain-words status only — the label is the
        // current activity, never a "Step N/M" count.
        val label = progress.stepLabel.trim().take(80)
        val eta = TalkerProgressPolicy.etaClause(progress.etaSeconds)
        return "Abhi chal raha hai — $goal, $elapsed. Abhi $label chal raha hai.$eta$stalledSuffix"
    }

    /**
     * 1.9.0 (v2): one progress line, spoken and chat share the same
     * text (the chat rendering adds only the `⏳` marker — see
     * [progressChatLine]). R1 (no-step): the line names the current
     * activity in plain words ("X chal raha hai / ho gaya") and, for
     * plans, the next activity — never a count, never the word
     * "step". Loops never invent a next activity (DESIGN §3.3).
     * `phase` START = "shuru hua", DONE = "ho gaya" for that
     * activity (an activity "ho gaya" is fine — only a terminal
     * DONE may claim the whole task is done).
     */
    fun progressLine(progress: ExecutorProgress, nextLabel: String?): String {
        val label = progress.stepLabel.trim().take(80)
        // Samajhdar P4: skills are silent — the 1.36.14 F1
        // "Skill: <name> — " prefix is gone. progress.skillName
        // stays on the wire for compatibility but is no longer
        // populated by the engine/executor and never rendered.
        val verb = when (progress.phase) {
            "DONE" -> "ho gaya"
            "START" -> "shuru hua"
            else -> "chal raha hai"
        }
        val next = if (progress.stepTotal > 0 && !nextLabel.isNullOrBlank()) {
            " — aage: ${nextLabel.trim().take(80)}"
        } else if (progress.stepTotal > 0 && progress.stepIndex >= progress.stepTotal) {
            // Last plan unit: no next activity to name.
            " — bas, khatm hone wala hai"
        } else {
            ""
        }
        return "$label $verb$next"
    }

    /** Chat rendering of a progress line: same text, `⏳` marker only. */
    fun progressChatLine(progress: ExecutorProgress, nextLabel: String?): String =
        "⏳ ${progressLine(progress, nextLabel)}"

    /**
     * The Talker's spoken + chat line for a delivered [ExecutorResult].
     * One claim per line; DONE is the only status that may say "ho gaya".
     *
     * 1.28.0 (F5/F22): the SPOKEN line never carries a
     * CANCELLED/non-DONE summary verbatim — a model/system summary
     * spoken aloud is the echo class (long, technical, or wrong
     * words in Jarvis's voice). The summary lives in chat via
     * [resultChatLine].
     *
     * 1.32.0 (SPK-2): DONE keeps the same rule — the SPOKEN DONE
     * line is the fixed "Ho gaya bhai!" template. A DONE summary
     * may carry a preview URL, a file list, or model wording;
     * none of that is ever spoken. The summary lives in chat via
     * [resultChatLine] only.
     */
    fun resultLine(result: ExecutorResult): String {
        val prefix = if (result.isLate) "Der se hi sahi — " else ""
        return when (result.status) {
            ExecutorResultStatus.DONE ->
                prefix + "Ho gaya bhai!"
            ExecutorResultStatus.FAILED ->
                prefix + "Bhai, kaam poora nahi ho paya — dobara bolo to phir se koshish karunga."
            ExecutorResultStatus.BLOCKED ->
                prefix + "Kaam ruk gaya — tumhare jawab ka intezaar hai. Batao to aage badhaun."
            ExecutorResultStatus.DECLINED ->
                "Theek hai, rok diya."
            ExecutorResultStatus.TIMEOUT ->
                "Time zyada lag raha hai — kaam chalu hai, main peeche se karwa raha hoon. Ho jayega to bata dunga."
            ExecutorResultStatus.CANCELLED ->
                // A non-blank summary means the Talker cancelled
                // this command to supersede it with new work — but
                // speech is always the fixed line now; the summary
                // (which names the new work) lives in chat.
                "Theek hai bhai, ruk gaya."
        }
    }

    /**
     * 1.28.0 (F5/F22): the CHAT variant of [resultLine] — same
     * answer, but the summary IS carried (chat is where details
     * live; speech never repeats it). The engine posts this to
     * chat and speaks [resultLine].
     */
    fun resultChatLine(result: ExecutorResult): String {
        val summary = result.summary.trim()
            .take(TalkerExecutorProtocol.MAX_SUMMARY_CHARS)
        val prefix = if (result.isLate) "Der se hi sahi — " else ""
        return when (result.status) {
            ExecutorResultStatus.DONE ->
                prefix + if (summary.isBlank()) "Ho gaya bhai!" else "Ho gaya bhai! $summary"
            ExecutorResultStatus.FAILED ->
                prefix + "Bhai, kaam poora nahi ho paya — " +
                    if (summary.isBlank()) "dobara bolo to phir se koshish karunga."
                    else "$summary Dobara bolo to phir se koshish karunga."
            ExecutorResultStatus.BLOCKED ->
                prefix + "Kaam ruk gaya — " +
                    if (summary.isBlank()) "tumhare jawab ka intezaar hai. Batao to aage badhaun."
                    else "$summary Batao to aage badhaun."
            ExecutorResultStatus.DECLINED ->
                "Theek hai, rok diya."
            ExecutorResultStatus.TIMEOUT ->
                "Time zyada lag raha hai — kaam chalu hai, main peeche se karwa raha hoon. Ho jayega to bata dunga."
            ExecutorResultStatus.CANCELLED ->
                if (summary.isBlank()) "Theek hai bhai, ruk gaya." else summary
        }
    }

    /**
     * Line spoken when a NEW command supersedes a running one.
     *
     * 1.28.0 (F5/F22): fixed line, NEVER names the new goal —
     * hearing your own words back is the repeat bug (R1, same
     * echo class as the ack). The goal stays visible in the
     * chat "You" line, never in the spoken line.
     */
    fun supersededLine(): String {
        return "Pehla kaam rok diya, naya kaam shuru kar raha hoon."
    }

    /**
     * 1.28.0 (F15/F3): instant spoken ack for a TALK turn,
     * fired before the cloud loop / streaming chat starts so
     * the user never waits in silence. Fixed line, never
     * names the goal (same echo class as the EXECUTE ack).
     * 1.36.18 (Unrestricted S-A): the old line ("Haan bhai,
     * soch raha hoon.") was swallowed by the speak() choke
     * point ([isThinkingOrProcessLine]) — the user heard
     * silence. "ho raha hai" passes the filter ("ho" is not a
     * process verb, "hai" is a state of the world), so the ack
     * is actually spoken now.
     */
    fun talkAckLine(): String = "Haan bhai, ho raha hai."

    /**
     * 1.28.0 (F15/F10): instant templated reply for trivial
     * turns — greetings / thanks / yes / no — with NO LLM
     * call and NO loop. Exact-match only on the transliterated
     * lowercased turn, so nothing shaped like work or a
     * question ever matches. Returns null when the turn is
     * not trivial. The caller must NOT call this while a
     * question is parked (askUser) — a "haan" there is the
     * answer, not a greeting.
     */
    fun trivialReplyFor(turn: String): String? {
        return when (turn.trim()) {
            "haan" -> "Haan bhai, sun raha hoon. Batao, kya karna hai?"
            "theek hai" -> "Theek hai bhai."
            "shukriya" -> "Koi baat nahi bhai, khushi hui."
            "good morning" -> "Good morning bhai! Aaj kya karna hai?"
            "kya haal hai" -> "Sab badhiya bhai! Tum batao, kya haal hai?"
            // 1.33.2 (J2): greetings are trivial too — a "hii"
            // must answer in <1 s locally, never pay a cloud
            // round-trip (the recording's "hii" turn held the
            // single task slot for 60 s, so the next turn got
            // the busy line).
            "hii" -> "Hii bhai! Batao, kya karna hai?"
            "hi" -> "Hii bhai! Batao, kya karna hai?"
            "hello" -> "Hello bhai! Batao, kya karna hai?"
            "hey" -> "Hey bhai! Batao, kya karna hai?"
            "namaste" -> "Namaste bhai! Batao, kya karna hai?"
            else -> null
        }
    }

    /**
     * Line spoken when a chat turn cannot go to the cloud loop because
     * an Executor command is running. The Talker never cancels running
     * work for chat. 1.27.0 (R1): the spoken line never names the
     * running goal — same echo class as the ack (the user would
     * hear their own words back); the goal lives in
     * [busyChatLine], which the engine posts to chat. No
     * parameter: the spoken line is a fixed short sentence.
     */
    fun busyLine(): String {
        return "Abhi ek kaam chal raha hai — uske baad tumhari baat ka jawab dunga."
    }

    /** Chat variant of [busyLine]: names the running goal. */
    fun busyChatLine(runningGoal: String): String {
        val goal = runningGoal.trim().take(80).ifBlank { "ek kaam" }
        return "Abhi $goal chal raha hai — uske baad tumhari baat ka jawab dunga."
    }

    /** Line spoken when a command is invalid and cannot be dispatched. */
    fun invalidCommandLine(errors: List<String>): String =
        "Ye kaam aise nahi bhej sakta — ${errors.firstOrNull() ?: "galat command"}. Dobara bolo."

    // ============================================================
    // 1.32.0 (SPK-1..SPK-5): deterministic speak turns, spoken-output
    // filter, tone-echo repair, address-name grounding.
    // Pure — unit-tested in SpeakToneNameTest. The engine fires
    // [parseDeterministicSpeakTurn] before the planner/loop, so a
    // "10 sec baad bolna" never reaches the model as a stop/turn-off
    // request (SPK-1) and a "X bolo" never depends on model
    // wording (SPK-4).
    // ============================================================

    /**
     * A turn the engine can handle deterministically, without the
     * LLM. [DelayedSpeak] and [SpeakExactly] carry user-given
     * lines — the engine speaks them VERBATIM via speakVerbatim
     * (no filter, no sanitize: the user said it, Jarvis says it).
     */
    sealed class DeterministicSpeakAction {
        /** Speak [speakLine] after [delayMs] of silence. */
        data class DelayedSpeak(val delayMs: Long, val speakLine: String) : DeterministicSpeakAction()

        /** Speak [line] verbatim, at once. */
        data class SpeakExactly(val line: String) : DeterministicSpeakAction()

        /** Re-speak the last spoken line. */
        object RepeatLastSpoken : DeterministicSpeakAction()

        /** Store [name] as the user's address name. */
        data class SetAddressName(val name: String) : DeterministicSpeakAction()
    }

    /** Default line when a delayed speak names no line. */
    const val DEFAULT_DELAYED_SPEAK_LINE = "Haan bhai, bolo — main yahin hoon."

    /** Fixed warm ack used when a tone-echo repair empties a reply. */
    const val TONE_ECHO_FALLBACK = "Haan bhai, sun raha hoon — bolo, kya karna hai?"

    /** Max delay a deterministic delayed speak honours (2 min). */
    const val MAX_DELAYED_SPEAK_MS = 120_000L

    /** Min delay (a 0 ms wait is a no-op, never a delayed speak). */
    const val MIN_DELAYED_SPEAK_MS = 100L

    /** Devanagari digits → ASCII (same length, so regex ranges stay valid). */
    private val DEVANAGARI_DIGITS = mapOf(
        '०' to '0', '१' to '1', '२' to '2', '३' to '3', '४' to '4',
        '५' to '5', '६' to '6', '७' to '7', '८' to '8', '९' to '9'
    )

    private fun digitsNormalized(turn: String): String {
        val sb = StringBuilder(turn.length)
        for (ch in turn) sb.append(DEVANAGARI_DIGITS[ch] ?: ch)
        return sb.toString()
    }

    private fun delayUnitMs(unit: String): Long? = when (unit.lowercase()) {
        "sec", "second", "seconds", "सेकंड", "सेकेंड" -> 1_000L
        "min", "minute", "minutes", "मिनट" -> 60_000L
        "ghanta", "ghante", "hour", "hours", "घंटा", "घंटे" -> 3_600_000L
        else -> null
    }

    private val DELAY_PHRASE = Regex(
        """(\d+)\s*(secs?|seconds?|mins?|minutes?|hours?|ghanta|ghante|सेकंड|सेकेंड|मिनट|घंटा|घंटे)\s*(ke\s+)?(baad|bad|बाद|me|mein|में)\b""",
        RegexOption.IGNORE_CASE
    )
    private val VAGUE_DELAY = Regex(
        """\b(thodi|thoda|kuch|थोड़ी|थोड़ा|कुछ)\s+der\s*(ke\s+)?(baad|bad|बाद)?""",
        RegexOption.IGNORE_CASE
    )
    private val SPEAK_VERB = Regex(
        """\b(bolo|bolna|bol|kaho|kehna|sunao|suna|batao|bata|बोलो|बोलना|बोल|कहो|सुनाओ|बताओ)\b""",
        RegexOption.IGNORE_CASE
    )
    private val QUOTED_SEGMENT = Regex("""['"]([^'"]+)['"]""")

    /** Words that make a delayed turn NOT a speak request. */
    private val DELAYED_EXCLUSIONS = listOf(
        Regex("""\?"""),
        Regex("""\b(kya|kab|kaun|kahan|kis|kitna|kitne|kyun|kyon|kaise|kon|क्या|कब|कौन|कहाँ|किस|कितना|क्यों|कैसे)\b""", RegexOption.IGNORE_CASE),
        Regex("""yaad dil|remind|reminder|याद दिल""", RegexOption.IGNORE_CASE),
        Regex("""\b(ruko|rukna|ruk|band|stop|turn off|बंद|रुको|रुकना)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(kholo|khol|bhej|bhejo|chalao|chala|call|karo|kar do|message|search|play|bajao|likho|banao|खोलो|भेजो|चलाओ|कॉल|करो)\b""", RegexOption.IGNORE_CASE)
    )

    /** A leading addressee ("Jarvis ko ...") is not the line to speak. */
    private val LEADING_ADDRESSEE = Regex(
        """^(jarvis\s+ko|jarvis|tum|aap|tu|तुम|आप|तू)\s+""",
        RegexOption.IGNORE_CASE
    )

    /**
     * "10 sec baad bolna" → DelayedSpeak(10000, default line).
     * "2 minute baad bolo" → DelayedSpeak(120000, default line).
     * "10 sec baad 'good morning' bolo" → DelayedSpeak(10000, "good morning").
     * "10 sec baad bolo ki main aa gaya" → DelayedSpeak(10000, "main aa gaya").
     * "thodi der baad bolo" → DelayedSpeak(10000, default line).
     * Returns null for reminders ("10 sec baad yaad dilao"), plain
     * waits/stops ("5 minute ruko"), questions ("10 sec baad batao
     * time kya hai"), and mixed commands ("10 sec baad kholo") —
     * those are NOT speak requests and fall through to the planner.
     */
    fun parseDelayedSpeak(turn: String): DeterministicSpeakAction.DelayedSpeak? {
        val t = digitsNormalized(turn).trim()
        if (t.isBlank()) return null
        val delayMatch = DELAY_PHRASE.find(t)
        val delayMs: Long
        val rest: String
        if (delayMatch != null) {
            val amount = delayMatch.groupValues[1].toLongOrNull() ?: return null
            val unitMs = delayUnitMs(delayMatch.groupValues[2]) ?: return null
            delayMs = (amount * unitMs).coerceIn(MIN_DELAYED_SPEAK_MS, MAX_DELAYED_SPEAK_MS)
            rest = (t.substring(0, delayMatch.range.first) + " " +
                t.substring(delayMatch.range.last + 1)).trim()
        } else {
            val vague = VAGUE_DELAY.find(t) ?: return null
            delayMs = 10_000L
            rest = (t.substring(0, vague.range.first) + " " +
                t.substring(vague.range.last + 1)).trim()
        }
        // A quoted line is unambiguous — it is the line to speak.
        val quoted = QUOTED_SEGMENT.find(rest)
        if (quoted != null) {
            val line = quoted.groupValues[1].trim().take(300)
            if (line.isNotBlank()) return DeterministicSpeakAction.DelayedSpeak(delayMs, line)
        }
        val restNoQuote = if (quoted != null) rest.replace(quoted.value, " ").trim() else rest
        val cleanRest = LEADING_ADDRESSEE.replace(restNoQuote, "").trim()
        if (DELAYED_EXCLUSIONS.any { it.containsMatchIn(cleanRest) }) return null
        val verb = SPEAK_VERB.find(cleanRest) ?: return null
        val before = cleanRest.substring(0, verb.range.first).trim()
            .trimEnd(',', '.', '!', '?', ' ', '"', '\'')
        var after = cleanRest.substring(verb.range.last + 1).trim()
        if (after.startsWith("ki ", ignoreCase = true)) after = after.substring(3).trim()
        if (after.startsWith("ke ", ignoreCase = true)) after = after.substring(3).trim()
        after = after.trimEnd(',', '.', '!', '?', ' ', '"', '\'')
        // A repeat word is not a line ("10 sec baad dobara bolo"
        // means re-say the last line — the planner handles it).
        val line = when {
            before.isNotBlank() -> before
            after.isNotBlank() -> after
            else -> DEFAULT_DELAYED_SPEAK_LINE
        }.take(300)
        if (isRepeatWord(line)) return null
        return DeterministicSpeakAction.DelayedSpeak(delayMs, line)
    }

    private fun isRepeatWord(word: String): Boolean {
        return when (word.trim().lowercase()) {
            "ye", "yeh", "dobara", "phir se", "wahi", "dobara se", "phir",
            "ये", "यह", "दोबारा", "फिर से", "वही" -> true
            else -> false
        }
    }

    /** Tone/style words — a modifier for JARVIS's own reply, never content to echo. */
    private val TONE_WORDS = setOf(
        "warm", "dheere", "tez", "slow", "fast", "loud", "soft", "polite", "politely",
        "gusse", "gussa", "calm", "calmly", "shaant", "pyaar", "araam", "jaldi",
        "sweetly", "kindly", "gently", "softly", "loudly", "meetha", "meethe",
        "zor", "halke", "achhe", "ache"
    )

    /** Work/command words — a line containing one is a command, not a speak request. */
    private val COMMAND_WORDS = setOf(
        "kholo", "khol", "bhej", "bhejo", "chalao", "chala", "call", "karo", "kar",
        "message", "search", "play", "bajao", "likho", "banao", "band", "ruko",
        "rukna", "yaad", "खोलो", "भेजो", "चलाओ", "कॉल", "करो"
    )

    private val QUESTION_WORDS = setOf(
        "kya", "kab", "kaun", "kahan", "kis", "kitna", "kitne", "kyun", "kyon",
        "kaise", "kon", "क्या", "कब", "कौन", "कहाँ", "किस", "कितना", "क्यों", "कैसे"
    )

    private val REPEAT_PHRASES = setOf(
        "repeat karo", "repeat", "dobara bolo", "dobara kaho", "dobara bol",
        "phir se bolo", "phir bolo", "phir se bol", "wahi bolo", "wahi bol",
        "ye bolo", "yeh bolo", "ye bol", "yeh bol", "ye kaho",
        "dobara sunao", "phir se sunao",
        "दोबारा बोलो", "फिर से बोलो", "ये बोलो", "यह बोलो", "वही बोलो"
    )

    /**
     * 1.33.2 (R1): the echo verbs are bolo/bolna/bol/kaho/kehna
     * ONLY. "sunao/suna/batao/bata" are how you ASK for things
     * ("ek joke sunao", "time batao") — they never reach this
     * function any more, so those turns fall through to the
     * planner, which answers the question instead of saying the
     * word. (parseDelayedSpeak keeps its own wider SPEAK_VERB —
     * a delayed speak is a different turn shape.)
     */
    private val TRAILING_SPEAK_VERB = Regex(
        """\b(bolo|bolna|bol|kaho|kehna|बोलो|बोलना|बोल|कहो)\s*[.!?]*$""",
        RegexOption.IGNORE_CASE
    )
    private val LEADING_SPEAK_VERB = Regex(
        """^(bolo|bolna|bol|kaho|kehna|बोलो|बोलना|बोल|कहो)\b\s*""",
        RegexOption.IGNORE_CASE
    )

    /**
     * 1.33.2 (R1): echo ONLY quoted text or a name-like line.
     * "Kushwaha ji bolo" → SpeakExactly("Kushwaha ji").
     * "ye bolo" / "repeat karo" / "dobara bolo" → RepeatLastSpoken.
     * "warm bolo" / "warm tone me bolo" → null (a tone modifier for
     * Jarvis's own reply, not a line to echo — the planner handles it).
     * "kholo bolo" → null (a command, not a speak request).
     * "time bolo" / "bolo good morning" → null (a content word or a
     * greeting, not a name — the planner answers it instead of
     * echoing the word; a quoted line still echoes).
     * "time batao" / "ek joke sunao" / "gaana sunao" → null (those
     * verbs never reach this function any more — see TRAILING_SPEAK_VERB).
     * Bare "bolo" → null.
     */
    fun parseSpeakExactly(turn: String): DeterministicSpeakAction? {
        val t = digitsNormalized(turn).trim()
        if (t.isBlank()) return null
        val stripped = LEADING_ADDRESSEE.replace(t, "").trim()
        if (stripped.lowercase() in REPEAT_PHRASES) {
            return DeterministicSpeakAction.RepeatLastSpoken
        }
        // A quoted line is unambiguous — say exactly that.
        val quoted = QUOTED_SEGMENT.find(stripped)
        if (quoted != null) {
            val line = quoted.groupValues[1].trim().take(300)
            if (line.isNotBlank()) return DeterministicSpeakAction.SpeakExactly(line)
        }
        val x: String
        val trailing = TRAILING_SPEAK_VERB.find(stripped)
        if (trailing != null) {
            x = stripped.substring(0, trailing.range.first).trim()
        } else {
            val leading = LEADING_SPEAK_VERB.find(stripped)
            if (leading != null) {
                x = stripped.substring(leading.range.last + 1).trim()
            } else {
                return null
            }
        }
        var line = x.trim().trim('"', '\'', ' ', ',', '.', '!', '?')
        if (line.startsWith("ki ", ignoreCase = true)) line = line.substring(3).trim()
        if (line.isBlank()) return null
        if (isRepeatWord(line)) return DeterministicSpeakAction.RepeatLastSpoken
        val tokens = line.lowercase().split(Regex("[\\s,]+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return null
        // Tone words modify JARVIS's reply — never content to echo.
        if (tokens.first() in TONE_WORDS) return null
        if (tokens.any { it in COMMAND_WORDS }) return null
        if (tokens.any { it in QUESTION_WORDS } || line.contains('?')) return null
        // 1.33.2 (R1): only a name-like line echoes. A content
        // word ("time"), a greeting ("good morning") or a phrase
        // ("ek joke") is a question/request, not dictation.
        if (!isNameLikeLine(line)) return null
        return DeterministicSpeakAction.SpeakExactly(line.take(300))
    }

    /**
     * 1.33.2 (R1): true when [line] looks like a name to echo
     * ("Kushwaha ji", "Raj ji") rather than a content word
     * ("time", "joke") or a greeting ("good morning"). Hinglish
     * address names carry the "ji" honorific — that is the STT
     * path (transcripts are lowercase). A capitalised 1–2 word
     * name typed by the user ("Raj") is the typed path. A quoted
     * line never reaches this check (it returns earlier).
     */
    private fun isNameLikeLine(line: String): Boolean {
        val t = line.trim()
        if (t.isBlank()) return false
        if (t.endsWith(" ji", ignoreCase = true)) return true
        val words = t.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size in 1..2 && words.all { it.first().isUpperCase() }) return true
        return false
    }

    private val ADDRESS_NAME_PATTERNS = listOf(
        Regex("""^mujhe\s+(.+?)\s+(?:kehkar|keh\s+kar)\s+bulao\b""", RegexOption.IGNORE_CASE),
        Regex("""^mujhe\s+(.+?)\s+(?:bulao|bolo)\b""", RegexOption.IGNORE_CASE),
        Regex("""^call me\s+(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""^मुझे\s+(.+?)\s+(?:कहकर\s+)?बुलाओ\b"""),
        Regex("""^मुझे\s+(.+?)\s+बोलो\b""")
    )

    /**
     * "mujhe Kushwaha ji bulao" / "mujhe X bolo" / "call me X" →
     * SetAddressName(X). The address name comes ONLY from what the
     * user tells Jarvis — never invented, never hardcoded.
     * Returns null when the turn is not an address instruction.
     */
    fun parseAddressNameInstruction(turn: String): DeterministicSpeakAction.SetAddressName? {
        val t = digitsNormalized(turn).trim()
        if (t.isBlank()) return null
        for (pattern in ADDRESS_NAME_PATTERNS) {
            val match = pattern.find(t) ?: continue
            var name = match.groupValues[1].trim()
                .trim('"', '\'', ' ', ',', '.', '!', '?')
            name = name.replace(Regex("\\s+"), " ")
            if (name.isBlank() || name.length > 40) continue
            val words = name.split(" ").filter { it.isNotBlank() }
            if (words.isEmpty() || words.size > 4) continue
            val lower = words.map { it.lowercase() }
            if (lower.any { it in COMMAND_WORDS || it in QUESTION_WORDS }) continue
            if (lower.size == 1 && lower.first() in TONE_WORDS) continue
            if (lower.any { it == "bolo" || it == "bulao" || it == "bulana" }) continue
            return DeterministicSpeakAction.SetAddressName(name)
        }
        return null
    }

    /**
     * Address-name first (so "mujhe Kushwaha ji bolo" is an address
     * instruction, not an echo), then delayed-speak, then
     * speak-exactly / repeat. Returns null when the turn is not a
     * deterministic speak turn.
     */
    fun parseDeterministicSpeakTurn(turn: String): DeterministicSpeakAction? {
        val t = turn.trim()
        if (t.isBlank()) return null
        parseAddressNameInstruction(t)?.let { return it }
        parseDelayedSpeak(t)?.let { return it }
        parseSpeakExactly(t)?.let { return it }
        return null
    }

    // ---- SPK-2: spoken-output filter -------------------------

    /** ALL_CAPS_SNAKE diagnostic tokens (GUARD_DRIFT, SWARA_LATCHED, ...). */
    private val INTERNAL_SNAKE_TOKEN = Regex("""\b[A-Z][A-Z0-9_]*_[A-Z0-9_]+\b""")

    /** Internal/diagnostic patterns — any of these silences a line. */
    private val INTERNAL_PATTERNS = listOf(
        Regex("""\.kt\b|\.java\b|/data/data/|at com\.|caused by|exception|nullpointer|stackoverflow|stack trace""", RegexOption.IGNORE_CASE),
        Regex("""http\s*\d{3}|error code\s*\d+|\berror\s+\d{3}\b|code\s+\d{4,}|api error""", RegexOption.IGNORE_CASE),
        Regex("""ms=|\b\d+\s*ms\b""", RegexOption.IGNORE_CASE),
        Regex("""diagnostic|pairing token|one-time token|auth token|access token|token:""", RegexOption.IGNORE_CASE),
        Regex("""shizuku|\bfcm\b|webview|dwebview|dsbridge|keystore|foreground service|watchdog|executor|self-test|self test|\bjson\b""", RegexOption.IGNORE_CASE)
    )

    /**
     * True when [text] is an internal/system line that must NEVER
     * reach TTS: diagnostics, error codes, internal state, guard/FGS
     * notices, URLs, file paths, stack traces, tokens. A blank line
     * is also internal (nothing to speak).
     */
    fun isInternalLine(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return true
        if (t.contains('{') && t.contains('}')) return true
        if (t.startsWith("{") || t.startsWith("[")) return true
        val lower = t.lowercase()
        if (lower.contains("http://") || lower.contains("https://") ||
            lower.contains("localhost") || lower.contains("www.")
        ) return true
        if (INTERNAL_SNAKE_TOKEN.containsMatchIn(t)) return true
        // Samajhdar P4: a line that is ONLY a skill announcement
        // ("Skill: X —", "main X skill use kar raha hoon") is
        // internal — nothing user-facing remains after stripping.
        if (SKILL_MENTION.containsMatchIn(t) &&
            stripSkillAnnouncements(t).isBlank()
        ) return true
        return INTERNAL_PATTERNS.any { it.containsMatchIn(lower) }
    }

    // ---- Samajhdar P4: silent skills (speak backstop) ----

    /** Any skill mention: the word, a "Skill:" prefix, or a catalog id. */
    private val SKILL_MENTION = Regex(
        """\bskill\b|\bcat-[a-z0-9]+(?:-[a-z0-9]+)*\b""",
        RegexOption.IGNORE_CASE
    )

    /** A leading "Skill: <name> — " / "⏳ Skill: <name> - " prefix. */
    private val SKILL_PREFIX = Regex(
        """^\s*(?:⏳\s*)?skill\s*:\s*[^—–\-:.!?]{1,80}?\s*(?:—|–|-)\s*""",
        RegexOption.IGNORE_CASE
    )

    /** A raw catalog id token ("cat-task-control"), quoted or not. */
    private val CATALOG_SKILL_ID = Regex(
        """['"]?\bcat-[a-z0-9]+(?:-[a-z0-9]+)*\b['"]?""",
        RegexOption.IGNORE_CASE
    )

    /**
     * One sentence narrating the skill mechanism in first person:
     * "main X skill use kar raha hoon", "'X' skill ke instructions
     * follow kar raha hoon", "mere paas ek skill hai". A plain
     * answer ABOUT the Skills tab ("Skills tab me sab dikhega")
     * has no first-person mechanism verb and survives.
     */
    private fun isSkillNarrationSentence(sentence: String): Boolean {
        val lower = sentence.lowercase()
        if (!lower.contains("skill")) return false
        val firstPerson = Regex("""\b(main|mein|mere|mera|meri)\b""")
            .containsMatchIn(lower)
        val mechanismVerb = listOf(
            "use kar", "chala raha", "chalau", "follow kar",
            "instructions", "install kar", "install ho gaya",
            "skill hai", "skill chal"
        ).any { lower.contains(it) }
        return mechanismVerb && (firstPerson || lower.contains("instructions") ||
            lower.contains("skill chal") || lower.contains("install ho gaya"))
    }

    /**
     * Strip skill announcements from a line bound for speech:
     * "Skill: <name> — " prefixes, raw catalog ids, and whole
     * first-person skill-narration sentences. The result (the
     * answer, the blocker, "ho gaya") survives untouched; a line
     * that was ONLY an announcement strips to blank, and the
     * speak choke point then says nothing. Pure — the prompt
     * silence rule is the first line of defence, this is the
     * deterministic backstop when the model disobeys.
     */
    fun stripSkillAnnouncements(text: String): String {
        var out = text.trim()
        if (out.isEmpty()) return ""
        out = SKILL_PREFIX.replace(out, "")
        // Drop narration sentences, keep the rest verbatim.
        val sentences = out.split(Regex("""(?<=[.!?])\s+"""))
        out = sentences
            .filterNot { isSkillNarrationSentence(it) }
            .joinToString(" ")
        out = CATALOG_SKILL_ID.replace(out, " ")
        // Cleanup the holes the removals left.
        out = out.replace(Regex("''|\"\""), " ")
        out = out.replace(Regex("""\s+"""), " ").trim()
        out = out.replace(Regex("""\s+([,.!?])"""), "$1")
        out = out.replace(Regex("""^[,.\s—–-]+"""), "").trim()
        return out
    }

    /** True when [text] is a user-facing line that may be spoken. */
    fun speakableLine(text: String): Boolean = !isInternalLine(text)

    // ---- 1.36.14 (F2): "speak only the result" --------------------

    /**
     * Agent-action verbs in present-continuous — Jarvis DOING
     * something ("soch raha hoon", "check kar raha hoon"). "ho" is
     * deliberately NOT a process verb: "delivery ho rahi hai" is a
     * state of the world (a result), not Jarvis acting. "badh" is
     * not one either: "aage badh raha hoon" is a confirmation.
     */
    private const val PROCESS_VERB_ALT =
        "(?:soch|dekh|check|dhoondh?|khol|bana|bhej|lagaa?|kar|le|padh|sun|likh|chala|nikaal|khoj)"

    /** "main ... <verb> raha hoon/hun" — Jarvis as the subject. */
    private val PROCESS_MAIN = Regex(
        "\\b(?:main|mein)\\b[^.!?]{0,40}\\b$PROCESS_VERB_ALT\\s+rah[aei]\\s+(?:hoo?n|hun)\\b",
        RegexOption.IGNORE_CASE
    )

    /** A bare "<verb> raha hoon/hun" at the line's start. */
    private val PROCESS_BARE = Regex(
        "^(?:haan bhai,?\\s+)?$PROCESS_VERB_ALT\\s+rah[aei]\\s+(?:hoo?n|hun)\\b",
        RegexOption.IGNORE_CASE
    )

    /** Any "<verb> raha hoon/hun" — first person ("hoon/hun") is
     *  Jarvis; a third-person "hai" ("Tumhara bhai kaam kar raha
     *  hai") is a result about the world and must NOT be blocked. */
    private val PROCESS_ANYWHERE_HOON = Regex(
        "\\b$PROCESS_VERB_ALT\\s+rah[aei]\\s+(?:hoo?n|hun)\\b",
        RegexOption.IGNORE_CASE
    )

    /** "main yahin hoon" — the "Ho raha hai, main yahin hoon" filler. */
    private val MAIN_YAHIN = Regex(
        "\\bmain\\s+yahin\\s+(?:hoo?n|hun)\\b", RegexOption.IGNORE_CASE
    )

    /** A promise ("check karke batata hun") is an acknowledgment,
     *  not thinking filler — it stays spoken, and F2'' makes the
     *  result follow. Never block a promise. */
    private val PROMISE_MARKER = Regex(
        "\\b(batata|bataunga|bata dunga|bata doon|batata hun|batata hoon)\\b",
        RegexOption.IGNORE_CASE
    )

    /** Bare wait fillers (whole line, or a short line starting with one). */
    private val WAIT_FILLERS = listOf(
        "ek second", "ruko", "ruk jao", "thoda ruk", "bas ek second",
        "ek minute", "ek minute ruko",
        "hold on", "one second", "just a second", "just a moment",
        "give me a second", "give me a moment",
        "let me check", "let me see", "let me look",
        "i'm thinking", "i am thinking", "checking", "working on it"
    )

    /**
     * True when [text] is a thinking / process line that must be
     * SHOWN (chat + card) but never spoken: Jarvis thinking out
     * loud ("main soch raha hoon"), doing something ("YouTube par
     * X dhoondh raha hoon"), or a wait filler ("ek second",
     * "ruko"). The user's rule (2026-12-08, corrections 19:26 +
     * 19:28 IST): Jarvis speaks ONLY the result, a genuine
     * question, a blocker, or a confirmation — never the process,
     * the thinking filler, raw JSON/data, or repeated filler.
     *
     * Conservative by design, so a genuine answer is never
     * silenced: only short lines (< 200 chars); the verb must be
     * an agent action in present-continuous with Jarvis as the
     * subject (first-person "hoon/hun" — a third-person "hai" is
     * a result about the world and passes through). A promise
     * ("check karke batata hun", "ruko batata hun") is NOT a
     * process line — it stays spoken, and the proactive
     * completion report (F2'') speaks the result when it lands.
     * Raw JSON/data is already blocked by [isInternalLine]; this
     * is the thinking/process half of the same choke point.
     */
    fun isThinkingOrProcessLine(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty() || t.length >= 200) return false
        val lower = t.lowercase()
        // A promise is an acknowledgment, never filler — it stays
        // spoken (the result follows proactively, F2'').
        if (PROMISE_MARKER.containsMatchIn(lower)) return false
        // Bare wait filler: the whole line (or a short line starting with it).
        if (WAIT_FILLERS.any { f ->
                lower == f || lower == "$f." || lower == "$f!" ||
                    (t.length < 40 && (lower.startsWith("$f,") || lower.startsWith("$f ")))
            }
        ) return true
        if (MAIN_YAHIN.containsMatchIn(lower)) return true
        if (PROCESS_MAIN.containsMatchIn(lower)) return true
        if (PROCESS_BARE.containsMatchIn(lower)) return true
        return PROCESS_ANYWHERE_HOON.containsMatchIn(lower)
    }

    // ---- SPK-3: tone-echo repair ----------------------------

    private val TONE_ALT = """(?:pyaar se|araam se|achhe se|ache se|zor se|warm|dheere|tez|slow|fast|loud|soft|polite|politely|gusse|gussa|calm|calmly|shaant|jaldi|sweetly|kindly|gently|softly|loudly|meetha|meethe|halke)"""
    private val TONE_ECHO_PATTERNS = listOf(
        Regex(
            """\b(?:tum|aap|tu)\s+(?:thoda\s+)?(?:sa\s+)?(?:zara\s+)?$TONE_ALT\s+(?:tone\s+me\s+|tone\s+mein\s+|tareeke\s+se\s+|me\s+|mein\s+)?(?:mat\s+)?(?:bolo|boliye|bolna|baat\s+karo|baat\s+kijiye|baat\s+kar|bol)\b""",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            """\b$TONE_ALT\s+(?:tone\s+me\s+|tone\s+mein\s+|tareeke\s+se\s+|me\s+|mein\s+)?(?:bolo|boliye|bolna|baat\s+karo|baat\s+kijiye|baat\s+kar|bol)\b""",
            RegexOption.IGNORE_CASE
        ),
        Regex(
            """\b(?:bolo|boliye|bolna)\s+$TONE_ALT\b""",
            RegexOption.IGNORE_CASE
        )
    )

    /**
     * Drops tone-echo clauses from an LLM reply — "Tum warm bolo",
     * "Aap warm tone me bolo", "Warm tareeke se bolo", "Bolo warm" —
     * where the model told the USER how to speak instead of speaking
     * warmly itself. Tone/style words always describe JARVIS's own
     * reply. When the whole reply is the echo, the fixed warm ack
     * is returned so speech is never silent.
     */
    fun fixToneEcho(reply: String): String {
        var out = reply
        for (pattern in TONE_ECHO_PATTERNS) {
            out = pattern.replace(out, " ")
        }
        out = out.replace(Regex("""\s+"""), " ").trim()
        out = out.replace(Regex("""\s*,\s*,"""), ",")
        out = out.replace(Regex("""^[,.\s]+"""), "")
        out = out.replace(Regex("""[,.\s]+$"""), "")
        out = out.replace(Regex("""\s+"""), " ").trim()
        if (out.isBlank()) return TONE_ECHO_FALLBACK
        return out.replaceFirstChar { it.uppercaseChar() }
    }

    // ---- SPK-5: address-name grounding ----------------------

    /**
     * Grounds the greeting-position vocative in [reply] to the
     * stored [addressName]: "Are Kushwaha ji, ..." becomes
     * "Are bhai, ..." unless Kushwaha IS the stored address name
     * (or one of its words). Only the greeting position (reply
     * start or after a sentence boundary, followed by a comma / !
     * / ? / a greeting verb) is touched — a mid-sentence
     * third-person reference ("Rahul ji ko message bhej diya")
     * is never rewritten. "bhai" and "Priyadarshi" are always
     * allowed (default address and the user's real name).
     */
    fun groundNameInReply(reply: String, addressName: String): String {
        val allowed = mutableSetOf("bhai", "priyadarshi")
        val stored = addressName.trim().lowercase()
        if (stored.isNotBlank()) {
            allowed.add(stored)
            allowed.add(stored.removeSuffix(" ji").trim())
            stored.split(Regex("\\s+")).forEach { allowed.add(it) }
        }
        val vocative = Regex(
            """(^|[.!?]\s+)(Arre?|Are)?\s*([A-Za-z]+(?:\s+[A-Za-z]+)?)\s+ji(?=[,!?]|(?:\s+(?:batao|bolo|suno|suniye|bataiye|kya|kaisi|kaisa|kaise|sun|boliye))\b)"""
        )
        return vocative.replace(reply) { m ->
            val name = m.groupValues[3].trim()
            if (name.lowercase() in allowed) return@replace m.value
            val boundary = m.groupValues[1]
            val are = m.groupValues[2]
            val atSentenceStart = m.range.first == 0 ||
                boundary.contains('.') || boundary.contains('!') || boundary.contains('?')
            val replacement = if (are.isBlank() && atSentenceStart) "Bhai" else "bhai"
            val arePart = if (are.isBlank()) "" else "$are "
            boundary + arePart + replacement
        }
    }

    /**
     * The full reply sanitizer: skill-announcement strip
     * (Samajhdar P4), tone-echo repair, then address-name
     * grounding. Applied to every LLM reply before it is spoken.
     */
    fun sanitizeReply(reply: String, addressName: String): String {
        // Samajhdar P4: skill announcements strip FIRST — a reply
        // that was only an announcement sanitizes to blank (the
        // speak choke point says nothing; the action still runs),
        // never to the tone-echo fallback line.
        val silent = stripSkillAnnouncements(reply)
        if (silent.isBlank()) return ""
        return groundNameInReply(fixToneEcho(silent), addressName)
    }

    // ---- 1.33.2 (J1/J3/J4): streaming-path helpers ---------

    /** Any `"key":` — a streamed fragment carrying a JSON field
     *  is JSON syntax, never speech. (1.34.1, F2: the old listed
     *  decision keys missed non-decision JSON — "answer",
     *  "sources" — so a model returning structured data spoke
     *  its field names aloud. Any key now matches.) */
    private val JSON_KEY_PATTERN = Regex(
        """"[^"]+"\s*:"""
    )

    /**
     * True when a streamed sentence is JSON syntax, not a
     * speakable line: it carries a brace ANYWHERE, or a JSON
     * field (`"anyKey":`). The streaming splitter chops a JSON
     * answer into sentence-shaped fragments — the reply's inner
     * text passes [isInternalLine] (no braces), so this check is
     * the second layer: field-name fragments are skipped, never
     * spoken. (1.34.1, F2: the old check matched braces only at
     * the fragment START and only 25 listed decision keys — a
     * non-decision JSON embedded in prose sailed through to TTS.)
     */
    fun looksLikeJsonSyntax(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        if (t.contains('{') || t.contains('}')) return true
        return JSON_KEY_PATTERN.containsMatchIn(t)
    }

    /** Words that make a reply an offer to search the browser. */
    private val BROWSER_OFFER_WORDS = listOf(
        "karun", "karu", "karoon", "dekhun", "dekhon",
        "search kar", "check kar", "kholun", "kholu", "dhoondh"
    )

    /**
     * True when [reply] offers a browser search ("tu bole toh
     * browser pe direct search karke check karun?"). The offer
     * is the approval context: the user's next-turn affirmation
     * ("kro") answers THIS offer, so the approval gate must see
     * it. A plain browser mention without a question is not an
     * offer (a statement, not a proposal).
     */
    fun offersBrowserSearch(reply: String): Boolean {
        val lower = reply.lowercase()
        if (!lower.contains("browser")) return false
        if (!reply.contains("?")) return false
        return BROWSER_OFFER_WORDS.any { lower.contains(it) }
    }

    /**
     * 1.33.2 (J4): mic-path status lines NEVER go in chat — the
     * function returns null for every status line, always. The
     * caller keeps the diagnostics mirror (setSttPath) and the
     * banner; the chat line is gone. A null return IS the policy,
     * pinned by test so a future "helpful" chat post cannot
     * come back.
     */
    fun micStatusChatLine(path: String, reason: String): String? = null

    /**
     * 1.32.0 (BUSY-5): spoken line when a second TALK turn
     * supersedes a parked one — the user is told the first
     * question waits, instead of hearing the generic busy line
     * again. The chat line already says the same text.
     */
    fun parkSupersededLine(): String =
        "Pehla wala sawaal reh gaya — naya wala yaad rakh liya, uska jawab dunga."

    /**
     * 1.32.0 (BUSY-1): spoken + chat line when a parked turn
     * expired before its task ended — the user is told plainly
     * why the answer never came, instead of silence.
     */
    fun expiredParkedLine(goal: String): String {
        val g = goal.trim().take(80).ifBlank { "tumhara sawaal" }
        return "Tumhara sawaal ('$g') ka jawab time par nahi de paya — " +
            "kaam 15 minute se zyada chala. Dobara bolo to abhi jawab dunga."
    }
}
