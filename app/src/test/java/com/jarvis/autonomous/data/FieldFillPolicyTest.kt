package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.45.0 (M2) — unit tests for FieldFillPolicy: name normalisation,
 * alias folding, the secret-label guard, fill resolution precedence
 * (confirmed > extracted-on-blank > model value), and the
 * "Yaad se" remembered-details block.
 */
class FieldFillPolicyTest {

    @Test
    fun normalizeLabelTrimsAndFoldsSpaces() {
        assertEquals("mobile no", FieldFillPolicy.normalizeLabel("  Mobile   No: "))
        assertEquals("email", FieldFillPolicy.normalizeLabel("EMAIL"))
        assertEquals("a/c no", FieldFillPolicy.normalizeLabel("A/C No."))
    }

    @Test
    fun canonicalNameFoldsAliases() {
        assertEquals("phone", FieldFillPolicy.canonicalName("Mobile No"))
        assertEquals("phone", FieldFillPolicy.canonicalName("mobile number"))
        assertEquals("email", FieldFillPolicy.canonicalName("Email ID"))
        assertEquals("dob", FieldFillPolicy.canonicalName("Janm Tithi"))
        assertEquals("dob", FieldFillPolicy.canonicalName("Date of Birth"))
        assertEquals("pincode", FieldFillPolicy.canonicalName("PIN code"))
        assertEquals("account number", FieldFillPolicy.canonicalName("A/C No"))
        assertEquals("name", FieldFillPolicy.canonicalName("Naam"))
    }

    @Test
    fun canonicalNameRejectsUnknownLabels() {
        assertNull(FieldFillPolicy.canonicalName("Random Thing"))
        assertNull(FieldFillPolicy.canonicalName("Note"))
        assertNull(FieldFillPolicy.canonicalName(""))
    }

    @Test
    fun resolveCanonicalNameFindsContainedField() {
        assertEquals("email", FieldFillPolicy.resolveCanonicalName("Enter your email address"))
        assertEquals("phone", FieldFillPolicy.resolveCanonicalName("Your mobile number here"))
        assertEquals("account number", FieldFillPolicy.resolveCanonicalName("Bank account number"))
        assertNull(FieldFillPolicy.resolveCanonicalName("Favourite colour"))
    }

    @Test
    fun secretLabelsAreRefused() {
        assertTrue(FieldFillPolicy.isSecretLabel("OTP"))
        assertTrue(FieldFillPolicy.isSecretLabel("Password"))
        assertTrue(FieldFillPolicy.isSecretLabel("ATM PIN"))
        assertTrue(FieldFillPolicy.isSecretLabel("UPI PIN"))
        assertTrue(FieldFillPolicy.isSecretLabel("CVV"))
        assertTrue(FieldFillPolicy.isSecretLabel("Passwd"))
        // PIN code is the postal pincode, not a secret.
        assertFalse(FieldFillPolicy.isSecretLabel("PIN code"))
        assertFalse(FieldFillPolicy.isSecretLabel("Pincode"))
        assertFalse(FieldFillPolicy.isSecretLabel("Phone"))
        assertFalse(FieldFillPolicy.isSecretLabel("Email"))
    }

    @Test
    fun confirmedFieldAlwaysWins() {
        val store = mapOf(
            "phone" to FieldRecord("phone", "98765 43210", "hud-detail", "", -1, 1L, true)
        )
        val out = FieldFillPolicy.resolveFillFields(
            listOf(FieldFillPolicy.FieldInput("phone", "11111 22222"))
        ) { store[FieldFillPolicy.resolveCanonicalName(it)] }
        assertEquals("98765 43210", out.fields[0].value)
        assertTrue(out.fields[0].fromMemory)
        assertEquals(1, out.fromMemoryCount)
    }

    @Test
    fun extractedFieldWinsOnBlankModelValue() {
        val store = mapOf(
            "email" to FieldRecord("email", "a@b.c", "pdf", "doc-1", 10, 1L, false)
        )
        val out = FieldFillPolicy.resolveFillFields(
            listOf(FieldFillPolicy.FieldInput("email", ""))
        ) { store[FieldFillPolicy.resolveCanonicalName(it)] }
        assertEquals("a@b.c", out.fields[0].value)
        assertTrue(out.fields[0].fromMemory)
    }

