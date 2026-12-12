package com.jarvis.autonomous.agent

/**
 * 2.0.1-PRO (vc166) — resume/repeat jaal jad fix.
 * User order 2026-12-12 19:55 IST (export 1957): app khole to
 * Jarvis CHUP; purana kaam sirf explicit bolne par; user ke naam
 * se message kabhi inject nahi; ek baat ek baar.
 *
 * Pure Kotlin, no Android imports — JVM regression-tested on the
 * exact export pattern (har ~15 min "flow99 p Kro login" You:
 * bankar khud bhejta tha).
 */
object ResumeGate2010 {

    enum class Trigger { FGS_START, STALL_TICK, SCHEDULE, EXPLICIT_USER, WORK_TAB_TAP }

    /** Auto-resume kabhi nahi. Sirf user ka explicit order/tap. */
    fun resumeAllowed(trigger: Trigger): Boolean =
        trigger == Trigger.EXPLICIT_USER || trigger == Trigger.WORK_TAB_TAP

    private fun norm(text: String): String =
        text.lowercase().replace(Regex("[^\\p{L}\\p{M}\\p{N} ]"), " ")
            .replace(Regex("\\s+"), " ").trim()

    private val RESUME_PHRASES = listOf(
        "resume karo", "resume kar", "resume", "aage badhao", "aage badha",
        "dobara shuru karo", "dobara shuru", "phir se shuru", "jaari rakho",
        "adhure kaam resume", "purana kaam aage", "ye kaam tha",
        "is kaam ko aage", "isko aage badhao", "use aage badhao",
        "wahi kaam aage", "pichla kaam aage", "pichla kaam resume"
    )

    /**
     * True sirf jab user saaf resume bole. Greeting, naya kaam,
     * sawal — kabhi resume nahi (hijack band).
     */
    fun explicitResumeRequested(text: String): Boolean {
        val n = norm(text)
        if (n.isBlank()) return false
        if (ChatLoopGuard.isNonResumableGoal(n) && !n.contains("resume")) return false
        // "resume" akela shabd bhi explicit hai; lekin kisi naye
        // kaam ke beech ka shabd ("resume banao" = CV) nahi.
        if (n.contains("resume banao") || n.contains("resume bana") ||
            n.contains("resume likho") || n.contains("cv banao")
        ) return false
        return RESUME_PHRASES.any { n == it || n.contains(it) }
    }

    private val ADHURE_QUERY = listOf(
        "adhure kaam batao", "adhure kaam kya", "adhure kaam list",
        "adhure kaam dikhao", "adhura kaam batao", "kaun se kaam adhure",
        "kya kya adhura", "adhure kaam hai", "adhure kaam hain"
    )

    /** Adhure kaam ki jaankari sirf user puche tab. */
    fun adhureQueryRequested(text: String): Boolean {
        val n = norm(text)
        if (explicitResumeRequested(n)) return false
        return ADHURE_QUERY.any { n.contains(it) } ||
            (n.contains("adhure kaam") && (n.contains("bata") || n.contains("kya") || n.contains("dikha")))
    }

    /** FAILED/PARKED purane record auto-archive (jaal ka khana band). */
    const val FAILED_ARCHIVE_AFTER_MS = 24L * 60L * 60L * 1000L

    fun shouldAutoArchive(status: String, updatedAtMs: Long, nowMs: Long): Boolean {
        if (status != "FAILED" && status != "PARKED") return false
        if (updatedAtMs <= 0L) return true
        return nowMs - updatedAtMs > FAILED_ARCHIVE_AFTER_MS
    }

    /**
     * Process/resume narration jo chat/speak me kabhi nahi jaani
     * chahiye — result/sawal/blocker hi user ko dikhega.
     */
    fun isProcessNarration(message: String): Boolean {
        val t = message.trim()
        return t.startsWith("Resume kar raha hoon") ||
            t.startsWith("Resume:") ||
            t.startsWith("Pichla kaam dobara shuru") ||
            t.startsWith("Pichla kaam beech me ruk") ||
            t.startsWith("Skill dobara shuru") ||
            t.startsWith("Adhure kaam (Force Stop") ||
            t.startsWith("Plan (rev") ||
            t.startsWith("Pehla kaam rok diya") ||
            t.contains("Pehla kaam '") && t.contains("ruk gaya hai") ||
            t.startsWith("Browsing ruk gaya") ||
            t.startsWith("Screen off hai") ||
            t.contains("follow-up queue me daal diya") ||
            t.startsWith("Queued follow-up") ||
            t.startsWith("Pehle wale kaam ka jawab chahiye")
    }

    fun isAccessibilityLecture(message: String): Boolean =
        message.contains("Accessibility service band hai") ||
            message.contains("Accessibility band hai") ||
            message.contains("Screen nahi dekh pa raha hoon")

    const val ACCESSIBILITY_LINE =
        "Screen nahi dekh pa raha hoon — Accessibility band hai. " +
            "Settings se ON karo to screen wala kaam kar dunga; " +
            "website ka kaam browser se ho jayega."

    /** Chat title display: ek line, bounded — pura screen kabhi nahi. */
    const val TITLE_MAX_CHARS = 28

    fun displayTitle(title: String): String {
        val clean = title.replace(Regex("\\s+"), " ").trim()
        if (clean.length <= TITLE_MAX_CHARS) return clean
        return clean.take(TITLE_MAX_CHARS - 1).trimEnd() + "…"
    }
}
