package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossTabSynthesisPolicyTest {

    private fun tab(url: String, text: String) =
        CrossTabSynthesisPolicy.TabExtract(url, "Title of $url", text)

    @Test fun hostOfStripsSchemeAndPath() {
        assertEquals("example.com", CrossTabSynthesisPolicy.hostOf("https://example.com/a/b?x=1"))
        assertEquals("sub.example.com", CrossTabSynthesisPolicy.hostOf("http://sub.example.com/"))
    }

    @Test fun extractClaimsSplitsSentencesAndDedupes() {
        val claims = CrossTabSynthesisPolicy.extractClaims(
            "The phone costs Rs 12,999 with a 5000 mAh battery. The phone costs Rs 12,999 with a 5000 mAh battery. Ok.",
            "a.com"
        )
        assertEquals(1, claims.size)
        assertTrue(claims[0].text.contains("12,999"))
    }

    @Test fun extractClaimsDropsBoilerplate() {
        val claims = CrossTabSynthesisPolicy.extractClaims(
            "Please accept all cookies to continue browsing this site. The laptop has 16 GB RAM and a 512 GB SSD.",
            "a.com"
        )
        assertEquals(1, claims.size)
        assertTrue(claims[0].text.contains("16 GB RAM"))
    }

    @Test fun questionWordsRankFirst() {
        val claims = CrossTabSynthesisPolicy.extractClaims(
            "The weather today is sunny and warm. The battery lasts 20 hours on one charge.",
            "a.com", question = "battery life?"
        )
        assertEquals(2, claims.size)
        assertTrue(claims[0].text.contains("battery"))
    }

    @Test fun agreementDetectedAcrossTabs() {
        val s = CrossTabSynthesisPolicy.synthesize(
            listOf(
                tab("https://a.com/p", "The phone costs Rs 12,999 with a 5000 mAh battery. Free delivery in 2 days."),
                tab("https://b.com/p", "The phone costs Rs 12,999 with a 5000 mAh battery. Exchange offer available.")
            ),
            "phone price?"
        )
        assertEquals(1, s.agreementCount)
        assertEquals(0, s.failedCount)
        assertTrue(s.detail.contains("Dono jagah mila"))
        assertTrue(s.detail.contains("12,999"))
        assertTrue(s.summary.contains("2 sites padhe"))
    }

    @Test fun perTabOnlyClaimsAreListedSeparately() {
        val s = CrossTabSynthesisPolicy.synthesize(
            listOf(
                tab("https://a.com/p", "The phone costs Rs 12,999 with a 5000 mAh battery."),
                tab("https://b.com/p", "The phone costs Rs 14,499 with a 6000 mAh battery.")
            ),
            "phone price?"
        )
        assertEquals(0, s.agreementCount)
        assertTrue(s.detail.contains("Sirf ek jagah"))
        assertTrue(s.detail.contains("[a.com]"))
        assertTrue(s.detail.contains("[b.com]"))
    }

    @Test fun failedTabIsNamedNeverDropped() {
        val failed = CrossTabSynthesisPolicy.TabExtract(
            "https://c.com/p", "", "", loadError = "captcha — user ko solve karna hoga"
        )
        val s = CrossTabSynthesisPolicy.synthesize(
            listOf(tab("https://a.com/p", "The phone costs Rs 12,999 with a 5000 mAh battery."), failed),
            "phone price?"
        )
        assertEquals(1, s.failedCount)
        assertTrue(s.detail.contains("Nahi khul paye"))
        assertTrue(s.detail.contains("c.com"))
    }

    @Test fun allFailedTabsGiveHonestSummary() {
        val s = CrossTabSynthesisPolicy.synthesize(
            listOf(
                CrossTabSynthesisPolicy.TabExtract("https://a.com", "", "", "timeout"),
                CrossTabSynthesisPolicy.TabExtract("https://b.com", "", "", "timeout")
            ),
            "price?"
        )
        assertEquals(2, s.failedCount)
        assertTrue(s.summary.contains("Nahi khul paya") || s.summary.contains("nahi khul paya"))
        assertFalse(s.detail.contains("Dono jagah mila"))
    }

    @Test fun detailAttributesSources() {
        val s = CrossTabSynthesisPolicy.synthesize(
            listOf(tab("https://a.com/p", "The phone costs Rs 12,999 with a 5000 mAh battery.")),
            "price?"
        )
        assertTrue(s.detail.contains("Sources: a.com"))
    }
}
