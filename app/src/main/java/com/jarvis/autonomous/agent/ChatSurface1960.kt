package com.jarvis.autonomous.agent

/**
 * 1.96.0-PRO (vc161) — chat-show vs background (user 2026-12-12
 * 12:16 IST, 11 points word-by-word).
 *
 * ROOT: the speak choke was strong (TalkerReplyPolicy
 * .isInternalLine — JSON/URL/snake_case/internal never spoken)
 * but the chat choke was weak (ChatLoopGuard.shapeChatLine
 * blocked ~9 patterns, everything else verbatim). So Jarvis
 * spoke a little and chat showed a lot: plans, tool output,
 * subagent discussion, step lists, raw errors.
 *
 * This engine is the ONE surface rule for both:
 *  - USER line (result / question / blocker / confirmation)
 *    -> chat, and the same words are spoken.
 *  - DETAIL line (list / table / link the user needs)
 *    -> chat; spoken as summary + pointer (reading a list or
 *    a URL aloud is not suitable for the user).
 *  - INTERNAL line (system / plan / tool / subagent / JSON /
 *    code / stack / raw error / step narration)
 *    -> background only (execution log / Diagnostics tab),
 *    never chat, never spoken. Nothing is lost (U6).
 * Ack/process openers are stripped from BOTH surfaces, so
 * spoken == shown by construction (U1/U3), with only the
 * DETAIL/LINK and TTS word-shaping exceptions.
 *
 * Pure Kotlin, no Android imports — JVM-tested.
 */
object ChatSurface1960 {

    enum class LineKind { USER, DETAIL, INTERNAL }

    data class Shaped(
        /** Text for chat, null = post nothing. */
        val chatText: String?,
        /** Internal remainder for the background log ("" = none). */
        val backgroundText: String,
        /** Text to speak, null = say nothing. Equals chatText
         *  except DETAIL/LINK lines (summary + pointer). */
        val spokenText: String?
    )

    /** Chat carries one clean answer, not a dump. */
    const val CHAT_MAX_CHARS = 1500
    const val DETAIL_POINTER =
        "Baaki detail background me rakhi hai — bolo to yahin dikha dunga."
    const val DETAIL_SPOKEN_POINTER = "Detail chat me hai, bhai."

    private val INTERNAL_PATTERNS = listOf(
        Regex("""^\s*(\[|\{)"""),
        Regex("""```"""),
        Regex("""\b(subagent|sub-agent|delegate|executor|tool[_ ]?call|function[_ ]?call)\b""", RegexOption.IGNORE_CASE),
        Regex("""^\s*(system|plan|thinking|thought|reasoning|tool|action|observation|debug|trace|log)\b.*[:\-]""", RegexOption.IGNORE_CASE),
        // 2.0.1: generic plan card + resume/process narration
        // kabhi chat/speak nahi (export: Plan (rev 1) har baar).
        Regex("""^\s*plan\s*\(rev""", RegexOption.IGNORE_CASE),
        Regex("""^\s*(resume kar raha|pichla kaam dobara|pehla kaam rok diya|browsing ruk gaya|screen off hai|adhure kaam \(force stop)""", RegexOption.IGNORE_CASE),
        Regex("""^\s*step\s*\d+\s*[:\-]\s*([A-Z][A-Z_]{2,}|tap|click|batch|scroll)\b""", RegexOption.IGNORE_CASE),
        Regex("""\b(system prompt|chain of thought|scratchpad)\b""", RegexOption.IGNORE_CASE),
        Regex("""\bcat-[a-z0-9]+(-[a-z0-9]+)*\b"""),
        Regex("""\b[A-Z][A-Z0-9]+(_[A-Z0-9]+)+\b"""),
        Regex("""\b[a-z]+(_[a-z0-9]+){2,}\b"""),
        Regex("""(\.kt\b|\.java\b|/data/data/|at com\.|caused by|exception|stack trace|nullpointer)""", RegexOption.IGNORE_CASE),
        Regex("""\b(http\s*\d{3}|error code\s*\d+|api error|ms=|\d+\s*ms\b)""", RegexOption.IGNORE_CASE),
        Regex("""\b(shizuku|webview|dwebview|dsbridge|keystore|foreground service|watchdog|fcm)\b""", RegexOption.IGNORE_CASE),
        Regex("""querySelector|function\s*\(|=>|console\.log"""),
        Regex("""^\s*\|?[\s:|-]{5,}\|?\s*$"""),
        Regex("""\b(token|api[_ ]?key|secret)\s*[:=]""", RegexOption.IGNORE_CASE)
    )

    private val ACK_SENTENCE = Regex(
        """^\s*(haan bhai[, ]*)?(ho raha hai|soch raha hoon|check kar raha hoon|dekh raha hoon|ek minute rukho|theek hai aage badh raha hoon)([.!…,—-]+|\s*$)""",
        RegexOption.IGNORE_CASE
    )

    private val URL = Regex("""https?://\S+""")

