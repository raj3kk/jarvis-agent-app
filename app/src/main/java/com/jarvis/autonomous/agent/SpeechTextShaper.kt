package com.jarvis.autonomous.agent

/**
 * NATURAL_SPEECH slice: deterministic shaping of SPOKEN text only.
 * Chat display text is never touched — the engine applies [shape] at
 * the speak() choke point, after sanitize + the process-line filter,
 * so what the user reads and what Swara says can differ only in
 * pronunciation-friendly form, never in meaning.
 *
 * Why: custom SSML is NOT available through the Edge TTS endpoint
 * (RESEARCH.md §3.1 — one voice, one prosody, rate/pitch/volume only,
 * and Swara's are user-locked). Punctuation and verbalised numbers are
 * the prosody controls that actually exist. Rules adapted from the
 * NeMo Hindi text-normalisation checklist (Apache-2.0, rules only —
 * no dependency); hand-written for the cases Jarvis actually speaks.
 *
 * Conservative by design:
 * - Money (₹ / Rs) and lakh/crore amounts verbalise in Indian
 *   grouping ("₹1,50,000" -> "ek lakh pachaas hazaar rupaye").
 * - Times verbalise only with an explicit baje/am/pm marker
 *   ("7:30 baje" -> "saadhe saat baje", "7:45 baje" -> "paune aath
 *   baje"); a bare "7:30" (ratio, score, duration) is left alone.
 * - Percents verbalise ("50%" -> "pachaas percent").
 * - Plain digit runs (phone numbers, OTPs, IDs, years) are NEVER
 *   rewritten — upstream guards keep secrets out of speech entirely,
 *   and this shaper must not invent a reading for them.
 * - Markdown markers and ellipsis are stripped to pause punctuation;
 *   a terminal full stop is added so the last sentence falls
 *   naturally instead of hanging.
 *
 * Pure Kotlin — ZERO Android imports — unit-tests on a plain JVM.
 */
object SpeechTextShaper {

    /** Hindi number words 0..99 (index = value). */
    private val WORDS = listOf(
        "shoonya", "ek", "do", "teen", "chaar", "paanch", "chhah", "saat", "aath", "nau",
        "das", "gyaarah", "baarah", "terah", "chaudah", "pandrah", "solah", "satrah",
        "athaarah", "unnees", "bees", "ikkees", "baaees", "teees", "chaubees", "pachchees",
        "chhabbees", "sattaees", "athaaees", "untees", "tees", "iktees", "battees",
        "taintees", "chauntees", "paintees", "chhattees", "saintees", "adtees",
        "untaalees", "chaalees", "iktaalees", "bayaalees", "taintaalees", "chavaalees",
        "paintaalees", "chhiyaalees", "saintaalees", "adtaalees", "unchaas", "pachaas",
        "ikyaavan", "baavan", "tirpan", "chauvan", "pachpan", "chhappan", "sattaavan",
        "athaavan", "unsath", "saath", "iksath", "baasath", "tirsath", "chausath",
        "painsath", "chhiyaasath", "sadsath", "adsath", "unhattar", "sattar", "ikhattar",
        "bahattar", "tihattar", "chauhattar", "pachhattar", "chhihattar", "sathattar",
        "athhattar", "unaasee", "assee", "ikyaasee", "bayaasee", "tiraasee", "chauraasee",
        "pachaasee", "chhiyaasee", "sataasee", "athaasee", "navaasee", "nabbe", "ikyaanve",
        "baanve", "tiraanve", "chauraanve", "pachaanve", "chhiyaanve", "sattaanve",
        "athaanve", "ninnyaanve"
    )

    private fun under100(n: Int): String =
        if (n in 0..99) WORDS[n] else indianNumberWords(n.toLong())

    /**
     * Indian-grouping verbalisation for a non-negative integer:
     * crore / lakh / hazaar / sau / remainder. Returns "" for 0
     * (callers decide whether "shoonya" is wanted).
     */
    fun indianNumberWords(value: Long): String {
        if (value == 0L) return ""
        if (value < 0) return "minus " + indianNumberWords(-value)
        val parts = mutableListOf<String>()
        var rest = value
        val crore = rest / 10_000_000L
        if (crore > 0) {
            parts += "${indianNumberWords(crore)} crore"
            rest %= 10_000_000L
        }
        val lakh = rest / 100_000L
        if (lakh > 0) {
            parts += "${under100(lakh.toInt())} lakh"
            rest %= 100_000L
        }
        val hazaar = rest / 1_000L
        if (hazaar > 0) {
            parts += "${under100(hazaar.toInt())} hazaar"
            rest %= 1_000L
        }
        val sau = rest / 100L
        if (sau > 0) {
            parts += "${under100(sau.toInt())} sau"
            rest %= 100L
        }
        if (rest > 0) parts += under100(rest.toInt())
        return parts.joinToString(" ")
    }

    /**
     * Fractional lakh/crore the way people say it: 1.5 -> "dedh",
     * 2.5 -> "dhai", 3.5 -> "saadhe teen", 2.25 -> "sawa do",
     * 2.75 -> "paune teen", 0.5 -> "aadha". Null when the fraction
     * is not one of the natural quarters/halves (caller leaves the
     * digits alone rather than guessing).
     */
    private fun fractionalWords(value: Double): String? {
        val whole = value.toInt()
        val frac = value - whole
        return when {
            frac < 0.01 -> if (whole == 0) null else under100(whole)
            kotlin.math.abs(frac - 0.5) < 0.01 -> when (whole) {
                0 -> "aadha"
                1 -> "dedh"
                2 -> "dhai"
                else -> "saadhe ${under100(whole)}"
            }
            kotlin.math.abs(frac - 0.25) < 0.01 ->
                if (whole == 0) "paav" else "sawa ${under100(whole)}"
            kotlin.math.abs(frac - 0.75) < 0.01 ->
                if (whole >= 99) null else "paune ${under100(whole + 1)}"
            else -> null
        }
    }

