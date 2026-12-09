package com.jarvis.autonomous.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.39.0 — BrowserModePolicy pure JVM tests.
 *
 * Covers the testable decision surface: mode → UA mapping, desktop
 * UA detection, restore-from-pref, and the toggle label. The WebView
 * application (UA string + Client Hints + reload) is proven by PR CI
 * + phone checks — the harness has no working WebView (android.jar
 * stubs throw).
 */
class BrowserModePolicyTest {

    private val desktopUa =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    private val stockMobileUa =
        "Mozilla/5.0 (Linux; Android 15; Vivo V2240 Build/AP3A.240905.015.A2; wv) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/131.0.0.0 Mobile Safari/537.36"

    // -- userAgentFor --------------------------------------------------

    @Test
    fun desktopModeUsesDesktopUa() {
        assertEquals(
            desktopUa,
            BrowserModePolicy.userAgentFor(BrowserMode.DESKTOP, desktopUa, stockMobileUa)
        )
    }

    @Test
    fun mobileModeUsesStockMobileUa() {
        assertEquals(
            stockMobileUa,
            BrowserModePolicy.userAgentFor(BrowserMode.MOBILE, desktopUa, stockMobileUa)
        )
    }

    // -- isDesktopUa ---------------------------------------------------

    @Test
    fun desktopUaDetected() {
        assertTrue(BrowserModePolicy.isDesktopUa(desktopUa, desktopUa))
    }

    @Test
    fun mobileUaIsNotDesktop() {
        assertFalse(BrowserModePolicy.isDesktopUa(stockMobileUa, desktopUa))
    }

    @Test
    fun nullUaIsNotDesktop() {
        assertFalse(BrowserModePolicy.isDesktopUa(null, desktopUa))
    }

    // -- restoreMode ---------------------------------------------------

    @Test
    fun savedDesktopTrueRestoresDesktop() {
        assertEquals(BrowserMode.DESKTOP, BrowserModePolicy.restoreMode(true))
    }

    @Test
    fun savedDesktopFalseRestoresMobile() {
        assertEquals(BrowserMode.MOBILE, BrowserModePolicy.restoreMode(false))
    }

    // -- toggleLabel ---------------------------------------------------

    @Test
    fun toggleLabelShowsCurrentMode() {
        assertEquals("Desktop: ON", BrowserModePolicy.toggleLabel(true))
        assertEquals("Desktop: OFF", BrowserModePolicy.toggleLabel(false))
    }
}