    /** Classify one line. DETAIL = user-needed list/table/link. */
    fun classifyLine(line: String): LineKind {
        val t = line.trim()
        if (t.isBlank()) return LineKind.INTERNAL
        // A line that is only a URL (or label + URL) is a link
        // the user may need — DETAIL, not internal dump.
        val withoutUrl = URL.replace(t, "").trim().trim(':', '-', '—')
        if (URL.containsMatchIn(t) && withoutUrl.length <= 60 &&
            !INTERNAL_PATTERNS.any { it.containsMatchIn(withoutUrl) }
        ) return LineKind.DETAIL
        if (INTERNAL_PATTERNS.any { it.containsMatchIn(t) }) return LineKind.INTERNAL
        // JSON-ish sentence: braces + quoted keys.
        if (t.contains('{') && t.contains('}') && t.contains('"')) return LineKind.INTERNAL
        // key=value dump (3+ pairs) is machine output.
        if (Regex("""\b\w+=\S+""").findAll(t).count() >= 3) return LineKind.INTERNAL
        // List / table rows the user asked to see.
        if (Regex("""^\s*([-*•]|\d+[.)])\s+\S""").containsMatchIn(t)) return LineKind.DETAIL
        if (t.count { it == '|' } >= 2) return LineKind.DETAIL
        return LineKind.USER
    }

    /**
     * Shape one Jarvis message for chat + speech + background.
     * Internal lines go to [Shaped.backgroundText]; user/detail
     * lines form the chat text (capped, excess to background
     * with a pointer); spoken equals chat except detail/link
     * lines collapse to a pointer.
     */
    fun shape(message: String): Shaped {
        // 2.0.1: pura message process narration hai to pura
        // background — line-by-line me dusri line bach jati thi.
        if (ResumeGate2010.isProcessNarration(message)) {
            return Shaped(null, message.trim(), null)
        }
        val rawLines = message.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (rawLines.isEmpty()) return Shaped(null, "", null)
        val chatLines = ArrayList<String>()
        val background = ArrayList<String>()
        var hasDetail = false
        for (line in rawLines) {
            when (classifyLine(line)) {
                LineKind.INTERNAL -> background.add(line)
                LineKind.DETAIL -> { chatLines.add(line); hasDetail = true }
                LineKind.USER -> chatLines.add(stripAck(line))
            }
        }
        val kept = chatLines.filter { it.isNotBlank() }
        if (kept.isEmpty()) {
            return Shaped(null, background.joinToString("\n"), null)
        }
        var chat = kept.joinToString("\n")
        if (chat.length > CHAT_MAX_CHARS) {
            val cut = chat.lastIndexOf('\n', CHAT_MAX_CHARS)
                .takeIf { it > CHAT_MAX_CHARS / 2 } ?: CHAT_MAX_CHARS
            background.add(chat.substring(cut).trim())
            chat = chat.substring(0, cut).trim() + "\n" + DETAIL_POINTER
            hasDetail = true
        }
        val spoken = if (!hasDetail) {
            chat.replace("\n", " ")
        } else {
            val userPart = kept
                .filter { classifyLine(it) == LineKind.USER }
                .joinToString(" ")
            when {
                userPart.isBlank() -> DETAIL_SPOKEN_POINTER
                chat.contains(DETAIL_POINTER) -> "$userPart $DETAIL_POINTER"
                else -> "$userPart $DETAIL_SPOKEN_POINTER"
            }
        }
        return Shaped(chat, background.joinToString("\n"), spoken)
    }

    /** Strip a leading ack/process sentence (both surfaces). */
    fun stripAck(line: String): String {
        var out = line.trim()
        // Only strip when real content follows, or the whole
        // line is ack (then it becomes blank = suppressed).
        out = ACK_SENTENCE.replace(out, "").trim()
        if (out.isNotBlank()) out = out.replaceFirstChar { it.uppercaseChar() }
        return out
    }

    /**
     * Clean one-line progress summary for home/HUD. Internal
     * step text never reaches the user; it maps to a plain
     * "what is happening" line instead.
     */
    fun progressSummary(raw: String): String {
        val t = raw.trim()
        if (t.isBlank()) return "Kaam chal raha hai"
        if (classifyLine(t) == LineKind.USER && t.length <= 80 &&
            !URL.containsMatchIn(t)
        ) return stripAck(t).ifBlank { "Kaam chal raha hai" }
        val lower = t.lowercase()
        return when {
            "browser" in lower || "page" in lower || "site" in lower ->
                "Website par kaam chal raha hai"
            "search" in lower || "khoj" in lower || "dhoondh" in lower ->
                "Jaankari dhoondh raha hoon"
            "form" in lower -> "Form bharne ka kaam chal raha hai"
            "call" in lower -> "Call ka kaam chal raha hai"
            "file" in lower || "download" in lower -> "File ka kaam chal raha hai"
            "login" in lower -> "Login ka kaam chal raha hai"
            else -> "Kaam chal raha hai"
        }
    }
}
