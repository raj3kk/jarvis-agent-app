package com.jarvis.autonomous.data

/**
 * F4 (1.31.0, CEO decision 2026-12-05) — pattern-based redaction
 * of trained-document content BEFORE the hub sync.
 *
 * Trained docs may carry owner personal details (phone, email, bank
 * / UPI / Aadhaar / PAN / GSTIN in an invoice, an OTP in a
 * screenshot transcript). An unredacted hub sync is not allowed, so
 * TrainedIngestion.pushSummaryToHub redacts the summary AND the
 * title through here. The ON-DEVICE save stays FULL text — only the
 * hub push is redacted.
 *
 * Design: replacement, NOT deletion. Each structured identifier is
 * swapped for a short placeholder ([phone], [email], [aadhaar] …)
 * and the surrounding text stays intact, so the hub copy is still
 * readable and searchable. This is deliberately NOT
 * SensitiveRedactor.redact (JarvisEventLog.kt) — that one nukes the
 * WHOLE text when any sensitive word appears, which is far too
 * coarse for a document (one phone number would erase 3,500 chars
 * of useful text).
 *
 * Order matters (longest / most specific first): GSTIN before PAN
 * (a GSTIN contains a PAN substring), card (16 digits) before
 * Aadhaar (12 digits) before phone (10 digits), email before UPI
 * (an email also matches the UPI shape user@host).
 *
 * HONEST LIMIT — personal NAMES cannot be reliably
 * pattern-matched. "Priyadarshi Raj" looks exactly like any other
 * two words, so name redaction here is best-effort only via the
 * structured patterns below. A doc that names the owner in plain
 * words still carries that name to the hub. If a doc is KNOWN to be
 * name-heavy (an ID card, a letterhead), the user should not train
 * it — or a future allow-list step must strip names explicitly.
 * This limit is stated here, in the TrainedIngestion class doc, and
 * in the 1.31.0 delivery report; it is not hidden.
 *
 * Pure: no Android, no I/O — unit-tested on the JVM harness.
 */
object DocRedactor {

    // GSTIN: 2 digits + PAN (5 letters + 4 digits + 1 letter) +
    // 1 entity char + 'Z' + 1 check char. 15 chars total.
    private val GSTIN = Regex("\\b\\d{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]\\b")

    // Udyam Registration Number: UDYAM-XX-00-0000000.
    private val UDYAM = Regex("\\bUDYAM-[A-Z]{2}-\\d{2}-\\d{7}\\b")

    // Card: 16 digits, optionally grouped in 4s (spaces / dashes).
    private val CARD = Regex("\\b(?:\\d{4}[\\s-]?){3}\\d{4}\\b")

    // Aadhaar: 12 digits, optionally grouped 4-4-4 (spaces / dashes).
    private val AADHAAR = Regex("\\b\\d{4}[\\s-]?\\d{4}[\\s-]?\\d{4}\\b")

    // Email: user@host.tld — redacted before UPI (same @ shape).
    private val EMAIL = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")

    // UPI id: handle@bank (no dot-TLD — that was an email, already
    // gone). Handles like name@okhdfcbank, 9876543210@paytm.
    private val UPI = Regex("\\b[A-Za-z0-9._\\-]{2,}@[A-Za-z]{2,}\\b")

    // Phone: +91 with optional spaces/dashes, then a 10-digit
    // Indian mobile (starts 6-9), optionally split 5-5.
    private val PHONE_INTL =
        Regex("\\+91[\\s\\-]*[6-9]\\d{4}[\\s\\-]?\\d{5}")

    // Phone: bare 10-digit mobile, optional leading 91 / 0, no +.
    // Word boundaries keep it from eating digits out of longer
    // numbers (an Aadhaar / card run is already gone by now, and a
    // 10-digit prefix of a 12-digit run has no trailing boundary).
    private val PHONE_BARE =
        Regex("\\b(?:91[\\s\\-]?|0)?[6-9]\\d{4}[\\s\\-]?\\d{5}\\b")

    // PAN: 5 letters + 4 digits + 1 letter.
    private val PAN = Regex("\\b[A-Z]{5}[0-9]{4}[A-Z]\\b")

    // IFSC: 4 letters + 0 + 6 alphanumerics.
    private val IFSC = Regex("\\b[A-Z]{4}0[A-Z0-9]{6}\\b")

    // Account number: label-anchored ONLY (a/c no, account number,
    // acc no …) + 9-18 digits. A bare 9-18 digit run is NOT
    // redacted — it could be an order / invoice / receipt number,
    // and guessing wrong would gut the doc. The label is kept, the
    // digits are replaced.
    private val ACCOUNT_LABELED = Regex(
        "(?i)(a/?c\\s*(?:no\\.?|number)?|account\\s*(?:no\\.?|number)?)\\s*[:\\-]?\\s*\\d[\\d\\s\\-]{8,17}"
    )

