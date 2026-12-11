package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Samajhdar P1 — intent filtering / query distillation.
 * Pure JVM: SearchQueryPolicy has zero Android imports.
 *
 * The bug under test: the user's whole Hinglish sentence used to
 * land verbatim in the Google search box ("bhai flow99 pe login
 * karke setup kar do please"). Distillation keeps the keywords
 * (names, places, numbers, domains, quoted phrases) and drops
 * only the closed filler/command set.
 */
class SearchQueryPolicyTest {

    // ---- distil: Hinglish corpus ----

    @Test
    fun distilStripsAddressVerbsAndPoliteness() {
        assertEquals(
            "flow99 login setup",
            SearchQueryPolicy.distil("bhai flow99 pe login karke setup kar do please")
        )
        assertEquals(
            "aaj gold price",
            SearchQueryPolicy.distil("bhai aaj ka gold price batao")
        )
        assertEquals(
            "Purnea mausam",
            SearchQueryPolicy.distil("mujhe Purnea ka mausam batao na")
        )
        assertEquals(
            "iPhone 15 price",
            SearchQueryPolicy.distil("yaar iPhone 15 ka price search karo")
        )
    }

    @Test
    fun distilKeepsMeaningBearingWords() {
        // "se" is route direction, "kab" is the question itself.
        assertEquals(
            "Patna se Delhi train kab",
            SearchQueryPolicy.distil("Patna se Delhi train kab hai?")
        )
        // "kaise" is the how-to.
        assertEquals(
            "passport kaise banaye",
            SearchQueryPolicy.distil("bhai passport kaise banaye, batao")
        )
        // Numbers and proper nouns survive with casing.
        assertEquals(
            "Bihar Board 10th result 2026 kab aayega",
            SearchQueryPolicy.distil("Bihar Board 10th ka result 2026 me kab aayega batao")
        )
    }

    @Test
    fun distilKeepsDomainsAndQuotedPhrasesVerbatim() {
        assertEquals(
            "flow99.in login",
            SearchQueryPolicy.distil("flow99.in pe login karo")
        )
        assertEquals(
            "\"exact phrase\"",
            SearchQueryPolicy.distil("bhai \"exact phrase\" search karo please")
        )
        assertEquals(
            "sone bhav \"per gram\"",
            SearchQueryPolicy.distil("sone ka bhav \"per gram\" batao")
        )
    }

    @Test
    fun distilBlankAndAllFillerAreBlank() {
        assertEquals("", SearchQueryPolicy.distil(""))
        assertEquals("", SearchQueryPolicy.distil("   "))
        assertEquals("", SearchQueryPolicy.distil("bhai please search karo"))
    }

    @Test
    fun distilCapsLongUtterances() {
        val long = "bhai " + (1..30).joinToString(" ") { "shabd$it" } + " batao"
        val distilled = SearchQueryPolicy.distil(long)
        assertTrue(distilled.split(" ").size <= 12)
        assertTrue(distilled.length <= 120)
    }

    // ---- looksLikeSentence ----

    @Test
    fun sentenceShapeDetection() {
        assertTrue(SearchQueryPolicy.looksLikeSentence("bhai gold price batao"))
        assertTrue(SearchQueryPolicy.looksLikeSentence("mujhe Purnea ka mausam batao"))
        assertTrue(SearchQueryPolicy.looksLikeSentence("flow99 pe login karke setup kar do"))
        // Already-distilled queries and URLs are not sentences.
        assertFalse(SearchQueryPolicy.looksLikeSentence("gold price today"))
        assertFalse(SearchQueryPolicy.looksLikeSentence("https://flow99.in/login"))
        assertFalse(SearchQueryPolicy.looksLikeSentence("flow99.in"))
        assertFalse(SearchQueryPolicy.looksLikeSentence("mausam"))
    }

    // ---- startUrlFor ----

    @Test
    fun explicitUrlWins() {
        assertEquals(
            "https://example.com/page",
            SearchQueryPolicy.startUrlFor("kuch bhi", "https://example.com/page")
        )
        assertEquals(
            "https://flow99.in",
            SearchQueryPolicy.startUrlFor("login karo", "flow99.in")
        )
    }

    @Test
    fun explicitSentenceBecomesDistilledSearchNeverRaw() {
        val url = SearchQueryPolicy.startUrlFor(
            "goal", "bhai aaj ka gold price batao please"
        )
        assertEquals(
            "https://www.google.com/search?q=aaj+gold+price", url
        )
    }

    @Test
    fun namedDomainInGoalGoesStraightThere() {
        assertEquals(
            "https://flow99.in",
            SearchQueryPolicy.startUrlFor("bhai flow99.in pe login karke setup kar do")
        )
    }

    @Test
    fun knownSiteShortcutForSiteTasks() {
        assertEquals(
            "https://flow99.in",
            SearchQueryPolicy.startUrlFor("bhai flow99 pe login karke setup kar do please")
        )
        assertEquals(
            "https://mail.google.com",
            SearchQueryPolicy.startUrlFor("gmail kholo")
        )
    }

    @Test
    fun knownSiteWithRealQueryStillSearches() {
        // A search ABOUT something on a site is a search, not a
        // trip to the site's home page.
        val url = SearchQueryPolicy.startUrlFor(
            "youtube pe Arijit Singh ke purane gaane search karo"
        )
        assertTrue(url.startsWith("https://www.google.com/search?q="))
        assertTrue(url.contains("Arijit"))
        assertFalse(url.contains("bhai"))
        assertFalse(url.contains("search+karo"))
    }

    @Test
    fun plainLookupSearchesDistilledKeywords() {
        assertEquals(
            "https://www.google.com/search?q=aaj+gold+price",
            SearchQueryPolicy.startUrlFor("bhai aaj ka gold price batao")
        )
    }

    @Test
    fun allFillerGoalStartsAtGoogleHomeNotRawSearch() {
        assertEquals(
            "https://www.google.com/",
            SearchQueryPolicy.startUrlFor("bhai please search karo")
        )
    }
}
