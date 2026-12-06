package com.jarvis.autonomous.agent

import org.json.JSONArray
import java.net.URI
import java.net.URLDecoder

/**
 * 1.33.0 — background browser search answer. Pure Kotlin, no Android
 * imports, no I/O: the engine calls these from the loop route and the
 * browser layer calls the JS constants from JarvisBackgroundBrowser.
 *
 * WHY THIS EXISTS (recording 2026-12-06 21:53 IST): the user asked
 * "flow99 k bare m batao jo whatsapp automation h", was offered a
 * browser search, said "kro" — and got NOTHING back. The LLM emitted
 * OPEN_BROWSER + a Google search URL, but the turn died silently:
 * (1) the approval gate re-asked for a search the user had already
 * approved ("kro" was not even recognised as an approval), and
 * (2) browserShowPage=true opened the page INSTEAD of answering.
 * This module is the decision core of the fix: search-URL detection,
 * search approval (query terms from the user's own words, or an
 * affirmative reply to the offer), result ranking, grounded answer
 * composition, and honest failure lines. Nothing here fabricates
 * content — an empty result set composes the honest "nahi mila"
 * line, never a summary of nothing.
 *
 * GROUNDING RULE: every answer is built ONLY from extracted page
 * text (search-result cards, or the page's own innerText fallback).
 * Snippets are quoted, never paraphrased into new claims.
 */
object BrowserSearchAnswer {

    /** One extracted search-result card. */
    data class SearchResult(val title: String, val url: String, val snippet: String)

    /** A result with its question-relevance score (higher first). */
    data class RankedResult(val result: SearchResult, val score: Int)

    // Search engines Jarvis recognises as search-result pages.
    // A search URL is host + a query param — a plain google.com
    // homepage or a result-page link is NOT a search URL.
    private val SEARCH_HOSTS = setOf(
        "google.com", "google.co.in",
        "bing.com", "duckduckgo.com", "search.brave.com"
    )
    private val SEARCH_QUERY_PARAMS = setOf("q", "query", "p")

    // Function words (Hinglish + English) — never content terms.
    // Removed before matching so "k bare m batao" does not need to
    // match the query, and "flow99 whatsapp automation" does.
    private val STOPWORDS = setOf(
        "kya", "hai", "hain", "ka", "ki", "ke", "ko", "me", "mein",
        "par", "aur", "ye", "yeh", "wo", "woh", "jo", "karo", "kar",
        "batao", "bata", "bare", "baare", "kaisa", "kaisi", "kahan",
        "kab", "kitna", "kitne", "kaise", "chahiye", "raha", "rahe",
        "rahi", "tha", "thi", "the", "hoga", "hogi", "kuch", "bhi",
        "se", "tak", "saath", "liye", "h", "he", "a", "an", "and",
        "or", "for", "about", "what", "is", "how", "to", "of", "in",
        "on", "tell", "please", "karke", "kro", "do"
    )

    /**
     * Extract search-result cards from a results page. Runs on the
     * page's own DWebView via evaluateJavascript (BRW-1 mechanism
     * for the visible tab, JarvisBackgroundBrowser for the
     * background tab). Google wraps the title in an <a><h3>,
     * Bing/DDG put the <a> inside the <h2> — both shapes are
     * covered (anchor ancestor OR descendant). Snippet = the
     * nearest ancestor block's text minus the title, capped.
     * Returns a JSON array string of {title, url, snippet}.
     */
    const val SEARCH_RESULTS_JS = """(function(){var out=[];var seen={};var hs=document.querySelectorAll('h3,h2');for(var i=0;i<hs.length&&out.length<8;i++){var h=hs[i];var a=null;if(h.closest){a=h.closest('a');}if(!a){a=h.querySelector('a');}if(!a&&h.parentElement&&h.parentElement.tagName==='A'){a=h.parentElement;}var t=(h.innerText||'').trim();var u=a?(a.href||''):'';if(!t||t.length<3||!u||u.indexOf('http')!==0||seen[u]){continue;}seen[u]=1;var snip='';var n=h;for(var d=0;d<4&&n;d++){n=n.parentElement;if(!n){break;}var tx=(n.innerText||'').trim();if(tx.length>t.length+40){snip=tx;break;}}snip=snip.split(t).join('').replace(/\s+/g,' ').trim().slice(0,300);out.push({title:t,url:u,snippet:snip});}return JSON.stringify(out);})()"""

