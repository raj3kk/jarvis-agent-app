package com.jarvis.autonomous.agent

/**
 * 2.3.2 B20: own-lane (Gemini/Flow/AI Mode) captcha par browser
 * SAAMNE nahi aata tha — sirf line milti thi, lane decor ke
 * peeche chhupi rehti thi. Captcha visible niyam aadha tha.
 * Ab captcha aate hi wahi lane full-screen saamne khulti hai,
 * user khud solve karta hai, solve pakka hote hi wahi kaam
 * ek baar dobara chalta hai. Dusri baar captcha aaye to loop
 * nahi — sach line. Jarvis captcha kabhi solve nahi karta.
 * Pure Kotlin — asal screen CaptchaLaneActivity.
 */
object CaptchaLane232 {

    enum class Action { SHOW_AND_RETRY, HUMAN_LINE }

    /** Ek kaam me ek hi captcha-retry; dusra = sach line. */
    fun onCaptcha(alreadyRetried: Boolean): Action =
        if (alreadyRetried) Action.HUMAN_LINE else Action.SHOW_AND_RETRY

    /**
     * Solve pakka kab: lagatar 2 probe me captcha gayab.
     * Ek probe ka jhootha saaf (page badalte hue) retry ko
     * aadhe captcha par nahi bhejega.
     */
    fun solved(consecutiveClearProbes: Int): Boolean =
        consecutiveClearProbes >= 2

    fun sachLine(provider: String): String {
        val naam = provider.replaceFirstChar { it.uppercase() }
        return "$naam page par captcha hai bhai — asal browser " +
            "saamne khula hai, khud solve karo. Solve hote hi " +
            "wahi kaam khud dobara chalega. Main captcha kabhi " +
            "solve nahi karunga."
    }

    fun bandLine(): String =
        "Captcha wala page band kar diya bhai — kaam ruka hai. " +
            "Dobara bolo, page phir saamne khulega."
}
