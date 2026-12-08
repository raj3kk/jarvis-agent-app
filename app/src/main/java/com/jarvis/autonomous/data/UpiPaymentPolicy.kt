package com.jarvis.autonomous.data

import java.net.URLEncoder
import java.util.Locale

/**
 * 1.36.10 (audit 0031 §3 gap 8, `cat-upi-helper` executor,
 * `upi-intent` tool) — pure UPI payment-link builder. No Android
 * here — the engine opens the link with an ACTION_VIEW chooser in
 * the user's own UPI app. Runs on the JVM harness and in CI.
 *
 * Rules (from the catalog manifest): the payee must be a UPI ID
 * (a display name is NOT enough — there is no name→VPA lookup,
 * and guessing one would send money to the wrong person); the
 * amount must be > 0; a bad input returns null, never a
 * half-built link. Jarvis never completes a payment — the link
 * only OPENS the user's UPI app.
 */
object UpiPaymentPolicy {

    /** VPA shape — the same pattern `DocRedactor` uses for UPI
     *  ids (`handle@bank`, no dot-TLD, so an email never matches). */
    private val VPA = Regex("^[A-Za-z0-9._\\-]{2,}@[A-Za-z]{2,}$")

    fun isValidVpa(payee: String): Boolean = VPA.matches(payee.trim())

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /**
     * `upi://pay?pa=<vpa>&pn=<name>&am=<amount>&cu=INR&tn=<note>`.
     * [payee] must be a UPI ID; [displayName] is the optional
     * human name shown in the UPI app (defaults to the VPA);
     * [amount] must be > 0. Null on any bad input.
     */
    fun buildUpiLink(
        payee: String,
        amount: Double,
        displayName: String = "",
        note: String = ""
    ): String? {
        val vpa = payee.trim()
        if (!isValidVpa(vpa)) return null
        if (!amount.isFinite() || amount <= 0.0) return null
        val am = if (amount == kotlin.math.floor(amount)) {
            amount.toLong().toString()
        } else {
            // Two decimals, kept (500.5 → "500.50") — the UPI
            // `am` field takes a decimal amount, and trimming
            // the zero only invites a mismatch with what the
            // user was told. Locale.US: the separator must be
            // ".", never a locale comma.
            "%.2f".format(Locale.US, amount)
        }
        val sb = StringBuilder("upi://pay?pa=").append(enc(vpa))
        val pn = displayName.trim().ifBlank { vpa }
        sb.append("&pn=").append(enc(pn))
        sb.append("&am=").append(am)
        sb.append("&cu=INR")
        if (note.isNotBlank()) sb.append("&tn=").append(enc(note.trim().take(80)))
        return sb.toString()
    }
}
