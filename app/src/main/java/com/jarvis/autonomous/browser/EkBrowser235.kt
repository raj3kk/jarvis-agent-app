package com.jarvis.autonomous.browser

/**
 * 2.3.5 — Ek hi browser shareer (user order 2026-12-20
 * 10:29-10:30 IST): ek browser, tab uske haath; Live munh,
 * tap haath, game/audience/login sab usi ek shareer se,
 * alag-alag tukde nahi. Intent: ek browser, kai tab, har
 * tab alag kaam, switch turant, login session ek jagah.
 *
 * Profile naam ka EK hi source EkStrip236 hai (2.3.7) — yahan
 * duplicate string nahi, warna ek jagah badle dusri purani
 * reh jaye aur session chupke alag ho jaye.
 * Sach partial (naam se): [PARTIAL].
 */
object EkBrowser235 {

    /** Login session ka ek hi profile — sab tab/lane yahi. */
    const val LOGIN_PROFILE = EkStrip236.LOGIN_PROFILE
    const val GUEST_PROFILE = EkStrip236.GUEST_PROFILE

    /** Jo abhi bhi alag shareer hai — chhupana nahi. */
    const val PARTIAL =
        "2.3.7: EkStrip router asal faisle deta hai, JobEngine " +
            "goto/cookie profile usi se bandha, profile naam ek " +
            "source. Partial: BrowserScreen/OwnLaneEngine UI " +
            "hook (controls borrowed lane par, chip-row render, " +
            "profile-fail line, lane crash registry-wapas), HUD " +
            "mini asal lane bitmap, Projects preview dedicated " +
            "tab. Terminal alag profile suraksha-faisla hai, " +
            "partial nahi; guest alag profile suraksha hai."

    /** Provider lane = ek browser ka naam wala tab. Ajnabee
     * mode chhupaya nahi jayega — label me sach dikhega. */
    fun laneTabName(provider: String, mode: String): String {
        val naam = when (provider.lowercase()) {
            "gemini" -> "Gemini"
            "flow" -> "Flow"
            "chatgpt" -> "ChatGPT"
            "aimode", "ai_mode" -> "AI Mode"
            "aistudio" -> "AI Studio"
            else -> provider.replaceFirstChar { it.uppercase() }
        }
        val kind = when (mode.lowercase()) {
            "guest" -> "guest tab"
            "login" -> "login tab"
            else -> "$mode tab (mode pakka nahi)"
        }
        return "$naam ($kind)"
    }

    /**
     * Shareer ki sach haalat ek line me. Profile asal me na
     * laga ho to [profileSach] wahi bolega — "login ek jagah"
     * ka jhootha daava nahi.
     */
    fun sachLine(
        browserTabs: Int, laneTabs: Int,
        profileSach: String = "",
    ): String =
        "Ek hi browser shareer bhai — $browserTabs browser tab, " +
            "$laneTabs kaam wale tab (Gemini/Flow/ChatGPT/AI Mode), " +
            if (profileSach.isNotBlank()) profileSach
            else "login session ek hi jagah, switch turant."
}
