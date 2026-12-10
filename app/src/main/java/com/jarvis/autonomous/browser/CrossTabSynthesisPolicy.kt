package com.jarvis.autonomous.browser

/**
 * 1.50.0-PRO (vc 115) — Browser agent P2: cross-tab synthesis
 * (plan §3, §8 P2(d) — Comet's standout feature: "read these five
 * tabs, build a comparison").
 *
 * Pure, no Android imports, harness-tested. The driver (CI-gated)
 * opens each URL in its OWN background tab, reads inventory + DOM
 * text, and hands the extracts here. This policy turns N extracts
 * into ONE comparison the user can read — with per-source
 * attribution, so a claim can always be traced to its tab.
 *
 * Honest limits (by design, not by accident):
 * - Claims are sentences from the page text, deduped by normalised
 *   text. "Agreement" means the SAME sentence (or its normalisation)
 *   appears on 2+ tabs — it is a text match, not a semantic
 *   judgement. Two tabs can agree in words and still disagree in
 *   meaning (price with/without tax); the synthesis never claims a
 *   semantic conflict it did not compute — conflicting numbers are
 *   listed side by side under "Sirf ek jagah" for the user to judge.
 * - Boilerplate (cookie banners, "sign in to continue") is dropped
 *   by a small stoplist, not by a model — a sentence that IS the
 *   answer and happens to contain a stoplisted word is lost. The
 *   per-tab text stays in the sense round; the synthesis is a
 *   summary, never the only record.
 * - The synthesis is a TERMINAL agent step (like `done`): the
 *   comparison IS the result. The agent does not continue after
 *   it — a follow-up question starts a new task on the live tabs.
 */
object CrossTabSynthesisPolicy {

    /** One tab's read: what the driver collected, or why it failed. */
    data class TabExtract(
        val url: String,
        val title: String,
        val text: String,
        /** Non-null when the tab did not load (captcha / error). */
        val loadError: String? = null
    ) {
        val loaded: Boolean get() = loadError == null
    }

    /** One sentence-level claim, attributed to its tab. */
    data class Claim(val text: String, val sourceHost: String)

    data class Synthesis(
        /** One or two spoken lines (no URLs — speakable). */
        val summary: String,
        /** Full markdown comparison for chat. */
        val detail: String,
        val tabCount: Int,
        val failedCount: Int,
        val agreementCount: Int
    )

    /** Max tabs the agent step accepts (the step parser enforces the same cap). */
    const val MAX_TABS = 4

    /** Min tabs for a comparison (1 tab is a read, not a comparison). */
    const val MIN_TABS = 2

    /** Claims kept per tab (the detail stays readable). */
    const val MAX_CLAIMS_PER_TAB = 8

    private val BOILERPLATE_WORDS = listOf(
        "cookie", "consent", "sign in to continue", "log in to continue",
        "accept all cookies", "privacy policy", "terms of service",
        "subscribe to continue", "create an account to"
    )

    fun hostOf(url: String): String {
        val noScheme = url.substringAfter("://", url)
        return noScheme.substringBefore('/').substringBefore('?').ifBlank { url }
    }

    private fun normalise(sentence: String): String =
        sentence.lowercase().filter { it.isLetterOrDigit() || it == ' ' }
            .split(' ').filter { it.isNotBlank() }.joinToString(" ")

    /**
     * Split [text] into sentence claims: 20–280 chars, boilerplate
     * dropped, deduped within the tab, capped at [MAX_CLAIMS_PER_TAB].
     * The question's words rank claims first (a claim containing a
     * question word outranks one that does not) — the comparison
     * answers what was asked, not what the page shouts loudest.
     */
    fun extractClaims(text: String, host: String, question: String = ""): List<Claim> {
        val qWords = question.lowercase().split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }.toSet()
        val seen = HashSet<String>()
        val scored = ArrayList<Pair<Int, Claim>>()
        val sentences = text.split(Regex("[.!?\\n]+"))
        for (raw in sentences) {
            val s = raw.trim().replace(Regex("\\s+"), " ")
            if (s.length < 20 || s.length > 280) continue
            val lower = s.lowercase()
            if (BOILERPLATE_WORDS.any { lower.contains(it) }) continue
            val norm = normalise(s)
            if (norm.isBlank() || !seen.add(norm)) continue
            val score = qWords.count { lower.contains(it) }
            scored.add(score to Claim(s, host))
        }
        return scored.sortedByDescending { it.first }
            .take(MAX_CLAIMS_PER_TAB).map { it.second }
    }

    /**
     * Build the comparison. Agreements = the same normalised claim
     * on 2+ tabs. Everything else is listed per-tab so the user
     * sees what only one tab said. Failed tabs are named, never
     * silently dropped.
     */
    fun synthesize(inputs: List<TabExtract>, question: String): Synthesis {
        val loaded = inputs.filter { it.loaded }
        val failed = inputs.filterNot { it.loaded }
        val perTab = loaded.map { tab ->
            hostOf(tab.url) to extractClaims(tab.text, hostOf(tab.url), question)
        }
        // Agreement: normalised claim text seen on 2+ hosts.
        val byNorm = LinkedHashMap<String, MutableList<Claim>>()
        for ((_, claims) in perTab) {
            for (c in claims) byNorm.getOrPut(normalise(c.text)) { ArrayList() }.add(c)
        }
        val agreements = byNorm.values.filter { claims ->
            claims.map { it.sourceHost }.toSet().size >= 2
        }.map { it.first() }
        val agreementNorms = byNorm.filter { (_, claims) ->
            claims.map { it.sourceHost }.toSet().size >= 2
        }.keys
        val detail = buildString {
            val q = question.trim().ifBlank { "comparison" }
            appendLine("## Comparison: $q")
            appendLine()
            for ((host, claims) in perTab) {
                val title = loaded.firstOrNull { hostOf(it.url) == host }?.title?.take(80).orEmpty()
                appendLine("### $host${if (title.isNotBlank()) " — $title" else ""}")
                if (claims.isEmpty()) appendLine("- (is page se koi saaf point nahi mila)")
                else claims.forEach { appendLine("- ${it.text}") }
                appendLine()
            }
            if (agreements.isNotEmpty()) {
                appendLine("### Dono jagah mila")
                agreements.forEach { appendLine("- ${it.text}") }
                appendLine()
            }
            val onlyOnes = perTab.flatMap { (host, claims) ->
                claims.filter { normalise(it.text) !in agreementNorms }
                    .map { host to it }
            }
            if (onlyOnes.isNotEmpty()) {
                appendLine("### Sirf ek jagah")
                onlyOnes.forEach { (host, c) -> appendLine("- [$host] ${c.text}") }
                appendLine()
            }
            if (failed.isNotEmpty()) {
                appendLine("### Nahi khul paye")
                failed.forEach { appendLine("- ${hostOf(it.url)}: ${it.loadError}") }
                appendLine()
            }
            appendLine("_Sources: ${loaded.joinToString(", ") { hostOf(it.url) }}_")
        }.trimEnd()
        val summary = when {
            loaded.isEmpty() -> "Koi tab nahi khul paya — comparison nahi ban paya."
            agreements.isNotEmpty() -> "${loaded.size} sites padhe: ${agreements.first().text.take(140)}"
            else -> {
                val first = perTab.firstOrNull()?.second?.firstOrNull()
                if (first != null) "${loaded.size} sites padhe: ${first.text.take(140)}"
                else "${loaded.size} sites padhe, par koi saaf comparison point nahi mila."
            }
        }
        return Synthesis(summary, detail, inputs.size, failed.size, agreements.size)
    }
}
