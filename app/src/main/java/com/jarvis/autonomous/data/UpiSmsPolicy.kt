package com.jarvis.autonomous.data

import java.util.Locale

/**
 * 1.36.10 (audit 0031 §3 gap 8, `cat-upi-helper` executor,
 * `sms-read` tool) — pure bank-SMS spending parser + summarizer.
 * No Android, no ContentResolver here — [UpiSmsReader] (CI-gated)
 * queries `content://sms/inbox`; this file only parses text and
 * adds numbers. Runs on the JVM harness and in CI.
 *
 * Rules (from the catalog manifest): add up ONLY debit messages
 * that are clearly spends; credit messages are never counted;
 * no messages → "koi kharcha nahi mila" (never an invented
 * total). Message bodies are NEVER logged — only counts and
 * totals leave this file.
 */
object UpiSmsPolicy {

    data class DebitEntry(
        val amountPaise: Long,
        val dateMs: Long,
        val sender: String
    )

    data class SpendingSummary(
        val totalPaise: Long,
        val count: Int,
        val biggestPaise: Long,
        val biggestDateMs: Long,
        /** (day-start ms, total paise) oldest first. */
        val perDay: List<Pair<Long, Long>>
    )

    // Amount after a currency marker: "Rs.1,234.00", "Rs 500",
    // "INR 2,000.50", "₹750". First match wins — in bank SMS the
    // debited amount comes first ("Rs 500 debited ... balance
    // Rs 10,000" must count 500, not the balance).
    private val AMOUNT = Regex(
        """(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""",
        RegexOption.IGNORE_CASE
    )

    // A spend, not a credit. "debited" is the bank word; "spent" /
    // "paid" / "sent" cover UPI-app messages. Any credit word vetoes
    // the message outright ("credited" beats "debited" when both
    // appear — e.g. a reversal notice).
    private val DEBIT_WORDS = listOf("debit", "spent", "paid", "sent")
    private val CREDIT_WORDS = listOf("credit", "received", "refund")

    /**
     * Parse one SMS into a debit spend, or null when it is not a
     * debit (credit, informational, no amount, bad amount).
     * [sender] is the SMS address (bank short-code), kept only so
     * the summary can name the bank as it appears in the messages.
     */
    fun parseSms(body: String, dateMs: Long, sender: String): DebitEntry? {
        val lower = body.lowercase(Locale.ENGLISH)
        if (CREDIT_WORDS.any { lower.contains(it) }) return null
        if (DEBIT_WORDS.none { lower.contains(it) }) return null
        val amount = AMOUNT.find(body)?.groupValues?.getOrNull(1) ?: return null
        val paise = parseAmountToPaise(amount) ?: return null
        if (paise <= 0) return null
        return DebitEntry(paise, dateMs, sender)
    }

    /** "1,234.00" → 123400 paise; "500" → 50000. Null on bad shape. */
    fun parseAmountToPaise(raw: String): Long? {
        val clean = raw.replace(",", "").trim()
        if (clean.isEmpty()) return null
        val parts = clean.split(".")
        if (parts.size > 2) return null
        val rupees = parts[0].toLongOrNull() ?: return null
        if (rupees < 0) return null
        val paisePart = when (parts.size) {
            2 -> {
                val frac = parts[1]
                if (frac.length > 2 || frac.any { !it.isDigit() }) return null
                frac.padEnd(2, '0').toLong()
            }
            else -> 0L
        }
        return rupees * 100 + paisePart
    }

    /** Indian grouping: 123456 paise → "₹1,234.56"; whole rupees
     *  drop the ".00". Grouped by hand — NumberFormat with
     *  Locale("en", "IN") grouped Western (123,456) on this
     *  JDK, so the grouping is explicit, never locale data. */
    fun formatAmountPaise(paise: Long): String {
        val rupees = paise / 100
        val rest = (paise % 100).toInt()
        val grouped = indianGrouped(rupees)
        return if (rest == 0) "₹$grouped" else "₹$grouped.${"%02d".format(rest)}"
    }

    /** Indian digit grouping: last 3 digits, then groups of 2
     *  (123456 → "1,23,456", not the Western "123,456"). */
    private fun indianGrouped(value: Long): String {
        val s = value.toString()
        val out = StringBuilder()
        var i = s.length
        var first = true
        while (i > 0) {
            val take = if (first) 3 else 2
            val start = maxOf(0, i - take)
            if (out.isNotEmpty()) out.insert(0, ",")
            out.insert(0, s.substring(start, i))
            i = start
            first = false
        }
        return out.toString()
    }

    fun summarize(entries: List<DebitEntry>): SpendingSummary {
        if (entries.isEmpty()) {
            return SpendingSummary(0L, 0, 0L, 0L, emptyList())
        }
        val total = entries.sumOf { it.amountPaise }
        val biggest = entries.maxByOrNull { it.amountPaise }!!
        val perDay = entries.groupBy { dayStartMs(it.dateMs) }
            .map { (day, list) -> day to list.sumOf { it.amountPaise } }
            .sortedBy { it.first }
        return SpendingSummary(total, entries.size, biggest.amountPaise, biggest.dateMs, perDay)
    }

    private fun dayStartMs(ms: Long): Long {
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = ms
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        return cal.timeInMillis
    }

    /** The one spoken/chat line for a spending summary. */
    fun formatSummary(summary: SpendingSummary, period: String): String {
        val whenWord = when (period) {
            "today" -> "aaj"
            "week" -> "is hafte"
            else -> "is mahine"
        }
        if (summary.count == 0) return "$whenWord koi kharcha nahi mila."
        val dayWord = if (summary.count == 1) "transaction" else "transactions"
        return "$whenWord kul kharcha ${formatAmountPaise(summary.totalPaise)} " +
            "(${summary.count} $dayWord, sabse bada ${formatAmountPaise(summary.biggestPaise)})."
    }
}
