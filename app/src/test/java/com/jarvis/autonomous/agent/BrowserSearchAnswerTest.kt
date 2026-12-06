package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.33.0 — background browser search answer (pure JVM tests).
 *
 * The recording case (2026-12-06 21:53 IST): the user asked
 * "flow99 k bare m batao jo whatsapp automation h", was offered a
 * browser search, said "kro" — and got NOTHING back. These tests
 * pin the decision core that fixes it:
 * - the search URL is recognised, and approved from the user's own
 *   words (no re-ask);
 * - a search turn ends with a CLEAN reply in chat (quoted results,
 *   no JSON / no thought / no action fields);
 * - a failed search posts an HONEST failure line, never silence
 *   and never a fabricated summary.
 */
class BrowserSearchAnswerTest {

    // The recording's exact search URL (LLM-built Google search).
    private val recordingUrl =
        "https://www.google.com/search?q=Flow99+WhatsApp+automation"
    private val recordingQuestion =
        "flow99 k bare m batao jo whatsapp automation h"

    @Test
    fun recordingSearchUrlIsRecognised() {
        assertTrue(BrowserSearchAnswer.isSearchUrl(recordingUrl))
        assertTrue(BrowserSearchAnswer.isSearchUrl("https://www.bing.com/search?q=mausam+dilli"))
        assertTrue(BrowserSearchAnswer.isSearchUrl("https://duckduckgo.com/?q=flow99"))
        assertTrue(BrowserSearchAnswer.isSearchUrl("https://search.brave.com/search?q=flow99"))
    }

    @Test
    fun plainPagesAreNotSearchUrls() {
        assertFalse(BrowserSearchAnswer.isSearchUrl("https://www.google.com/"))
        assertFalse(BrowserSearchAnswer.isSearchUrl("https://www.google.com/search"))
        assertFalse(BrowserSearchAnswer.isSearchUrl("https://flow99.in/"))
        assertFalse(BrowserSearchAnswer.isSearchUrl("https://example.com/page?q=test"))
        assertFalse(BrowserSearchAnswer.isSearchUrl(""))
        assertFalse(BrowserSearchAnswer.isSearchUrl("not a url"))
    }

    @Test
    fun recordingQueryTermsAreExtracted() {
        assertEquals(
            listOf("flow99", "whatsapp", "automation"),
            BrowserSearchAnswer.searchQueryTerms(recordingUrl)
        )
        assertEquals(
            "Flow99 WhatsApp automation",
            BrowserSearchAnswer.searchQueryText(recordingUrl)
        )
    }

    @Test
    fun recordingQuestionApprovesItsOwnSearch() {
        // Same-turn question: the query terms all come from the
        // user's own words — approved, no re-ask.
        assertTrue(
            BrowserSearchAnswer.isSearchApprovedByCommand(recordingUrl, recordingQuestion)
        )
    }

    @Test
    fun unrelatedCommandDoesNotApproveSearch() {
        assertFalse(
            BrowserSearchAnswer.isSearchApprovedByCommand(recordingUrl, "mausam kaisa hai")
        )
        assertFalse(
            BrowserSearchAnswer.isSearchApprovedByCommand(recordingUrl, "youtube kholo")
        )
        // "kro" alone carries no query terms — the affirmative
        // case (engine: isAffirmativeReply) is what approves it,
        // not the term match. This test pins that the two cases
        // are distinct.
        assertFalse(
            BrowserSearchAnswer.isSearchApprovedByCommand(recordingUrl, "kro")
        )
    }

    @Test
    fun sameSearchIgnoresUrlSpelling() {
        assertTrue(
            BrowserSearchAnswer.sameSearch(
                recordingUrl,
                "https://google.com/search?q=Flow99+WhatsApp+automation&hl=hi"
            )
        )
        assertFalse(
            BrowserSearchAnswer.sameSearch(recordingUrl, "https://www.google.com/search?q=mausam")
        )
        assertFalse(
            BrowserSearchAnswer.sameSearch(recordingUrl, "https://www.bing.com/search?q=Flow99+WhatsApp+automation")
        )
    }

    private fun sampleResults() = listOf(
        BrowserSearchAnswer.SearchResult(
            "Flow99 — WhatsApp Automation",
            "https://flow99.in/whatsapp-automation",
            "Flow99 lets businesses automate WhatsApp messages, replies and campaigns without coding."
        ),
        BrowserSearchAnswer.SearchResult(
            "WhatsApp Business API pricing",
            "https://example.com/whatsapp-pricing",
            "WhatsApp Business API charges per conversation, with different rates for marketing and utility messages."
        ),
        BrowserSearchAnswer.SearchResult(
            "Best biryani in Delhi",
            "https://example.com/biryani",
            "The best biryani spots in Delhi serve Hyderabadi and Lucknowi styles late into the night."
        )
    )

    @Test
    fun rankingPutsMostRelevantFirstAndDropsIrrelevant() {
        val ranked = BrowserSearchAnswer.rankSearchResults(
            "flow99 whatsapp automation", sampleResults()
        )
        assertEquals(2, ranked.size)
        assertEquals("Flow99 — WhatsApp Automation", ranked[0].result.title)
        assertTrue(ranked[0].score > ranked[1].score)
    }

