package com.jarvis.autonomous.data

/**
 * Samajhdar P5 correction (user, 2026-12-11): "personal details
 * nhi, bina personal details kaam ka pattern save hoga skill ban
 * ke". A saved pattern/skill — local TRIAL install, hub proposal,
 * pattern sync — carries the WORK PATTERN ONLY. Name, email,
 * phone/numbers, documents, credentials, addresses and account
 * ids are stripped before saving (F4 redaction, mandatory).
 * Credentials stay vault-only on-device (SL-15).
 *
 * Deterministic, pure: known personal values (the user's
 * remembered FieldStore values — name/email/phone/address…)
 * are replaced first, then the structured-identifier redactor
 * ([DocRedactor.redactForHub]: GSTIN/PAN/Aadhaar/card/email/UPI/
 * phone/IFSC/account/secret-labelled), then any remaining long
 * digit run (order/account ids). [containsPersonalDetail] is
 * the post-redaction refusal check: if anything personal still
 * shows, the save is refused rather than half-redacted.
 */
object PatternRedactionPolicy {

    private val EMAIL = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val LONG_DIGITS = Regex("\\d[\\d\\s\\-]{6,}\\d")
    private val UPI_LIKE = Regex("\\b[A-Za-z0-9._\\-]{2,}@[A-Za-z]{2,}\\b")

    /** Pattern-only form of [text]: personal details → param markers. */
    fun redactPattern(
        text: String,
        knownPersonalValues: List<String> = emptyList()
    ): String {
        if (text.isEmpty()) return text
        var out = text
        // Known values first (name/address have no pattern shape —
        // only the user's own remembered values can catch them).
        for (value in knownPersonalValues
            .map { it.trim() }
            .filter { it.length >= 3 }
            .sortedByDescending { it.length }
        ) {
            out = out.replace(value, "{{param:personal}}", ignoreCase = true)
            // Also each significant word of a multi-word value
            // (a surname alone in a click label is still personal).
            for (word in value.split(Regex("\\s+")).filter { it.length >= 4 }) {
                out = Regex(
                    "\\b" + Regex.escape(word) + "\\b",
                    RegexOption.IGNORE_CASE
                ).replace(out, "{{param:personal}}")
            }
        }
        out = DocRedactor.redactForHub(out)
        out = LONG_DIGITS.replace(out, "{{param:number}}")
        return out
    }

    /**
     * True when [text] still carries a personal detail after
     * redaction should have run — the save-refusal check.
     */
    fun containsPersonalDetail(
        text: String,
        knownPersonalValues: List<String> = emptyList()
    ): Boolean {
        if (EMAIL.containsMatchIn(text)) return true
        if (UPI_LIKE.containsMatchIn(text)) return true
        if (LONG_DIGITS.containsMatchIn(text)) return true
        val lower = text.lowercase()
        return knownPersonalValues
            .map { it.trim() }
            .filter { it.length >= 3 }
            .any { lower.contains(it.lowercase()) }
    }
}
