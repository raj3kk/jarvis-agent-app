package com.jarvis.autonomous.agent

/**
 * 2.3.5 routing sach (user order 2026-12-20 11:03 IST):
 * "kuch bole to browser me search na ho; reply SDK wala;
 * Jarvis Gemini 4 Live voice se bole."
 *
 * Jad audit: isCurrentInfoQuestion me "aaj/abhi" akela topic
 * tha aur "ke baare me batao" (LiveInfo2010.isAboutRequest)
 * har baat ko AI Mode hidden-browser search par bhej deta
 * tha. Baat-cheet browser search ban gayi thi.
 *
 * Routing pakki ab:
 * - Baat/sawal (aam jaankari, baare-me, samjhayo) = SDK reply,
 *   awaaz Live/Swara shown=spoken. Browser search nahi.
 * - Live research sirf asal taaza: news/score/mausam/price/
 *   train-flight haalat, ya user saaf bole live/taaza/
 *   research/pata lagao — tab AI Mode guest (FixedRouting).
 * - Browser sirf image (Gemini) / video (Flow) / live
 *   research / asal kaam (site/form/login) ke liye.
 *
 * Pure Kotlin — JVM test Cycle235Test me.
 */
object BaatRouting235 {

    enum class Route { BAAT_SDK, LIVE_RESEARCH, BROWSER_KAAM, MEDIA }

    private val LIVE_TOPIC = listOf(
        "news", "khabar", "samachar", "score", "mausam",
        "weather", "price", "bhav", "rate kya", "share price",
        "sone ka bhav", "chandi ka bhav", "petrol", "diesel",
        "train status", "flight status", "match score",
        "live score", "aaj ka match", "kal ka match"
    )

    private val LIVE_SHABD = listOf(
        "live jaankari", "taaza jaankari", "taza jaankari",
        "latest news", "abhi ki khabar", "aaj ki khabar",
        "deep research", "research karo", "pata lagao",
        "jaankari nikalo", "jankari nikalo", "details nikalo",
        "live research", "search karke batao",
        "search karo", "google karke", "ai mode se"
    )

    private val MEDIA_SHABD = listOf(
        "image banao", "tasveer banao", "photo banao",
        "video banao", "video bana do", "reel banao"
    )

    private val BROWSER_KAAM = listOf(
        "site kholo", "website kholo", "browser kholo",
        "login karo", "login kro", "form bharo", "form bhar",
        "ticket book", "booking karo", "order karo",
        "website banao", "site banao"
    )

    private fun has(lower: String, words: List<String>): Boolean =
        words.any { it in lower }

    /**
     * Asal live research hai ya nahi. "aaj/abhi" akela live
     * nahi; "ke baare me batao" akela live nahi — wo baat hai,
     * SDK jawab dega. Taaza topic + sawal, ya saaf live/
     * research shabd — tabhi browser (AI Mode guest).
     */
    fun isLiveResearch(text: String): Boolean {
        val lower = text.lowercase().trim()
        if (lower.isBlank()) return false
        if (has(lower, LIVE_SHABD)) return true
        // Train/flight haalat asal live hai (samay/status sawal).
        if (has(lower, listOf("train", "flight")) &&
            has(lower, listOf(
                "kitne baje", "kab", "status", "time", "late",
                "chal rahi", "pahunchegi"))) return true
        val topic = has(lower, LIVE_TOPIC)
        if (!topic) return false
        val sawal = lower.contains("?") || has(
            lower,
            listOf(
                "kya", "kitna", "kitne", "kab", "batao", "bata",
                "kaisa", "kahan", "status", "chal raha"
            )
        )
        return sawal
    }

    fun route(text: String): Route {
        val lower = text.lowercase().trim()
        if (has(lower, MEDIA_SHABD)) return Route.MEDIA
        if (isLiveResearch(lower)) return Route.LIVE_RESEARCH
        if (has(lower, BROWSER_KAAM)) return Route.BROWSER_KAAM
        return Route.BAAT_SDK
    }

    /** Baat par browser search band — sach line diagnostic ke liye. */
    fun baatSachLine(): String =
        "Baat ka jawab SDK se aayega bhai, browser search " +
            "nahi khulega — browser sirf image/video/live " +
            "research/asal kaam ke liye hai."
}
