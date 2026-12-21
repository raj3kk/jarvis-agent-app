package com.jarvis.autonomous.agent

/** 2.4.7 R7 move-only: Engine se pure reply-token helpers
 * alag file me, vyavhaar bilkul wahi (exact shabdon sahit). */
object ReplyTokens247 {
    val NEGATION_TOKENS = setOf(
        "nahi", "nahin", "nhi", "no", "never", "not", "mat", "mt",
        "dont", "don't", "na", "kabhi"
    )

    /** Lowercase + punctuation-stripped tokens ("don't" -> "dont"). */
    fun replyTokens(reply: String): List<String> =
        reply.lowercase().replace(Regex("[^a-z ]"), " ")
            .split(" ").filter { it.isNotBlank() }

    /** True when the reply contains ANY negation token. A negated
     *  reply must NEVER confirm (A-C1) — checked before every
     *  affirmative test in this file. */
    fun containsNegation(reply: String): Boolean =
        replyTokens(reply).any { it in NEGATION_TOKENS }

    fun isDeclineReply(reply: String): Boolean {
        val lower = reply.lowercase().trim()
        if (containsNegation(reply)) return true
        return lower in setOf(
            "rehne do", "rehne de", "rehene do", "chhodo", "chhod do",
            "cancel", "band karo", "ruk ja", "ruko", "bas kar"
        )
    }

    /** Negation-aware yes: affirmative words AND no negation token.
     *  "mat bhejo" contains "bhej" but is a NO, never a yes. */
    fun isYesReply(reply: String): Boolean {
        if (reply.isBlank() || containsNegation(reply)) return false
        val lower = reply.lowercase()
        return lower.contains("haan") || lower.contains("yes") ||
            lower.contains("chalao") || lower.contains("play") ||
            lower.contains("bajao") || lower.contains("bhej") ||
            lower.contains("send") || lower.contains("khol do") ||
            lower.contains("dikhao") || lower.trim() == "ok"
    }


    fun isAffirmativeReply(lower: String): Boolean {
        // A-C1: any negation token vetoes, even next to a yes-word
        // ("haan nahi", "yes mat karo" are NOT approvals).
        if (containsNegation(lower)) return false
        // Deliberately narrow: a bare "khol" must NOT count, or a
        // fresh command like "youtube kholo" would be misread as
        // approval for a pending page. Only standalone yes-words
        // and explicit "khol do / dikhao" answers approve.
        // 1.33.0: "kro" / "karo" / "kar do" ARE approvals — a bare
        // imperative with no object ("kro" = do it) cannot name a
        // fresh command the way "youtube kholo" can, so it cannot
        // be misread. The recording (2026-12-06) proves the old
        // list dropped the user's "kro" to the search offer and
        // the turn died silently.
        val t = lower.trim()
        return t == "haan" || t == "yes" || t == "ok" ||
            t.startsWith("haan ") || t.startsWith("yes ") ||
            t == "kro" || t == "karo" || t == "kar" ||
            // 1.33.2 (J3): "karlo" (one word) is the same yes.
            t == "karlo" ||
            t.startsWith("kro ") || t.startsWith("karo ") ||
            t == "chalo" || t.startsWith("chalo ") ||
            t == "do it" ||
            t.contains("kar do") || t.contains("kr do") ||
            t.contains("kar lo") || t.contains("theek hai karo") ||
            t.contains("search karo") ||
            t.contains("khol do") || t.contains("dikhao")
    }
}
