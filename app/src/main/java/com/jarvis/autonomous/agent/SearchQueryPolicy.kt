package com.jarvis.autonomous.agent

import java.net.URLEncoder

/**
 * Samajhdar P1 — intent filtering for web search (audit A §1.4).
 *
 * Before this policy, three code paths turned the user's raw
 * utterance (or the model's copy of it) into a Google search URL
 * verbatim: the browser-agent blank-start fallback, the
 * live-search failure fallback, and a sentence-shaped OPEN_BROWSER
 * `browserUrl`. The user saw his whole sentence — "bhai flow99 pe
 * login karke setup kar do please" — sitting in the search box.
 *
 * This is the deterministic floor under the planner's
 * `searchQuery` field: [distil] strips a CLOSED set of Hinglish /
 * English filler and command verbs and keeps everything that
 * carries meaning (domains, quoted text, proper nouns, numbers,
 * names, places); [startUrlFor] decides where a browser task
 * actually starts. Pure Kotlin — zero Android imports — so it
 * unit-tests on a plain JVM (SearchQueryPolicyTest), like
 * [WebsiteTaskRouter].
 *
 * The Browser-tab address bar is NOT routed through here:
 * `browserTargetForInput` stays unchanged, because text the user
 * types into the address bar legitimately searches verbatim.
 */
object SearchQueryPolicy {

    const val GOOGLE_SEARCH_URL: String = "https://www.google.com/search?q="
    const val GOOGLE_HOME_URL: String = "https://www.google.com/"

    /** A distilled query is keywords, never a paragraph. */
    private const val MAX_QUERY_TOKENS = 12
    private const val MAX_QUERY_CHARS = 120

    /**
     * Known sites the user names by word, not by domain. The
     * shortcut only fires when little else rides along (see
     * [startUrlFor]) — "youtube pe Arijit Singh search karo" is a
     * search, not a trip to the YouTube home page.
     */
    private val KNOWN_SITES: Map<String, String> = mapOf(
        "flow99" to "https://flow99.in",
        "youtube" to "https://www.youtube.com",
        "instagram" to "https://www.instagram.com",
        "facebook" to "https://www.facebook.com",
        "whatsapp" to "https://web.whatsapp.com",
        "gmail" to "https://mail.google.com",
        "google" to "https://www.google.com",
        "github" to "https://github.com",
        "amazon" to "https://www.amazon.in",
        "flipkart" to "https://www.flipkart.com",
        "myntra" to "https://www.myntra.com",
        "meesho" to "https://www.meesho.com",
        "olx" to "https://www.olx.in",
        "irctc" to "https://www.irctc.co.in",
        "linkedin" to "https://www.linkedin.com",
        "telegram" to "https://web.telegram.org",
        "twitter" to "https://twitter.com",
        "zomato" to "https://www.zomato.com",
        "swiggy" to "https://www.swiggy.com",
        "paytm" to "https://paytm.com",
        "chatgpt" to "https://chatgpt.com",
        "wikipedia" to "https://www.wikipedia.org",
        "reddit" to "https://www.reddit.com",
        "spotify" to "https://open.spotify.com",
        "netflix" to "https://www.netflix.com",
        "naukri" to "https://www.naukri.com",
        "makemytrip" to "https://www.makemytrip.com",
        "redbus" to "https://www.redbus.in",
        "zerodha" to "https://zerodha.com",
        "groww" to "https://groww.in"
    )

    /**
     * Multi-word command phrases, removed before single tokens so
     * "kar do" goes as one unit. Token lists, lowercased.
     */
    private val FILLER_PHRASES: List<List<String>> = listOf(
        listOf("search", "karo"), listOf("search", "kar"),
        listOf("search", "karke"), listOf("search", "kar", "do"),
        listOf("browser", "me", "kholo"), listOf("browser", "mein", "kholo"),
        listOf("browser", "pe", "kholo"), listOf("browser", "par", "kholo"),
        listOf("mujhe", "batao"), listOf("mujhe", "bata"),
        listOf("bata", "do"), listOf("bata", "dena"),
        listOf("kar", "do"), listOf("kar", "de"), listOf("kar", "dena"),
        listOf("kar", "ke"), listOf("khol", "do"), listOf("kholo", "na"),
        listOf("open", "karo"), listOf("open", "kar", "do"),
        listOf("check", "karo"), listOf("check", "kar"),
        listOf("dekh", "lo"), listOf("dekh", "do"),
        listOf("dhoondh", "do"), listOf("dhundh", "do"),
        listOf("nikal", "do"), listOf("le", "aao"),
        listOf("kya", "hai"), listOf("kya", "hain"),
        listOf("tell", "me"), listOf("show", "me"),
        listOf("search", "for"), listOf("look", "up"),
        listOf("what", "is"), listOf("what's")
    ).sortedByDescending { it.size }

