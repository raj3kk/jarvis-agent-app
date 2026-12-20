package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2.0.0 selling launch: daam/trial/payment-state ka sach. */
class SellingPolicy2000Test {

    @Test
    fun plansMatchLockedPricing() {
        assertEquals(listOf("free", "pro", "business"), SellingPolicy2000.PLANS.map { it.tier })
        assertTrue(SellingPolicy2000.PLANS[0].priceLine.contains("₹0"))
        assertTrue(SellingPolicy2000.PLANS[1].priceLine.contains("₹999"))
        assertTrue(SellingPolicy2000.PLANS[2].priceLine.contains("₹2,999"))
        assertEquals(7, SellingPolicy2000.TRIAL_DAYS)
    }

    @Test
    fun paymentLineNeverAsksMoneyWhenVpaMissing() {
        val line = SellingPolicy2000.paymentLine(vpaConfigured = false)
        assertTrue(line.contains("mat bhejo"))
        assertTrue(line.contains("trial"))
        val ready = SellingPolicy2000.paymentLine(vpaConfigured = true)
        assertTrue(ready.contains("UTR"))
        assertTrue(ready.contains("PIN hamesha tum"))
    }

    @Test
    fun paymentLine245TriStateSach() {
        // 2.4.5 confirmation jad: hardcode false hata.
        assertTrue(SellingPolicy2000.paymentLine245(true)
            .contains("UTR"))
        assertTrue(SellingPolicy2000.paymentLine245(false)
            .contains("mat bhejo"))
        val unknown = SellingPolicy2000.paymentLine245(null)
        assertTrue(unknown.contains("confirm"))
        assertFalse(unknown.contains("jald chalu hoga"))
        // Priority support / email jawab vaada code se
        // bada tha, dono hate.
        val all = (SellingPolicy2000.PLANS.flatMap { it.lines } +
            SellingPolicy2000.SUPPORT_LINES).joinToString(" ")
        assertFalse(all.contains("Priority support"))
        assertFalse(all.contains("jawab login wale email"))
        assertTrue(all.contains("Mere ticket"))
    }

    @Test
    fun trialAndSignupLinesAreHonest() {
        val all = (SellingPolicy2000.TRIAL_LINES + SellingPolicy2000.SIGNUP_LINES).joinToString(" ")
        assertTrue(all.contains("card nahi"))
        assertTrue(all.contains("sirf ek baar"))
        assertTrue(all.contains("auto-charge nahi"))
        assertTrue(all.contains("6-digit code"))
    }

    @Test
    fun planStateLinesCoverEveryState() {
        assertTrue(SellingPolicy2000.planStateLine("trial", "2026-12-19").contains("trial"))
        assertTrue(SellingPolicy2000.planStateLine("active", null).contains("Paid"))
        assertTrue(SellingPolicy2000.planStateLine("grace", null).contains("grace"))
        assertTrue(SellingPolicy2000.planStateLine("free", null).contains("Free"))
        assertTrue(SellingPolicy2000.planStateLine("???", null).contains("nahi mil"))
    }

    @Test
    fun utrShapeAndSupportSafety() {
        assertTrue(SellingPolicy2000.looksLikeUtr("123456789012"))
        assertFalse(SellingPolicy2000.looksLikeUtr("12345"))
        assertFalse(SellingPolicy2000.looksLikeUtr("12345678901a"))
        val support = SellingPolicy2000.SUPPORT_LINES.joinToString(" ")
        assertTrue(support.contains("OTP"))
        assertTrue(support.contains("kabhi nahi maangti"))
        assertTrue(SellingPolicy2000.SUPPORT_URL.endsWith("/support"))
        assertTrue(SellingPolicy2000.SIGNUP_URL.endsWith("/licence"))
    }
}
