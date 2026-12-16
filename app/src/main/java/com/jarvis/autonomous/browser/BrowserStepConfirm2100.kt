package com.jarvis.autonomous.browser

/**
 * 2.1.0 — browser step-by-step confirm mode (user 20:12 IST):
 * "pura process step-by-step bataye, step karne se pehle
 * puche" + ruke to screenshot+info ke saath "ye kar raha hun,
 * yahan ab kya karun". Pure policy; engine har step se pehle
 * varnan bol/dikha kar jawab leta hai, deny par park.
 */
object BrowserStepConfirm2100 {

    private val CONFIRM_PHRASES = listOf(
        "har step pehle puche", "har step pehle pucho",
        "step se pehle puche", "step se pehle pucho",
        "step by step puche", "step-by-step puche",
        "step by step bata", "step-by-step bata",
        "pehle puche phir", "pehle pucho phir",
        "confirm karke", "permission lekar"
    )

    fun confirmModeFor(goal: String, prefOn: Boolean): Boolean =
        prefOn || CONFIRM_PHRASES.any { it in goal.lowercase() }

    fun isAllowAll(reply: String): Boolean {
        val r = reply.lowercase()
        return listOf("sab allow", "allow all", "sab kar do",
            "bina puche", "aage mat pucho").any { it in r }
    }

    fun isYes(reply: String): Boolean {
        val r = reply.trim().lowercase()
        if (listOf("nahi", "mat karo", "ruko", "band karo", "no")
                .any { it in r }) return false
        return r == "haan" || r == "yes" || r == "ok" ||
            r.startsWith("haan") || r.contains("kar do") ||
            r.contains("karo") || r.contains("aage badho")
    }

    /** Rukne/step se pehle wali line — screenshot+info ke saath. */
    fun askLine(
        goal: String,
        stepDesc: String,
        pageTitle: String,
        url: String,
        hasScreenshot: Boolean
    ): String = buildString {
        append("Bhai, ye kar raha hun: ").append(goal.trim()).append(". ")
        if (pageTitle.isNotBlank()) append("Abhi page hai \"")
            .append(pageTitle.trim()).append("\". ")
        append("Agla step: ").append(stepDesc.trim()).append(". ")
        if (hasScreenshot) append("Upar screenshot dikha diya hai. ")
        append("yahan ab kya karun — ye step karun? ")
        append("Haan bolo to karunga, \"sab allow karo\" bolo to ")
        append("aage bina puche karunga, nahi bolo to ruk jaunga.")
    }
}
