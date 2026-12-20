package com.jarvis.autonomous.data

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 1.98.0-PRO (vc163) — Logs section engine. Pure Kotlin, JVM-tested.
 *
 * Root (Phase0): logs were a card inside Memory & Logs showing the
 * last 20 diagnostic lines; the workflow log (addLog — browser,
 * subagent, executor) lived only in memory and died on restart;
 * there was no date/range select, no level/source/signature, and
 * no PDF the user could hand to a parent/support. This object
 * unifies every source into one entry shape, redacts hard (again,
 * at read/PDF time — old lines are covered too), filters by the
 * kab-se-kab-tak range the user picks, and builds the PDF text.
 */
object LogBook1980 {

    enum class Level { INFO, WARN, ERROR, CRASH }

    data class Entry(
        val tsMs: Long,
        val level: Level,
        val source: String,
        val code: String,
        val message: String
    ) {
        val signature: String get() = signatureOf(source, code, message)
    }

    data class Group(val signature: String, val count: Int, val latest: Entry)

    // ---- redaction: secrets never reach a log line or a PDF ----

    private val redactions: List<Pair<Regex, String>> = listOf(
        Regex("""(?i)\b(otp|one[- ]time (code|password)|verification code)\b([^0-9]{0,24})\d{4,8}\b""") to "$1$3[redacted]",
        Regex("""(?i)\b(password|passwd|pwd|pin|cvv|secret|token|api[_-]?key|access[_-]?token|private[_-]?key|auth)\b\s*[:=]\s*\S+""") to "$1=[redacted]",
        Regex("""(?i)\bBearer\s+[A-Za-z0-9._\-]+""") to "Bearer [redacted]",
        Regex("""\bsk-[A-Za-z0-9_\-]{12,}\b""") to "[key-redacted]",
        // 2.4.3 L2 seema mel {10,} (rok/card se mel).
        Regex("""\bgh[pousr]_[A-Za-z0-9]{10,}\b""") to "[key-redacted]",
        // 2.4.4 seema mel {10,} (rok/card/diagnostic se mel).
        Regex("""\bgithub_pat_[A-Za-z0-9_]{10,}\b""") to "[key-redacted]",
        Regex("""\bAIza[A-Za-z0-9_\-]{16,}\b""") to "[key-redacted]",
        Regex("""\b(?:\d[ -]?){13,19}\b""") to "[card-redacted]",
        Regex("""\b\d{4}\s?\d{4}\s?\d{4}\b""") to "[aadhaar-redacted]",
        Regex("""(?i)\b[\w.+-]+@(?:okaxis|okhdfcbank|okicici|oksbi|paytm|ybl|upi|axl|ibl|sbi|hdfcbank|icici)\b""") to "[upi-redacted]",
        Regex("""\b[\w.+-]+@[\w-]+\.[\w.]+\b""") to "[email-redacted]",
        Regex("""(?<!\d)(?:\+91[\s-]?)?[6-9]\d{9}(?!\d)""") to "[phone-redacted]",
        Regex("""(https?://[^\s?#]+)\?[^\s#]*""") to "$1"
    )

    fun redact(raw: String): String {
        var out = raw
        for ((re, rep) in redactions) out = out.replace(re, rep)
        return out.take(1200)
    }

    // ---- level + signature ----

    fun levelOf(source: String, code: String, message: String): Level {
        val s = source.lowercase()
        val c = code.uppercase()
        val m = message.lowercase()
        if (s == "crash" || c.contains("CRASH") || c.contains("FATAL")) return Level.CRASH
        if (listOf("ERROR", "FAIL", "EXCEPTION", "DENIED", "BLOCKED", "TIMEOUT", "DEAD")
                .any { c.contains(it) } ||
            listOf("error", "failed", "exception", "crash ho", "band ho gaya")
                .any { m.contains(it) }
        ) return Level.ERROR
        if (listOf("WARN", "PARK", "RETRY", "STUCK", "SLOW", "MISSING")
                .any { c.contains(it) } ||
            listOf("park", "retry", "atka", "warning").any { m.contains(it) }
        ) return Level.WARN
        return Level.INFO
    }

    /** Same failure, different numbers/ids/times = same signature. */
    fun signatureOf(source: String, code: String, message: String): String {
        val norm = redact(message).lowercase()
            .replace(Regex("""\d+"""), "#")
            .replace(Regex("""\s+"""), " ")
            .trim().take(90)
        val raw = "${source.lowercase()}|${code.uppercase()}|$norm"
        var h = 5381L
        for (ch in raw) h = ((h shl 5) + h) + ch.code
        return "sig-" + (h and 0x7fffffffL).toString(16)
    }

    fun entry(tsMs: Long, source: String, code: String, message: String): Entry {
        val src = source.lowercase().ifBlank { "jarvis" }.take(32)
        val cd = code.ifBlank { "LOG" }.take(64)
        val msg = redact(message)
        return Entry(tsMs, levelOf(src, cd, msg), src, cd, msg)
    }

    // ---- range: kab se kab tak ----

    enum class RangePreset { LAST_HOUR, TODAY, YESTERDAY, LAST_24H, LAST_7D, ALL, CUSTOM }

