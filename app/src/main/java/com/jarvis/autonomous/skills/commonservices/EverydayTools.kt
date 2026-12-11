package com.jarvis.autonomous.skills.commonservices

import java.util.Locale
import kotlin.math.pow
import kotlin.math.round

/**
 * Common-services TOP SLICE — deterministic everyday tools.
 *
 * Calculator, unit conversion, EMI and percentage run fully
 * on-device: pure Kotlin, offline, no API, no key, and — unlike
 * an LLM answer from memory — the arithmetic is exact and
 * unit-testable. Currency conversion maths also lives here; the
 * rate itself comes from the keyless Frankfurter client and is
 * always date-labelled by the caller.
 *
 * Land units (bigha/kattha) vary by district, so they are NOT
 * converted by assumption: [convert] returns null for them and
 * the caller asks which district's measure to use.
 */
object EverydayTools {

    // ---- Calculator -------------------------------------------------

    /**
     * Evaluate a simple arithmetic expression: numbers, + - * /,
     * parentheses, % (percent of the left side is NOT assumed —
     * "50% of 200" is handled by [percentOf]; a bare % here means
     * modulo is also not assumed, so % is rejected), decimals and
     * Hinglish words (jodo/ghatao/guna/bhag) normalised by the
     * caller. Returns null on anything unparseable or division by
     * zero — never a guessed number.
     */
    fun calculate(expression: String): Double? {
        val clean = expression
            .replace("×", "*").replace("x", "*").replace("÷", "/")
            .replace(",", "")
            .trim()
        if (clean.isBlank() || clean.any { it !in "0123456789.+-*/() " }) return null
        val parser = Parser(clean)
        val value = parser.parseExpression() ?: return null
        parser.skipSpaces()
        if (!parser.atEnd()) return null
        return value.takeIf { it.isFinite() }
    }

    private class Parser(private val text: String) {
        private var pos = 0
        fun atEnd(): Boolean = pos >= text.length
        fun skipSpaces() { while (pos < text.length && text[pos] == ' ') pos++ }

        fun parseExpression(): Double? {
            var value = parseTerm() ?: return null
            while (true) {
                skipSpaces()
                if (pos >= text.length) return value
                val op = text[pos]
                if (op != '+' && op != '-') return value
                pos++
                val rhs = parseTerm() ?: return null
                value = if (op == '+') value + rhs else value - rhs
            }
        }

        private fun parseTerm(): Double? {
            var value = parseFactor() ?: return null
            while (true) {
                skipSpaces()
                if (pos >= text.length) return value
                val op = text[pos]
                if (op != '*' && op != '/') return value
                pos++
                val rhs = parseFactor() ?: return null
                if (op == '/' && rhs == 0.0) return null
                value = if (op == '*') value * rhs else value / rhs
            }
        }

        private fun parseFactor(): Double? {
            skipSpaces()
            if (pos >= text.length) return null
            if (text[pos] == '(') {
                pos++
                val value = parseExpression() ?: return null
                skipSpaces()
                if (pos >= text.length || text[pos] != ')') return null
                pos++
                return value
            }
            if (text[pos] == '-') { pos++; return parseFactor()?.let { -it } }
            if (text[pos] == '+') { pos++; return parseFactor() }
            val start = pos
            var dots = 0
            while (pos < text.length && (text[pos].isDigit() || text[pos] == '.')) {
                if (text[pos] == '.') dots++
                pos++
            }
            if (start == pos || dots > 1) return null
            return text.substring(start, pos).toDoubleOrNull()
        }
    }

    /** "200 ka 15%" -> 30. Null on bad input. */
    fun percentOf(percent: Double, of: Double): Double? =
        if (percent.isFinite() && of.isFinite()) percent / 100.0 * of else null

    // ---- Unit conversion ---------------------------------------------

    /** Canonical unit -> (family, factor to family base). */
    private val UNITS: Map<String, Pair<String, Double>> = mapOf(
        // length, base metre
        "m" to ("length" to 1.0), "metre" to ("length" to 1.0), "meter" to ("length" to 1.0),
        "km" to ("length" to 1000.0), "cm" to ("length" to 0.01), "mm" to ("length" to 0.001),
        "mile" to ("length" to 1609.344), "miles" to ("length" to 1609.344),
        "foot" to ("length" to 0.3048), "feet" to ("length" to 0.3048), "ft" to ("length" to 0.3048),
        "inch" to ("length" to 0.0254),
        // weight, base kg
        "kg" to ("weight" to 1.0), "kilo" to ("weight" to 1.0), "gram" to ("weight" to 0.001),
        "g" to ("weight" to 0.001), "quintal" to ("weight" to 100.0),
        "tonne" to ("weight" to 1000.0), "ton" to ("weight" to 1000.0),
        "pound" to ("weight" to 0.45359237), "lb" to ("weight" to 0.45359237),
        // volume, base litre
        "litre" to ("volume" to 1.0), "liter" to ("volume" to 1.0), "l" to ("volume" to 1.0),
        "ml" to ("volume" to 0.001),
        // area, base sq metre (bigha/kattha deliberately absent — district-varying)
        "sqm" to ("area" to 1.0), "sqft" to ("area" to 0.09290304),
        "acre" to ("area" to 4046.8564224), "hectare" to ("area" to 10000.0)
    )

