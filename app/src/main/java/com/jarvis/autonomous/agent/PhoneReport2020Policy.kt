package com.jarvis.autonomous.agent

import kotlin.math.abs

/**
 * 2.0.2-PRO (vc167) — 2.0.1 phone-report fix policy (pure, JVM-testable).
 *
 * Five reported points, one policy home so the rules are pinned by
 * unit tests instead of scattered conditionals:
 * 1. LLM timeout/cancel: a timeout after the full candidate chain is
 *    TERMINAL (clean bounded fallback, no error-ladder re-run of the
 *    whole chain); cancellation is never an ERROR decision.
 * 2. Tap verify: a node id is only an index into ONE snapshot —
 *    identity (label/viewId/centre) must be re-resolved in a fresh
 *    snapshot before any (re)tap; target gone = no tap.
 * 3. Speak failure: chat answer is guaranteed even when TTS fails;
 *    fallback retry only when nothing was heard yet.
 * 4. Mic consent: persisted loop/wake intent never auto-starts
 *    listening in a fresh process — held + visible until the user
 *    acts. Same-process service bounce may restore only what the
 *    user explicitly started in THIS process.
 * 5. Launch bounce: duplicate speak-intent delivery and duplicate
 *    start housekeeping in one process are dropped.
 */
object PhoneReport2020Policy {

    // ---- 1. LLM timeout / cancel ----

    /** Decision kind for a chain that timed out (terminal, clean). */
    const val KIND_TIMEOUT = "TIMEOUT"

    const val TIMEOUT_REPLY =
        "Bhai, jawab me time zyada lag gaya — ek baar dobara bolo, turant koshish karunga."

    /** True when [message]/[className] name a timeout (socket/chain). */
    fun isTimeoutFailure(message: String?, className: String?): Boolean {
        val m = (message ?: "").lowercase()
        val c = (className ?: "").lowercase()
        return "sockettimeout" in c || "timeout" in m || "timed out" in m
    }

    /**
     * Error-ladder retries allowed for a decision kind. TIMEOUT and
     * RATE_LIMITED already consumed the whole bounded candidate
     * chain (hedge + fallbacks + quota guard) — re-running the goal
     * through the ladder only makes the user feel stuck and burns
     * quota, so they are terminal. Plain ERROR keeps ONE ladder
     * retry (was two full chains).
     */
    fun ladderRetriesFor(kind: String): Int = when (kind.uppercase()) {
        KIND_TIMEOUT, "RATE_LIMITED", "PARSE_ERROR" -> 0
        "ERROR" -> 1
        else -> 0
    }

    // ---- 2. Tap identity / verify ----

    /** Stable identity of a tapped element across snapshots. */
    data class TapTarget(
        val text: String,
        val contentDesc: String,
        val viewId: String,
        val centerX: Int,
        val centerY: Int,
        val clickable: Boolean
    ) {
        val label: String get() = text.ifBlank { contentDesc }.trim()
    }

    /**
     * Re-resolve [target] in a fresh snapshot's elements. Returns the
     * matching element's snapshot id, or null when the target is gone
     * or ambiguous — the caller must NOT tap then (a numeric id from
     * an older snapshot points at whatever now sits at that index).
     * Match: same label (or same viewId when label blank) and centre
     * within [maxDriftPx]; exact-centre match wins ties.
     */
    fun resolveTargetId(
        target: TapTarget,
        fresh: List<Pair<Int, TapTarget>>,
        maxDriftPx: Int = 240
    ): Int? {
        val label = target.label.lowercase()
        val candidates = fresh.filter { (_, el) ->
            val sameLabel = label.isNotBlank() &&
                el.label.lowercase() == label
            val sameView = label.isBlank() && target.viewId.isNotBlank() &&
                el.viewId == target.viewId
            (sameLabel || sameView) &&
                abs(el.centerX - target.centerX) <= maxDriftPx &&
                abs(el.centerY - target.centerY) <= maxDriftPx
        }
        if (candidates.isEmpty()) return null
        val ranked = candidates.sortedBy { (_, el) ->
            abs(el.centerX - target.centerX) + abs(el.centerY - target.centerY)
        }
        // Ambiguous: two equally-near distinct elements — refuse.
        if (ranked.size > 1) {
            val d0 = abs(ranked[0].second.centerX - target.centerX) +
                abs(ranked[0].second.centerY - target.centerY)
            val d1 = abs(ranked[1].second.centerX - target.centerX) +
                abs(ranked[1].second.centerY - target.centerY)
            if (d0 == d1 && ranked[0].first != ranked[1].first) return null
        }
        return ranked.first().first
    }

