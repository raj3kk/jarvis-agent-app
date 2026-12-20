package com.jarvis.autonomous.agent

/**
 * 2.3.2 B10: AI Studio key-create sirf EK click ka rasta tha —
 * project chunna / dialog dusra kadam aaye to fail line dekar
 * ruk jata tha. Ab probe har kadam pehchanta hai aur allowlist
 * click loop chalta hai: Create -> (naya project / project
 * chunna) -> key. Shartein (terms) manna USER ka faisla hai —
 * Jarvis khud "I agree" kabhi nahi dabayega, sach line dega.
 * Password/OTP wala kadam kabhi click nahi. Pure Kotlin.
 */
object KeyDialog232 {

    enum class Step {
        CLICK_CREATE,
        CLICK_NEW_PROJECT,
        CLICK_PROJECT,
        HUMAN_TERMS,
        DONE_KEY,
        SIGNIN,
        FAIL
    }

    /** Ek fetch me zyada se zyada itne kadam — loop kabhi nahi. */
    const val MAX_STEPS = 6

    /**
     * Probe state string se agla kadam. State roop:
     * KEY:<key> / SIGNIN:<url> / CREATE:<label> /
     * DIALOG:<label> / PROJECT:<label> / TERMS:<label> /
     * UNKNOWN:<url>.
     */
    fun nextStep(state: String): Step {
        val label = state.substringAfter(':', "").trim().lowercase()
        // Password/OTP kadam: kabhi click nahi, chahe label kuch bhi ho.
        if (label.contains("password") || label.contains("otp") ||
            label.contains("verification code")
        ) return Step.FAIL
        return when {
            state.startsWith("KEY:") -> Step.DONE_KEY
            state.startsWith("SIGNIN:") -> Step.SIGNIN
            state.startsWith("TERMS:") -> Step.HUMAN_TERMS
            state.startsWith("CREATE:") -> Step.CLICK_CREATE
            state.startsWith("PROJECT:") -> Step.CLICK_PROJECT
            state.startsWith("DIALOG:") -> when {
                label.contains("new project") -> Step.CLICK_NEW_PROJECT
                label.contains("create") -> Step.CLICK_CREATE
                label.contains("continue") -> Step.CLICK_NEW_PROJECT
                else -> Step.FAIL
            }
            else -> Step.FAIL
        }
    }

    fun termsLine(): String =
        "AI Studio shartein manne ko bol raha hai bhai — wo " +
            "tumhara faisla hai, main khud 'I agree' nahi dabaunga. " +
            "Browser me AI Studio khol kar shartein maan lo, phir " +
            "signin dobara karo, key khud ban jayegi."
}
