package com.jarvis.autonomous.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Samajhdar P5 correction: saved pattern = work pattern only.
 * Name/email/phone/number never survive into a saved skill.
 */
class PatternRedactionPolicyTest {

    private val known = listOf(
        "Priyadarshi Raj", "priya@example.com", "9876543210",
        "Station Road, Purnea"
    )

    @Test
    fun knownValuesAndStructuredIdsRedacted() {
        val out = PatternRedactionPolicy.redactPattern(
            "Priyadarshi Raj ka order 123456789012 priya@example.com " +
                "9876543210 Station Road, Purnea par bhejo",
            known
        )
        assertFalse(out.contains("Priyadarshi"))
        assertFalse(out.contains("Raj"))
        assertFalse(out.contains("priya@example.com"))
        assertFalse(out.contains("9876543210"))
        assertFalse(out.contains("123456789012"))
        assertFalse(out.contains("Purnea"))
        assertTrue(out.contains("order"))
        assertFalse(PatternRedactionPolicy.containsPersonalDetail(out, known))
    }

    @Test
    fun unknownEmailAndLongNumberRedacted() {
        val out = PatternRedactionPolicy.redactPattern(
            "kisi@aur.com ko account 50100234567890 se bhejo"
        )
        assertFalse(out.contains("kisi@aur.com"))
        assertFalse(out.contains("50100234567890"))
    }

    @Test
    fun containsPersonalDetailDetectsLeak() {
        assertTrue(
            PatternRedactionPolicy.containsPersonalDetail(
                "mail priya@example.com", known
            )
        )
        assertTrue(
            PatternRedactionPolicy.containsPersonalDetail(
                "Priyadarshi Raj ka kaam", known
            )
        )
        assertFalse(
            PatternRedactionPolicy.containsPersonalDetail(
                "orders page kholo aur export karo", known
            )
        )
    }
}