    // OTP / password / PIN-shaped values: label + value. The label
    // is kept (so the reader knows a secret was here), the value is
    // replaced. Two guards keep this from eating prose:
    // - The value must follow an explicit separator (":", "=", "-")
    //   OR contain a digit (OTP/PIN/CVV are numeric; a bare word
    //   after "password" with no separator is prose — "password
    //   reset link" must survive intact).
    // - "PIN code <6 digits>" is a POSTAL pin code, not a secret:
    //   the PIN pattern refuses to match when "code" follows the
    //   label, so Indian addresses keep their pincode.
    // A bare 6-digit number is NOT redacted — it could be a pincode,
    // a year, an amount.
    private val SECRET_LABELED = Regex(
        "(?i)\\b(otp|password|passwd|pwd|cvv)\\b" +
            "(?:\\s+(?:code|number|no\\.?|is|hai|hain))*" +
            "(?:\\s*[:=\\-]\\s*\\S+|\\s+\\S*\\d\\S*)"
    )
    private val PIN_LABELED = Regex(
        "(?i)\\b(pin)\\b(?!\\s+code\\b)(?:\\s+is)?" +
            "(?:\\s*[:=\\-]\\s*\\S+|\\s+\\S*\\d\\S*)"
    )

    /**
     * Redacts structured identifiers in [text], keeping the rest
     * intact. Idempotent on already-redacted text (placeholders
     * match no pattern). Never throws — a regex failure returns the
     * input unchanged rather than losing the doc.
     */
    fun redactForHub(text: String): String {
        if (text.isEmpty()) return text
        return runCatching {
            var out = text
            out = GSTIN.replace(out, "[gstin]")
            out = UDYAM.replace(out, "[udyam]")
            out = CARD.replace(out, "[card]")
            out = AADHAAR.replace(out, "[aadhaar]")
            out = EMAIL.replace(out, "[email]")
            out = UPI.replace(out, "[upi]")
            out = PHONE_INTL.replace(out, "[phone]")
            out = PHONE_BARE.replace(out, "[phone]")
            out = PAN.replace(out, "[pan]")
            out = IFSC.replace(out, "[ifsc]")
            out = ACCOUNT_LABELED.replace(out) { m ->
                // Keep the label ("Account No: "), drop the digits.
                val label = m.groupValues[1]
                "$label [account]"
            }
            out = SECRET_LABELED.replace(out) { m ->
                val label = m.groupValues[1]
                "$label: [redacted]"
            }
            out = PIN_LABELED.replace(out) { m ->
                "${m.groupValues[1]}: [redacted]"
            }
            out
        }.getOrDefault(text)
    }

    /**
     * 1.45.0 (M2) — extract the structured identifiers in [text]
     * (kind + value + character offset), using the SAME patterns and
     * the SAME order as [redactForHub] — the patterns live in exactly
     * one place. A character range claimed by an earlier (longer /
     * more specific) pattern is never claimed again, so a GSTIN is
     * one "gstin" hit (never a "pan" inside it) and a 16-digit card
     * number is never also an Aadhaar / phone hit. Secrets (OTP /
     * password / PIN / CVV) are deliberately NOT extracted — there
     * is no extractor for them, and the FieldStore refuses them too.
     * Never throws — a regex failure returns an empty list.
     */
    data class StructuredIdentifier(
        val kind: String, // gstin | udyam | card | aadhaar | email | upi | phone | pan | ifsc | account
        val value: String,
        val offset: Int
    )

    fun extractStructuredIdentifiers(text: String): List<StructuredIdentifier> {
        if (text.isEmpty()) return emptyList()
        return runCatching {
            val out = ArrayList<StructuredIdentifier>()
            val consumed = ArrayList<IntRange>()
            fun claim(kind: String, match: MatchResult, value: String) {
                val range = match.range
                if (consumed.any { it.first <= range.last && range.first <= it.last }) return
                val clean = value.trim()
                if (clean.isEmpty()) return
                consumed.add(range)
                out.add(StructuredIdentifier(kind, clean, range.first))
            }
            for (m in GSTIN.findAll(text)) claim("gstin", m, m.value)
            for (m in UDYAM.findAll(text)) claim("udyam", m, m.value)
            for (m in CARD.findAll(text)) claim("card", m, m.value)
            for (m in AADHAAR.findAll(text)) claim("aadhaar", m, m.value)
            for (m in EMAIL.findAll(text)) claim("email", m, m.value)
            for (m in UPI.findAll(text)) claim("upi", m, m.value)
            for (m in PHONE_INTL.findAll(text)) claim("phone", m, m.value)
            for (m in PHONE_BARE.findAll(text)) claim("phone", m, m.value)
            for (m in PAN.findAll(text)) claim("pan", m, m.value)
            for (m in IFSC.findAll(text)) claim("ifsc", m, m.value)
            for (m in ACCOUNT_LABELED.findAll(text)) {
                // Keep the digits, drop the label ("Account No: ").
                val label = m.groupValues[1]
                val digits = m.value.removePrefix(label)
                    .trimStart(':', '-', ' ').trim()
                claim("account", m, digits)
            }
            out
        }.getOrDefault(emptyList())
    }
}
