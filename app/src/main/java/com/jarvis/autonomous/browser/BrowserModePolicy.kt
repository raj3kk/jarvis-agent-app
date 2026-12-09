package com.jarvis.autonomous.browser

/**
 * 1.39.0 — pure policy for the browser Desktop/Mobile mode toggle.
 *
 * The toggle lives in the Browser tab's button row (BrowserScreen):
 * DESKTOP is the default (the 1.15.0 R0 behaviour — desktop Chrome UA
 * + desktop Client Hints so sites serve the desktop bundle), MOBILE
 * is the stock WebView UA as-is (the same UA the 1.36.17 WhopClip
 * sign-in mode starts from, before stripping "; wv"). The choice is
 * persisted in JarvisPreferences.browserDesktopMode (default true),
 * and JarvisBrowserSetup.ensureSignInMode restores the USER'S mode
 * (not always desktop) for non-sign-in URLs — otherwise the toggle
 * would be silently undone on the next navigation.
 *
 * Pure JVM-testable: no Android imports. The WebView application
 * (UA string + Client Hints) lives in JarvisBrowserSetup.
 */
enum class BrowserMode {
    DESKTOP,
    MOBILE
}

object BrowserModePolicy {

    /**
     * The User-Agent string for [mode]: the desktop Chrome UA for
     * DESKTOP, the stock mobile WebView UA for MOBILE.
     */
    fun userAgentFor(mode: BrowserMode, desktopUa: String, stockMobileUa: String): String =
        when (mode) {
            BrowserMode.DESKTOP -> desktopUa
            BrowserMode.MOBILE -> stockMobileUa
        }

    /** True when [ua] is exactly the desktop Chrome UA. */
    fun isDesktopUa(ua: String?, desktopUa: String): Boolean = ua == desktopUa

    /** The mode a navigation should restore from the persisted pref. */
    fun restoreMode(savedDesktop: Boolean): BrowserMode =
        if (savedDesktop) BrowserMode.DESKTOP else BrowserMode.MOBILE

    /** The toggle button's label for the CURRENT mode. */
    fun toggleLabel(desktop: Boolean): String =
        if (desktop) "Desktop: ON" else "Desktop: OFF"
}
