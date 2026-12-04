package com.jarvis.autonomous.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.28.2 — pure JVM tests for the URL-bar empty rule
 * ([isGoogleHomeUrl], [shouldFillUrlBar]). The Google home page
 * loads, but the bar must stay EMPTY for it — it fills only once
 * the user has typed or navigated. No Android, no I/O.
 */
class BrowserUrlBarTest {

    @Test
    fun googleHomeUrlIsRecognised() {
        assertTrue(isGoogleHomeUrl("https://www.google.com"))
        // The WebView reports the home load with a trailing slash.
        assertTrue(isGoogleHomeUrl("https://www.google.com/"))
        assertTrue(isGoogleHomeUrl("  https://www.google.com/  "))
        assertTrue(isGoogleHomeUrl("HTTPS://WWW.GOOGLE.COM"))
    }

    @Test
    fun otherUrlsAreNotHome() {
        assertFalse(isGoogleHomeUrl("https://www.google.com/search?q=weather"))
        assertFalse(isGoogleHomeUrl("https://www.google.co.in"))
        assertFalse(isGoogleHomeUrl("https://example.com"))
        assertFalse(isGoogleHomeUrl("http://www.google.com"))
        assertFalse(isGoogleHomeUrl(""))
        assertFalse(isGoogleHomeUrl("google.com"))
    }

    @Test
    fun homeArrivalDoesNotFillBarBeforeNavigation() {
        assertFalse(shouldFillUrlBar("https://www.google.com", false))
        assertFalse(shouldFillUrlBar("https://www.google.com/", false))
    }

    @Test
    fun nonHomeArrivalFillsBarEvenBeforeNavigation() {
        // A link tap IS a navigation — the bar tracks the page.
        assertTrue(shouldFillUrlBar("https://example.com", false))
        assertTrue(shouldFillUrlBar("https://www.google.com/search?q=weather", false))
    }

    @Test
    fun afterNavigationEveryArrivalFillsBar() {
        assertTrue(shouldFillUrlBar("https://www.google.com", true))
        assertTrue(shouldFillUrlBar("https://example.com", true))
    }
}
