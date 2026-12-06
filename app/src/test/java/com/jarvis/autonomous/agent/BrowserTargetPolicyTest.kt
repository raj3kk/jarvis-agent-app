package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.32.0 (BRW-3) — own-browser default, no Accessibility.
 * Pure JVM tests: the policy is pure functions, no I/O of any kind.
 *
 * USER RULE (2026-12-06): Jarvis's OWN browser is the default.
 * ONLY an explicit "mera browser" / "Chrome" / named browser uses
 * the user's external browser. Everything else is the own browser.
 */
class BrowserTargetPolicyTest {

    @Test
    fun plainBrowserTurnsAreOwnBrowser() {
        val own = listOf(
            "browser kholo",
            "is link par click karo",
            "google karo",
            "website kholo",
            "ye page dikhao",
            "browser me search karo"
        )
        for (turn in own) {
            assertFalse(
                "'$turn' must be the OWN browser",
                BrowserTargetPolicy.isExplicitExternalBrowser(turn)
            )
        }
    }

    @Test
    fun explicitExternalBrowserPhrases() {
        val external = listOf(
            "mera browser me kholo",
            "mere browser se kholo",
            "mobile ka browser kholo",
            "phone ka browser me dikhao",
            "apna browser kholo",
            "dusra browser me kholo",
            "doosra browser use karo",
            "bahari browser me kholo",
            "external browser me kholo",
            "samsung internet me kholo"
        )
        for (turn in external) {
            assertTrue(
                "'$turn' must be the EXTERNAL browser",
                BrowserTargetPolicy.isExplicitExternalBrowser(turn)
            )
        }
    }

    @Test
    fun namedBrowsersAreExternal() {
        for (turn in listOf(
            "Chrome me kholo",
            "firefox me dikhao",
            "edge se kholo",
            "brave me kholo",
            "opera me kholo",
            "क्रोम में खोलो",
            "मेरा ब्राउज़र खोलो",
            "मोबाइल का ब्राउज़र खोलो"
        )) {
            assertTrue(
                "'$turn' must be the EXTERNAL browser",
                BrowserTargetPolicy.isExplicitExternalBrowser(turn)
            )
        }
    }

    @Test
    fun browserNameIsNotMatchedInsideAnotherWord() {
        // "chrome" inside another word must not trigger external.
        assertFalse(BrowserTargetPolicy.isExplicitExternalBrowser("achrome kholo"))
        assertFalse(BrowserTargetPolicy.isExplicitExternalBrowser("browser kholo chromebook par"))
    }

    @Test
    fun isBrowserAppName() {
        assertTrue(BrowserTargetPolicy.isBrowserAppName("Chrome"))
        assertTrue(BrowserTargetPolicy.isBrowserAppName("firefox"))
        assertTrue(BrowserTargetPolicy.isBrowserAppName("क्रोम"))
        assertFalse(BrowserTargetPolicy.isBrowserAppName("WhatsApp"))
        assertFalse(BrowserTargetPolicy.isBrowserAppName("YouTube"))
    }

    @Test
    fun packageForBrowser() {
        assertEquals("com.android.chrome", BrowserTargetPolicy.packageForBrowser("Chrome"))
        assertEquals("org.mozilla.firefox", BrowserTargetPolicy.packageForBrowser("Firefox"))
        assertEquals("com.microsoft.emmx", BrowserTargetPolicy.packageForBrowser("Edge"))
        assertEquals("com.brave.browser", BrowserTargetPolicy.packageForBrowser("Brave"))
        assertEquals("com.opera.browser", BrowserTargetPolicy.packageForBrowser("Opera"))
        assertEquals("com.sec.android.app.sbrowser", BrowserTargetPolicy.packageForBrowser("Samsung Internet"))
        assertNull(BrowserTargetPolicy.packageForBrowser("WhatsApp"))
    }
}
