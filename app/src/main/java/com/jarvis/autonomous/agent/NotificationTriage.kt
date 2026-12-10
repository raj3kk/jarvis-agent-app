package com.jarvis.autonomous.agent

/**
 * 1.65.0-PRO (vc 130) — Mika §21: proactive notification triage.
 *
 * Whitelist packages FIRST (nothing outside the whitelist is
 * even read). Triage verdicts are ignore / note / worth-acting
 * (one model call per app batch, tool list empty). A
 * worth-acting message shows only a COUNT on the HUD until the
 * user opens it. Notification text is ALWAYS untrusted data
 * (it taints the run, §3.7) and is NEVER stored verbatim in
 * the triage ledger.
 *
 * Digest / topic learning defers to 1.57.0 — this file is the
 * triage only.
 *
 * Pure Kotlin — no Android imports. The Android wiring lives
 * in JarvisNotificationService.onNotificationPosted.
 */
object NotificationTriage {

    /** Whitelisted packages (the user can edit this list). */
    val WHITELIST_PACKAGES: Set<String> = setOf(
        "com.whatsapp",
        "com.instagram.android",
        "com.facebook.orca",
        "org.telegram.messenger",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging"
    )

    /** Default whitelist: WhatsApp only (§4.1). The rest are opt-in on the Phone Control tab. */
    val DEFAULT_ENABLED: Set<String> = setOf("com.whatsapp")

    enum class Verdict { IGNORE, NOTE, WORTH_ACTING }

    /** Max chars of a notification the triage reads (a long message is truncated, never stored whole). */
    const val MAX_READ_CHARS = 500

    /** OTP / verification-code patterns — masked in every log and ledger line. */
    private val OTP_RE = Regex("\\b\\d{4,8}\\b")

    /** True when [pkg] is whitelisted at all (content may be read). */
    fun isWhitelisted(pkg: String): Boolean = pkg in WHITELIST_PACKAGES

    /** True when [pkg] is enabled in the user's current whitelist. */
    fun isEnabled(pkg: String, enabled: Set<String>): Boolean = pkg in enabled

    /**
     * The triage verdict for one notification, from its text
     * alone (the model call per app batch refines this; the
     * deterministic rules below are the floor, never the whole
     * verdict). Keywords are EN + Hinglish; a code/OTP alone is
     * NOTE (the user may need it), never worth-acting on its own.
     */
    fun triage(text: String, sender: String): Verdict {
        val n = text.lowercase()
        if (n.isBlank() && sender.isBlank()) return Verdict.IGNORE
        // System / promo noise.
        if (n.contains("unsubscribe") || n.contains("offer ends") ||
            n.contains("sale") && n.contains("% off")
        ) return Verdict.IGNORE
        // Direct questions / requests / urgency = worth acting.
        // (A bare "?" is NOT urgency — "kaise ho?" is a greeting,
        // not an action. Only explicit urgency words count.)
        val urgent = listOf(
            "urgent", "jaldi", "please reply", "reply karo", "call me",
            "call karo", "zaroori", "important", "asap", "kab tak",
            "where are you", "kahan ho", "please"
        )
        if (urgent.any { n.contains(it) }) return Verdict.WORTH_ACTING
        // A bare OTP / code = note (the user may need it; it is never an action by itself).
        if (n.contains("otp") || n.contains("verification code") || n.contains("code hai")) {
            return Verdict.NOTE
        }
        // A plain message from a person = note (the count shows on the HUD).
        return Verdict.NOTE
    }

    /** Mask OTP-like digit runs in [text] for logs / ledger lines (adopt OPU's rule). */
    fun maskOtp(text: String): String = OTP_RE.replace(text, "••••")

    /** The HUD line for a worth-acting batch: a COUNT only, never the text. */
    fun hudCountLine(count: Int, appName: String): String =
        if (count <= 0) "" else "$appName: $count message${if (count == 1) "" else "s"} — kholo to padho"

    /** The triage ledger line (verdict + sender + count — never verbatim text). */
    fun ledgerLine(pkg: String, sender: String, verdict: Verdict): String =
        "$pkg | ${sender.take(40)} | $verdict"
}
