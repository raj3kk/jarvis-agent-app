package com.jarvis.autonomous.live

/**
 * 1.53.0 (Live SL-17) — pure private-content classifier for the
 * live stream. No Android imports: this file compiles in the
 * local JVM harness.
 *
 * SL-17: "During a live, if the screen shows an OTP, banking,
 * password, health, or private message, the stream pauses or
 * blurs." This policy decides WHAT counts as private; the
 * [LivePrivacyWatch] reads the screen and [LiveStreamService]
 * does the pausing.
 *
 * The keyword lists MIRROR the existing on-device classifiers —
 * `ScreenOcr` (service/ScreenOcr.kt: OTP/PASSWORD/PAYMENT
 * keywords + banking package hints) and `LiveScreenWatcher`
 * (service/LiveScreenWatcher.kt: hasSensitivePaymentPrompt,
 * password fields, banking packages). One source of truth could
 * not be shared: those classes import ML Kit / Accessibility
 * (Android-only) and this file must stay harness-compilable.
 * If a list changes there, change it here too — the harness test
 * pins the shared words.
 *
 * Kinds: "otp" | "banking" | "password" | "payment" | "health" |
 * "private-message". A messaging app in the foreground is a
 * private message even without keywords — chats are private by
 * default. Health keywords cover medical reports / prescriptions
 * (SL-17 names health explicitly).
 */
object LivePrivacyPolicy {

    /** Mirrors ScreenOcr.BANKING_PACKAGE_HINTS. */
    val BANKING_PACKAGE_HINTS = listOf(
        "bank", "paytm", "phonepe", "gpay", "bhim", "upi",
        "wallet", "finance", "payzapp", "amazonpay"
    )

    /** A messaging app in the foreground = private messages. */
    val MESSAGING_PACKAGE_HINTS = listOf(
        "whatsapp", "telegram", "signal", "messages", "sms",
        "messenger", "instagram", "snapchat"
    )

    /** Mirrors ScreenOcr.OTP_KEYWORDS. */
    val OTP_KEYWORDS = listOf(
        "otp", "one-time password", "verification code", "verify code"
    )

    /** Mirrors ScreenOcr.PASSWORD_KEYWORDS. */
    val PASSWORD_KEYWORDS = listOf(
        "password", "passcode", "pin", "cvv", "card number", "card no"
    )

    /** Mirrors ScreenOcr.PAYMENT_KEYWORDS. */
    val PAYMENT_KEYWORDS = listOf(
        "confirm payment", "proceed to pay", "pay ₹", "send money",
        "upi pin", "enter pin", "payment"
    )

    val HEALTH_KEYWORDS = listOf(
        "health", "medical", "prescription", "diagnosis",
        "lab report", "blood test", "hospital"
    )

    /** Classifies the current screen. Returns the kind, or null
     *  when the screen is safe to stream. Order is deliberate:
     *  payment prompts and banking apps first (money), then
     *  password fields, OTP text, payment text, health text,
     *  and finally a messaging app in the foreground.
     *
     *  [screenText] is the visible text (node tree or OCR text);
     *  [packageName] is the foreground app package. */
    fun classify(
        packageName: String,
        screenText: String,
        hasPasswordField: Boolean,
        hasSensitivePaymentPrompt: Boolean,
    ): String? {
        if (hasSensitivePaymentPrompt) return "payment"
        val pkgLower = packageName.lowercase()
        if (BANKING_PACKAGE_HINTS.any { pkgLower.contains(it) }) return "banking"
        if (hasPasswordField) return "password"
        val lower = screenText.lowercase()
        if (OTP_KEYWORDS.any { lower.contains(it) }) return "otp"
        if (PASSWORD_KEYWORDS.any { lower.contains(it) }) return "password"
        if (PAYMENT_KEYWORDS.any { lower.contains(it) }) return "payment"
        if (HEALTH_KEYWORDS.any { lower.contains(it) }) return "health"
        if (MESSAGING_PACKAGE_HINTS.any { pkgLower.contains(it) }) return "private-message"
        return null
    }

    /** Human line for the Live tab / notification. */
    fun humanLine(kind: String): String = when (kind) {
        "otp" -> "OTP screen"
        "banking" -> "Banking app"
        "password" -> "Password field"
        "payment" -> "Payment screen"
        "health" -> "Health content"
        "private-message" -> "Private message"
        else -> "Private content"
    }
}
