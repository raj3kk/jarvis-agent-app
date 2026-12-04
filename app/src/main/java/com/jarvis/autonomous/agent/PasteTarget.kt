package com.jarvis.autonomous.agent

/**
 * 1.28.4 (G1) — PASTE_CLIPBOARD target resolution. Pure logic, no
 * I/O of any kind: the clipboard read itself lives in
 * JarvisAccessibilityService.pasteFromClipboard() (service first)
 * with a same-process fallback in the engine (readClipboardText);
 * this file only decides WHAT the pasted text means.
 *
 * - "BROWSER": the clipboard holds a link — open it in the in-app
 *   browser (the user named the source in this very command, so no
 *   approval card; the http(s)-only scheme gate still applies).
 * - "TYPE": the clipboard holds ordinary text — type it into the
 *   currently focused field (needs Accessibility for the
 *   keystrokes; the engine says so honestly when it is off).
 * - "AUTO" (default): a link opens, anything else is typed. A
 *   search phrase is NOT a link — it goes to TYPE, never to a
 *   guessed Google search.
 *
 * The clipboard text is NEVER logged or spoken back in full: it
 * can be a password or an OTP. Only its length is reported.
 */
fun isUrlLikeText(text: String): Boolean {
    val t = text.trim()
    if (t.isEmpty()) return false
    if (t.any { it.isWhitespace() }) return false
    val lower = t.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://")) return true
    if (lower.contains("://")) return false
    // Bare domain: must look like one (a dot, not leading or
    // trailing). "example.com" opens; "9876543210" is typed.
    return t.contains(".") && !t.startsWith(".") && !t.endsWith(".")
}

/**
 * Resolves the effective paste target. An explicit "BROWSER" or
 * "TYPE" from the model always wins; anything else (blank, "AUTO",
 * or a stray value the parser let through) falls back to AUTO.
 */
fun resolvePasteTarget(clip: String, requested: String): String {
    val r = requested.uppercase()
    if (r == "BROWSER" || r == "TYPE") return r
    return if (isUrlLikeText(clip)) "BROWSER" else "TYPE"
}
