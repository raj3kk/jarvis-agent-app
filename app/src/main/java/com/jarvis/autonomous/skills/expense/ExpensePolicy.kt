package com.jarvis.autonomous.skills.expense

import com.jarvis.autonomous.data.UpiSmsPolicy
import java.util.Calendar
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.48.0 (P2, N8 expense-tracker) — pure expense-ledger policy.
 * No Android, no ContentResolver here — the SMS rows come from
 * [UpiSmsReader] (CI-gated) and are parsed by [UpiSmsPolicy];
 * this file only turns the user's words into a query, puts each
 * debit into a category, merges the SMS ledger with the manual
 * voice log, and formats the answer. Runs on the JVM harness
 * and in CI.
 *
 * Rules (plan §2.1 N8 — read-only insights, never moves money):
 * - A debit is a spend only when [UpiSmsPolicy.parseSms] says so
 *   (credit words veto the message outright, same as UPI_HELPER).
 * - The manual log is a LOCAL note (amount + category + words),
 *   stored in prefs as JSON — it never touches a bank, a UPI app
 *   or any payment. Logging is not a payment and needs no confirm.
 * - No messages and no manual entries → "koi kharcha nahi mila"
 *   (never an invented total). Bodies are NEVER logged — only
 *   counts and totals leave this file.
 */
object ExpensePolicy {

    /** What the user asked for. */
    enum class Kind { SUMMARY, CATEGORY, LOG }

    data class ExpenseQuery(
        val kind: Kind,
        /** "today" | "week" | "month" — SUMMARY/CATEGORY only. */
        val period: String,
        /** LOG only: paise. */
        val amountPaise: Long = 0L,
        /** LOG only: the user's words after the amount. */
        val note: String = "",
        /** LOG only: category derived from the note. */
        val category: String = "other"
    )

    data class ManualExpense(
        val amountPaise: Long,
        val category: String,
        val note: String,
        val dateMs: Long
    )

    data class CategorisedEntry(
        val amountPaise: Long,
        val dateMs: Long,
        val category: String,
        /** "sms" (bank SMS) or "manual" (voice log). */
        val source: String
    )

    data class ExpenseSummary(
        val totalPaise: Long,
        val count: Int,
        val biggestPaise: Long,
        /** Category → total paise, biggest first. */
        val byCategory: List<Pair<String, Long>>,
        val smsCount: Int,
        val manualCount: Int
    )

    /** Max manual entries kept (oldest drop off; entries older
     *  than a year are pruned on save — a ledger is not an archive). */
    const val MAX_MANUAL_ENTRIES = 500
    const val MANUAL_RETENTION_MS = 365L * 24 * 60 * 60 * 1000

    // Category keywords (English + Hinglish, SMS bodies and voice
    // notes alike). First match in table order wins — a "Swiggy"
    // SMS that also says "UPI" is food, not a transfer.
    private val CATEGORY_KEYWORDS: List<Pair<String, List<String>>> = listOf(
        "food" to listOf("swiggy", "zomato", "restaurant", "food", "khana", "pizza", "burger", "cafe", "coffee", "chai"),
        "groceries" to listOf("grocery", "groceries", "bigbasket", "blinkit", "zepto", "dmart", "sabzi", "kirana", "ration", "milk", "doodh"),
        "shopping" to listOf("amazon", "flipkart", "myntra", "ajio", "shopping", "kapde", "shoes", "store", "mall", "meesho"),
        "travel" to listOf("uber", "ola", "petrol", "diesel", "fuel", "railway", "irctc", "flight", "indigo", "bus", "metro", "taxi", "fastag", "toll"),
        "bills" to listOf("electricity", "bijli", "recharge", "bill", "dth", "broadband", "wifi", "gas", "water", "rent", "kiraya", "emi", "loan"),
        "health" to listOf("pharmacy", "hospital", "doctor", "dawai", "medicine", "clinic", "lab", "test"),
        "entertainment" to listOf("movie", "bookmyshow", "netflix", "prime video", "hotstar", "spotify", "cinema", "game")
    )

    /** Hinglish category label for the spoken answer. */
    fun categoryLabel(category: String): String = when (category) {
        "food" -> "khana"
        "groceries" -> "kirana/sabzi"
        "shopping" -> "shopping"
        "travel" -> "travel"
        "bills" -> "bills"
        "health" -> "sehat"
        "entertainment" -> "manoranjan"
        else -> "other"
    }

    /** Merchant/category guess from an SMS body or a voice note.
     *  "other" when nothing matches — never a guessed merchant. */
    fun categorise(text: String): String {
        val lower = text.lowercase(Locale.ENGLISH)
        for ((category, words) in CATEGORY_KEYWORDS) {
            if (words.any { lower.contains(it) }) return category
        }
        return "other"
    }

    /**
     * The user's words → a query. LOG wins when the words carry
     * an amount + a log verb ("note kar lo", "likh lo", "add karo",
     * "kharcha hua"); CATEGORY when the user asks for a split
     * ("category", "kis cheez par", "kahan kharcha"); otherwise a
     * SUMMARY for the named period (default: this month).
     * A LOG without a parseable amount is NOT a log — it falls
     * through to a SUMMARY instead of inventing an amount.
     */
    fun parseRequest(raw: String): ExpenseQuery {
        val text = raw.trim()
        val lower = text.lowercase(Locale.ENGLISH)
        val period = when {
            lower.contains("aaj") || lower.contains("today") -> "today"
            lower.contains("hafte") || lower.contains("week") -> "week"
            else -> "month"
        }
        val logVerb = listOf("note kar", "likh lo", "likh do", "add kar", "kharcha hua", "kharch hua", "spend kiya")
            .any { lower.contains(it) }
        if (logVerb) {
            parseLogAmount(text)?.let { paise ->
                val note = text
                    .replace(Regex("""(?i)(rs\.?|inr|₹)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?"""), " ")
                    .replace(Regex("""(?i)(note kar lo|likh lo|likh do|add kar do|add karo|kharcha hua|kharch hua|spend kiya)"""), " ")
                    .replace(Regex("\\s+"), " ").trim()
                return ExpenseQuery(Kind.LOG, period, paise, note, categorise(note))
            }
        }
        val kind = if (lower.contains("categor") || lower.contains("kis cheez") ||
            lower.contains("kahan kharcha") || lower.contains("kahan gaya")
        ) Kind.CATEGORY else Kind.SUMMARY
        return ExpenseQuery(kind, period)
    }

