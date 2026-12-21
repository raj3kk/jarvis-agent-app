package com.jarvis.autonomous.agent

/**
 * 2.3.5 root fix (user phone log 2026-12-20 11:00/11:02 IST):
 *
 * 1. Video har baar FAILED human_required + purana login
 *    message repeat. Jad: video gate sirf kul loggedIn dekhta
 *    tha (2.3.4 me 3/3), Flow asal me login ho tab bhi rukta
 *    tha; Brain Test har fail par "1 minute tak try kiya"
 *    jhooth bolta tha jabki human_required turant rukta hai.
 * 2. File OK par jawab page ka kachra ("Skip to main
 *    content..."). Jad: reply extract me baseline nahi tha —
 *    purana/page-chrome text sthir hote hi naya jawab ban
 *    jata tha, chrome saaf karne wala filter file lane par
 *    laga hi nahi tha.
 * 3. Message aata hai, bolta nahi. Jad: Live transcript chat
 *    me dikhta tha par audio frame na aaye to koi awaaz
 *    nahi; kuch sach line sirf chat me jaati thi, boli nahi
 *    jaati thi; terminal speak fail par dobara koshish nahi
 *    hoti thi. Shown=spoken gate yahin bandha hai.
 *
 * Pure Kotlin — JVM test Cycle235Test me.
 */
object RootFix235 {

    // ---- 1. Video per-provider gate ----

    enum class VideoGate { TRY_FLOW, LOGIN_CHAAHIYE }

    /**
     * Video Flow se banta hai, isliye gate Flow ka hai:
     * Flow verified ho to Gemini/ChatGPT adhoora hone par bhi
     * video chalega. Purana kul-login mark ho to lane probe
     * sach batayega (loginWall par human line), yahan andha
     * rok nahi.
     */
    fun videoGate(
        verified: Set<String>,
        legacyLoggedIn: Boolean
    ): VideoGate =
        if ("Flow" in verified || legacyLoggedIn) VideoGate.TRY_FLOW
        else VideoGate.LOGIN_CHAAHIYE

    /** Video login sach line — kaun sa login, kya karna hai. */
    fun videoLoginLine(): String =
        "Video Flow se banta hai bhai, aur Flow login abhi " +
            "pakka nahi mila — isliye video ruka hai, fail " +
            "nahi hua. Pura browser khulega, Google page par " +
            "khud login karo (password/OTP/captcha tum khud, " +
            "main padhta/save karta hi nahi), ek signin se " +
            "Gemini, Flow, ChatGPT teeno jud jayenge, phir " +
            "video dobara bolo, khud bana dunga."

    /**
     * Brain Test fail line sach: human_required turant rukta
     * hai, "1 minute try" jhooth nahi. Baaki fail par asal
     * samay + try ginati.
     */
    fun brainTestFailLine(
        code: String,
        line: String,
        elapsedSec: Long,
        attempts: Int
    ): String =
        if (code in setOf(
                "human_required", "login_chahiye", "login_required"
            )
        ) {
            "⏸ Ruka hai bhai — login chahiye, isliye kaam " +
                "shuru hi nahi hua (try par samay barbaad nahi " +
                "kiya). Report me wajah save hai.\n" + line
        } else {
            "❌ FAILED — ${elapsedSec}s me $attempts try kiya, " +
                "phir bhi nahi hua bhai. Report me save kar " +
                "diya hai.\n" + line
        }

    // ---- 2. File/reply page-chrome saaf ----

    private val CHROME_LINES = setOf(
        "skip to main content", "skip to content",
        "skip to navigation", "main content",
        "sign in", "sign up", "log in", "new chat",
        "history", "settings", "help", "privacy",
        "terms", "about", "search", "menu",
        "gemini", "chatgpt", "google ai studio",
        "upgrade", "share", "copy", "like", "dislike",
        "regenerate", "edit", "more options"
    )

    private fun isChromeLine(line: String): Boolean {
        val t = line.trim().lowercase().trim('.', ':', '—', '-')
        if (t.isEmpty()) return true
        if (t in CHROME_LINES) return true
        if (t.startsWith("skip to ")) return true
        return false
    }

    /**
     * Page chrome line hatao, asal jawab rakho. Sirf jaani
     * hui chrome line jaati hai — jawab ki line kabhi nahi
     * (image/chat guest rasta todo mat wala niyam).
     */
    fun cleanChrome(text: String): String =
        text.lines()
            .filterNot { isChromeLine(it) }
            .joinToString("\n")
            .trim()

    /** Pura text chrome hi hai = jawab nahi aaya, intezaar karo. */
    fun isChromeOnly(text: String): Boolean =
        text.isNotBlank() && cleanChrome(text).isBlank()

    /**
     * Baseline (send se pehle page par pada purana jawab)
     * naya jawab nahi hai. Chrome saaf karke barabar ho to
     * purana hai; naya text baseline se aage badha ho to
     * naya hissa hi jawab hai.
     */
    fun newReplyOnly(text: String, baseline: String): String {
        val clean = cleanChrome(text)
        val base = cleanChrome(baseline)
        if (clean.isBlank()) return ""
        if (base.isBlank()) return clean
        if (clean == base) return ""
        if (clean.startsWith(base)) {
            return clean.removePrefix(base).trim()
        }
        return clean
    }

    // ---- 3. Shown = spoken gate ----

    /**
     * Live turn khatm: transcript dikha par audio frame ek
     * bhi nahi aaya = munh chup tha. Tab wahi line Swara se
     * bolo — dikha wahi bola, chup kabhi nahi.
     */
    fun liveTurnNeedsSwara(
        outputTranscript: String,
        audioBytesThisTurn: Long
    ): Boolean =
        outputTranscript.isNotBlank() && audioBytesThisTurn <= 0L

    fun liveNoAudioLine(): String =
        "Live se awaaz nahi aayi bhai, isliye wahi baat " +
            "Swara se bol raha hun — chup nahi rahunga."

    /**
     * Terminal speak fail ho to ek dobara koshish (taaza
     * socket/queue) — uske baad hi sach note. Dobara se
     * zyada nahi, loop nahi.
     */
    fun shouldRetrySpeak(
        terminal: Boolean,
        alreadyRetried: Boolean,
        spoken: Boolean
    ): Boolean = terminal && !alreadyRetried && !spoken

    /** 2.4.6 epoch-drain jad: STOP se drop hui line retry
     * kabhi nahi — retry naya epoch pakad kar STOP ke baad
     * purani line bol deti thi. Drop = sach note, retry band. */
    fun shouldRetrySpeak246(
        terminal: Boolean,
        alreadyRetried: Boolean,
        spoken: Boolean,
        stopDropped: Boolean
    ): Boolean =
        shouldRetrySpeak(terminal, alreadyRetried, spoken) &&
            !stopDropped

    fun stopDropNote246(): String =
        "STOP se ye line boli nahi gayi bhai, chat me hai."
}
