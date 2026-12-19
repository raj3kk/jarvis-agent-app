package com.jarvis.autonomous.agent

/**
 * 2.3.0 — Signin pehchan (pure). Jad fix: Flow host labs.google
 * hai, purana endsWith("google.com") use kabhi pakka nahi karta
 * tha, isliye "teeno" kabhi pura nahi hota tha. Ab provider-wise
 * host allowlist + kam-se-kam 2 sanket. Credential yahan hai hi
 * nahi — user khud full-screen browser me login karta hai,
 * password/OTP Jarvis padhta/bharta/save karta hi nahi.
 */
object SigninVerifyPolicy {

    val TEENO = listOf("Gemini", "Flow", "ChatGPT")

    /** Provider ka pakka host — generic google.com kabhi nahi. */
    fun hostAllowed(provider: String, host: String): Boolean {
        val h = host.trim().lowercase()
        if (h == "accounts.google.com") return false
        return when (provider.lowercase()) {
            "gemini" -> h == "gemini.google.com"
            "flow" -> h == "labs.google" || h.endsWith(".labs.google") ||
                h.endsWith(".google.com")
            "chatgpt" -> h == "chatgpt.com" || h.endsWith(".chatgpt.com") ||
                h == "chat.openai.com"
            "aistudio" -> h == "aistudio.google.com"
            else -> false
        }
    }

    /**
     * Pakka signin = sahi host + 2 sanket, aur sign-in button /
     * email-password form gayab. Sanket: accountBtn (avatar,
     * EN+Hindi aria), signedIn (profile img/data-identifier),
     * composer, signOut. ChatGPT guest composer akela pakka nahi.
     */
    fun pakka(provider: String, host: String, probe: Map<String, Boolean>): Boolean {
        if (!hostAllowed(provider, host)) return false
        if (probe["email"] == true || probe["password"] == true) return false
        if (probe["signInButton"] == true) return false
        if (probe["captcha"] == true || probe["secureBlock"] == true) return false
        var sanket = 0
        if (probe["accountBtn"] == true) sanket++
        if (probe["signedIn"] == true) sanket++
        if (probe["signOut"] == true) sanket++
        if (probe["composer"] == true) sanket++
        // Account button sabse pakka sanket hai — wo ho to 1 aur
        // sanket ke saath pakka; bina uske 2 sanket chahiye aur
        // composer unme akela aadhar nahi banega (guest trap).
        return if (probe["accountBtn"] == true) sanket >= 2
        else sanket >= 2 && probe["composer"] != true || sanket >= 3
    }

    /** loggedIn sirf 3/3 par — partial par jhootha mark kabhi nahi. */
    fun shouldMarkLoggedIn(verified: Collection<String>): Boolean =
        TEENO.all { it in verified }

    fun isPartial(verified: Collection<String>): Boolean =
        verified.isNotEmpty() && !shouldMarkLoggedIn(verified)

    /** Agla phase — jo bacha hai wahi, kram Gemini/Flow/ChatGPT. */
    fun nextProvider(verified: Collection<String>): String? =
        TEENO.firstOrNull { it !in verified }

    /** Sign-in button pehchan — exact + contains + Hindi variant. */
    fun isSignInClickText(text: String): Boolean {
        val t = text.trim().lowercase()
        if (t.isEmpty() || t.length > 60) return false
        val exact = setOf(
            "sign in", "log in", "login", "continue with google",
            "sign in with google", "log in with google",
            "google se sign in", "google se login", "साइन इन करें",
            "लॉग इन करें", "google के साथ जारी रखें"
        )
        if (t in exact) return true
        return (t.contains("sign in") || t.contains("log in") ||
            t.contains("साइन इन") || t.contains("लॉग इन")) &&
            (t.contains("google") || t.length <= 20)
    }

    fun startLine(): String =
        "Pura browser khul raha hai bhai — yehi kaam wala browser hai. " +
            "Google page par khud login karo (password/OTP/captcha tum khud, " +
            "main padhta/save karta hi nahi). Ek login se Gemini, Flow aur " +
            "ChatGPT teeno khud jud jayenge, phir API key khud ban ke set hogi."

    fun keyConsentLine(): String =
        "Login ke baad API key khud ban ke set hogi — key sirf is phone par rahegi."

    fun successLine(keySet: Boolean, pendingDone: Boolean): String =
        "Teeno login ho gaya bhai — Gemini, Flow, ChatGPT." +
            (if (keySet) " API key bhi khud ban ke set ho gayi." else "") +
            (if (pendingDone) " Ruka hua kaam bhi pura kar diya." else "")

    fun partialLine(verified: Collection<String>): String {
        val done = TEENO.filter { it in verified }
        val bacha = TEENO.filter { it !in verified }
        return "Signin aadha hua bhai — ${done.joinToString(", ")} jud gaya, " +
            "${bacha.joinToString(", ")} baki hai. Dobara ek tap karo, " +
            "wahi se aage badhunga. Success ka jhooth nahi bolunga."
    }

    fun atkaLine(provider: String): String =
        "$provider atka hai bhai — page saamne khula hai, khud tap karo, " +
            "main dekh raha hun; pura hote hi khud aage badhunga."

    fun bandLine(verified: Collection<String>): String =
        if (verified.isEmpty())
            "Signin band kar diya bhai — kuch save nahi hua. " +
                "Jab chaaho ek tap se phir shuru karo."
        else partialLine(verified)

    /** Auto khulne ke beech antar — tang nahi, par screen khuli ho to dobara nahi. */
    const val AUTO_OPEN_COOLDOWN_MS = 10 * 60_000L

    fun shouldAutoOpen(
        lastShownMs: Long, nowMs: Long, loggedIn: Boolean, alreadyOpen: Boolean
    ): Boolean = !loggedIn && !alreadyOpen &&
        (lastShownMs <= 0L || nowMs - lastShownMs >= AUTO_OPEN_COOLDOWN_MS)

    /** Har auto phase ki seema — atke to sach line, watcher chalta rahe. */
    const val PHASE_TIMEOUT_MS = 45_000L
}