    /** First Rs/₹/INR amount in the text → paise, or null. */
    fun parseLogAmount(text: String): Long? {
        val m = Regex("""(?:rs\.?|inr|₹)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)""", RegexOption.IGNORE_CASE)
            .find(text) ?: return null
        return UpiSmsPolicy.parseAmountToPaise(m.groupValues[1])
    }

    /** SMS debits + manual entries inside [startMs, endMs),
     *  each with its category. Manual entries carry their own
     *  category; SMS entries are categorised from the body. */
    fun mergeEntries(
        sms: List<Pair<UpiSmsPolicy.DebitEntry, String>>,
        manual: List<ManualExpense>,
        startMs: Long,
        endMs: Long
    ): List<CategorisedEntry> {
        val out = ArrayList<CategorisedEntry>()
        for ((debit, body) in sms) {
            if (debit.dateMs !in startMs until endMs) continue
            out += CategorisedEntry(debit.amountPaise, debit.dateMs, categorise(body), "sms")
        }
        for (entry in manual) {
            if (entry.dateMs !in startMs until endMs) continue
            out += CategorisedEntry(entry.amountPaise, entry.dateMs, entry.category, "manual")
        }
        return out.sortedBy { it.dateMs }
    }

    fun summarize(entries: List<CategorisedEntry>): ExpenseSummary {
        if (entries.isEmpty()) {
            return ExpenseSummary(0L, 0, 0L, emptyList(), 0, 0)
        }
        val total = entries.sumOf { it.amountPaise }
        val biggest = entries.maxOf { it.amountPaise }
        val byCategory = entries.groupBy { it.category }
            .map { (cat, list) -> cat to list.sumOf { it.amountPaise } }
            .sortedByDescending { it.second }
        return ExpenseSummary(
            total, entries.size, biggest, byCategory,
            entries.count { it.source == "sms" },
            entries.count { it.source == "manual" }
        )
    }

    /** The one spoken/chat line. SUMMARY names the total + the
     *  top 3 categories; CATEGORY lists the full split. */
    fun formatSummary(summary: ExpenseSummary, period: String, kind: Kind): String {
        val whenWord = when (period) {
            "today" -> "aaj"
            "week" -> "is hafte"
            else -> "is mahine"
        }
        if (summary.count == 0) return "$whenWord koi kharcha nahi mila — na bank SMS me, na manual log me."
        val countWord = if (summary.count == 1) "entry" else "entries"
        val base = "$whenWord kul kharcha ${UpiSmsPolicy.formatAmountPaise(summary.totalPaise)} " +
            "(${summary.count} $countWord, sabse bada ${UpiSmsPolicy.formatAmountPaise(summary.biggestPaise)})."
        val split = summary.byCategory.joinToString(", ") { (cat, total) ->
            "${categoryLabel(cat)} ${UpiSmsPolicy.formatAmountPaise(total)}"
        }
        return when (kind) {
            Kind.CATEGORY -> "$base Category-wise: $split."
            Kind.SUMMARY -> if (summary.byCategory.size > 1) {
                "$base Sabse zyada: ${summary.byCategory.take(3).joinToString(", ") { (cat, total) ->
                    "${categoryLabel(cat)} ${UpiSmsPolicy.formatAmountPaise(total)}"
                }}."
            } else base
            Kind.LOG -> base
        }
    }

    /** Manual log → JSON string for prefs (one JSON object per
     *  entry, newest last). Malformed stored JSON reads as empty,
     *  never throws. */
    fun encodeManual(entries: List<ManualExpense>): String {
        val arr = JSONArray()
        for (e in entries) {
            arr.put(JSONObject().apply {
                put("amountPaise", e.amountPaise)
                put("category", e.category)
                put("note", e.note)
                put("dateMs", e.dateMs)
            })
        }
        return arr.toString()
    }

    fun decodeManual(json: String): List<ManualExpense> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            val out = ArrayList<ManualExpense>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val amount = o.optLong("amountPaise", 0L)
                if (amount <= 0L) continue
                out += ManualExpense(
                    amount,
                    o.optString("category", "other").ifBlank { "other" },
                    o.optString("note", ""),
                    o.optLong("dateMs", 0L)
                )
            }
            out
        }.getOrDefault(emptyList())
    }

    /** Append one manual entry, pruning >1-year entries and
     *  capping at [MAX_MANUAL_ENTRIES] (oldest drop off). */
    fun appendManual(
        existing: List<ManualExpense>,
        entry: ManualExpense,
        nowMs: Long
    ): List<ManualExpense> {
        val kept = (existing + entry)
            .filter { it.dateMs >= nowMs - MANUAL_RETENTION_MS }
            .sortedBy { it.dateMs }
        return if (kept.size > MAX_MANUAL_ENTRIES) kept.takeLast(MAX_MANUAL_ENTRIES) else kept
    }

    /** Month window for [nowMs]: 1st of this month → now. */
    fun monthRange(nowMs: Long): Pair<Long, Long> {
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMs
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal.timeInMillis to nowMs
    }
}
