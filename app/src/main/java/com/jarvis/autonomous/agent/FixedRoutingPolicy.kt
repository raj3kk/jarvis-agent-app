package com.jarvis.autonomous.agent

/**
 * 2.3.0 — Routing pakki (user order 2026-12-19 21:29 IST):
 * "pura browser work kare, sara kuch sirf browser par;
 * search result wala sirf image/video/live research ke liye ho;
 * live research AI Mode guest fix, video Flow fix, image Gemini fix."
 * Fix kaam par provider badalna mana hai — fail ho to usi lane me
 * dobara/helper/alternative, chhupa switch kabhi nahi. Provider
 * badalna ho to wajah saaf bol ke, user ke saamne.
 */
object FixedRoutingPolicy {

    /** Fix kaam -> ekmatra provider. Baaki kaam khula routing. */
    fun fixedProvider(work: BrainWork): String? = when (work) {
        BrainWork.IMAGE -> "gemini"
        BrainWork.VIDEO -> "flow"
        BrainWork.LIVE_INFO -> "aimode"
        else -> null
    }

    fun isFixed(work: BrainWork): Boolean = fixedProvider(work) != null

    /** Search-result wala rasta sirf in teeno ke liye. */
    fun searchResultAllowed(work: BrainWork): Boolean = when (work) {
        BrainWork.IMAGE, BrainWork.VIDEO, BrainWork.LIVE_INFO -> true
        else -> false
    }

    /**
     * 2.3.2 B4: search-answer sawal = live research — uska
     * ekmatra provider AI Mode guest hai. Engine ka purana
     * search-result scrape rasta is niyam se bahar tha; ab
     * search URL ka jawab yahi lane degi, scrape nahi.
     */
    fun searchAnswerProvider(): String = "aimode"

    fun searchSachLine(): String =
        "Taaza jaankari AI Mode guest se la raha hun bhai — " +
            "search-result wala rasta sirf image/video/live " +
            "research ke liye pakka hai."

    /** SDK guest lane sirf text kaam — media/live/file/form kabhi nahi. */
    fun sdkAllowed(work: BrainWork): Boolean = when (work) {
        BrainWork.CHAT, BrainWork.DECIDE, BrainWork.EXECUTOR,
        BrainWork.CODE, BrainWork.RESEARCH, BrainWork.DETAILS,
        BrainWork.LONGTERM, BrainWork.WEBSITE -> true
        BrainWork.IMAGE, BrainWork.VIDEO, BrainWork.LIVE_INFO,
        BrainWork.FILE -> false
    }

    /**
     * Explicit choice fix routing se takraye to fix jeetega aur
     * sach line milegi — chup-chaap dusra provider nahi chalega.
     */
    fun choiceSachLine(work: BrainWork, chosenProvider: String): String {
        val fix = fixedProvider(work) ?: return ""
        if (chosenProvider.lowercase() == fix) return ""
        val kaam = when (work) {
            BrainWork.IMAGE -> "Image"
            BrainWork.VIDEO -> "Video"
            BrainWork.LIVE_INFO -> "Live research"
            else -> "Ye kaam"
        }
        val naam = when (fix) {
            "gemini" -> "Gemini"
            "flow" -> "Flow"
            "aimode" -> "AI Mode guest"
            else -> fix
        }
        return "$kaam hamesha $naam se hoga bhai — ye routing pakki hai, " +
            "dusre provider par chupke se switch nahi karunga."
    }

    /**
     * Soch-samajh ke pura (21:30 IST): fail par khud alternative —
     * pehle usi lane me dobara, phir helper salah, phir lane ke
     * andar dusra rasta; aakhir me sach blocker. Adhoora chhodna
     * ya bina wajah sawal puchna nahi chalega.
     */
    enum class CompletionStep { RETRY_SAME_LANE, HELPER_SALAH, ALT_IN_LANE, SACH_BLOCKER }

    fun completionSteps(work: BrainWork): List<CompletionStep> =
        if (isFixed(work)) listOf(
            CompletionStep.RETRY_SAME_LANE,
            CompletionStep.HELPER_SALAH,
            CompletionStep.ALT_IN_LANE,
            CompletionStep.SACH_BLOCKER
        ) else listOf(
            CompletionStep.RETRY_SAME_LANE,
            CompletionStep.ALT_IN_LANE,
            CompletionStep.HELPER_SALAH,
            CompletionStep.SACH_BLOCKER
        )

    /** Sawal sirf wahan jahan sach me zaruri ho. */
    fun sawalZaruri(detailMissing: Boolean, sensitive: Boolean): Boolean =
        detailMissing || sensitive

    fun blockerLine(work: BrainWork, wajah: String): String {
        val w = wajah.trim().take(160)
        val base = when (work) {
            BrainWork.IMAGE ->
                "Image Gemini lane me hi koshish karke bhi nahi bani bhai"
            BrainWork.VIDEO ->
                "Video Flow lane me hi koshish karke bhi nahi bana bhai"
            BrainWork.LIVE_INFO ->
                "Live jaankari AI Mode guest se bhi nahi mili bhai — " +
                    "purani jaankari ko live bol ke nahi dunga"
            else -> "Kaam pura nahi ho paya bhai"
        }
        return if (w.isBlank()) "$base. Dobara bolo, phir koshish karunga."
        else "$base. Wajah: $w. Dobara bolo, dusre tareeke se koshish karunga."
    }
}
