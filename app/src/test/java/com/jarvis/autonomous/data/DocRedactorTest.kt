package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * F4 (1.31.0) — unit tests for DocRedactor.redactForHub: structured
 * identifiers are replaced, surrounding text stays intact, and the
 * honest limits (names stay, bare numbers stay) hold.
 */
class DocRedactorTest {

    @Test
    fun emailIsReplaced() {
        val out = DocRedactor.redactForHub("Contact me at priyadarshirajindia@gmail.com for details.")
        assertTrue(out.contains("[email]"))
        assertFalse(out.contains("gmail.com"))
        assertTrue(out.contains("Contact me at"))
        assertTrue(out.contains("for details."))
    }

    @Test
    fun phoneIntlAndBareAreReplaced() {
        val out = DocRedactor.redactForHub("Call +91 98765 43210 or 9876543210.")
        assertEquals(2, out.split("[phone]").size - 1)
        assertFalse(out.contains("98765"))
    }

    @Test
    fun phoneBareSpacedIsReplaced() {
        assertEquals("Call [phone].", DocRedactor.redactForHub("Call 98765 43210."))
    }

    @Test
    fun aadhaarSpacedAndUnspacedAreReplaced() {
        assertEquals("Aadhaar [aadhaar].", DocRedactor.redactForHub("Aadhaar 1234 5678 9012."))
        assertEquals("Aadhaar [aadhaar].", DocRedactor.redactForHub("Aadhaar 123456789012."))
    }

    @Test
    fun panIsReplaced() {
        val out = DocRedactor.redactForHub("PAN ABCDE1234F hai.")
        assertTrue(out.contains("[pan]"))
        assertFalse(out.contains("ABCDE1234F"))
    }

    @Test
    fun gstinIsReplacedWholeNotAsPan() {
        // GSTIN contains a PAN substring — the whole GSTIN must go
        // as [gstin], never a partial [pan] inside it.
        val out = DocRedactor.redactForHub("GSTIN 22AAAAA0000A1Z5.")
        assertTrue(out.contains("[gstin]"))
        assertFalse(out.contains("[pan]"))
        assertFalse(out.contains("22AAAAA"))
    }

    @Test
    fun upiIsReplaced() {
        val out = DocRedactor.redactForHub("Pay to raj@okhdfcbank for the order.")
        assertTrue(out.contains("[upi]"))
        assertFalse(out.contains("okhdfcbank"))
    }

    @Test
    fun emailBeatsUpiShape() {
        // user@host.tld is an email, not a UPI id.
        val out = DocRedactor.redactForHub("Mail a@b.com and pay raj@okhdfcbank.")
        assertTrue(out.contains("[email]"))
        assertTrue(out.contains("[upi]"))
    }

    @Test
    fun udyamIsReplaced() {
        val out = DocRedactor.redactForHub("Udyam UDYAM-DL-01-1234567 registered.")
        assertTrue(out.contains("[udyam]"))
        assertFalse(out.contains("UDYAM-DL"))
    }

    @Test
    fun ifscIsReplaced() {
        val out = DocRedactor.redactForHub("IFSC SBIN0001234.")
        assertTrue(out.contains("[ifsc]"))
        assertFalse(out.contains("SBIN0001234"))
    }

    @Test
    fun accountNumberLabelAnchoredOnly() {
        val out = DocRedactor.redactForHub("Account No: 12345678901 transfer karo.")
        assertTrue(out.contains("[account]"))
        assertTrue(out.contains("Account No"))
        assertFalse(out.contains("12345678901"))
    }

    @Test
    fun bareLongNumberWithoutLabelStays() {
        // A bare 11-digit run with no "account" label could be an
        // order / invoice number — it is NOT redacted (documented
        // limit of the label-anchored rule).
        val out = DocRedactor.redactForHub("Order 12345678901 dispatched.")
        assertTrue(out.contains("12345678901"))
        assertFalse(out.contains("[account]"))
    }

    @Test
    fun otpLabelValueIsReplacedButBareOtpStays() {
        assertEquals("OTP: [redacted]", DocRedactor.redactForHub("OTP: 482913"))
        // Filler words ("code", "is") are skipped, the digits go.
        assertEquals("Your OTP: [redacted]", DocRedactor.redactForHub("Your OTP code is 482913"))
        // A bare 6-digit number could be a pincode or an amount —
        // without the OTP label it stays.
        assertEquals("482913", DocRedactor.redactForHub("482913"))
    }

