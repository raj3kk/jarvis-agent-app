package com.jarvis.autonomous.agent

/**
 * 2.2.0-PRO vc179 — Jarvis ka KHUD ka system (pure policy).
 * User order 2026-12-17 13:51 IST: SDK pura nikalo, khud ka
 * banao — Gemini + AI Mode + ChatGPT + Flow, ek signin se sab
 * Sign in with Google, login baad API key khud create+set,
 * tab tak AI Mode guest. Jod 13:52: fast, chat par jo aaye
 * turant fetch (MutationObserver push + 250ms poll fallback).
 */
object OwnBrainPolicy {

    const val VERSION = "2.3.0-apna"

    fun versionLine(): String = "Jarvis apna system v$VERSION"

    /** Lane key — Brain Test preview/signin wahi pehchan. */
    fun laneKey(provider: String, mode: String): String {
        val p = when (provider.lowercase()) {
            "gemini" -> "Gemini"
            "flow" -> "Flow"
            "chatgpt" -> "ChatGPT"
            "aimode", "ai_mode", "ai mode" -> "AIMode"
            "aistudio" -> "AIStudio"
            else -> provider.replaceFirstChar { it.uppercase() }
        }
        return "$p|${mode.lowercase()}"
    }

    fun providerUrl(provider: String): String = when (provider.lowercase()) {
        "gemini" -> "https://gemini.google.com/app"
        "chatgpt" -> "https://chatgpt.com/"
        "flow" -> "https://labs.google/fx/tools/flow"
        "aimode", "ai_mode" -> "https://www.google.com/search?udm=50&aep=11"
        "aistudio" -> "https://aistudio.google.com/apikey"
        else -> "https://gemini.google.com/app"
    }

    /** Mode sach: AI Mode guest, Flow login, Auto haalat se. */
    fun resolveMode(provider: String, mode: String, loggedIn: Boolean): String =
        when {
            provider.lowercase() in setOf("aimode", "ai_mode") -> "guest"
            provider.lowercase() == "flow" -> "login"
            mode.lowercase() == "login" -> "login"
            mode.lowercase() == "guest" -> "guest"
            else -> if (loggedIn) "login" else "guest"
        }

    /** Ek signin, phir teeno kram se Sign in with Google. */
    fun signinOrder(): List<String> = listOf("Gemini", "Flow", "ChatGPT")

    /** 2.3.0: loggedIn sirf 3/3 par — partial par jhootha mark nahi. */
    fun shouldMarkLoggedIn(googlePakka: Boolean, verified: List<String>): Boolean =
        googlePakka && SigninVerifyPolicy.shouldMarkLoggedIn(verified)

    /** API key khud create sirf login ke baad. */
    fun keyCreateAllowed(loggedIn: Boolean): Boolean = loggedIn

    fun guestSachLine(): String =
        "Abhi login nahi hai bhai — tab tak AI Mode guest chalega. " +
            "Ek baar signin kar do, teeno jud jayenge aur API key " +
            "khud ban ke set ho jayegi."

    /** Jawab sthir = wahi text dobara + generating band. */
    fun replyStable(prev: String, now: String, generating: Boolean): Boolean =
        now.isNotBlank() && prev == now && !generating

    /** Prompt ki goonj jawab nahi banti. */
    fun isEcho(text: String, prompt: String): Boolean {
        val t = text.trim().lowercase()
        val p = prompt.trim().lowercase()
        return t.isNotBlank() && p.isNotBlank() && t == p
    }

    /**
     * Long context (jod 14:41): lamba prompt pura samjhe — lane ki
     * wahi conversation context rakhti hai; bahut lamba ho to
     * shuruaat+akhiri hissa sach note ke saath, beech kata ye
     * provider ko saaf bola jata hai (chup-chaap nahi).
     */
    fun longContextPrompt(prompt: String, limit: Int = 24000): String {
        if (prompt.length <= limit) return prompt
        val head = prompt.take(limit * 2 / 3)
        val tail = prompt.takeLast(limit / 3)
        return head + "\n\n[Jarvis note: beech ka " +
            (prompt.length - limit) + " akshar lamba context tha, " +
            "shuruaat aur akhiri hissa pura diya hai — isi par " +
            "kaam karo, kuch samajh na aaye to puchho.]\n\n" + tail
    }

    fun mediaKind(url: String): String {
        val u = url.lowercase().substringBefore("?")
        return when {
            u.endsWith(".png") || u.endsWith(".jpg") || u.endsWith(".jpeg") ||
                u.endsWith(".webp") || u.endsWith(".gif") -> "image"
            u.endsWith(".mp4") || u.endsWith(".webm") || u.endsWith(".mov") -> "video"
            else -> ""
        }
    }

    /** Turant fetch: observer push pehle, poll sirf fallback. */
    const val POLL_FALLBACK_MS: Long = 250L
    const val STABLE_POLLS: Int = 3
}
