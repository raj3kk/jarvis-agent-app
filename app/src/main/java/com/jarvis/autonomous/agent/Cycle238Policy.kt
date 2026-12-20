package com.jarvis.autonomous.agent

/**
 * 2.3.8-PRO vc188 — remove + fasna-fix policy (pure, testable).
 * Har policy ka asal caller hai; caller-0 = tick nahi (probe gate).
 * Delivered != phone-verified.
 */

/** L4/R5: login gate sach. human_required par pehle bacha hua
 * alternative (guest/dusra mode) chalega; signin screen sirf tab
 * jab koi alternative na bache. Captcha par signin screen kabhi
 * nahi — captcha browser me visible solve hoga. */
object LoginGate238 {
    enum class Faisla { TRY_ALTERNATIVE, OPEN_SIGNIN_ONCE, CAPTCHA_VISIBLE, NONE }

    /** alternativeGuestBacha = login atke par bina-login guest
     * rasta bacha hai. Guest khud human de to dusra guest nahi
     * ghumega (captcha baar-baar bulana band, G-11 kayam). */
    fun faisla(code: String, wajah: String, alternativeGuestBacha: Boolean): Faisla {
        val c = code.trim().lowercase()
        if (c !in setOf("human_required", "login_chahiye", "login_required")) {
            return Faisla.NONE
        }
        // Checker 2.3.8 Bug-1: generic template "(password/
        // OTP/captcha tum khud...)" asal captcha nahi hai —
        // us par signin rokna video login ko hamesha fasata
        // tha. Sirf asal captcha phrases pehchano.
        val w = wajah.lowercase()
        if (listOf(
                "captcha hai", "captcha aaya", "captcha dobara",
                "captcha wala", "captcha required",
                "captcha detected", "captcha dikh"
            ).any { it in w }
        ) {
            return Faisla.CAPTCHA_VISIBLE
        }
        return if (alternativeGuestBacha) Faisla.TRY_ALTERNATIVE
        else Faisla.OPEN_SIGNIN_ONCE
    }

    /** Checker re-gate residual bypass jad-band: login human
     * atka to bache raste me login kabhi nahi bachega — chahe
     * guest alternative quota fail ho, khaali (empty) jawab de,
     * ya remaining kram me login guest se pehle khada ho.
     * Caller BrainAdapter har kadam (TRY_ALTERNATIVE, empty,
     * failure, loop-top) par yahi filter lagata hai. */
    fun bacheRaste(
        remaining: List<BrainAttempt>,
        humanLoginAtka: Boolean,
    ): List<BrainAttempt> =
        if (humanLoginAtka) remaining.filter { it.mode == "guest" }
        else remaining

    fun sachLine(f: Faisla): String = when (f) {
        Faisla.TRY_ALTERNATIVE ->
            "Login wala rasta atka bhai — bina login wala dusra rasta khud try kar raha hoon."
        Faisla.OPEN_SIGNIN_ONCE ->
            "Is kaam ko login chahiye bhai — full-screen browser khul raha hai, " +
                "khud sign in karo (password/OTP/captcha tum khud doge), phir wahi kaam chalega."
        Faisla.CAPTCHA_VISIBLE ->
            "Captcha aaya hai bhai — browser me dikh raha hai, tum khud solve karo, main chupke se kabhi nahi karta."
        Faisla.NONE -> ""
    }
}

/** L4: WAITING_USER park se pehle kram — retry, helper,
 * alternative, tab sach blocker/park. Park aakhri kadam hai. */
object Park238 {
    enum class Kadam { RETRY, HELPER, ALTERNATIVE, PARK_SACH }

    fun aglaKadam(
        attempts: Int,
        helperTried: Boolean,
        alternativeBacha: Boolean,
        humanChahiye: Boolean,
    ): Kadam = when {
        humanChahiye && alternativeBacha -> Kadam.ALTERNATIVE
        humanChahiye -> Kadam.PARK_SACH
        attempts < 2 -> Kadam.RETRY
        !helperTried -> Kadam.HELPER
        alternativeBacha -> Kadam.ALTERNATIVE
        else -> Kadam.PARK_SACH
    }
}

/** R2: ek hi fallback kram — Live Achernar primary, phir Swara,
 * phir system awaaz. Chup kabhi nahi: sab fail to wajah wali
 * line chat me jayegi (caller VoiceManager). */
object EkFallback238 {
    enum class Rasta { LIVE_ACHERNAR, SWARA, SYSTEM, CHUP_WAJAH_LINE }

    fun rasta(liveOk: Boolean, swaraOk: Boolean, systemOk: Boolean): Rasta = when {
        liveOk -> Rasta.LIVE_ACHERNAR
        swaraOk -> Rasta.SWARA
        systemOk -> Rasta.SYSTEM
        else -> Rasta.CHUP_WAJAH_LINE
    }

    fun wajahLine(liveWajah: String, swaraWajah: String): String =
        "Bhai, awaaz abhi nahi nikal payi — jawab upar likha hai. " +
            "Live: ${liveWajah.ifBlank { "jawab nahi aaya" }}; " +
            "fallback: ${swaraWajah.ifBlank { "awaaz band ho gayi" }}. " +
            "Dobara bolo, main phir bolne ki koshish karunga."
}

/** L3: memory export — user ke haath me, share chooser se.
 * Sirf wahi jo Memory screen par dikhta hai; key/password/
 * OTP kabhi export me nahi (builder me jagah hi nahi). */
object MemoryExport238 {
    fun banao(
        summaries: List<Pair<String, String>>,
        facts: List<String>,
        dateLine: String,
    ): String = buildString {
        appendLine("Jarvis meri yaad — export ($dateLine)")
        appendLine("Ye sirf tumhare phone ki yaad hai. Key/password/OTP isme kabhi nahi hota.")
        appendLine()
        appendLine("== Chat-summary yaadein (${summaries.size}) ==")
        if (summaries.isEmpty()) appendLine("(khaali)")
        summaries.forEach { (id, text) -> appendLine("- [$id] $text") }
        appendLine()
        appendLine("== Fact (${facts.size}) ==")
        if (facts.isEmpty()) appendLine("(khaali)")
        facts.forEach { appendLine("- $it") }
    }
}

/** L3: support app ke andar — sandesh app me banta/save hota
 * hai, bhejna user ke share tap se. Backend jawab ka jhootha
 * daava nahi: sach line saaf kehti hai. */
object Support238 {
    fun sandesh(samasya: String, version: String, dateLine: String): String =
        "Jarvis support — $dateLine\nVersion: $version\nSamasya: ${samasya.trim()}"

    fun sachLine(): String =
        "Sandesh app me save ho gaya bhai. Bhejne ke liye Share dabao — " +
            "jawab app ke andar aane wala system abhi nahi hai, ye sach hai."
}

/** L3: battery idle-zero — poll/ticker sirf kaam chalte hue.
 * Idle par fetch/poll zero; wake-lock kaam ke bina nahi. */
object IdleZero238 {
    fun pollChale(workRunning: Boolean, userNeDekha: Boolean): Boolean =
        workRunning || userNeDekha

    fun sachLine(): String =
        "Kaam na chale to Jarvis peeche fetch/poll nahi karta — battery idle par zero kharch ka yahi sach hai."
}
