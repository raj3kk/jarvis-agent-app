package com.jarvis.autonomous.agent

/**
 * 2.1.3-PRO (vc178) — Skydive-pattern P0 gaps G1-G6, pure policy.
 * Pattern samjha gaya hai, kisi product ka code/asset/UI copy nahi.
 * Safety rekha code me: sensitive (money/send/delete/security)
 * confirm kisi speed mode ya pref se band nahi hota; paisa/PIN/OTP
 * hamesha user ke haath; captcha sirf visible; mic khud nahi khulta.
 * Pure Kotlin — no Android imports.
 */
object Skydive213Policy {

    enum class SpeedMode { SAVDHAAN, AAM, TEZ }

    // G6: bol kar mode badle. Sirf "mode" shabd ke saath — aam
    // vaakya ("youtube kholo tez") mode nahi badlega.
    fun parseModeCommand(raw: String): SpeedMode? {
        val t = raw.lowercase().trim()
        if (!t.contains("mode")) return null
        return when {
            t.contains("savdhaan") || t.contains("savdhan") || t.contains("careful") -> SpeedMode.SAVDHAAN
            t.contains("tez") || t.contains("fast") -> SpeedMode.TEZ
            t.contains("aam") || t.contains("normal") -> SpeedMode.AAM
            else -> null
        }
    }

    fun modeLine(mode: SpeedMode): String = when (mode) {
        SpeedMode.SAVDHAAN -> "Savdhaan mode on — har step se pehle puchhunga aur target par ghera dikhaunga."
        SpeedMode.AAM -> "Aam mode on — aam raftaar, sensitive step par confirm."
        SpeedMode.TEZ -> "Tez mode on — raftaar tez, lekin paisa/send/delete par confirm phir bhi hoga."
    }

    /**
     * G6 confirm faisla. Sensitive = hamesha confirm (mode/pref
     * kuch bhi ho). Savdhaan = har outward step confirm.
     * Aam/Tez = sirf sensitive.
     */
    fun needsConfirm(mode: SpeedMode, sensitive: Boolean, outward: Boolean, confirmPrefOn: Boolean): Boolean {
        if (sensitive) return true
        if (mode == SpeedMode.SAVDHAAN && outward) return true
        return false
    }

    /** Outward = screen par asal badlaav wala step. */
    fun isOutwardAction(action: String): Boolean = action in setOf(
        "TAP_NODE", "TAP_XY", "LONG_PRESS_XY", "TYPE_TEXT", "SCROLL",
        "SWIPE", "MULTI_TAP", "JOYSTICK", "OPEN_APP", "BROWSER_CLICK", "PRESS_BACK", "PRESS_HOME"
    )

    fun pacingScale(mode: SpeedMode): Double = when (mode) {
        SpeedMode.SAVDHAAN -> 1.6
        SpeedMode.AAM -> 1.0
        SpeedMode.TEZ -> 0.45
    }

    /** Tez me bhi gap kabhi 120ms se kam nahi (bot-risk rekha). */
    fun scaledGapMs(baseMs: Long, mode: SpeedMode): Long =
        (baseMs * pacingScale(mode)).toLong().coerceAtLeast(120L)

    // G1: ghera kitni der dikhe tap se pehle.
    fun gheraMs(mode: SpeedMode): Long = when (mode) {
        SpeedMode.SAVDHAAN -> 700L
        SpeedMode.AAM -> 300L
        SpeedMode.TEZ -> 180L
    }

    private val SENSITIVE_SCREEN_WORDS = listOf(
        "otp", "upi pin", "enter pin", "password", "passcode",
        "verification code", "cvv", "card number", "bank account",
        "payment pin", "mpin", "secret code"
    )

    /** G1/G5: sensitive screen par ghera/annotation bhi nahi. */
    fun isSensitiveScreen(screenText: String): Boolean {
        val t = screenText.lowercase()
        return SENSITIVE_SCREEN_WORDS.any { t.contains(it) }
    }

    fun showGhera(sensitiveScreen: Boolean): Boolean = !sensitiveScreen

    const val SENSITIVE_SCREEN_LINE = "Surakshit screen hai — ghera nahi dikha raha."

    // G2: annotation note 5s, phir khud hate.
    const val ANNOTATION_MS = 5000L
    fun annotationAlive(shownAtMs: Long, nowMs: Long): Boolean =
        nowMs - shownAtMs in 0 until ANNOTATION_MS

