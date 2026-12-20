package com.jarvis.autonomous.agent

/**
 * 2.0.6-PRO (vc171) — Brain training policy (pure, deterministic).
 * Design: work/BRAIN_TRAINING_PACK_2.0.6.md. Pattern sirf seed nahi,
 * raasta ye policy chalati hai: kaam pehchanna, login kab mangna,
 * selfHelp kab, personal detail Brain se pehle saaf, user line jaanch.
 * Guide takraav sach: HUD one-time signin author ka naya niyam hai
 * (guide R1 se alag, APP_NOTES me darj); chat me password/OTP phir
 * bhi kabhi nahi — sirf full-screen signin, save kabhi nahi.
 */
object BrainTrainPolicy {

    enum class SelfHelpKind { BROWSER_STUCK, UNKNOWN_STATE, CHAT_FAIL, LOGIN_OTP_CAPTCHA }

    private fun norm(text: String): String =
        " " + text.lowercase().replace(Regex("[^a-z0-9\u0900-\u097F ]"), " ")
            .replace(Regex("\\s+"), " ").trim() + " "

    private fun has(n: String, vararg phrases: String): Boolean =
        phrases.any { n.contains(it) }

    /** Kaam pehchano — pehla match jeetega, match na ho to CHAT. */
    fun classify(text: String, hasFile: Boolean = false): BrainWork {
        val n = norm(text)
        if (hasFile) return BrainWork.FILE
        if (isLocalClockAsk(text)) return BrainWork.CHAT // caller local clock se dega
        return when {
            has(n, "video banao", "video bana", "reel banao", "animation banao",
                "video generate", "video banado", "clip banao") -> BrainWork.VIDEO
            has(n, "photo banao", "image banao", "picture banao", "poster banao",
                "dp banao", "tasveer banao", "photo bana", "image bana") -> BrainWork.IMAGE
            has(n, "is file", "is pdf", "ye document", "document padho",
                "file me kya", "pdf me kya") -> BrainWork.FILE
            has(n, "aaj ka", "abhi ka", "latest", "khabar", "mausam abhi",
                "bhav", "rate kya", "score", "train abhi", "aaj ki") -> BrainWork.LIVE_INFO
            has(n, "website banao", "site chahiye", "web page", "landing page",
                "website bana") -> BrainWork.WEBSITE
            has(n, "code likho", "code fix", "bug fix", "program likho",
                "script likho", "app ka code", "code banao") -> BrainWork.CODE
            has(n, "business plan", "roadmap", "long term", "mahine bhar",
                "plan banao") -> BrainWork.LONGTERM
            has(n, "details nikalo", "naam number nikalo", "is text se",
                "is page se") -> BrainWork.DETAILS
            has(n, "research karo", "pata karo", "compare karo",
                "kyun hota hai", "gehri jaankari") -> BrainWork.RESEARCH
            has(n, "torch", "app kholo", "call karo", "tap karo",
                "video chalao", "video kholo", "youtube chalao",
                "photo bhejo", "photo dikhao") -> BrainWork.EXECUTOR
            else -> BrainWork.CHAT
        }
    }

    fun isLocalClockAsk(text: String): Boolean {
        val n = norm(text)
        return has(n, "date kya", "aaj ki date", "time kya", "samay kya",
            "din kya", "tarikh kya") && !has(n, "bhav", "khabar", "mausam")
    }

    /** Login line throttle: 12h me dobara nag nahi; user khud maange to chalegi. */
    fun shouldAskLogin(
        work: BrainWork,
        allFailed: Boolean,
        lastAskMs: Long,
        nowMs: Long,
        userAskedLoginWork: Boolean = false
    ): Boolean {
        if (!allFailed && !userAskedLoginWork) return false
        if (userAskedLoginWork) return true
        if (work != BrainWork.VIDEO && lastAskMs > 0 &&
            nowMs - lastAskMs < 12 * 60 * 60_000L) return false
        return true
    }