    @Test
    fun rankingEmptyInEmptyOut() {
        assertTrue(
            BrowserSearchAnswer.rankSearchResults("flow99", emptyList()).isEmpty()
        )
    }

    @Test
    fun searchTurnEndsWithCleanReplyInChat() {
        // The exact requirement: a search turn ends with a clean
        // reply — quoted results only. No JSON braces, no
        // thought/action/reply fields leaking into chat.
        val ranked = BrowserSearchAnswer.rankSearchResults(
            recordingQuestion, sampleResults()
        )
        val answer = BrowserSearchAnswer.composeSearchAnswer(recordingQuestion, ranked)
        assertTrue(answer.contains("Flow99"))
        assertTrue(answer.contains("automate WhatsApp"))
        assertTrue(answer.contains("Source:"))
        assertFalse("answer must not contain raw JSON", answer.contains("{"))
        assertFalse("answer must not contain raw JSON", answer.contains("}"))
        assertFalse(answer.contains("\"thought\""))
        assertFalse(answer.contains("\"action\""))
        assertFalse(answer.contains("OPEN_BROWSER"))
        // The spoken summary is short and from the top result.
        val spoken = BrowserSearchAnswer.composeSpokenSummary(ranked)
        assertTrue(spoken.isNotBlank())
        assertTrue(spoken.length <= 280)
        assertTrue(spoken.contains("Flow99"))
    }

    @Test
    fun failedSearchPostsHonestFailureLineNotSilence() {
        // The exact requirement: a failed search posts an honest
        // failure line — never silence, never a fabricated summary.
        val line = BrowserSearchAnswer.searchFailureLine("page nahi khuli")
        assertTrue(line.isNotBlank())
        assertTrue(line.contains("Search nahi ho paya"))
        assertTrue(line.contains("page nahi khuli"))
        assertFalse(line.contains("Flow99"))
        // An empty result set composes the same honest line —
        // compose NEVER invents an answer from nothing.
        val emptyAnswer = BrowserSearchAnswer.composeSearchAnswer(
            recordingQuestion, emptyList()
        )
        assertTrue(emptyAnswer.contains("Search nahi ho paya"))
        assertTrue(emptyAnswer.contains("kuch relevant nahi mila"))
        assertFalse(emptyAnswer.contains("Flow99"))
        assertTrue(BrowserSearchAnswer.composeSpokenSummary(emptyList()).isEmpty())
    }

    @Test
    fun fallbackResultNeedsQuestionOverlap() {
        val hit = BrowserSearchAnswer.fallbackResultFromText(
            "flow99 whatsapp automation",
            "Flow99",
            "https://flow99.in/",
            "Flow99 is a WhatsApp automation platform for small businesses in India."
        )
        assertNotNull(hit)
        assertTrue(hit!!.snippet.contains("WhatsApp automation"))
        val miss = BrowserSearchAnswer.fallbackResultFromText(
            "flow99 whatsapp automation",
            "Biryani",
            "https://example.com/biryani",
            "The best biryani spots in Delhi serve Hyderabadi style."
        )
        assertNull(miss)
    }

    @Test
    fun consentWallIsDetected() {
        assertTrue(
            BrowserSearchAnswer.looksLikeConsentWall(
                "Before you continue to Google — Accept all"
            )
        )
        assertFalse(
            BrowserSearchAnswer.looksLikeConsentWall(
                "Flow99 — WhatsApp Automation flow99.in"
            )
        )
    }

    @Test
    fun parseSearchResultsJsonRoundTrip() {
        val json = """[{"title":"Flow99 — WhatsApp Automation","url":"https://flow99.in/whatsapp-automation","snippet":"Automate WhatsApp messages."},{"title":"Pricing","url":"https://example.com/p","snippet":"Per-conversation pricing."}]"""
        val parsed = BrowserSearchAnswer.parseSearchResultsJson(json)
        assertEquals(2, parsed.size)
        assertEquals("Flow99 — WhatsApp Automation", parsed[0].title)
        assertEquals("https://flow99.in/whatsapp-automation", parsed[0].url)
        assertEquals("Automate WhatsApp messages.", parsed[0].snippet)
    }

    @Test
    fun parseSearchResultsJsonToleratesBadInput() {
        assertTrue(BrowserSearchAnswer.parseSearchResultsJson(null).isEmpty())
        assertTrue(BrowserSearchAnswer.parseSearchResultsJson("").isEmpty())
        assertTrue(BrowserSearchAnswer.parseSearchResultsJson("not json").isEmpty())
        assertTrue(BrowserSearchAnswer.parseSearchResultsJson("[]").isEmpty())
    }

    @Test
    fun searchResultsJsIsSingleExpression() {
        // The JS must be one IIFE expression (evaluateJavascript
        // evaluates an expression) with no Kotlin template markers.
        val js = BrowserSearchAnswer.SEARCH_RESULTS_JS
        assertTrue(js.startsWith("(function()"))
        assertTrue(js.endsWith("})()"))
        assertFalse(js.contains("\${"))
        assertTrue(js.contains("JSON.stringify"))
        assertTrue(js.contains("querySelectorAll('h3,h2')"))
    }
}