    fun cleanNote(raw: String): String =
        raw.trim().replace(Regex("\\s+"), " ").take(80)

    // G3: stop ke baad saaf summary — kya ho chuka, kya nahi hua.
    fun stopSummary(done: List<String>, pending: String): String {
        val donePart = if (done.isEmpty()) "abhi kuch hua nahi tha"
            else "ho chuka: " + done.takeLast(3).joinToString(", ")
        val pendingPart = if (pending.isBlank()) "" else " Nahi hua: $pending."
        return "Theek hai, roka bhai — $donePart.$pendingPart"
    }

    fun isResumeCommand(raw: String): Boolean {
        val t = raw.lowercase().trim()
        return t.contains("wahi se aage") || t.contains("wahin se aage") ||
            t.contains("wahi kaam aage") || t == "aage karo" || t.contains("resume karo")
    }

    fun takeoverAsk(goal: String): String =
        "Tumne khud sambhal liya lagta hai. Kaam tha: $goal — wahi se aage karun?"

    // G4: Live sach-line — 6 asal tool, audio Google, free-tier
    // data-use, 9-min cap. Purani "koi action nahi hoga" jhooth thi.
    fun liveTruthLine(): String =
        "Live mode on hai bhai — Gemini 4 Live se seedhi awaaz me baat hogi, " +
        "samajh ke bolega. Command doge to browser me kaam bhi karvayega " +
        "(image Gemini, video Flow, live research AI Mode guest). Chhote kaam: " +
        "torch, volume, media control, Gmail padhna, Drive padhna, website check. " +
        "Paisa, send ya delete bina confirm nahi hoga. Tumhari awaaz Google ko " +
        "jaati hai; free tier par Google data sudhaar ke liye use kar sakta hai. " +
        "Ek session zyada se zyada 9 minute chalega, phir khud jud jayega."

    fun liveSettingsLine(): String =
        "ON = mic loop rukega, Gemini se seedhi awaaz me baat hogi. " +
        "Chhote tool chal sakte hain (torch/volume/media/Gmail/Drive/website check); " +
        "paisa/send/delete nahi. Awaaz Google ko jaati hai, free tier par data-use ho sakta hai. " +
        "Session cap 9 minute."

    // G5: no-store session.
    fun parseNoStoreCommand(raw: String): Boolean? {
        val t = raw.lowercase().trim()
        if (!t.contains("no-store") && !t.contains("no store") && !t.contains("nostore")) return null
        return when {
            t.contains("band") || t.contains("off") -> false
            t.contains("on") || t.contains("karo") || t.contains("chalu") -> true
            else -> null
        }
    }

    fun mayPersistChat(noStore: Boolean): Boolean = !noStore
    fun maySendOcrToHub(noStore: Boolean): Boolean = !noStore
    fun mayWriteLogText(noStore: Boolean): Boolean = !noStore

    fun noStoreOnLine(): String =
        "No-store mode on — is session me chat save nahi hogi, screen ka text hub nahi jayega, " +
        "log me sirf ginati rahegi. Band karne par saboot dunga."

    fun noStoreOffLine(droppedLogCount: Int): String =
        "No-store band — is session ka kuch rakha nahi gaya. " +
        "$droppedLogCount log line sirf ginati me gayi, text kahin save nahi hua."

    fun retentionLine(chatCount: Int, logCount: Int): String =
        "Abhi rakha hai: $chatCount chat line, $logCount log line. " +
        "Mitana ho to Settings se ek-tap saaf karo, ya no-store mode use karo."
}

/**
 * G3 instant-stop signal: gesture/type ke beech me bhi check
 * hota hai. STOP dabte hi set; naya user command clear karta hai.
 */
object StopSignal {
    @Volatile private var stopped: Boolean = false
    fun requestStop() { stopped = true }
    fun clear() { stopped = false }
    fun isStopped(): Boolean = stopped
}

/**
 * G5/G6 runtime haalat jo repository/accessibility bina prefs
 * padhe dekh sakein. Service start + toggle par prefs se set.
 */
object SessionModes213 {
    @Volatile var speedMode: Skydive213Policy.SpeedMode = Skydive213Policy.SpeedMode.AAM
    @Volatile var noStore: Boolean = false
    @Volatile var droppedLogCount: Int = 0
    /** G3 takeover: roka gaya goal, resume ke liye. */
    @Volatile var parkedGoal: String = ""
    @Volatile var lastDoneSteps: List<String> = emptyList()
    @Volatile var lastPendingStep: String = ""
}
