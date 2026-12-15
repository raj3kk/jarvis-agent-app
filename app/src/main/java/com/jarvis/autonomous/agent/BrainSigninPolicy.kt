package com.jarvis.autonomous.agent

/**
 * 2.0.6 HUD signin policy (pure). Author ka naya niyam 2026-12-15:
 * HUD popup email-password, one-time use, SAVE KABHI NAHI, ek signin
 * se teeno automatic. Guide R1 se takraav APP_NOTES me darj hai.
 * Captcha kabhi solve nahi — visible screen par user khud.
 */
object BrainSigninPolicy {

    enum class PageState {
        EMAIL, PASSWORD, OTP, CAPTCHA, SECURE_BLOCK, WRONG_PASSWORD,
        ACCOUNT_CHOOSER, SIGNED_IN, UNKNOWN
    }

    /** Password/OTP sirf asal Google origin par hi bhara jayega. */
    fun originAllowed(host: String): Boolean =
        host.trim().lowercase() == "accounts.google.com"

    fun classify(probe: Map<String, Boolean>, host: String): PageState = when {
        probe["secureBlock"] == true -> PageState.SECURE_BLOCK
        probe["captcha"] == true -> PageState.CAPTCHA
        probe["wrongPassword"] == true -> PageState.WRONG_PASSWORD
        probe["otp"] == true -> PageState.OTP
        probe["password"] == true -> PageState.PASSWORD
        probe["email"] == true -> PageState.EMAIL
        probe["accountTiles"] == true -> PageState.ACCOUNT_CHOOSER
        probe["signedIn"] == true && !originAllowed(host) -> PageState.SIGNED_IN
        else -> PageState.UNKNOWN
    }

    fun consentLine(): String =
        "Ek baar signin karo bhai — email-password sirf is ek signin ke liye hai, " +
            "save nahi hoga, log/chat me nahi jayega. Ek signin se teeno automatic " +
            "jud jayenge. Chaaho to neeche Google page par khud dalne wala rasta bhi hai."

    fun captchaLine(): String =
        "Captcha aaya hai bhai — ye main kabhi solve nahi karta. " +
            "Visible login screen khol raha hoon, wahan khud pura karo."

    fun secureBlockLine(): String =
        "Google ne background signin roka hai bhai — visible login screen par " +
            "khud signin pura karo, ek signin se teeno jud jayenge."

    fun wrongPasswordLine(): String =
        "Password galat laga bhai — dobara HUD popup se sahi dalo, " +
            "ya visible login screen par khud pura karo. Password save nahi hua."

    fun otpLine(): String =
        "OTP aaya hai bhai — HUD popup me dalo, sirf ek baar use hoga, save nahi hoga."

    fun successLine(pendingDone: Boolean): String =
        if (pendingDone) "Signin ho gaya, teeno jud gaye bhai — ruka hua kaam bhi pura kar diya."
        else "Signin ho gaya bhai — teeno automatic jud gaye, ab sab background me chalega."

    fun partialLine(done: List<String>): String =
        "Signin aadha hua bhai (${done.joinToString(", ")} jud gaya) — " +
            "visible login screen se pura karo, phir sab automatic chalega."

    /** HUD popup khud khulne ke beech kam-se-kam antar (tang nahi). */
    const val AUTO_POPUP_COOLDOWN_MS = 10 * 60_000L

    /**
     * 2.0.7: login chahiye tab HUD popup KHUD khule (pehle sirf
     * Settings button tha, popup kabhi aaya hi nahi). Band karne
     * ke baad cooldown tak dobara nahi; login ho ya popup chal
     * raha ho to kabhi nahi.
     */
    fun shouldAutoPopup(
        lastShownMs: Long, nowMs: Long, loggedIn: Boolean, alreadyRunning: Boolean
    ): Boolean = !loggedIn && !alreadyRunning &&
        (lastShownMs <= 0L || nowMs - lastShownMs >= AUTO_POPUP_COOLDOWN_MS)

    /** CharArray mitao — String jahan ho sake banao hi mat. */
    fun wipe(chars: CharArray?) { chars?.fill('\u0000') }
}
