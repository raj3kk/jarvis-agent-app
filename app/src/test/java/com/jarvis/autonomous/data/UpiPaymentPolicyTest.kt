package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.10 (audit 0031 §3 gap 8, `cat-upi-helper` `upi-intent`) —
 * harness tests for the pure UPI link builder. A display name is
 * never enough — only a UPI ID builds a link, so money can never
 * go to a guessed address.
 */
class UpiPaymentPolicyTest {

    @Test
    fun `valid VPAs pass and emails and names fail`() {
        assertTrue(UpiPaymentPolicy.isValidVpa("ramesh@okhdfc"))
        assertTrue(UpiPaymentPolicy.isValidVpa("Ramesh.Kumar-1@okhdfcbank"))
        assertFalse(UpiPaymentPolicy.isValidVpa("ramesh"))
        assertFalse(UpiPaymentPolicy.isValidVpa("ramesh@gmail.com"))
        assertFalse(UpiPaymentPolicy.isValidVpa("a@ok"))
        assertFalse(UpiPaymentPolicy.isValidVpa("ramesh@"))
        assertFalse(UpiPaymentPolicy.isValidVpa(""))
    }

    @Test
    fun `link encodes VPA amount and currency`() {
        assertEquals(
            "upi://pay?pa=ramesh%40okhdfc&pn=ramesh%40okhdfc&am=500&cu=INR",
            UpiPaymentPolicy.buildUpiLink("ramesh@okhdfc", 500.0)
        )
    }

    @Test
    fun `display name and note ride the link`() {
        assertEquals(
            "upi://pay?pa=ramesh%40okhdfc&pn=Ramesh%20Kumar&am=500.50&cu=INR&tn=chai",
            UpiPaymentPolicy.buildUpiLink("ramesh@okhdfc", 500.5, "Ramesh Kumar", "chai")
        )
    }

    @Test
    fun `bad inputs return null never a half-built link`() {
        assertNull(UpiPaymentPolicy.buildUpiLink("Ramesh", 500.0))
        assertNull(UpiPaymentPolicy.buildUpiLink("ramesh@okhdfc", 0.0))
        assertNull(UpiPaymentPolicy.buildUpiLink("ramesh@okhdfc", -10.0))
        assertNull(UpiPaymentPolicy.buildUpiLink("ramesh@okhdfc", Double.NaN))
        assertNull(UpiPaymentPolicy.buildUpiLink("", 100.0))
    }
}