    /**
     * The closed filler set: address words, politeness, command
     * verbs, pronouns and particles that never carry search
     * meaning. Deliberately NOT here: "se" (Patna se Delhi — route
     * direction), "kaise" (passport kaise banaye — how-to), "kab /
     * kahan / kaun / kitna" (the question itself), and task words
     * like "login / setup" (they ARE the keywords when a site task
     * falls back to search). A token with a digit or a dot (a
     * number, a domain) is never filler, whatever it spells.
     */
    private val FILLER_TOKENS: Set<String> = setOf(
        // address + politeness
        "bhai", "yaar", "yar", "arre", "are", "hello", "hi", "jarvis",
        "please", "pls", "zara", "jara", "thoda", "na", "naa",
        // command verbs (the asking, not the thing asked)
        "karo", "kar", "kardo", "karke", "kholo", "khol", "batao", "bata",
        "bolo", "bol", "dekho", "dekh", "search", "google", "browser",
        "check", "dhoondho", "dhoondh", "dhundho", "dhundh", "nikalo",
        "open", "find", "show", "tell", "chahiye", "chaahiye",
        // pronouns + demonstratives
        "mujhe", "mera", "meri", "mere", "tum", "aap", "main", "hum",
        "ye", "yeh", "wo", "woh", "is", "us", "iska", "uska", "jo",
        "me", "the", "a", "an",
        // particles + connectives a search engine ignores anyway
        "mein", "pe", "par", "ko", "ka", "ki", "ke", "aur", "bhi",
        "to", "toh", "hai", "hain", "ho", "tha", "thi", "kya",
        "kaisa", "kaisi", "wala", "wali", "wale"
    )

    /**
     * Distil an utterance into a short keyword query. Quoted text
     * survives verbatim (quotes kept, so the search engine treats
     * it as a phrase), domains and numbers always survive, proper
     * nouns keep their casing, and only the closed filler set is
     * removed. Blank in, blank out; an all-filler utterance
     * distils to blank (there is nothing to search for).
     */
    fun distil(utterance: String): String {
        val trimmed = utterance.trim()
        if (trimmed.isEmpty()) return ""
        val tokens = tokenise(trimmed)
        val withoutPhrases = stripPhrases(tokens)
        val kept = ArrayList<String>()
        for (token in withoutPhrases) {
            if (isFiller(token)) continue
            // Consecutive duplicates are speech stutter, not keywords.
            if (kept.lastOrNull()?.equals(token, ignoreCase = true) == true) continue
            kept.add(token)
            if (kept.size >= MAX_QUERY_TOKENS) break
        }
        return kept.joinToString(" ").take(MAX_QUERY_CHARS).trim()
    }

    /**
     * True when [text] reads like a spoken sentence rather than a
     * URL or an already-distilled query: several words AND at
     * least one filler/command word. "gold price today" is a
     * query; "bhai gold price batao" is a sentence. A single
     * token (URL, domain, one keyword) is never a sentence.
     */
    fun looksLikeSentence(text: String): Boolean {
        val tokens = tokenise(text.trim())
        if (tokens.size < 3) return false
        val lower = tokens.map { normalise(it) }
        if (FILLER_PHRASES.any { phrase -> containsPhrase(lower, phrase) }) return true
        return lower.any { it in FILLER_TOKENS }
    }

    /**
     * Where a browser task starts. An explicit URL/domain wins
     * (the page the user or the planner named); an explicit
     * sentence is distilled into a search instead of being loaded
     * as a broken address; a domain named inside the goal goes
     * straight there; a known site named with at most a task word
     * or two beside it ("flow99 pe login setup") goes straight
     * there; everything else is a Google search of the distilled
     * goal — never of the raw utterance.
     */
    fun startUrlFor(goal: String, explicitUrl: String = ""): String {
        val explicit = explicitUrl.trim()
        if (explicit.isNotEmpty()) {
            if (explicit.startsWith("http://", ignoreCase = true) ||
                explicit.startsWith("https://", ignoreCase = true)
            ) {
                return explicit
            }
            if (!explicit.any { it.isWhitespace() }) {
                // A bare domain loads; a bare keyword searches.
                return if (looksLikeDomain(explicit)) {
                    "https://$explicit"
                } else {
                    googleSearchUrl(explicit)
                }
            }
            val distilledExplicit = distil(explicit)
            return if (distilledExplicit.isNotBlank()) {
                googleSearchUrl(distilledExplicit)
            } else {
                GOOGLE_HOME_URL
            }
        }
        val namedUrl = WebsiteTaskRouter.extractStartUrl(goal)
        if (namedUrl.isNotBlank()) return namedUrl
        val distilled = distil(goal)
        knownSiteShortcut(distilled)?.let { return it }
        return if (distilled.isNotBlank()) googleSearchUrl(distilled) else GOOGLE_HOME_URL
    }

