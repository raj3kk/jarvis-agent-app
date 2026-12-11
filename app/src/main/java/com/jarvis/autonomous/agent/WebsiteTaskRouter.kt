package com.jarvis.autonomous.agent

/**
 * 1.36.12-PRO (A2) — deterministic website-task router.
 *
 * The 1.36.8 autonomous browser agent (WebView, no Accessibility) CAN do
 * login/setup/form work — but a website turn only reaches it when the LLM
 * CHOOSES BROWSER_AGENT from the loop prompt. In 1.36.10 it did not:
 * "flow99 p setup kro login kr k" classified TALK (the "kro" gap, fixed in
 * TalkerDispatcher) and the streamer refused it, and "chrome kholo waha se
 * setup kro" made the loop open external Chrome instead. This router
 * removes the model's choice: a turn that is a website TASK goes to the
 * browser agent directly, by default, before any LLM call.
 *
 * Pure Kotlin — ZERO Android imports — so this file unit-tests on a plain
 * JVM (WebsiteTaskRouterTest).
 *
 * Rules, in order:
 * 1. A website BUILD ("website banao", "site banao", "app banao") is NOT a
 *    browser task — it is CREATE_PROJECT work for the loop/planner.
 * 2. A website TASK names a login/setup/form action: login, sign in, setup,
 *    form fill, register, signup, account create/open. A bare open/search
 *    ("flow99.in kholo", "flow99 search kro") is NOT a task — the loop's
 *    OPEN_BROWSER / search path owns it.
 * 3. A browser NAME ("chrome", "mera browser") never overrides a task word:
 *    "chrome kholo waha se setup kro" is a setup task, not an external-
 *    browser open. The user said "Chrome" as a means, because Jarvis kept
 *    refusing to do it in its own browser — the goal is the setup.
 * 4. `extractStartUrl` pulls an explicit URL out of the turn when the user
 *    named one; blank means the agent starts from SearchQueryPolicy's
 *    distilled start (named site straight there, else a keyword search —
 *    never the raw utterance verbatim).
 */
object WebsiteTaskRouter {

    /** A website build — CREATE_PROJECT work, never the browser agent. */
    private val BUILD_PHRASES = listOf(
        "website banao", "website banado", "website bana do",
        "site banao", "site banado", "site bana do",
        "app banao", "app banado", "app bana do",
        "webpage banao", "web page banao"
    )

    /** A website TASK action — login / setup / form / register / signup.
     *  "browser se" is a task too: with a work verb ("apne browser se kro")
     *  it means "do [the implied thing] via your browser" — the PDF's
     *  follow-up turn after the login refusal. A bare "browser kholo" has
     *  no "se" and stays a plain open (the loop owns it). */
    private val TASK_WORDS = listOf(
        "login", "log in", "sign in", "signin",
        "setup", "set up",
        "form", "bharo", "bhardo",
        "register", "signup", "sign up",
        "account banao", "account kholo", "account banana",
        "browser se"
    )

    /** True when the turn is a website task for the browser agent. */
    fun isWebsiteTask(text: String): Boolean {
        val lower = text.lowercase().trim()
        if (lower.isEmpty()) return false
        // A build names a site too — exclude it first.
        if (BUILD_PHRASES.any { lower.contains(it) }) return false
        return TASK_WORDS.any { lower.contains(it) }
    }

    /** The explicit URL in the turn, or "" when the user named none.
     *  Matched on the ORIGINAL text (a URL path can be case-sensitive)
     *  with a case-insensitive pattern. */
    fun extractStartUrl(text: String): String {
        // Full URL first (http(s)://... or www....) — a www. host
        // gets the https:// scheme, so the agent can load it.
        val urlMatch = Regex("(https?://\\S+|www\\.\\S+)", RegexOption.IGNORE_CASE).find(text)
        if (urlMatch != null) {
            val found = urlMatch.value.trimEnd('.', ',', ')', ']', '!', '?')
            return if (found.lowercase().startsWith("www.")) "https://$found" else found
        }
        // Bare domain (flow99.in, example.com) — only when it looks
        // like a host, not a sentence fragment.
        val domainMatch = Regex(
            "\\b([a-z0-9-]+\\.)+(com|in|org|net|co\\.in|io|app|dev)\\b",
            RegexOption.IGNORE_CASE
        ).find(text)
        if (domainMatch != null) return "https://" + domainMatch.value
        return ""
    }
}
