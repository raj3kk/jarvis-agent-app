package com.jarvis.autonomous.ui

/** 1.4.7 (C): Google is the browser's search engine + home page. */
const val GOOGLE_HOME_URL: String = "https://www.google.com"

/**
 * 1.28.2: is this URL the Google home page? The home load reports
 * "https://www.google.com/" (trailing slash) — the URL bar must stay
 * EMPTY for it (user order 2026-12-04: the field is filled only when
 * the user types or navigates). Any other URL is a real page.
 */
fun isGoogleHomeUrl(url: String): Boolean {
    return url.trim().trimEnd('/').equals(GOOGLE_HOME_URL, ignoreCase = true)
}

/**
 * 1.28.2: should a page arrival fill the URL bar? The initial
 * Google home load must not (the bar stays empty); any arrival
 * after the user has typed or navigated fills it, and any non-home
 * arrival fills it too (a link tap IS a navigation).
 */
fun shouldFillUrlBar(arrivedUrl: String, userNavigated: Boolean): Boolean {
    return userNavigated || !isGoogleHomeUrl(arrivedUrl)
}