    private val MONEY = Regex(
        """(?:₹|Rs\.?|INR)\s*([\d,]+(?:\.\d+)?)(?:\s+(crore|lakh|lac|hazaar|thousand))?""",
        RegexOption.IGNORE_CASE
    )
    private val SCALE_AMOUNT = Regex(
        """\b(\d+(?:\.\d+)?)\s+(crore|lakh|lac)\b""",
        RegexOption.IGNORE_CASE
    )
    private val TIME = Regex(
        """\b(\d{1,2}):(\d{2})\s*(baje|am|pm)\b""",
        RegexOption.IGNORE_CASE
    )
    private val PERCENT = Regex("""\b(\d{1,3})\s*%""")

    private fun scaleOf(unit: String?): Long = when (unit?.lowercase()) {
        "crore" -> 10_000_000L
        "lakh", "lac" -> 100_000L
        "hazaar", "thousand" -> 1_000L
        else -> 1L
    }

    private fun moneyWords(amount: String, unit: String?): String? {
        val clean = amount.replace(",", "")
        val scale = scaleOf(unit)
        val asDouble = clean.toDoubleOrNull() ?: return null
        // Fractional with a scale word: "₹2.5 crore" -> "dhai crore rupaye".
        if (scale > 1L && clean.contains('.')) {
            val words = fractionalWords(asDouble) ?: return null
            return "$words ${unit!!.lowercase()} rupaye"
        }
        val total = (asDouble * scale)
        // Paise-level decimals are left to the digits (rare in speech,
        // and rounding money aloud would alter meaning).
        if (total % 1.0 != 0.0) return null
        val words = indianNumberWords(total.toLong()).ifBlank { "shoonya" }
        return "$words rupaye"
    }

    private fun timeWords(hour: Int, minute: Int, marker: String): String? {
        if (hour !in 0..23 || minute !in 0..59) return null
        val h12 = when {
            hour == 0 -> 12
            hour > 12 -> hour - 12
            else -> hour
        }
        val next = if (h12 == 12) 1 else h12 + 1
        val core = when (minute) {
            0 -> under100(h12)
            15 -> "sawa ${under100(h12)}"
            30 -> "saadhe ${under100(h12)}"
            45 -> "paune ${under100(next)}"
            else -> "${under100(h12)} ${under100(minute)}"
        }
        return if (marker.equals("baje", ignoreCase = true)) {
            "$core baje"
        } else {
            // am/pm: keep the day-part, drop the letters Swara mangles.
            val part = if (marker.equals("am", ignoreCase = true)) "subah" else "shaam"
            "$part $core baje"
        }
    }

    /**
     * Shape [text] for TTS. Idempotent: shaping shaped text changes
     * nothing (no digits remain in the patterns it rewrites).
     */
    fun shape(text: String): String {
        var out = text.trim()
        if (out.isEmpty()) return out

        // Markdown / list markers never reach the ear.
        out = out.replace(Regex("""\*\*([^*]+)\*\*"""), "$1")
        out = out.replace(Regex("""__([^_]+)__"""), "$1")
        out = out.replace("`", "")
        out = out.replace(Regex("""(?m)^\s*[-*•]\s+"""), "")
        out = out.replace(Regex("""(?m)^\s*#{1,6}\s+"""), "")

        // Money first (it may contain a scale word), then bare
        // lakh/crore amounts, then times, then percents.
        out = MONEY.replace(out) { m ->
            moneyWords(m.groupValues[1], m.groupValues[2].ifBlank { null }) ?: m.value
        }
        out = SCALE_AMOUNT.replace(out) { m ->
            val value = m.groupValues[1].toDoubleOrNull()
            val unit = m.groupValues[2].lowercase()
            val words = value?.let { fractionalWords(it) }
            if (words == null) m.value else "$words $unit"
        }
        out = TIME.replace(out) { m ->
            timeWords(
                m.groupValues[1].toInt(),
                m.groupValues[2].toInt(),
                m.groupValues[3]
            ) ?: m.value
        }
        out = PERCENT.replace(out) { m ->
            val n = m.groupValues[1].toInt()
            if (n in 0..999) "${under100(n)} percent" else m.value
        }

        // Ellipsis reads as a malfunction pause in a status voice —
        // a comma (mid-line) or full stop (end) is the human shape.
        out = out.replace(Regex("""\s*(?:\.\.\.|…)\s*""")) { m ->
            if (m.range.last >= out.length - 1) ". " else ", "
        }

        // Newlines become sentence breaks; whitespace collapses.
        out = out.replace(Regex("""\s*\n\s*""")) { m ->
            val before = out.substring(0, m.range.first).trimEnd()
            if (before.isEmpty() || before.last() in ".!?") " " else ". "
        }
        out = out.replace(Regex("""\s+"""), " ").trim()
        out = out.replace(Regex("""\s+([,.!?])"""), "$1")
        out = out.replace(Regex("""!{2,}"""), "!")
        out = out.replace(Regex("""\?{2,}"""), "?")
        out = out.replace(Regex("""\.{2,}"""), ".")

        // Terminal fall: a line ending in a word gets its full stop.
        if (out.isNotEmpty() && (out.last().isLetterOrDigit())) out += "."
        return out.replaceFirstChar { it.uppercaseChar() }
    }
}
