package com.jarvis.autonomous.skills.expense

import com.jarvis.autonomous.data.UpiSmsPolicy
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpensePolicyTest {

    private fun ms(year: Int, month: Int, day: Int, hour: Int = 12): Long {
        val cal = Calendar.getInstance()
        cal.set(year, month - 1, day, hour, 0, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    @Test
    fun `monthly summary is the default`() {
        val q = ExpensePolicy.parseRequest("is mahine kitna kharcha hua")
        assertEquals(ExpensePolicy.Kind.SUMMARY, q.kind)
        assertEquals("month", q.period)
    }

    @Test
    fun `today and week periods parse`() {
        assertEquals("today", ExpensePolicy.parseRequest("aaj kitna kharcha hua").period)
        assertEquals("week", ExpensePolicy.parseRequest("is hafte kitna kharcha hua").period)
    }

    @Test
    fun `category request parses`() {
        val q = ExpensePolicy.parseRequest("category-wise batao, kahan kharcha hua")
        assertEquals(ExpensePolicy.Kind.CATEGORY, q.kind)
    }

    @Test
    fun `log with amount and note parses`() {
        val q = ExpensePolicy.parseRequest("Rs 500 sabzi note kar lo")
        assertEquals(ExpensePolicy.Kind.LOG, q.kind)
        assertEquals(50_000L, q.amountPaise)
        assertEquals("groceries", q.category)
        assertTrue(q.note.contains("sabzi"))
    }

    @Test
    fun `log amount with commas and paise parses`() {
        val q = ExpensePolicy.parseRequest("Rs 1,234.50 swiggy kharcha hua")
        assertEquals(ExpensePolicy.Kind.LOG, q.kind)
        assertEquals(123_450L, q.amountPaise)
        assertEquals("food", q.category)
    }

    @Test
    fun `bare amount without a log verb is not a log`() {
        // Never invent a log entry from a bare number.
        val q = ExpensePolicy.parseRequest("Rs 500")
        assertEquals(ExpensePolicy.Kind.SUMMARY, q.kind)
        assertEquals(0L, q.amountPaise)
    }

    @Test
    fun `categorise matches merchants before generic words`() {
        assertEquals("food", ExpensePolicy.categorise("Rs 500 debited to Swiggy via UPI"))
        assertEquals("shopping", ExpensePolicy.categorise("Amazon order Rs 999 debited"))
        assertEquals("travel", ExpensePolicy.categorise("Petrol Rs 1000 debited"))
        assertEquals("bills", ExpensePolicy.categorise("Electricity bill Rs 800 paid"))
        assertEquals("other", ExpensePolicy.categorise("Rs 200 debited via UPI"))
    }

    @Test
    fun `merge and summarize combine sms and manual`() {
        val day = ms(2026, 12, 9)
        val sms = listOf(
            UpiSmsPolicy.DebitEntry(50_000L, day, "HDFC") to "Rs 500 debited to Swiggy",
            UpiSmsPolicy.DebitEntry(100_000L, day, "SBI") to "Rs 1000 debited Amazon"
        )
        val manual = listOf(ExpensePolicy.ManualExpense(25_000L, "groceries", "sabzi", day))
        val entries = ExpensePolicy.mergeEntries(sms, manual, ms(2026, 12, 1), ms(2026, 12, 10))
        assertEquals(3, entries.size)
        val summary = ExpensePolicy.summarize(entries)
        assertEquals(175_000L, summary.totalPaise)
        assertEquals(100_000L, summary.biggestPaise)
        assertEquals(2, summary.smsCount)
        assertEquals(1, summary.manualCount)
        assertEquals(3, summary.byCategory.size)
        assertEquals("shopping", summary.byCategory[0].first)
    }

    @Test
    fun `empty ledger formats honestly`() {
        val line = ExpensePolicy.formatSummary(
            ExpensePolicy.summarize(emptyList()), "month", ExpensePolicy.Kind.SUMMARY
        )
        assertTrue(line.contains("koi kharcha nahi mila"))
    }

    @Test
    fun `category format lists the full split`() {
        val day = ms(2026, 12, 9)
        val entries = listOf(
            ExpensePolicy.CategorisedEntry(50_000L, day, "food", "sms"),
            ExpensePolicy.CategorisedEntry(100_000L, day, "shopping", "sms")
        )
        val line = ExpensePolicy.formatSummary(
            ExpensePolicy.summarize(entries), "month", ExpensePolicy.Kind.CATEGORY
        )
        assertTrue(line.contains("₹1,500"))
        assertTrue(line.contains("khana"))
        assertTrue(line.contains("shopping"))
    }

    @Test
    fun `manual json round-trips and malformed reads as empty`() {
        val entries = listOf(ExpensePolicy.ManualExpense(50_000L, "food", "swiggy", ms(2026, 12, 9)))
        val json = ExpensePolicy.encodeManual(entries)
        val back = ExpensePolicy.decodeManual(json)
        assertEquals(1, back.size)
        assertEquals(50_000L, back[0].amountPaise)
        assertEquals("food", back[0].category)
        assertEquals("swiggy", back[0].note)
        assertTrue(ExpensePolicy.decodeManual("{not json").isEmpty())
        assertTrue(ExpensePolicy.decodeManual("").isEmpty())
    }

    @Test
    fun `append prunes entries older than a year`() {
        val now = ms(2026, 12, 9)
        val old = ExpensePolicy.ManualExpense(10_000L, "other", "purana", ms(2025, 1, 1))
        val kept = ExpensePolicy.appendManual(
            listOf(old),
            ExpensePolicy.ManualExpense(20_000L, "food", "naya", now),
            now
        )
        assertEquals(1, kept.size)
        assertEquals("naya", kept[0].note)
    }

    @Test
    fun `month range starts on the 1st at midnight`() {
        val (start, _) = ExpensePolicy.monthRange(ms(2026, 12, 9, 22))
        val cal = Calendar.getInstance().apply { timeInMillis = start }
        assertEquals(1, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(12, cal.get(Calendar.MONTH) + 1)
    }
}