    /** [fromMs, toMs] inclusive; null = unbounded (ALL). */
    fun presetRange(preset: RangePreset, nowMs: Long): Pair<Long, Long>? {
        val day = 24L * 60 * 60 * 1000
        val cal = java.util.Calendar.getInstance()
        cal.timeInMillis = nowMs
        cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
        cal.set(java.util.Calendar.MINUTE, 0)
        cal.set(java.util.Calendar.SECOND, 0)
        cal.set(java.util.Calendar.MILLISECOND, 0)
        val todayStart = cal.timeInMillis
        return when (preset) {
            RangePreset.LAST_HOUR -> (nowMs - 60L * 60 * 1000) to nowMs
            RangePreset.TODAY -> todayStart to nowMs
            RangePreset.YESTERDAY -> (todayStart - day) to (todayStart - 1)
            RangePreset.LAST_24H -> (nowMs - day) to nowMs
            RangePreset.LAST_7D -> (nowMs - 7 * day) to nowMs
            RangePreset.ALL, RangePreset.CUSTOM -> null
        }
    }

    private val customFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).apply {
        isLenient = false
    }

    /** Parse a custom kab-se/kab-tak pair; error line or range. */
    fun customRange(fromText: String, toText: String): Pair<Pair<Long, Long>?, String?> {
        val from = runCatching { customFmt.parse(fromText.trim())?.time }.getOrNull()
            ?: return null to "Shuruaat ka samay sahi likho — jaise 2026-12-12 09:00"
        val to = runCatching { customFmt.parse(toText.trim())?.time }.getOrNull()
            ?: return null to "Aakhir ka samay sahi likho — jaise 2026-12-12 18:00"
        if (to < from) return null to "Aakhir ka samay shuruaat se pehle hai — ulta range hai."
        return (from to to + 59_999L) to null
    }

    fun filter(
        entries: List<Entry>,
        range: Pair<Long, Long>?,
        level: Level? = null,
        source: String? = null,
        query: String = ""
    ): List<Entry> {
        val q = query.trim().lowercase()
        return entries.filter { e ->
            (range == null || e.tsMs in range.first..range.second) &&
                (level == null || e.level == level) &&
                (source.isNullOrBlank() || e.source == source) &&
                (q.isEmpty() || e.message.lowercase().contains(q) ||
                    e.code.lowercase().contains(q) || e.source.contains(q) ||
                    e.signature.contains(q))
        }.sortedByDescending { it.tsMs }
    }

    fun groups(entries: List<Entry>): List<Group> =
        entries.groupBy { it.signature }
            .map { (sig, list) -> Group(sig, list.size, list.maxByOrNull { it.tsMs }!!) }
            .sortedWith(compareByDescending<Group> { it.count }.thenByDescending { it.latest.tsMs })

    fun sources(entries: List<Entry>): List<String> =
        entries.map { it.source }.distinct().sorted()

    // ---- formatting / PDF text ----

    fun fmtTs(tsMs: Long): String =
        if (tsMs <= 0L) "samay pata nahi"
        else SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(tsMs))

    fun line(e: Entry): String =
        "[${fmtTs(e.tsMs)}] ${e.level.name} ${e.source}/${e.code} (${e.signature}) ${redact(e.message)}"

    /**
     * The PDF body (markdown-ish lines for the PdfDocument renderer):
     * header with range/version/counts, top signatures, then every
     * selected line oldest-first so a parent/support reader can
     * follow the workflow in order. Redacted again here.
     */
    fun pdfText(
        entries: List<Entry>,
        rangeLabel: String,
        versionLabel: String,
        nowMs: Long
    ): String {
        val sorted = entries.sortedBy { it.tsMs }
        val errors = sorted.count { it.level == Level.ERROR || it.level == Level.CRASH }
        val warns = sorted.count { it.level == Level.WARN }
        val sb = StringBuilder()
        sb.appendLine("# Jarvis Logs")
        sb.appendLine("Samay: $rangeLabel")
        sb.appendLine("Version: $versionLabel · PDF bana: ${fmtTs(nowMs)}")
        sb.appendLine("Kul log: ${sorted.size} · Error/Crash: $errors · Warning: $warns")
        sb.appendLine("Privacy: OTP, password, PIN, token, key, card, phone, email is PDF me kabhi nahi aata — sab redacted hai.")
        sb.appendLine()
        sb.appendLine("## Sabse zyada dohraayi gayi cheezein (signature)")
        val top = groups(sorted).take(12)
        if (top.isEmpty()) sb.appendLine("Is samay me koi log nahi hai.")
        for (g in top) {
            sb.appendLine("- ${g.signature} x${g.count} — ${g.latest.level.name} ${g.latest.source}/${g.latest.code}: ${redact(g.latest.message).take(160)}")
        }
        sb.appendLine()
        sb.appendLine("## Pura workflow (purana pehle, naya baad me)")
        for (e in sorted) sb.appendLine("- ${line(e)}")
        return sb.toString()
    }

    fun pdfFileName(nowMs: Long): String =
        "jarvis-logs-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date(nowMs)) + ".pdf"
}
