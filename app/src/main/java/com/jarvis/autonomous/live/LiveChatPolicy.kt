package com.jarvis.autonomous.live

/**
 * 1.53.0 (Live L2 — Jarvis speaks + listens) — pure live-chat
 * policy. No Android imports: this file compiles in the local JVM
 * harness.
 *
 * What L2 is (research §4, L2): YouTube Live Chat polling
 * (`liveChatMessages.list`, 5 units/page) → comments feed the
 * agent → Jarvis answers by VOICE into the stream (TTS → encoder,
 * the v1 tap) and optionally posts a chat reply
 * (`liveChatMessages.insert`, 20 units).
 *
 * Safety (SL-13): speaking into the stream is part of the live
 * session the user already approved with Go Live — but a TEXT
 * reply posted to the chat is a separate public act, so it needs
 * its own per-message approval (the Live tab's "Chat me jawab do"
 * button + confirm dialog). The auto voice reply never posts
 * text on its own.
 *
 * Quota (research §4, L2): default 10,000 units/day shared
 * bucket. A 2-hour live at a 10 s poll = 720 pages × 5 units =
 * 3,600 units — far inside quota. Chat insert is 20 units each.
 *
 * Token (deferred, honest): the YouTube Data API needs an OAuth
 * access token with the `youtube` scope. The hub's Google OAuth
 * (gmail/drive/calendar) has no YouTube scope and the GCP project
 * `omnijarvis-test` has no YouTube Data API v3 enabled — so
 * [LiveChatCoordinator] reports NOT_CONFIGURED until the L0 user
 * step (enable the API + add the scope + grant consent) lands.
 * The polling, parsing, dedupe, throttle and reply code here is
 * real and tested; only the credential is missing.
 */
data class LiveChatMessage(
    val id: String,
    val author: String,
    val text: String,
    val publishedAtMs: Long = 0L,
    /** Voice reply already spoken for this message. */
    val voiceAnswered: Boolean = false,
    /** Text reply already posted to the chat (SL-13: approved). */
    val chatAnswered: Boolean = false,
)

object LiveChatPolicy {
    /** Poll cadence (research: 5–10 s; 10 s is quota-friendlier). */
    const val POLL_INTERVAL_MS = 10_000L

    /** Quota cost per list page (5 units) / per insert (20). */
    const val LIST_COST_UNITS = 5
    const val INSERT_COST_UNITS = 20

    /** Max chat messages kept in the Live tab. */
    const val MAX_MESSAGES = 100

    /** Voice replies: at most one per gap, to avoid spam. */
    const val MIN_REPLY_GAP_MS = 15_000L

    /** A spoken reply is short — the stream is not a chat room. */
    const val MAX_REPLY_CHARS = 200

    /** Max results per list page (API max is 200; 50 is enough). */
    const val PAGE_SIZE = 50

    private val QUESTION_WORDS = listOf(
        "kya", "kaise", "kab", "kahan", "kyun", "kaun", "kitna",
        "what", "how", "when", "where", "why", "who", "which"
    )

    /** A message is a question if it has '?' or starts with a
     *  question word (Hinglish + English). */
    fun isQuestion(text: String): Boolean {
        val t = text.trim().lowercase()
        if ('?' in t) return true
        val first = t.split(Regex("\\s+")).firstOrNull() ?: return false
        return first in QUESTION_WORDS
    }

    /** Does the message address Jarvis by name? */
    fun mentionsJarvis(text: String): Boolean =
        "jarvis" in text.lowercase()

    /** Worth a voice reply: a question, or addressed to Jarvis.
     *  Plain "hi"/"nice" chatter is shown but not answered, so
     *  the stream does not become a reply machine. */
    fun worthAnswering(text: String): Boolean =
        text.isNotBlank() && (isQuestion(text) || mentionsJarvis(text))

    /** May Jarvis auto-answer [text] now? Needs a worth-answering
     *  message AND the throttle gap since [lastReplyAtMs]. */
    fun shouldAutoReply(text: String, lastReplyAtMs: Long, nowMs: Long): Boolean {
        if (!worthAnswering(text)) return false
        if (lastReplyAtMs > 0L && nowMs - lastReplyAtMs < MIN_REPLY_GAP_MS) return false
        return true
    }

    /** New messages only: drops ids already seen. */
    fun dedupe(seenIds: Set<String>, incoming: List<LiveChatMessage>): List<LiveChatMessage> =
        incoming.filter { it.id !in seenIds && it.id.isNotBlank() }

    /** Quota estimate for a live of [hours] at the poll cadence. */
    fun estimateListCostUnits(hours: Double): Int {
        val pages = (hours * 3_600_000L / POLL_INTERVAL_MS).toInt()
        return pages * LIST_COST_UNITS
    }

    /** A reply is one short line: trim, collapse whitespace,
     *  cap at [MAX_REPLY_CHARS]. Never empty after sanitising. */
    fun sanitizeReply(text: String): String {
        val clean = text.trim().replace(Regex("\\s+"), " ")
        if (clean.isEmpty()) return ""
        return if (clean.length <= MAX_REPLY_CHARS) clean
        else clean.take(MAX_REPLY_CHARS - 1).trimEnd() + "…"
    }

    /** A liveChatId is a non-blank token with no whitespace. */
    fun isValidChatId(id: String): Boolean =
        id.isNotBlank() && id.none { it.isWhitespace() }

    /** Human quota line for the Live tab. */
    fun quotaLine(hours: Double): String =
        "Chat polling ~${estimateListCostUnits(hours)} units / ${hours.toInt()} ghante " +
            "(10,000 units/day limit me)."
}