    @Test
    fun extractedFieldLosesOnlyToVerbatimCurrentTurnValue() {
        // Samajhdar P2: the remembered value wins unless the
        // model's value appears verbatim in the user's current
        // turn (the user just gave a fresher number in chat).
        val store = mapOf(
            "phone" to FieldRecord("phone", "98765 43210", "pdf", "doc-1", 10, 1L, false)
        )
        val lookup = { label: String ->
            store[FieldFillPolicy.resolveCanonicalName(label)]
        }
        // Not in the current turn: remembered wins over a
        // hallucinated-but-plausible model value.
        val remembered = FieldFillPolicy.resolveFillFields(
            listOf(FieldFillPolicy.FieldInput("phone", "98111 22222")),
            currentUserTurn = "form bhar do",
            lookup = lookup
        )
        assertEquals("98765 43210", remembered.fields[0].value)
        assertTrue(remembered.fields[0].fromMemory)
        // Verbatim in the current turn: the fresh value stands.
        val fresh = FieldFillPolicy.resolveFillFields(
            listOf(FieldFillPolicy.FieldInput("phone", "98111 22222")),
            currentUserTurn = "mera naya number 98111 22222 hai, form bharo",
            lookup = lookup
        )
        assertEquals("98111 22222", fresh.fields[0].value)
        assertFalse(fresh.fields[0].fromMemory)
        assertEquals(0, fresh.fromMemoryCount)
    }

    @Test
    fun extractedFieldCountsWhenModelMatchesIt() {
        val store = mapOf(
            "phone" to FieldRecord("phone", "98765 43210", "pdf", "doc-1", 10, 1L, false)
        )
        val out = FieldFillPolicy.resolveFillFields(
            listOf(FieldFillPolicy.FieldInput("phone", "98765 43210"))
        ) { store[FieldFillPolicy.resolveCanonicalName(it)] }
        assertEquals("98765 43210", out.fields[0].value)
        assertTrue(out.fields[0].fromMemory)
    }

    @Test
    fun missKeepsModelValueAndSecretNeverSubstitutes() {
        val store = mapOf(
            "phone" to FieldRecord("phone", "98765 43210", "pdf", "doc-1", 10, 1L, true)
        )
        val out = FieldFillPolicy.resolveFillFields(
            listOf(
                FieldFillPolicy.FieldInput("city", "Patna"),
                FieldFillPolicy.FieldInput("password", "hunter2")
            )
        ) { store[FieldFillPolicy.resolveCanonicalName(it)] }
        assertEquals("Patna", out.fields[0].value)
        assertFalse(out.fields[0].fromMemory)
        assertEquals("hunter2", out.fields[1].value)
        assertFalse(out.fields[1].fromMemory)
        assertEquals(0, out.fromMemoryCount)
    }

    @Test
    fun rememberedDetailsBlockIsEmptyWithoutHits() {
        assertEquals(
            "",
            FieldFillPolicy.rememberedDetailsBlock(
                listOf("email" to null, "phone" to null)
            )
        )
        assertEquals("", FieldFillPolicy.rememberedDetailsBlock(emptyList()))
    }

    @Test
    fun rememberedDetailsBlockListsHits() {
        val block = FieldFillPolicy.rememberedDetailsBlock(
            listOf("email" to "a@b.c", "phone" to "98765 43210", "city" to null)
        )
        assertTrue(block.contains("Yaad se"))
        assertTrue(block.contains("email: a@b.c"))
        assertTrue(block.contains("phone: 98765 43210"))
        assertFalse(block.contains("city"))
    }

    @Test
    fun rememberedDetailsBlockCapsAtTen() {
        val pairs = (1..15).map { "field$it" to "v$it" }
        val block = FieldFillPolicy.rememberedDetailsBlock(pairs)
        assertEquals(10, block.lines().count { it.startsWith("field") })
    }
}