    @Test
    fun pinCodePostalAddressStaysButSecretPinGoes() {
        // "PIN code" is a postal PIN code, not a secret — it stays.
        assertEquals(
            "Address: Patna, PIN code 800001.",
            DocRedactor.redactForHub("Address: Patna, PIN code 800001.")
        )
        assertEquals("PIN: [redacted]", DocRedactor.redactForHub("PIN: 4829"))
        assertEquals("PIN: [redacted]", DocRedactor.redactForHub("PIN is 4829"))
    }

    @Test
    fun passwordResetProseStays() {
        // A bare word after "password" with no separator and no
        // digit is prose, not a credential.
        assertEquals(
            "Click password reset link.",
            DocRedactor.redactForHub("Click password reset link.")
        )
        assertEquals(
            "password: [redacted]",
            DocRedactor.redactForHub("password: hunter2")
        )
    }

    @Test
    fun cardSixteenDigitsReplacedBeforeAadhaar() {
        // 16 digits must go as [card], not as a partial [aadhaar]
        // over the first 12 digits.
        val out = DocRedactor.redactForHub("Card 4111 1111 1111 1111.")
        assertTrue(out.contains("[card]"))
        assertFalse(out.contains("[aadhaar]"))
    }

    @Test
    fun surroundingTextAndNamesStayIntact() {
        // Honest limit: personal NAMES cannot be pattern-matched.
        val out = DocRedactor.redactForHub(
            "My name is Priyadarshi and my email is x@y.com, call me."
        )
        assertTrue(out.contains("Priyadarshi"))
        assertTrue(out.contains("[email]"))
        assertTrue(out.contains("call me."))
    }

    @Test
    fun redactionIsIdempotent() {
        val once = DocRedactor.redactForHub("Call 9876543210 or mail a@b.com, OTP: 123456.")
        assertEquals(once, DocRedactor.redactForHub(once))
    }

    @Test
    fun emptyAndCleanTextPassThrough() {
        assertEquals("", DocRedactor.redactForHub(""))
        val clean = "Hello world, kaam ho gaya — koi number nahi hai."
        assertEquals(clean, DocRedactor.redactForHub(clean))
    }

    // ---- 1.45.0 (M2): extractStructuredIdentifiers ---------------

    @Test
    fun extractFindsEmailPhoneAadhaarPanWithOffsets() {
        val text = "Mail a@b.com, call 98765 43210, Aadhaar 1234 5678 9012, PAN ABCDE1234F."
        val hits = DocRedactor.extractStructuredIdentifiers(text)
        val byKind = hits.associateBy { it.kind }
        assertEquals("a@b.com", byKind["email"]?.value)
        assertEquals("98765 43210", byKind["phone"]?.value)
        assertEquals("1234 5678 9012", byKind["aadhaar"]?.value)
        assertEquals("ABCDE1234F", byKind["pan"]?.value)
        assertEquals(text.indexOf("a@b.com"), byKind["email"]?.offset)
        assertEquals(text.indexOf("98765 43210"), byKind["phone"]?.offset)
    }

    @Test
    fun extractGstinHasNoPanInsideIt() {
        val hits = DocRedactor.extractStructuredIdentifiers("GSTIN 22AAAAA0000A1Z5.")
        assertEquals(listOf("gstin"), hits.map { it.kind })
        assertEquals("22AAAAA0000A1Z5", hits[0].value)
    }

    @Test
    fun extractCardHasNoAadhaarOrPhoneInsideIt() {
        val hits = DocRedactor.extractStructuredIdentifiers("Card 4111 1111 1111 1111.")
        assertEquals(listOf("card"), hits.map { it.kind })
    }

    @Test
    fun extractAccountKeepsDigitsOnly() {
        val hits = DocRedactor.extractStructuredIdentifiers("Account No: 12345678901.")
        assertEquals(1, hits.size)
        assertEquals("account", hits[0].kind)
        assertEquals("12345678901", hits[0].value)
    }

    @Test
    fun extractSecretsAreNotExtracted() {
        // OTP / password / PIN / CVV have no extractor — the
        // FieldStore must never see them.
        val hits = DocRedactor.extractStructuredIdentifiers(
            "OTP: 123456, password hunter2, ATM PIN 1234, CVV 999."
        )
        assertTrue(hits.isEmpty())
    }

    @Test
    fun extractEmptyTextIsEmpty() {
        assertTrue(DocRedactor.extractStructuredIdentifiers("").isEmpty())
        assertTrue(
            DocRedactor.extractStructuredIdentifiers("Hello world, no numbers here.").isEmpty()
        )
    }
}
