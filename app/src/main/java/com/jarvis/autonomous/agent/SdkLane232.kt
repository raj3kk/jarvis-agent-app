package com.jarvis.autonomous.agent

/**
 * 2.3.2 user order 08:00: SDK asal test, upgrade jo ho sake,
 * jo nahi kar sakta uska sach partial naam se.
 * GeminiBrainSDK guest lane sirf text chat hai (bina login/key).
 * Image/video/live/file/signin SDK se NAHI hota — wo browser
 * lane (Gemini/Flow/AI Mode) se hota hai, BrainAuto fallback
 * khud leta hai. Ye seema chhupana nahi, sach bolna hai.
 * Pure Kotlin.
 */
object SdkLane232 {

    fun seemaLine(): String =
        "Sach seema bhai: GeminiBrainSDK guest lane sirf text " +
            "chat karta hai (bina login, bina key). Image, video, " +
            "live jaankari, file aur signin SDK se nahi hota — " +
            "wo kaam browser lane (image Gemini, video Flow, " +
            "live AI Mode guest) se hota hai, Jarvis khud wahi " +
            "rasta leta hai."

    /** Parallel chat: purana sawal chup overwrite nahi hoga. */
    fun supersedeLine(): String =
        "Pehla sawal roka bhai — naya sawal aa gaya, guest lane " +
            "ek samay ek hi jawab deti hai."

    /** Asal test sawal — jawab aaya to lane zinda sabit. */
    fun testPrompt(): String =
        "Namaste! Ek chhoti line me bolo ki tum taiyaar ho."

    fun testPass(reply: String): Boolean {
        val r = reply.trim()
        return r.length >= 8 &&
            !r.equals("error", ignoreCase = true) &&
            !r.contains("captcha", ignoreCase = true)
    }

    fun testResultLine(pass: Boolean, tookMs: Long): String =
        if (pass) {
            "SDK asal test pass bhai — guest lane ne bina login/" +
                "key jawab diya (${tookMs / 1000}s me)."
        } else {
            "SDK asal test fail bhai — guest lane se jawab nahi " +
                "aaya. Kaam browser lane se chalega, ye seema " +
                "sach hai."
        }
}
