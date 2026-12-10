package com.jarvis.autonomous.skills.dataanalysis

import java.util.Locale

/**
 * 1.48.0 (P2, N9 data-analysis) — pure CSV/spreadsheet analyser.
 * No Android, no Python here — the plan's §6 Q4 fallback: there
 * is no Python binary in the app's on-device toolchain (no
 * Termux, no bundled interpreter), so N9 v1 analyses the sheet
 * deterministically on the JVM instead of executing code. A
 * sheet is read by the engine via FileToolRunner (Shizuku shell,
 * same path as FILE_READ) and parsed here. Runs on the JVM
 * harness and in CI.
 *
 * Rules:
 * - Never invent a number: every total/average comes from the
 *   parsed cells. A column counts as numeric only when at least
 *   half its non-blank values parse as numbers.
 * - Quoted fields (commas and "" escapes inside quotes) parse
 *   correctly; a file with one column or no header is reported
 *   honestly as "ye CSV nahi lagta".
 * - The read is capped by the engine (256 KB / 2000 rows) — the
 *   summary always says how many rows it saw, so a truncated
 *   sheet is never presented as a whole one.
 * - No chart image in v1 (deferred — there is no chart renderer
 *   in the app; the summary is text). The skill says so in its
 *   manifest instead of claiming a chart.
 */
object CsvPolicy {

    /** Max rows parsed (the engine caps bytes; this caps rows). */
    const val MAX_ROWS = 2000

    data class ColumnStats(
        val name: String,
        val numericCount: Int,
        val sum: Double,
        val avg: Double,
        val min: Double,
        val max: Double
    )

    data class SheetSummary(
        val headers: List<String>,
        val rowCount: Int,
        /** True when the read was capped (more rows exist). */
        val truncated: Boolean,
        val numericColumns: List<ColumnStats>,
        /** First-half vs second-half mean of the first numeric
         *  column, as a percent change (null when not computable). */
        val trendPct: Double?,
        val trendColumn: String,
        /** Top rows by the first numeric column, rendered. */
        val topRows: List<String>
    )