    /**
     * Evidence signature of a screen: package + element labels in
     * order. Coordinates/ids are excluded (they churn on every
     * snapshot and would fake a change); a real navigation changes
     * the package or the label set.
     */
    fun screenSignature(packageName: String, labels: List<String>): String =
        packageName + "|" + labels.map { it.trim().lowercase() }
            .filter { it.isNotBlank() }.joinToString("|")

    fun screenChanged(before: String, after: String): Boolean =
        before.isNotBlank() && after.isNotBlank() && before != after

    /** Recovery instruction appended to a failed-tap summary. */
    fun tapRecoveryHint(packageName: String): String =
        if (packageName.contains("youtube", ignoreCase = true)) {
            " Dobara TAP_NODE mat karo — YouTube ke liye YOUTUBE_PLAY direct intent use karo."
        } else {
            " Wahi TAP_NODE repeat mat karo — fresh screen dekh kar dusra target/route chuno."
        }

    // ---- 3. Speak failure ----

    /**
     * Bounded fallback retry: only when no utterance audio started
     * (init/engine/connect stage) and this is the first fallback
     * attempt. Mid-utterance failure never replays from the start.
     */
    fun shouldRetryFallback(utteranceStarted: Boolean, attempt: Int): Boolean =
        !utteranceStarted && attempt < 1

    /**
     * Chat text that MUST be posted when speech failed, or null when
     * the answer is already in chat. Guarantees the answer is never
     * lost just because TTS failed or shaping dropped chatText.
     */
    fun chatGuaranteeText(
        alreadyPostedToChat: Boolean,
        chatText: String?,
        sanitized: String
    ): String? {
        if (alreadyPostedToChat) return null
        val text = chatText?.takeIf { it.isNotBlank() }
            ?: sanitized.takeIf { it.isNotBlank() }
        return text
    }

    // ---- 4. Mic consent ----

    enum class MicRestore { RESTORE, HELD_PENDING_USER, OFF, NO_PERMISSION }

    /**
     * Restore decision for persisted mic intent at service create.
     * Fresh process (no explicit user start this process) = HELD:
     * visible pending state, no listening. Same-process bounce after
     * an explicit start = RESTORE (no duplicate session: caller
     * checks the manager is not already running).
     */
    fun micRestoreDecision(
        persistedIntent: Boolean,
        userStartedThisProcess: Boolean,
        permissionGranted: Boolean
    ): MicRestore = when {
        !persistedIntent -> MicRestore.OFF
        !permissionGranted -> MicRestore.NO_PERMISSION
        userStartedThisProcess -> MicRestore.RESTORE
        else -> MicRestore.HELD_PENDING_USER
    }

    const val MIC_HELD_LINE =
        "Mic loop pehle ON tha — sunna khud shuru nahi kiya. Mic dabao to phir chalega."

    // ---- 5. Launch bounce dedupe ----

    /**
     * True when this speak-intent delivery duplicates the previous
     * one (same action + same text inside [windowMs]) — a launch
     * bounce re-send, not a new user request.
     */
    fun isDuplicateSpeakIntent(
        lastAction: String?, lastTextHash: Int, lastAtMs: Long,
        action: String, textHash: Int, nowMs: Long,
        windowMs: Long = 2_000L
    ): Boolean =
        lastAction == action && lastTextHash == textHash &&
            lastAtMs > 0L && nowMs - lastAtMs in 0..windowMs

    // ---- 6-10. Addendum 21:49 (chat export 2143) ----

    /** Screen question — answered from real state, never parked. */
    fun isScreenQuestion(text: String): Boolean {
        val t = text.lowercase()
        return ("screen" in t && listOf("kya", "dikha", "show", "ho raha", "hai").any { it in t }) ||
            "screen p kya" in t || "screen par kya" in t
    }

    /** Action commands are never live-info questions (login hijack). */
    fun isActionCommand(text: String): Boolean {
        val t = text.lowercase()
        return listOf(
            "login", "kro", "karo", "kar do", "chalao", "chala do", "kholo",
            "khol do", "banao", "bana do", "bhejo", "bhej do", "krna", "karna hai"
        ).any { it in t }
    }