    /** Units Jarvis must not assume a factor for (district-varying land measures). */
    val AMBIGUOUS_UNITS: Set<String> = setOf("bigha", "kattha", "katha", "biswa", "gunta")

    fun canonicalUnit(raw: String): String? {
        val clean = raw.lowercase(Locale.ROOT).trim().trim('.', ',')
        return when (clean) {
            "kilometre", "kilometer", "kilometres", "kilometers" -> "km"
            "metres", "meters" -> "m"
            "grams" -> "gram"
            "kilos", "kilogram", "kilograms" -> "kg"
            "quintals" -> "quintal"
            "litres", "liters" -> "litre"
            "acres" -> "acre"
            "hectares" -> "hectare"
            "celsius", "centigrade" -> "c"
            "fahrenheit" -> "f"
            else -> clean.takeIf { it in UNITS || it in AMBIGUOUS_UNITS || it == "c" || it == "f" }
        }
    }

    /**
     * Convert [value] from [fromUnit] to [toUnit]. Null when the
     * units are unknown, from different families, or ambiguous
     * (bigha/kattha — the caller asks the district instead).
     */
    fun convert(value: Double, fromUnit: String, toUnit: String): Double? {
        if (!value.isFinite()) return null
        val from = canonicalUnit(fromUnit) ?: return null
        val to = canonicalUnit(toUnit) ?: return null
        if (from in AMBIGUOUS_UNITS || to in AMBIGUOUS_UNITS) return null
        if (from == "c" || from == "f" || to == "c" || to == "f") {
            return when {
                from == "c" && to == "f" -> value * 9.0 / 5.0 + 32.0
                from == "f" && to == "c" -> (value - 32.0) * 5.0 / 9.0
                from == to -> value
                else -> null
            }
        }
        val f = UNITS[from] ?: return null
        val t = UNITS[to] ?: return null
        if (f.first != t.first) return null
        return value * f.second / t.second
    }

    // ---- EMI ----------------------------------------------------------

    data class EmiResult(
        val monthlyEmi: Double,
        val totalPayable: Double,
        val totalInterest: Double
    )

    /**
     * EMI for [principal] rupees at [annualRatePct]% over
     * [months]. Always reports total interest too — EMI alone
     * hides the real cost. Null on bad input.
     */
    fun emi(principal: Double, annualRatePct: Double, months: Int): EmiResult? {
        if (!principal.isFinite() || principal <= 0.0) return null
        if (!annualRatePct.isFinite() || annualRatePct < 0.0) return null
        if (months <= 0 || months > 600) return null
        val monthlyRate = annualRatePct / 12.0 / 100.0
        val emi = if (monthlyRate == 0.0) {
            principal / months
        } else {
            val factor = (1.0 + monthlyRate).pow(months)
            principal * monthlyRate * factor / (factor - 1.0)
        }
        if (!emi.isFinite()) return null
        val total = emi * months
        return EmiResult(emi, total, total - principal)
    }

    // ---- Currency maths (rate fetched by the client) -------------------

    /** Convert using a fetched [rate] (1 unit of base = rate units of target). */
    fun convertCurrency(amount: Double, rate: Double): Double? =
        if (amount.isFinite() && rate.isFinite() && rate > 0.0) amount * rate else null

    // ---- Formatting ------------------------------------------------------

    /** Indian-format rupees: ₹1,23,456 (no decimals unless paise matter). */
    fun formatRupees(value: Double): String {
        if (!value.isFinite()) return "₹—"
        val rounded = round(value * 100.0) / 100.0
        val whole = rounded.toLong()
        val paise = round((rounded - whole) * 100.0).toInt()
        val digits = whole.toString()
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
        return if (paise == 0) "₹$grouped" else "₹$grouped.${"%02d".format(Locale.US, paise)}"
    }

    /** Trim a computed number for speech: 2 decimals max, no trailing zeros. */
    fun formatNumber(value: Double): String {
        if (!value.isFinite()) return "—"
        val rounded = round(value * 100.0) / 100.0
        return if (rounded == round(rounded)) {
            rounded.toLong().toString()
        } else {
            "%.2f".format(Locale.US, rounded).trimEnd('0').trimEnd('.')
        }
    }
}
