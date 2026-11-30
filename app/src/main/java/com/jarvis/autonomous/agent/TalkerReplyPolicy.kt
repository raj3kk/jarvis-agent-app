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
     * The line promises presence ("main yahin hoon"), never
     * completion.
     */
    fun ackFor(command: ExecutorCommand): String {
        return when (command.workKind) {
            ExecutorWorkKind.PLAN -> "Plan bana raha hoon."
            ExecutorWorkKind.LOOP -> "Ho raha hai, main yahin hoon."
            ExecutorWorkKind.ROUTINE -> "Kar raha hoon."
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
     * [resultChatLine]; DONE keeps its summary (a completion claim
     * plus its result description is the point of DONE).
     */
    fun resultLine(result: ExecutorResult): String {
        val summary = result.summary.trim()
            .take(TalkerExecutorProtocol.MAX_SUMMARY_CHARS)
        val prefix = if (result.isLate) "Der se hi sahi — " else ""
        return when (result.status) {
            ExecutorResultStatus.DONE ->
                prefix + if (summary.isBlank()) "Ho gaya bhai!" else "Ho gaya bhai! $summary"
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
     */
    fun talkAckLine(): String = "Haan bhai, soch raha hoon."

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
}