    /**
     * Live-info question: train/flight/bus route+time, price,
     * weather, news, score — including Hinglish "kl kitne baje".
     * Action commands excluded first (point 9 root: "abhi"+"kya"
     * in a login command hijacked it into scraped search).
     */
    fun isLiveInfoQuestion(text: String): Boolean {
        val t = text.lowercase()
        if (isActionCommand(t) && "train" !in t && "flight" !in t) return false
        val travel = listOf("train", "flight", "bus", "rail").any { it in t }
        val travelAsk = listOf(
            "kitne baje", "kitne baze", "kab", "time", "status", "dekho",
            "batao", "se ", "ka train", "ki train"
        ).any { it in t }
        if (travel && travelAsk) return true
        val topics = listOf(
            "mausam", "weather", "news", "khabar", "samachar", "score",
            "price", "bhav", "rate kya", "latest", "taaza"
        )
        val ask = listOf("kya", "kitna", "kitne", "kab", "batao", "dekho", "?")
        return topics.any { it in t } && ask.any { it in t }
    }

    /** Honest source label — scraped is never called grounded. */
    fun sourceLabel(kind: String): String = when (kind) {
        "ai_mode" -> "Source: Google AI Mode se poochha"
        "grounded" -> "Source: Gemini grounded search se poochha"
        "hub" -> "Source: hub search se poochha"
        "scraped" -> "Source: Google search page ke scraped snippets (grounded jawab nahi hai)"
        else -> "Source: $kind"
    }

    private val SCRAPE_JUNK = listOf(
        "sign in", "ai mode", "all videos", "images forums", "search results",
        "thinking", "web results", "google search", "skip to", "cookie",
        "privacy", "terms", "advertisement", "subscribe"
    )

    /** Clean one scraped snippet; "" = junk, drop it (never show). */
    fun cleanScrapedSnippet(raw: String): String {
        var t = raw.replace(Regex("\\s+"), " ").trim()
        if (t.length < 25) return ""
        val low = t.lowercase()
        if (SCRAPE_JUNK.count { it in low } >= 2) return ""
        // Garbled transliteration dumps (mostly non-ascii fragments).
        val ascii = t.count { it.code < 128 }
        if (ascii * 2 < t.length) return ""
        for (junk in listOf("Sign in", "AI Mode", "Search Results", "Web results")) {
            t = t.replace(junk, "").replace(Regex("\\s+"), " ").trim()
        }
        return t.take(280)
    }

    // ---- 10. Slot/context memory ----

    data class Slots(
        val topic: String = "", val action: String = "",
        val from: String = "", val to: String = "", val whenText: String = "",
        val lastGoal: String = ""
    )

    fun extractSlots(text: String, previous: Slots = Slots()): Slots {
        val t = text.lowercase()
        var topic = previous.topic
        var action = previous.action
        // Specific topic generic "video" se upar (comedy video =
        // comedy, sirf video nahi).
        for (w in listOf("comedy", "gaana", "song", "kahani", "joke", "train")) {
            if (w in t) { topic = w; break }
        }
        if (topic == previous.topic && "video" in t && topic.isBlank()) {
            topic = "video"
        }
        if (listOf("chalao", "chala", "play", "bajao", "dekho", "sunao").any { it in t }) {
            action = "chalao"
        }
        val route = Regex("([a-z]+) se ([a-z]+)").find(t)
        val from = route?.groupValues?.get(1) ?: previous.from
        val to = route?.groupValues?.get(2) ?: previous.to
        val whenText = when {
            "kl" in t.split(" ") || "kal" in t -> "kal"
            "aaj" in t -> "aaj"
            else -> previous.whenText
        }
        return Slots(topic, action, from, to, whenText, text.trim())
    }

    /**
     * Follow-up that refers to remembered slots ("jo bole the",
     * "wahi chalao", "video chalao" after comedy) resolves to a
     * full goal; null = not a slot follow-up.
     */
    fun resolveSlotFollowUp(text: String, slots: Slots): String? {
        val t = text.lowercase().trim()
        val refers = listOf(
            "jo bole the", "jo bola tha", "wahi chalao", "wahi chala",
            "usi ko chalao", "jo comdy", "jo comedy"
        ).any { it in t }
        val bareVideo = t in setOf(
            "video chalao", "video chala do", "chalao", "chala do", "play karo"
        )
        if (!refers && !bareVideo) return null
        if (slots.topic.isBlank()) return null
        return "${slots.topic} video chalao"
    }
}
