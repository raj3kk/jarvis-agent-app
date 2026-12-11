package com.jarvis.autonomous.agent

/**
 * Talker progress throttling / dedupe / stall rules (v2 Gap 1).
 *
 * DESIGN.md: expansion/talker-executor-v2/DESIGN.md §3.3–§3.6.
 * Release 1.9.0-PRO (vc 45). Pure Kotlin — ZERO Android imports —
 * so this file unit-tests on a plain JVM. Every function is a pure
 * function of its inputs (same testability rule as TalkerReplyPolicy).
 *
 * 1.36.14 (F2): progress is VISUAL ONLY — it is never spoken.
 * A milestone may arrive every few seconds from a fast plan, but
 * the user SEES at most one progress chat line per 5 s, and the
 * same label + fraction is never re-posted. The old "one spoken
 * progress line per 30 s" rule (shouldSpeak + its 30 s / 60 s
 * constants) is GONE with the speak: the thinking/working status
 * lives on the Talker card + chat, and Jarvis speaks only the
 * result, a genuine question, a blocker, or a confirmation.
 * Progress is a liveness signal for the user, never a lease
 * renewal for the job: it never resets the 15-min watchdog and
 * never satisfies the safety net.
 */
object TalkerProgressPolicy {

    /** Minimum gap between two progress *chat* lines, same command. */
    const val MIN_CHAT_PROGRESS_INTERVAL_MS = 5_000L

    /** A progress line delivered later than this is too old to quote as current. */
    const val PROGRESS_STALE_MS = 120_000L

    /** No progress *and* no state change for this long while RUNNING = stalled. */
    const val STALLED_AFTER_MS = 300_000L

    /**
     * Post a progress chat line when the chat interval elapsed AND
     * the label or fraction changed since the last posted line.
     * Faster arrivals update only `lastProgress` (status answers
     * still see them).
     */
    fun shouldPostToChat(
        progress: ExecutorProgress,
        nowMs: Long,
        lastPostedAtMs: Long,
        lastPostedLabel: String?,
        lastPostedFraction: Double
    ): Boolean {
        if (nowMs - lastPostedAtMs < MIN_CHAT_PROGRESS_INTERVAL_MS) return false
        if (progress.stepLabel == lastPostedLabel &&
            progress.progressFraction == lastPostedFraction
        ) {
            return false
        }
        return true
    }

    /** True when the progress is too old to quote as current. */
    fun isStale(progress: ExecutorProgress, nowMs: Long): Boolean =
        nowMs - progress.emittedAtMs > PROGRESS_STALE_MS

    /** True when no progress arrived for [STALLED_AFTER_MS] while running. */
    fun isStalled(lastProgressAtMs: Long, nowMs: Long): Boolean =
        nowMs - lastProgressAtMs >= STALLED_AFTER_MS

    /** Status-query appendix when the job looks stalled (DESIGN §3.6).
     *  NATURAL_SPEECH: plain, specific wording (no "halchal"). */
    fun stalledLine(): String =
        "Paanch minute se kaam wahin atka lag raha hai, koi progress nahi dikh raha."

    /**
     * 1.36.16 (Audit 1 D4 / Audit 3 S3-6): PROACTIVE stall speak.
     * `isStalled` only DETECTED a stall (the status appendix above)
     * — nobody spoke it. A 5-minute stall is a genuine blocker-shaped
     * status, and the speaking rule (speak the result, a genuine
     * question, a blocker, or a confirmation) covers it: the engine
     * checks every 60 s and speaks at most ONCE per stall episode.
     * `alreadyWarned` is the engine's per-episode flag for this
     * command, cleared when the job progresses or completes — so a
     * job that stays stalled for 30 minutes is warned about once,
     * and a job that stalls again after progressing is warned about
     * again. Never true before the 5-minute mark, never true twice
     * in one episode.
     */
    fun shouldWarnStalled(lastProgressAtMs: Long, nowMs: Long, alreadyWarned: Boolean): Boolean =
        isStalled(lastProgressAtMs, nowMs) && !alreadyWarned

    /**
     * The spoken stall line (once per episode — see
     * [shouldWarnStalled]). NATURAL_SPEECH: specific where
     * feasible — when the current activity is known, the line
     * names it ("GitHub push par kaam paanch minute se atka lag
     * raha hai…"); otherwise the plain [stalledLine].
     */
    fun stallWarningLine(activity: String? = null): String {
        val label = activity?.trim()?.take(80).orEmpty()
        return if (label.isBlank()) {
            stalledLine()
        } else {
            "$label par kaam paanch minute se atka lag raha hai, koi progress nahi dikh raha."
        }
    }

    /** ETA clause for a spoken/status line. Loops never carry an ETA. */
    fun etaClause(etaSeconds: Long): String {
        if (etaSeconds <= 0) return ""
        return if (etaSeconds < 60) " — lagbhag $etaSeconds second aur."
        else " — lagbhag ${etaSeconds / 60} minute aur."
    }
}
