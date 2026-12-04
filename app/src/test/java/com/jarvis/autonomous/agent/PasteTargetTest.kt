package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.28.4 (G1) — paste-target resolution tests. Pure JVM: the
 * clipboard read itself is Android I/O (tested on the phone via
 * APP_NOTES C1); this file pins the decision — a link opens, any
 * other text is typed, and an explicit target always wins.
 */
class PasteTargetTest {

    @Test
    fun httpsLinkIsUrlLike() {
        assertTrue(isUrlLikeText("https://example.com/page?q=1"))
        assertTrue(isUrlLikeText("http://example.com"))
    }

    @Test
    fun bareDomainIsUrlLike() {
        assertTrue(isUrlLikeText("example.com"))
        assertTrue(isUrlLikeText("www.example.com/news"))
    }

    @Test
    fun textWithSpacesIsNotUrlLike() {
        assertFalse(isUrlLikeText("aaj mausam kaisa hai"))
        assertFalse(isUrlLikeText("hello world"))
    }

    @Test
    fun phoneNumberAndPlainWordAreNotUrlLike() {
        assertFalse(isUrlLikeText("9876543210"))
        assertFalse(isUrlLikeText("hello"))
    }

    @Test
    fun otherSchemesAndBlankAreNotUrlLike() {
        assertFalse(isUrlLikeText("tel:9876543210"))
        assertFalse(isUrlLikeText("upi://pay"))
        assertFalse(isUrlLikeText(""))
        assertFalse(isUrlLikeText("   "))
    }

    @Test
    fun autoOpensLinkAndTypesText() {
        assertEquals("BROWSER", resolvePasteTarget("https://example.com", "AUTO"))
        assertEquals("BROWSER", resolvePasteTarget("example.com", "AUTO"))
        assertEquals("TYPE", resolvePasteTarget("mera naam Raj hai", "AUTO"))
        assertEquals("TYPE", resolvePasteTarget("9876543210", "AUTO"))
    }

    @Test
    fun blankRequestDefaultsToAuto() {
        assertEquals("BROWSER", resolvePasteTarget("https://example.com", ""))
        assertEquals("TYPE", resolvePasteTarget("kuch text", ""))
    }

    @Test
    fun explicitTargetAlwaysWins() {
        assertEquals("TYPE", resolvePasteTarget("https://example.com", "TYPE"))
        assertEquals("BROWSER", resolvePasteTarget("kuch text", "BROWSER"))
    }

    @Test
    fun strayRequestFallsBackToAuto() {
        assertEquals("BROWSER", resolvePasteTarget("https://example.com", "OPEN"))
        assertEquals("TYPE", resolvePasteTarget("kuch text", "OPEN"))
    }
}
