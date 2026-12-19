package com.jarvis.autonomous.agent

/**
 * 2.3.0 — GeminiBrainSDK v1.0.0 lane policy (pure).
 * SDK ek kaam ka hai: bina login, bina API key, Gemini website
 * ke andar wale raste se text chat, streaming partial ke saath.
 * Signin/image/video/live/file SDK me hai hi nahi — wo Jarvis ke
 * browser lanes ka kaam hai (FixedRoutingPolicy).
 * "SDK wala bhi live kaam karega" (21:30 IST): partial turant,
 * atak jaye to khud fallback, final result — error ka kagaz nahi.
 */
object GeminiSdkPolicy {

    const val DEFAULT_MODEL = "gemini-3.6-flash"
    const val FAST_MODEL = "gemini-flash-lite"
    const val THINKING_LITE_MODEL = "gemini-3.5-flash-thinking-lite"
    const val THINKING_MODEL = "gemini-3.5-flash-thinking"
    const val PRO_MODEL = "gemini-3.1-pro"

    /** Guide ke 8 model — availability Google ke haath, phone proof baki. */
    val MODELS = listOf(
        "gemini-flash-lite", "gemini-3.6-flash", "gemini-3.7-flash",
        "gemini-auto", "gemini-3.5-flash", "gemini-3.5-flash-thinking-lite",
        "gemini-3.5-flash-thinking", "gemini-3.1-pro"
    )

    /**
     * Model chunav: roz ka kaam default, chhota faisla flash-lite,
     * gehri soch sirf user maange tab (87s wala thinking fast
     * pehchan ke khilaf hai). Pro kabhi default nahi.
     */
    fun modelFor(work: BrainWork, userAskedDeep: Boolean = false): String = when {
        userAskedDeep -> THINKING_LITE_MODEL
        work == BrainWork.DECIDE -> FAST_MODEL
        else -> DEFAULT_MODEL
    }

    /** Pro label sach — bina login jawab Flash ka aata hai. */
    fun modelLabel(modelId: String): String = when (modelId) {
        PRO_MODEL -> "Gemini 3.1 Pro (guest me Flash jawab)"
        DEFAULT_MODEL -> "Gemini 3.6 Flash (default)"
        FAST_MODEL -> "Gemini Flash Lite (sabse tez)"
        THINKING_MODEL -> "Gemini 3.5 Flash Thinking (gehri soch, slow)"
        THINKING_LITE_MODEL -> "Gemini 3.5 Flash Thinking Lite"
        else -> modelId
    }

    fun isKnownModel(modelId: String): Boolean = modelId in MODELS

    /**
     * SDK ki apni line 20 tak hai; Jarvis usse pehle roke taaki
     * background kaam IP garam na kare (rate-limit/captcha risk).
     */
    const val MAX_WAITING = 3

    fun queueFull(waitingCount: Int): Boolean = waitingCount >= MAX_WAITING

    /** Section badle / naya kaam aaye to purani baat leak na ho. */
    fun shouldNewChat(prevSection: String, newSection: String): Boolean =
        prevSection.isNotBlank() && newSection.isNotBlank() &&
            prevSection != newSection

    /** Error pehchan — captcha dikhao, baaki par khud fallback. */
    enum class FailKind { CAPTCHA, RATE_LIMIT, EMPTY, NETWORK, OTHER }

    fun classifyError(wajah: String): FailKind {
        val w = wajah.lowercase()
        return when {
            // 2.3.1: 403 permission captcha NAHI hai — browser
            // kholna galat ilaaj tha. Captcha shabd saaf ho tabhi.
            w.contains("captcha") || w.contains("verify you are human") ||
                w.contains("unusual traffic") -> FailKind.CAPTCHA
            w.contains("rate") || w.contains("limit") ||
                w.contains("429") || w.contains("rate-limit") ||
                w.contains("too many") -> FailKind.RATE_LIMIT
            w.contains("khaali") || w.contains("empty") -> FailKind.EMPTY
            w.contains("internet") || w.contains("network") ||
                w.contains("timeout") -> FailKind.NETWORK
            else -> FailKind.OTHER
        }
    }

    /** Captcha par browser dikhao; baaki sab par dusri lane khud. */
    fun fallbackKhud(kind: FailKind): Boolean = kind != FailKind.CAPTCHA

    fun captchaLine(): String =
        "Captcha aaya hai bhai — browser saamne khol raha hun, khud solve karo, " +
            "main kabhi solve nahi karta. Solve hote hi kaam wahi se pura karunga."

    fun sachLine(): String =
        "Guest Gemini lane bina login chalti hai bhai — jawab seedha Gemini " +
            "website se aata hai, beech me koi server nahi. Zyada istemal par " +
            "Google rok/captcha de sakta hai, tab main khud dusre raste se " +
            "kaam pura karunga."
}