    /** Google search URL for an already-distilled query. */
    fun googleSearchUrl(query: String): String =
        GOOGLE_SEARCH_URL + URLEncoder.encode(query.trim(), "UTF-8")

    /**
     * The known-site shortcut for a distilled goal: the site word
     * is present and at most two other content words ride along
     * (the task words — "flow99 login setup"). With more content
     * the user is searching ABOUT something, and the distilled
     * search serves him better than a home page.
     */
    /**
     * 1.91.0: the known site named anywhere in [text] as
     * (siteWord, homeUrl), or null. ActiveTask1910 uses it so
     * "flow99 p login kro" resolves flow99.in deterministically
     * instead of flow99.com / a search page / "kahan login?".
     * A bare domain of a known site ("flow99.in") also matches.
     */
    fun knownSiteIn(text: String): Pair<String, String>? {
        val tokens = tokenise(text).map { normalise(it) }
        for (token in tokens) {
            KNOWN_SITES[token]?.let { return token to it }
            val bare = token.removePrefix("www.")
            for ((site, url) in KNOWN_SITES) {
                val host = url.removePrefix("https://").removePrefix("www.")
                if (bare == host) return site to url
            }
        }
        return null
    }

    private fun knownSiteShortcut(distilled: String): String? {
        if (distilled.isBlank()) return null
        val tokens = tokenise(distilled).map { normalise(it) }
        val siteToken = tokens.firstOrNull { it in KNOWN_SITES } ?: return null
        val others = tokens.count { it != siteToken }
        return if (others <= 2) KNOWN_SITES[siteToken] else null
    }

    private fun looksLikeDomain(token: String): Boolean {
        val lower = token.lowercase()
        if (lower.contains("://")) return false
        return Regex("""^([a-z0-9-]+\.)+(com|in|org|net|co\.in|io|app|dev)(/\S*)?$""")
            .matches(lower)
    }

    private fun isFiller(token: String): Boolean {
        // Quoted phrases, domains and numbers always carry meaning.
        if (token.startsWith("\"") || token.startsWith("'") ||
            token.startsWith("“")
        ) return false
        if (token.any { it.isDigit() }) return false
        if (token.contains('.')) return false
        return normalise(token) in FILLER_TOKENS
    }

    /** Lowercased token with edge punctuation removed, for matching. */
    private fun normalise(token: String): String =
        token.lowercase().trim('.', ',', '?', '!', ';', ':', '(', ')', '[', ']')

    /**
     * Split into tokens, keeping a quoted span as ONE token
     * (quotes included) and dropping edge punctuation from the
     * rest. Internal punctuation (domains, decimals, hyphens)
     * survives.
     */
    private fun tokenise(text: String): List<String> {
        val out = ArrayList<String>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isWhitespace()) {
                i++
                continue
            }
            if (c == '"' || c == '“') {
                val close = if (c == '"') '"' else '”'
                val end = text.indexOf(close, i + 1)
                if (end > i) {
                    out.add(text.substring(i, end + 1))
                    i = end + 1
                    continue
                }
            }
            var j = i
            while (j < text.length && !text[j].isWhitespace()) j++
            val raw = text.substring(i, j)
            val cleaned = raw.trim('.', ',', '?', '!', ';', ':', '(', ')', '[', ']')
            if (cleaned.isNotBlank()) out.add(cleaned)
            i = j
        }
        return out
    }

    /** Remove every occurrence of each filler phrase (longest first). */
    private fun stripPhrases(tokens: List<String>): List<String> {
        var current = tokens
        for (phrase in FILLER_PHRASES) {
            if (current.size < phrase.size) continue
            val out = ArrayList<String>()
            var i = 0
            while (i < current.size) {
                val matches = i + phrase.size <= current.size &&
                    phrase.indices.all { k -> normalise(current[i + k]) == phrase[k] }
                if (matches) {
                    i += phrase.size
                } else {
                    out.add(current[i])
                    i++
                }
            }
            current = out
        }
        return current
    }

    private fun containsPhrase(lowerTokens: List<String>, phrase: List<String>): Boolean {
        if (lowerTokens.size < phrase.size) return false
        for (i in 0..lowerTokens.size - phrase.size) {
            if (phrase.indices.all { k -> lowerTokens[i + k] == phrase[k] }) return true
        }
        return false
    }
}