    /** Split one CSV line into fields (quotes + "" escapes). */
    fun splitCsvLine(line: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                inQuotes && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> {
                    cur.append('"'); i += 2
                }
                c == '"' -> { inQuotes = !inQuotes; i++ }
                c == ',' && !inQuotes -> { out += cur.toString().trim(); cur.clear(); i++ }
                else -> { cur.append(c); i++ }
            }
        }
        out += cur.toString().trim()
        return out
    }

    /**
     * Parse CSV text → summary, or null when the text is not a
     * usable sheet (no header, one column, no data rows). The
     * [question] (the user's words) names a column to lead with
     * when it matches a header.
     */
    fun parse(text: String, question: String = ""): SheetSummary? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.size < 2) return null
        val headers = splitCsvLine(lines[0])
        if (headers.size < 2) return null
        if (headers.any { it.isBlank() }) return null
        val rawRows = lines.drop(1)
        val truncated = rawRows.size > MAX_ROWS
        val rows = rawRows.take(MAX_ROWS).map { splitCsvLine(it) }
            .filter { it.size >= 2 }
        if (rows.isEmpty()) return null
        // Numeric columns: >= half the non-blank values parse.
        val numeric = ArrayList<ColumnStats>()
        for (col in headers.indices) {
            val values = rows.mapNotNull { row ->
                row.getOrNull(col)?.takeIf { it.isNotBlank() }?.let { parseNumber(it) }
            }
            val blanks = rows.count { row -> row.getOrNull(col).isNullOrBlank() }
            val nonBlank = rows.size - blanks
            if (nonBlank > 0 && values.size * 2 >= nonBlank && values.isNotEmpty()) {
                numeric += ColumnStats(
                    headers[col], values.size,
                    values.sum(), values.average(),
                    values.minOrNull() ?: 0.0, values.maxOrNull() ?: 0.0
                )
            }
        }
        if (numeric.isEmpty()) return null
        // Lead column: the one the question names, else the first
        // numeric column.
        val lead = questionLeadColumn(question, numeric) ?: numeric[0]
        val leadIdx = headers.indexOf(lead.name)
        val leadValues = rows.mapNotNull { row ->
            row.getOrNull(leadIdx)?.takeIf { it.isNotBlank() }?.let { parseNumber(it) }
        }
        val trendPct = trendPercent(leadValues)
        val topRows = rows.mapNotNull { row ->
            val v = row.getOrNull(leadIdx)?.let { parseNumber(it) } ?: return@mapNotNull null
            v to row
        }.sortedByDescending { it.first }.take(5).map { (_, row) ->
            headers.indices.joinToString(", ") { i ->
                "${headers[i]}=${row.getOrNull(i) ?: ""}"
            }
        }
        return SheetSummary(headers, rows.size, truncated, numeric, trendPct, lead.name, topRows)
    }

    /** First .csv/.tsv/.txt filename in free text, or null. */
    fun fileNameFromText(text: String): String? =
        Regex("""([A-Za-z0-9_.\-]+\.(?:csv|tsv|txt))""", RegexOption.IGNORE_CASE)
            .find(text)?.groupValues?.getOrNull(1)

    /** "1,234.50" / "₹500" / "(120)" → number, or null. */
    fun parseNumber(raw: String): Double? {
        val clean = raw.trim()
            .removePrefix("₹").removePrefix("Rs").removePrefix("Rs.").removePrefix("INR")
            .replace(",", "").trim()
        if (clean.isEmpty()) return null
        // Parenthesised negatives, as spreadsheets export them.
        if (clean.startsWith("(") && clean.endsWith(")")) {
            return clean.removePrefix("(").removeSuffix(")").toDoubleOrNull()?.let { -it }
        }
        return clean.toDoubleOrNull()
    }

    /** First-half mean vs second-half mean, as a percent change. */
    fun trendPercent(values: List<Double>): Double? {
        if (values.size < 4) return null
        val half = values.size / 2
        val first = values.take(half).average()
        val second = values.drop(half).average()
        if (first == 0.0) return null
        return (second - first) / kotlin.math.abs(first) * 100.0
    }

    /** The numeric column the question names, if any. */
    fun questionLeadColumn(question: String, numeric: List<ColumnStats>): ColumnStats? {
        val q = question.lowercase(Locale.ENGLISH)
        if (q.isBlank()) return null
        return numeric.firstOrNull { q.contains(it.name.lowercase(Locale.ENGLISH)) }
    }

    /** One spoken/chat block: rows seen, each numeric column's
     *  total/average/min/max, the trend, and the top rows. */
    fun formatSummary(summary: SheetSummary, fileName: String): String {
        val rowsWord = if (summary.truncated) {
            "${summary.rowCount} rows (pehle ${summary.rowCount} — file badi hai, poori nahi padhi)"
        } else "${summary.rowCount} rows"
        val cols = summary.numericColumns.joinToString("\n") { c ->
            "- ${c.name}: kul ${formatNum(c.sum)}, ausat ${formatNum(c.avg)}, " +
                "kam ${formatNum(c.min)}, zyada ${formatNum(c.max)} (${c.numericCount} numbers)"
        }
        val trend = summary.trendPct?.let { pct ->
            val dir = when {
                pct > 5.0 -> "badhta hua"
                pct < -5.0 -> "girta hua"
                else -> "lagbhag stable"
            }
            "\nTrend (${summary.trendColumn}): $dir (${if (pct >= 0) "+" else ""}${"%.0f".format(pct)}% pehle aadhe se dusre aadhe tak)."
        } ?: ""
        val top = if (summary.topRows.isNotEmpty()) {
            "\nSabse bade ${summary.trendColumn} wale rows:\n" +
                summary.topRows.mapIndexed { i, r -> "${i + 1}. $r" }.joinToString("\n")
        } else ""
        return "Sheet — $fileName ($rowsWord, columns: ${summary.headers.joinToString(", ")}):\n$cols$trend$top"
    }

    /** 1234567.89 → "12,34,567.89" (Indian grouping); whole
     *  numbers drop the decimals. */
    fun formatNum(value: Double): String {
        val whole = value % 1.0 == 0.0
        val text = if (whole) "%.0f".format(value) else "%.2f".format(value)
        val parts = text.split(".")
        val intPart = parts[0].let {
            val neg = it.startsWith("-")
            val digits = if (neg) it.drop(1) else it
            val grouped = StringBuilder()
            var i = digits.length
            var first = true
            while (i > 0) {
                val take = if (first) 3 else 2
                val start = maxOf(0, i - take)
                if (grouped.isNotEmpty()) grouped.insert(0, ",")
                grouped.insert(0, digits.substring(start, i))
                i = start
                first = false
            }
            (if (neg) "-" else "") + grouped.toString()
        }
        return if (parts.size > 1) "$intPart.${parts[1]}" else intPart
    }
}