    /**
     * Consent-wall accept click (Google's "Before you continue").
     * One bounded attempt, inside the browse timeout — never a loop.
     */
    const val CONSENT_ACCEPT_JS = """(function(){var bs=document.querySelectorAll('button');for(var i=0;i<bs.length;i++){var t=(bs[i].innerText||'').toLowerCase().trim();if(t==='accept all'||t==='i agree'||t==='accept'||t==='accept cookies'||t.indexOf('accept all')>=0){bs[i].click();return 'clicked';}}return '';})()"""

    /** One bounded scroll, to wake lazy-loaded result cards. */
    const val SCROLL_DOWN_JS = "window.scrollTo(0,900); 'scrolled'"

    // ------------------------------------------------------------------
    // Tokenising
    // ------------------------------------------------------------------

    /** Lowercase words, len >= 2, function words removed. */
    fun tokenize(text: String): List<String> {
        return text.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(" ")
            .filter { it.length >= 2 && it !in STOPWORDS }
    }

    // ------------------------------------------------------------------
    // Search-URL detection
    // ------------------------------------------------------------------

    private fun hostOf(url: String): String {
        return runCatching { URI(url).host?.lowercase() ?: "" }.getOrDefault("")
    }

    private fun queryParam(url: String, names: Set<String>): String {
        return runCatching {
            val rawQuery = URI(url).rawQuery ?: return ""
            for (pair in rawQuery.split("&")) {
                val eq = pair.indexOf('=')
                if (eq <= 0) continue
                val key = pair.substring(0, eq)
                if (key in names) {
                    return URLDecoder.decode(pair.substring(eq + 1), "UTF-8")
                }
            }
            ""
        }.getOrDefault("")
    }

    /** True for a search-engine results URL (host + query param). */
    fun isSearchUrl(url: String): Boolean {
        val host = hostOf(url).removePrefix("www.")
        if (host !in SEARCH_HOSTS) return false
        return searchQueryText(url).isNotBlank()
    }

    /** The decoded search query text ("Flow99 WhatsApp automation"). */
    fun searchQueryText(url: String): String {
        return queryParam(url, SEARCH_QUERY_PARAMS).trim()
    }

    /** Content terms of the search query (stopwords removed). */
    fun searchQueryTerms(url: String): List<String> {
        return tokenize(searchQueryText(url))
    }

    /**
     * Same search, different URL spelling: same engine host and the
     * same query text. Used to decide whether the visible tab is
     * already showing the search the loop wants to answer from.
     */
    fun sameSearch(a: String, b: String): Boolean {
        if (!isSearchUrl(a) || !isSearchUrl(b)) return false
        if (hostOf(a).removePrefix("www.") != hostOf(b).removePrefix("www.")) return false
        return searchQueryText(a).lowercase() == searchQueryText(b).lowercase()
    }

    /**
     * 1.33.0 — search approval, case (a): every content term of the
     * search query appears in the user's own command. Same-turn
     * questions ("flow99 k bare m batao" -> search for
     * "Flow99 WhatsApp automation") are approved here — the user
     * asked the question, no re-ask. A term-less query never
     * approves (safe default).
     */
    fun isSearchApprovedByCommand(url: String, userCommand: String): Boolean {
        val terms = searchQueryTerms(url)
        if (terms.isEmpty()) return false
        val cmdTokens = tokenize(userCommand).toSet()
        return terms.all { it in cmdTokens }
    }

    // ------------------------------------------------------------------
    // Ranking (pure, question-keyword overlap)
    // ------------------------------------------------------------------

    /**
     * Score each card by question-token overlap: title hits x3,
     * snippet hits x1 (distinct tokens, not frequency). Zero-score
     * cards are dropped — an answer never quotes an irrelevant
     * result. Stable order (best score first, ties keep page
     * order), capped at 5. A question with no tokens keeps page
     * order (nothing to rank by).
     */
    fun rankSearchResults(
        question: String,
        results: List<SearchResult>
    ): List<RankedResult> {
        val qTokens = tokenize(question).toSet()
        val scored = results.map { r ->
            val titleTokens = tokenize(r.title).toSet()
            val snippetTokens = tokenize(r.snippet).toSet()
            val score = qTokens.count { it in titleTokens } * 3 +
                qTokens.count { it in snippetTokens }
            RankedResult(r, score)
        }
        val kept = if (qTokens.isEmpty()) scored
        else scored.filter { it.score > 0 }
        return kept.sortedByDescending { it.score }.take(5)
    }

