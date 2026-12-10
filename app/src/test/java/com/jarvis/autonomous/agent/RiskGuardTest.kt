package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RiskGuardTest {

    @Test fun `pay now is strong money`() {
        val c = RiskGuard.classify("Pay Now")
        assertEquals(RiskGuard.Tier.MONEY, c.tier)
        assertEquals(RiskGuard.Strength.STRONG, c.strength)
    }

    @Test fun `pending payment does not trip`() {
        val c = RiskGuard.classify("Pending payment — order #1234")
        assertEquals(RiskGuard.Tier.NONE, c.tier)
    }

    @Test fun `payment successful does not trip`() {
        assertEquals(RiskGuard.Tier.NONE, RiskGuard.classify("Payment successful").tier)
    }

    @Test fun `browsing a shop does not raise money`() {
        assertEquals(RiskGuard.Tier.NONE, RiskGuard.classify("Browsing shoes").tier)
    }

    @Test fun `hinglish paise bhejo is strong money`() {
        assertEquals(RiskGuard.Tier.MONEY, RiskGuard.classify("paise bhejo").tier)
    }

    @Test fun `otp is strong security`() {
        assertEquals(RiskGuard.Tier.SECURITY, RiskGuard.classify("Enter OTP").tier)
    }

    @Test fun `delete is strong delete`() {
        assertEquals(RiskGuard.Tier.DELETE, RiskGuard.classify("Delete this photo").tier)
    }

    @Test fun `strong keyword always stands against a safe declaration`() {
        val combined = RiskGuard.combine(
            RiskGuard.classify("Pay now"), declaredRisk = "safe", deleteScope = ""
        )
        assertTrue(combined.needsConfirm)
        assertEquals(RiskGuard.Tier.MONEY, combined.tier)
    }

    @Test fun `declaration can only raise, never lower`() {
        // Weak keyword (settings) + a delete declaration -> DELETE, confirms.
        val combined = RiskGuard.combine(
            RiskGuard.classify("Settings"), declaredRisk = "delete", deleteScope = "single"
        )
        assertEquals(RiskGuard.Tier.DELETE, combined.tier)
        assertTrue(combined.needsConfirm)
    }

    @Test fun `delete rule - single named item needs no card, delete-all always asks`() {
        assertFalse(RiskGuard.deleteNeedsConfirm(userNamedSingleItem = true, deleteScope = "single"))
        assertTrue(RiskGuard.deleteNeedsConfirm(userNamedSingleItem = true, deleteScope = "all"))
        assertTrue(RiskGuard.deleteNeedsConfirm(userNamedSingleItem = true, deleteScope = "trash"))
        assertTrue(RiskGuard.deleteNeedsConfirm(userNamedSingleItem = false, deleteScope = "single"))
    }

    @Test fun `taint forces send confirm`() {
        val taint = RiskGuard.RunTaint()
        assertFalse(taint.sendNeedsConfirm())
        taint.mark()
        assertTrue(taint.sendNeedsConfirm())
        taint.clear()
        assertFalse(taint.sendNeedsConfirm())
    }
}
