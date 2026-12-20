package com.jarvis.autonomous.ui

import android.net.Uri
import java.net.URLEncoder
import org.json.JSONObject

/**
 * 2.4.0 R7 kaatna: BrowserScreen se URL helpers alag file —
 * ek normalisation rule har jagah (screen, background
 * engine, engine action). Behaviour bilkul wahi, sirf
 * file alag; behaviour test Cycle240Test me hai.
 * javascript:/file:/intent: scheme kabhi load nahi,
 * loopback host-parse se (suffix match kabhi nahi).
 */

/**
 * Normalises raw user / LLM input to a loadable URL.
 * - Blank -> "" (caller must refuse to load).
 * - http:// / https:// kept as-is.
 * - Any other scheme (javascript:, file:, intent:, data:, ...) -> ""
 *   (blocked: only web pages may load, never local files or intents).
 * - localhost / 127.0.0.1 -> http:// (loopback never leaves the device,
 *   and the Projects localhost preview is http).
 * - Anything else (bare domain, e.g. "example.com") -> https:// prefix.
 *
 * B-L11: the loopback test parses the HOST, it never uses a prefix
 * match — the old startsWith("127.0.0.1") treated the public domain
 * "127.0.0.1.evil.com" as loopback.
 */
fun normalizeBrowserUrl(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val lower = trimmed.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://")) return trimmed
    if (lower.contains("://")) return ""
    val host = hostOfUrl(trimmed)
    if (host != null && isLoopbackHost(host)) return "http://$trimmed"
    return "https://$trimmed"
}

/** 1.4.7 (C): Google is the browser's search engine. */
const val GOOGLE_SEARCH_URL: String = "https://www.google.com/search?q="

/**
 * 1.4.7 (C): maps Browser-tab input to a loadable target. A real
 * URL/domain loads as-is (existing normalize rules); ANYTHING
 * else — words with spaces, a single word, a phrase — is a Google
 * search, because the old code prefixed "https://" onto search
 * text ("https://weather today") and the WebView errored, so
 * "kuch search nahi hota" was literally true for every query.
 */
fun browserTargetForInput(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    val lower = trimmed.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://")) return trimmed
    if (lower.contains("://")) return ""
    if (trimmed.any { it.isWhitespace() }) {
        return GOOGLE_SEARCH_URL + URLEncoder.encode(trimmed, "UTF-8")
    }
    val host = hostOfUrl(trimmed)
    if (host != null && (isLoopbackHost(host) || host.contains("."))) {
        return normalizeBrowserUrl(trimmed)
    }
    return GOOGLE_SEARCH_URL + URLEncoder.encode(trimmed, "UTF-8")
}

/**
 * 1.28.4 (G2) — what a long-press hit on a link / image. One of
 * the two URLs is always non-blank; an image link carries the
 * IMAGE url only — HitTestResult does not expose the anchor href,
 * so "open image link in new tab" is honestly unavailable (the
 * menu offers the image actions instead).
 */
data class BrowserLongPressTarget(val linkUrl: String?, val imageUrl: String?) {
    val isLink: Boolean get() = !linkUrl.isNullOrBlank()
    val isImage: Boolean get() = !imageUrl.isNullOrBlank()
}

/** Host of a URL with or without a scheme ("example.com:8080/x" ->
 *  "example.com"). Null when no host can be parsed. */
fun hostOfUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.contains("://")) {
        return runCatching { Uri.parse(trimmed).host?.lowercase() }.getOrNull()
    }
    // Schemeless: authority is everything before the first /, ? or #,
    // minus any userinfo and port.
    val authority = trimmed.substringBefore("/").substringBefore("?").substringBefore("#")
    val hostPort = authority.substringAfter("@")
    val host = if (hostPort.startsWith("[")) {
        hostPort.substringBefore("]") + "]"
    } else {
        hostPort.substringBefore(":")
    }
    return host.lowercase().ifBlank { null }
}

/** Strict loopback test: exactly "localhost", 127.0.0.1 (or any
 *  127.x.x.x loopback address), or IPv6 ::1 — never a suffix match, so
 *  "127.0.0.1.evil.com" and "localhost.evil.com" are NOT loopback. */
fun isLoopbackHost(host: String): Boolean {
    val lower = host.lowercase()
    if (lower == "localhost" || lower == "::1" || lower == "[::1]") return true
    if (lower == "127.0.0.1") return true
    val octets = lower.split(".")
    return octets.size == 4 && octets[0] == "127" &&
        octets.all { it.toIntOrNull() in 0..255 }
}

/** True when the URL's host is loopback (the Projects preview host). */
fun isLoopbackUrl(url: String): Boolean {
    val host = hostOfUrl(url) ?: return false
    return isLoopbackHost(host)
}

/** True for any http:// URL (the non-HTTPS banner / warning condition). */
fun isNonHttpsUrl(url: String): Boolean = url.startsWith("http://")

/**
 * B-L3: the non-HTTPS warning applies to real http pages, NOT to the
 * loopback preview — the old banner warned on every http:// load,
 * including the app's own localhost preview. Manifest
 * usesCleartextTraffic=false still blocks real-http loads at the
 * network layer; see [cleartextBlockedMessage].
 */
fun shouldWarnNonHttps(url: String): Boolean =
    isNonHttpsUrl(url) && !isLoopbackUrl(url)

/**
 * B-L3: the message for a real-http load blocked by the manifest's
 * usesCleartextTraffic=false. It names the cause explicitly instead of
 * contradicting the manifest with a generic "load error".
 */
fun cleartextBlockedMessage(url: String): String =
    "Ye http page nahi khul sakta — app me cleartext (non-https) traffic " +
        "band hai. Is page ka https wala link use karo: $url"

/**
 * B-M3: the preview "?v=" cache-bust nonce is not part of a page's
 * identity. Two URLs that differ only by that parameter are the same
 * page, so a nonce bump must never force a reload of the Browser tab
 * (or fool the already-loaded shortcut into re-fetching).
 */
fun stripPreviewNonce(url: String): String {
    val hashIndex = url.indexOf('#')
    val fragment = if (hashIndex >= 0) url.substring(hashIndex) else ""
    val beforeFragment = if (hashIndex >= 0) url.substring(0, hashIndex) else url
    val queryIndex = beforeFragment.indexOf('?')
    if (queryIndex < 0) return url
    val base = beforeFragment.substring(0, queryIndex)
    val kept = beforeFragment.substring(queryIndex + 1).split("&")
        .filter { param ->
            val name = param.substringBefore("=").lowercase()
            name != "v" && param.isNotEmpty()
        }
    return if (kept.isEmpty()) base + fragment else "$base?${kept.joinToString("&")}$fragment"
}

/** Equality ignoring only the preview ?v= nonce (see above). */
fun urlsEqualIgnoringPreviewNonce(a: String?, b: String?): Boolean {
    if (a == null || b == null) return false
    return stripPreviewNonce(a) == stripPreviewNonce(b)
}

/**
 * Decodes one evaluateJavascript result. JS string results arrive as a
 * JSON-quoted string literal, so parsing {"v":<raw>} unescapes it.
 * Falls back to the raw text (trimmed of quotes) on parse failure.
 */
fun decodeJsString(raw: String?): String {
    if (raw.isNullOrBlank()) return ""
    if (raw == "null") return ""
    return runCatching { JSONObject("{\"v\":$raw}").optString("v") }
        .getOrDefault(raw.trim('"'))
}

