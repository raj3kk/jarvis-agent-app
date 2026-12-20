package com.jarvis.autonomous.browser

/**
 * 2.3.5 — Ek hi browser shareer (user order 2026-12-20
 * 10:29-10:30 IST): ek browser, tab uske haath; Live munh,
 * tap haath, game/audience/login sab usi ek shareer se,
 * alag-alag tukde nahi. Intent: ek browser, kai tab, har
 * tab alag kaam, switch turant, login session ek jagah.
 *
 * Is release me asal jod:
 * - Browser tab ke sab tab "login" profile par (signin lane
 *   wala hi session — ek jagah login, sab tab me wahi).
 * - Provider lane (Gemini/Flow/ChatGPT/AI Mode) usi shareer
 *   ke naam wale tab hain, switch showLane se turant.
 * - Browser test popup alag WebView nahi — ek browser ke
 *   naye tab me khulta hai.
 * Sach partial (agla cycle, naam se): [PARTIAL].
 */
object EkBrowser235 {

    /** Login session ka ek hi profile — sab tab/lane yahi. */
    const val LOGIN_PROFILE = "login"
    const val GUEST_PROFILE = "guest"

    /** Jo abhi bhi alag shareer hai — chhupana nahi. */
    const val PARTIAL =
        "Partial sach: lane container aur Browser tab strip " +
            "abhi alag host me hain (ek strip me merge agla " +
            "cycle); JobEngine headless WebView, HUD mini-screen " +
            "aur Terminal preview alag hain; guest lane alag " +
            "profile par hai (login session se alag rakhna " +
            "suraksha hai)."

    /** Provider lane = ek browser ka naam wala tab. */
    fun laneTabName(provider: String, mode: String): String {
        val naam = when (provider.lowercase()) {
            "gemini" -> "Gemini"
            "flow" -> "Flow"
            "chatgpt" -> "ChatGPT"
            "aimode" -> "AI Mode"
            "aistudio" -> "AI Studio"
            else -> provider.replaceFirstChar { it.uppercase() }
        }
        val kind = if (mode == "guest") "guest tab" else "login tab"
        return "$naam ($kind)"
    }

    /** Shareer ki sach haalat ek line me. */
    fun sachLine(browserTabs: Int, laneTabs: Int): String =
        "Ek hi browser shareer bhai — $browserTabs browser tab, " +
            "$laneTabs kaam wale tab (Gemini/Flow/ChatGPT/AI Mode), " +
            "login session ek hi jagah, switch turant."
}