    /**
     * Fallback when the card extraction finds nothing but the page
     * itself loaded with text (non-standard results layout, or a
     * direct page). Returns a single quoted result ONLY when the
     * page text shares a question token — otherwise null, so the
     * caller posts the honest failure line instead of an
     * irrelevant dump.
     */
    fun fallbackResultFromText(
        question: String,
        title: String,
        url: String,
        mainText: String
    ): SearchResult? {
        val qTokens = tokenize(question).toSet()
        if (qTokens.isEmpty()) return null
        val textTokens = tokenize("$title $mainText").toSet()
        if (qTokens.intersect(textTokens).isEmpty()) return null
        val snippet = mainText.replace(Regex("\\s+"), " ").trim().take(300)
        if (snippet.isBlank()) return null
        return SearchResult(title.ifBlank { "Page" }, url, snippet)
    }

    // ------------------------------------------------------------------
    // Answer composition (grounded, chat reply + spoken summary)
    // ------------------------------------------------------------------

    /**
     * The chat reply for a search turn: a plain Hinglish answer
     * quoting the top results, with a source line. ONLY the reply
     * text — no JSON, no thought/action fields (the raw-JSON leak
     * in the recording is owned by the parallel investigation; this
     * path posts through the normal reply path). An empty ranked
     * list composes the honest "nahi mila" line — never a
     * fabricated summary.
     */
    fun composeSearchAnswer(question: String, ranked: List<RankedResult>): String {
        if (ranked.isEmpty()) {
            return searchFailureLine("kuch relevant nahi mila")
        }
        val q = question.trim().ifBlank { "Is sawal" }
        val head = "$q ke baare me ye mila:"
        val lines = ranked.take(3).map { r ->
            val snip = r.result.snippet.replace(Regex("\\s+"), " ").trim().take(280)
            "• ${r.result.title.trim()} — $snip"
        }
        val source = hostOf(ranked[0].result.url).ifBlank { "search" }
        return (listOf(head) + lines + listOf("Source: $source")).joinToString("\n")
    }

    /**
     * The spoken summary: the top snippet, capped at ~280 chars at
     * a word boundary. Empty when there is nothing to speak (the
     * caller then speaks the failure line instead).
     */
    fun composeSpokenSummary(ranked: List<RankedResult>): String {
        if (ranked.isEmpty()) return ""
        val snip = ranked[0].result.snippet.replace(Regex("\\s+"), " ").trim()
        if (snip.length <= 280) return snip
        val cut = snip.take(280)
        val lastSpace = cut.lastIndexOf(' ')
        return if (lastSpace > 120) cut.substring(0, lastSpace).trim() else cut.trim()
    }

    /**
     * The honest failure line — posted to chat AND spoken, never
     * silence, never a fabricated summary. [reason] is a plain
     * phrase ("page nahi khuli", "timeout ho gaya", "captcha aaya
     * hai", "kuch relevant nahi mila").
     */
    fun searchFailureLine(reason: String): String {
        return "Search nahi ho paya — $reason. Dobara bolo to phir try karta hoon."
    }

    /** True when the extracted page text is a consent wall, not results. */
    fun looksLikeConsentWall(text: String): Boolean {
        val lower = text.lowercase()
        return lower.contains("before you continue") ||
            lower.contains("accept all") ||
            lower.contains("i agree")
    }

    /**
     * Parse the SEARCH_RESULTS_JS output: a JSON array of
     * {title, url, snippet}. Tolerant — bad input yields an empty
     * list (the caller then falls back or fails honestly), capped
     * at 8 cards.
     */
    fun parseSearchResultsJson(json: String?): List<SearchResult> {
        if (json.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            val out = mutableListOf<SearchResult>()
            for (i in 0 until minOf(arr.length(), 8)) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title", "").trim()
                val url = obj.optString("url", "").trim()
                val snippet = obj.optString("snippet", "").trim()
                if (title.isBlank() && url.isBlank()) continue
                out.add(SearchResult(title, url, snippet))
            }
            out
        }.getOrDefault(emptyList())
    }
}