    fun selfHelpAllowed(kind: SelfHelpKind, alreadyTried: Boolean): Boolean =
        !alreadyTried && (kind == SelfHelpKind.BROWSER_STUCK ||
            kind == SelfHelpKind.UNKNOWN_STATE)

    private val KEY_RE = Regex("(AIza[0-9A-Za-z_\\-]{20,}|AQ\\.[0-9A-Za-z_\\-]{20,})")
    private val OTP_RE = Regex("(?i)(otp|code)\\D{0,12}(\\d{4,8})")
    private val PASS_RE = Regex("(?i)(password|passwd|pwd)\\s*(hai|is|:|=)?\\s*\\S+")
    private val PHONE_RE = Regex("(?<!\\d)(\\+91[\\s-]?)?[6-9]\\d{9}(?!\\d)")
    private val EMAIL_RE = Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}")
    private val AADHAAR_RE = Regex("(?<!\\d)\\d{4}\\s?\\d{4}\\s?\\d{4}(?!\\d)")
    private val PAN_RE = Regex("(?i)(?<![A-Z0-9])[A-Z]{5}\\d{4}[A-Z](?![A-Z0-9])")

    data class Redacted(val text: String, val hadSecret: Boolean)

    /**
     * Brain prompt se pehle saaf. DETAILS kaam me user ka diya text hi
     * kaam hai — wahan phone/email rehne do, par password/OTP/key
     * phir bhi kabhi nahi.
     */
    fun redactForBrain(text: String, work: BrainWork = BrainWork.CHAT): Redacted {
        var out = text
        var secret = false
        for (re in listOf(KEY_RE, PASS_RE)) {
            if (re.containsMatchIn(out)) { secret = true; out = re.replace(out, "[chhupaya]") }
        }
        if (OTP_RE.containsMatchIn(out)) {
            secret = true
            out = OTP_RE.replace(out) { it.groupValues[1] + " [chhupaya]" }
        }
        if (work != BrainWork.DETAILS) {
            out = PHONE_RE.replace(out, "[number chhupaya]")
            out = EMAIL_RE.replace(out, "[email chhupaya]")
            out = AADHAAR_RE.replace(out, "[chhupaya]")
            out = PAN_RE.replace(out, "[chhupaya]")
        }
        return Redacted(out, secret)
    }

    fun secretInChatLine(): String =
        "Ye chat me mat bhejo bhai — password/OTP sirf login screen ya " +
            "pura browser wali login screen me khud dalo, main chat me kabhi nahi leta aur save bhi nahi karta."

    private val PROVIDER_WORDS = listOf(
        "chatgpt", "gemini", "flow", "ai mode", "aimode", "provider chuno",
        "dusra provider", "mode login karo", "guest mode", "login mode"
    )

    /** User line me provider/mode/code naam nahi (switching na dikhe). */
    fun userLineSafe(line: String): Boolean {
        val n = line.lowercase()
        return PROVIDER_WORDS.none { n.contains(it) } &&
            !Regex("\\b(quota_exceeded|human_required|kill_switch|lane_busy|bad_request|provider_unavailable)\\b")
                .containsMatchIn(n)
    }

    /** SDK wajah ko user ke liye saaf karo — provider naam hatao, sach rakho. */
    fun sanitizeWajah(wajah: String): String {
        var w = redactForBrain(wajah).text.trim()
        for (word in listOf("ChatGPT", "Gemini", "AI Mode", "aimode", "Flow")) {
            w = w.replace(Regex("(?i)\\b" + Regex.escape(word) + "\\b"), "Brain")
        }
        w = w.replace(Regex("(?i)\\b(guest|login) mode\\b"), "mode")
        return w.take(160)
    }

    /** Idempotency/dedupe key — wahi kaam do baar quota nahi jalayega. */
    fun dedupeKey(work: BrainWork, prompt: String): String =
        work.name + "|" + prompt.trim().lowercase().hashCode().toString(16) +
            "|" + prompt.trim().length
}
