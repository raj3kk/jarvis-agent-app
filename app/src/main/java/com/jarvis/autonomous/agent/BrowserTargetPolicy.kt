package com.jarvis.autonomous.agent

/**
 * 1.32.0 (BRW-3): which browser a turn means.
 *
 * USER RULE (2026-12-06): Jarvis's OWN browser is the default,
 * driven WITHOUT Accessibility. ONLY an explicit user request —
 * "mera browser", "Chrome", a named browser — uses the user's
 * external browser, and then only with Accessibility (asked once
 * when not granted). Everything else is the own browser.
 *
 * Pure Kotlin — ZERO Android imports — unit-tested in
 * BrowserTargetPolicyTest.
 */
object BrowserTargetPolicy {

    /** Browser app names the user can name (Latin + Devanagari). */
    private val BROWSER_NAMES = listOf(
        "chrome", "firefox", "edge", "brave", "opera", "samsung internet",
        "क्रोम", "फ़ायरफ़ॉक्स", "फायरफॉक्स", "एज", "ब्रेव", "ओपेरा"
    )

    /** Phrases that mean "my / the phone's / another browser". */
    private val EXTERNAL_PHRASES = listOf(
        "mera browser", "mere browser", "mobile ka browser", "phone ka browser",
        "apna browser", "dusra browser", "doosra browser", "bahari browser",
        "bahar wala browser", "external browser", "samsung internet",
        "मेरा ब्राउज़र", "मेरा ब्राउजर", "मोबाइल का ब्राउज़र", "मोबाइल का ब्राउजर",
        "फोन का ब्राउज़र", "फोन का ब्राउजर", "अपना ब्राउज़र", "अपना ब्राउजर",
        "दूसरा ब्राउज़र", "दूसरा ब्राउजर", "बाहरी ब्राउज़र", "बाहरी ब्राउजर"
    )

    /**
     * True when [turn] explicitly asks for the user's external
     * browser: a named browser ("Chrome", "Firefox", "क्रोम", ...)
     * as a whole word, or an external-browser phrase ("mera
     * browser", "mobile ka browser", ...). Anything else — a plain
     * "browser kholo", "is link par click karo", "google karo" —
     * is the OWN browser (false).
     */
    fun isExplicitExternalBrowser(turn: String): Boolean {
        val t = " " + turn.lowercase().replace(Regex("\\s+"), " ").trim() + " "
        for (phrase in EXTERNAL_PHRASES) {
            if (t.contains(" $phrase ")) return true
        }
        for (name in BROWSER_NAMES) {
            if (t.contains(" $name ")) return true
        }
        return false
    }

    /**
     * True when [appName] names a browser app (for the OPEN_APP
     * branch: a browser name with Accessibility off gets the
     * once-ask, never a silent Accessibility drive).
     */
    fun isBrowserAppName(appName: String): Boolean {
        val t = appName.lowercase().trim()
        return BROWSER_NAMES.any { it == t }
    }

    /**
     * Package for a named browser, for a plain ACTION_VIEW /
     * launch-intent open when Accessibility is off and the user
     * has already been asked once. Null when the name is not a
     * known browser.
     */
    fun packageForBrowser(appName: String): String? = when (appName.lowercase().trim()) {
        "chrome", "क्रोम" -> "com.android.chrome"
        "firefox", "फ़ायरफ़ॉक्स", "फायरफॉक्स" -> "org.mozilla.firefox"
        "edge", "एज" -> "com.microsoft.emmx"
        "brave", "ब्रेव" -> "com.brave.browser"
        "opera", "ओपेरा" -> "com.opera.browser"
        "samsung internet" -> "com.sec.android.app.sbrowser"
        else -> null
    }
}
