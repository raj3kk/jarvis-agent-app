package com.jarvis.autonomous.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.36.10 (audit 0031 §3 gap 8, `cat-upi-helper` `sms-read`) —
 * harness tests for the pure bank-SMS parser. All samples are
 * SYNTHETIC (shapes copied from public bank-SMS formats, no real
 * user message anywhere).
 */
class UpiSmsPolicyTest {

    @Test
    fun `debited message parses the first amount not the balance`() {
        val e = UpiSmsPolicy.parseSms(
            "Rs.1,234.00 debited from A/c XX1234 on 08-Dec-26. Avl bal Rs.10,000.",
            1_700_000_000_000L, "HDFCBK"
        )!!
        assertEquals(123400L, e.amountPaise)
        assertEquals("HDFCBK", e.sender)
    }

    @Test
    fun `INR and rupee-symbol amounts parse`() {
        assertEquals(
            50000L,
            UpiSmsPolicy.parseSms("INR 500.00 debited from your account", 1L, "SBIIN")!!.amountPaise
        )
        assertEquals(
            75000L,
            UpiSmsPolicy.parseSms("₹750 spent at BigBasket", 1L, "PAYTM")!!.amountPaise
        )
    }

    @Test
    fun `spent and paid messages count as debits`() {
        assertEquals(
            200000L,
            UpiSmsPolicy.parseSms("You spent Rs. 2,000 at AMAZON on 07-Dec-26", 1L, "ICICIB")!!.amountPaise
        )
        assertEquals(
            30000L,
            UpiSmsPolicy.parseSms("Rs 300 paid to Ramesh via UPI", 1L, "GPAY")!!.amountPaise
        )
    }

    @Test
    fun `credit messages never count even with an amount`() {
        assertNull(
            UpiSmsPolicy.parseSms("Rs.5,000 credited to your A/c XX1234", 1L, "HDFCBK")
        )
        assertNull(
            UpiSmsPolicy.parseSms("INR 1,000 received from Ramesh", 1L, "PAYTM")
        )
        // A credit word vetoes even when a debit word is also present
        // (reversal notice) — under-counting beats over-counting.
        assertNull(
            UpiSmsPolicy.parseSms("Rs. 500 debited towards credit card payment", 1L, "HDFCBK")
        )
    }

    @Test
    fun `non-spend messages parse to null`() {
        assertNull(UpiSmsPolicy.parseSms("Your OTP is 123456", 1L, "HDFCBK"))
        assertNull(UpiSmsPolicy.parseSms("Your bill of Rs. 5,000 is due on 10-Dec", 1L, "HDFCBK"))
    }

    @Test
    fun `a plain debited line parses even with no date context`() {
        assertEquals(
            10000L,
            UpiSmsPolicy.parseSms("Rs. 100 debited", 0L, "X")!!.amountPaise
        )
    }

    @Test
    fun `amount to paise handles commas decimals and bad shapes`() {
        assertEquals(123400L, UpiSmsPolicy.parseAmountToPaise("1,234.00"))
        assertEquals(50000L, UpiSmsPolicy.parseAmountToPaise("500"))
        assertEquals(1050L, UpiSmsPolicy.parseAmountToPaise("10.5"))
        assertNull(UpiSmsPolicy.parseAmountToPaise("1.234"))
        assertNull(UpiSmsPolicy.parseAmountToPaise(""))
        assertNull(UpiSmsPolicy.parseAmountToPaise("abc"))
    }

    @Test
    fun `amount formatting uses Indian grouping`() {
        assertEquals("₹1,234", UpiSmsPolicy.formatAmountPaise(123400L))
        assertEquals("₹10.50", UpiSmsPolicy.formatAmountPaise(1050L))
        assertEquals("₹1,23,456.78", UpiSmsPolicy.formatAmountPaise(12345678L))
        assertEquals("₹500", UpiSmsPolicy.formatAmountPaise(50000L))
    }

    @Test
    fun `summarize totals counts biggest and per-day`() {
        val day1 = 1_765_000_000_000L
        val day2 = day1 + 86_400_000L
        val entries = listOf(
            UpiSmsPolicy.DebitEntry(100000L, day1, "A"),
            UpiSmsPolicy.DebitEntry(50000L, day1 + 3_600_000, "A"),
            UpiSmsPolicy.DebitEntry(250000L, day2, "B")
        )
        val s = UpiSmsPolicy.summarize(entries)
        assertEquals(400000L, s.totalPaise)
        assertEquals(3, s.count)
        assertEquals(250000L, s.biggestPaise)
        assertEquals(day2, s.biggestDateMs)
        assertEquals(2, s.perDay.size)
    }

    @Test
    fun `summary line is empty-aware and Hinglish`() {
        val empty = UpiSmsPolicy.summarize(emptyList())
        assertEquals("aaj koi kharcha nahi mila.", UpiSmsPolicy.formatSummary(empty, "today"))
        val s = UpiSmsPolicy.SpendingSummary(400000L, 3, 250000L, 1L, emptyList())
        assertTrue(
            UpiSmsPolicy.formatSummary(s, "month")
                .contains("is mahine kul kharcha ₹4,000 (3 transactions, sabse bada ₹2,500)")
        )
    }
}
