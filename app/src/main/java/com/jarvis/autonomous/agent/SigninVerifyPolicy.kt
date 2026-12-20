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
            "flow" -> h == "labs.google" || h.endsWith(".labs.google")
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
        // 2.3.5: flags ab sirf VISIBLE element se aate hain
        // (PROBE_JS visible() filter) — hidden sign-in button/
        // email DOM me pada ho to veto nahi lagega (Audit A
        // Jad 3). Account button sabse pakka sanket hai — wo
        // ho to 1 aur sanket ke saath pakka (ChatGPT avatar+
        // composer yahi hai); bina uske 2 sanket chahiye aur
        // composer unme akela aadhar nahi banega (guest trap).
        // Parentheses saaf — purana `a && b || c` padhne me
        // galti khata tha.
        return if (probe["accountBtn"] == true) {
            sanket >= 2
        } else {
            (sanket >= 2 && probe["composer"] != true) ||
                sanket >= 3
        }
    }

    /**
     * 2.3.5 (Audit A Jad 5): loggedIn = Gemini pakka — kaam
     * ka asal aadhar wahi hai. Purana 3/3 wala niyam ChatGPT
     * atke to asal Gemini+Flow session ko bhi "login nahi"
     * dikhata tha. Teeno ka sach strip + [teenoPakka] alag
     * batata hai, jhootha teeno-daava kabhi nahi.
     */
    fun shouldMarkLoggedIn(verified: Collection<String>): Boolean =
        "Gemini" in verified

    /** Teeno pakka — success line sirf is par. */
    fun teenoPakka(verified: Collection<String>): Boolean =
        TEENO.all { it in verified }

    fun isPartial(verified: Collection<String>): Boolean =
        verified.isNotEmpty() && !teenoPakka(verified)

    /** Per-provider persisted state: "Gemini,ChatGPT|12345".
     *  Sirf naam+samay — credential kabhi nahi. */
    fun encodeState(verified: Collection<String>, atMs: Long): String =
        TEENO.filter { it in verified }.joinToString(",") + "|" + atMs

    fun decodeState(raw: String?): Set<String> {
        val naam = raw?.substringBefore("|")?.split(",")
            ?.map { it.trim() }?.filter { it in TEENO }
            ?: return emptySet()
        return naam.toSet()
    }

    /**
     * 2.3.5 click kram (Audit A Jad 4): Continue with Google
     * sabse pehle, phir Sign/Log in with Google, phir akela
     * Log in/Sign in. DOM order par bharosa band — ChatGPT
     * par header "Log in" pehle milta tha, modal wala Google
     * button baad me. Chhota number = pehle click.
     */
    fun clickPriority(text: String): Int {
        val t = text.trim().lowercase()
        return when {
            t.contains("continue with google") ||
                t.contains("google के साथ जारी") -> 0
            t.contains("sign in with google") ||
                t.contains("log in with google") ||
                t.contains("google se sign in") ||
                t.contains("google se login") -> 1
            t == "sign in" || t == "log in" || t == "login" ||
                t.contains("साइन इन") || t.contains("लॉग इन") -> 2
            else -> 99
        }
    }

    /**
     * 2.3.5 SIGNIN_PROBE diagnostic (Audit A Jad 7): host +
     * flags + UA mode + profile + container parent. Credential/
     * cookie value kabhi nahi — password/email flag bhi nahi
     * likhte (sirf haalat ke sanket). Signed log export me ye
     * dikhe to phone report se hi jad padhi jayegi.
     */
    fun probeDiagLine(
        provider: String,
        host: String,
        flags: Map<String, Boolean>,
        uaMode: String,
        profile: String,
        containerAttached: Boolean
    ): String {
        val sanket = listOf(
            "captcha", "secureBlock", "signInButton", "accountBtn",
            "signedIn", "signOut", "composer", "accountTiles"
        ).joinToString(" ") { k -> "$k=${if (flags[k] == true) 1 else 0}" }
        return "SIGNIN_PROBE provider=$provider host=$host " +
            "$sanket ua=$uaMode profile=$profile " +
            "container=${if (containerAttached) 1 else 0}"
    }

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
        "Pura browser khul raha hai bhai — yehi ek hi browser hai, " +
            "Browser tab ke tab bhi isi ke hain, login session ek hi jagah. " +
            "Google page par khud login karo (password/OTP/captcha tum khud, " +
            "main padhta/save karta hi nahi). Ek login se Gemini, Flow aur " +
            "ChatGPT teeno khud jud jayenge, phir API key khud ban ke set hogi."

    fun keyConsentLine(): String =
        "Login ke baad API key khud ban ke set hogi — par sirf " +
            "tab jab upar consent checkbox par haan karo (key " +
            "tumhari hai, kharch/quota tumhare Google account " +
            "par lagega, key sirf is phone par rahegi, kabhi " +
            "dikhayi/log nahi hogi)."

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
