package com.jarvis.autonomous.browser

import com.jarvis.autonomous.browser.GoogleSignInOpener.OpenMode
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 1.33.1 — opener routing decision. Pure JVM tests: only the
 * routing rule is testable here (Custom Tabs when a provider
 * package exists, ACTION_VIEW otherwise). The actual Custom
 * Tabs launch is Android-only and covered by PR CI (compile)
 * + phone checks (the sign-in opens in the system browser).
 */
class GoogleSignInOpenerTest {

    @Test
    fun customTabsPreferredWhenProviderExists() {
        assertEquals(
            OpenMode.CUSTOM_TABS,
            GoogleSignInOpener.resolveMode("com.android.chrome")
        )
    }

    @Test
    fun actionViewFallbackWhenNoProvider() {
        assertEquals(OpenMode.ACTION_VIEW, GoogleSignInOpener.resolveMode(null))
        assertEquals(OpenMode.ACTION_VIEW, GoogleSignInOpener.resolveMode(""))
        assertEquals(OpenMode.ACTION_VIEW, GoogleSignInOpener.resolveMode("   "))
    }
}
