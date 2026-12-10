package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.45.0 (M2) — unit tests for FieldExtractor: structured identifiers
 * (DocRedactor patterns, first hit wins), generic Label: value lines
 * (allowlisted labels only), and the LLM JSON parser (strict names,
 * no secrets, fail-closed).
 */
class FieldExtractorTest {

    @Test
    fun structuredEmailPhoneAadhaarPanExtracted() {
        val text = "Contact: priyadarshirajindia@gmail.com, Phone 98765 43210, " +
            "Aadhaar 1234 5678 9012, PAN ABCDE1234F."
        val fields = FieldExtractor.extract(text, "doc-1")
        val byName = fields.associateBy { it.name }
        assertEquals("priyadarshirajindia@gmail.com", byName["email"]?.value)
        assertEquals("98765 43210", byName["phone"]?.value)
        assertEquals("1234 5678 9012", byName["aadhaar"]?.value)
        assertEquals("ABCDE1234F", byName["pan"]?.value)
        assertTrue(fields.all { it.sourceDocId == "doc-1" })
        assertTrue(fields.all { it.offset >= 0 })
        assertTrue(fields.all { it.kind == FieldExtractor.KIND_STRUCTURED })
    }

    @Test
    fun gstinIsOneHitNotPanInsideIt() {
        val fields = FieldExtractor.extract("GSTIN 22AAAAA0000A1Z5.", "doc-1")
        assertEquals(listOf("gstin"), fields.map { it.name })
        assertEquals("22AAAAA0000A1Z5", fields[0].value)
    }

    @Test
    fun cardNumberIsNotAlsoAadhaarOrPhone() {
        val fields = FieldExtractor.extract("Card 4111 1111 1111 1111.", "doc-1")
        assertEquals(listOf("card"), fields.map { it.name })
    }

    @Test
    fun accountNumberComesFromLabelOnly() {
        val fields = FieldExtractor.extract("Account No: 12345678901.", "doc-1")
        assertEquals(1, fields.size)
        assertEquals("account number", fields[0].name)
        assertEquals("12345678901", fields[0].value)
        // A bare long digit run with no label is NOT a field.
        assertTrue(FieldExtractor.extract("Order 12345678901 shipped.", "doc-1").isEmpty())
    }

    @Test
    fun labeledNameDobAddressExtracted() {
        val text = "Name: Priyadarshi Raj\nDOB: 12 Jan 1990\nAddress: Patna, Bihar\nCity: Patna"
        val fields = FieldExtractor.extract(text, "doc-1")
        val byName = fields.associateBy { it.name }
        assertEquals("Priyadarshi Raj", byName["name"]?.value)
        assertEquals("12 Jan 1990", byName["dob"]?.value)
        assertEquals("Patna, Bihar", byName["address"]?.value)
        assertEquals("Patna", byName["city"]?.value)
        assertTrue(fields.all { it.kind == FieldExtractor.KIND_LABELED })
    }

    @Test
    fun labeledUnknownLabelsAreIgnored() {
        val text = "Note: bring the blue folder\nMeeting: tomorrow at 10\nStatus: done"
        assertTrue(FieldExtractor.extract(text, "doc-1").isEmpty())
    }

    @Test
    fun labeledSecretsAreNeverExtracted() {
        val text = "Password: hunter2\nOTP: 123456\nATM PIN: 1234\nCVV: 999"
        assertTrue(FieldExtractor.extract(text, "doc-1").isEmpty())
    }

    @Test
    fun labeledPinCodeIsPostalNotSecret() {
        val fields = FieldExtractor.extract("PIN code: 800001", "doc-1")
        assertEquals(1, fields.size)
        assertEquals("pincode", fields[0].name)
        assertEquals("800001", fields[0].value)
    }

    @Test
    fun structuredWinsOverLabeledForSameName() {
        // The labeled line's value is not itself an email address, but
        // a real email sits elsewhere in the doc — the structured hit
        // must win; the labeled junk value must not overwrite it.
        val text = "Reach me at real@home.com.\nEmail: see the card"
        val fields = FieldExtractor.extract(text, "doc-1")
        val emails = fields.filter { it.name == "email" }
        assertEquals(1, emails.size)
        assertEquals("real@home.com", emails[0].value)
        assertEquals(FieldExtractor.KIND_STRUCTURED, emails[0].kind)
    }

    @Test
    fun upiAndIfscExtracted() {
        val text = "UPI: 9876543210@paytm\nIFSC: SBIN0001234"
        val fields = FieldExtractor.extract(text, "doc-1")
        val byName = fields.associateBy { it.name }
        assertEquals("9876543210@paytm", byName["upi"]?.value)
        assertEquals("SBIN0001234", byName["ifsc"]?.value)
    }

    @Test
    fun llmJsonParsesValidArray() {
        val raw = """[{"name":"email","value":"a@b.c"},{"name":"City","value":"Patna"}]"""
        val fields = FieldExtractor.parseLlmFieldsJson(raw, "doc-9")
        assertEquals(2, fields.size)
        assertEquals("email", fields[0].name)
        assertEquals("a@b.c", fields[0].value)
        assertEquals("city", fields[1].name)
        assertEquals("Patna", fields[1].value)
        assertTrue(fields.all { it.kind == FieldExtractor.KIND_LLM })
        assertTrue(fields.all { it.sourceDocId == "doc-9" })
        assertTrue(fields.all { it.offset == -1 })
    }

    @Test
    fun llmJsonStripsFencesAndDropsBadEntries() {
        val raw = "```json\n" +
            "[{\"name\":\"phone\",\"value\":\"98765 43210\"}," +
            "{\"name\":\"password\",\"value\":\"secret\"}," +
            "{\"name\":\"Favourite colour\",\"value\":\"blue\"}," +
            "{\"name\":\"email\",\"value\":\"\"}]\n```"
        val fields = FieldExtractor.parseLlmFieldsJson(raw, "doc-9")
        assertEquals(1, fields.size)
        assertEquals("phone", fields[0].name)
    }

    @Test
    fun llmJsonMalformedReturnsEmpty() {
        assertTrue(FieldExtractor.parseLlmFieldsJson("not json at all", "doc-9").isEmpty())
        assertTrue(FieldExtractor.parseLlmFieldsJson("", "doc-9").isEmpty())
        assertTrue(FieldExtractor.parseLlmFieldsJson("[]", "doc-9").isEmpty())
    }

    @Test
    fun emptyTextExtractsNothing() {
        assertTrue(FieldExtractor.extract("", "doc-1").isEmpty())
        assertTrue(FieldExtractor.extract("   ", "doc-1").isEmpty())
    }
}
