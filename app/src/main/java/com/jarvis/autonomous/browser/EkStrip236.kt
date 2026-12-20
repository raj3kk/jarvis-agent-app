package com.jarvis.autonomous.browser

/** 2.3.6 L3 pure: ek strip, do registry peeche. Lane kabhi
 * close/evict/persist nahi (login mar sakta hai), guest alag. */
object EkStrip236 {
    sealed class Entry {
        data class UserTab(val tabId: String) : Entry()
        data class LaneTab(val provider: String, val mode: String) : Entry()
    }

    data class Rules(
        val closeAllowed: Boolean,
        val evictAllowed: Boolean,
        val persistAllowed: Boolean,
        val profile: String,
    )

    const val LOGIN_PROFILE = "login"
    const val GUEST_PROFILE = "guest"

    fun rulesFor(entry: Entry): Rules = when (entry) {
        is Entry.UserTab -> Rules(true, true, true, LOGIN_PROFILE)
        is Entry.LaneTab -> Rules(
            closeAllowed = false,
            evictAllowed = false,
            persistAllowed = false,
            profile = if (entry.mode == "guest" || entry.provider == "aimode")
                GUEST_PROFILE else LOGIN_PROFILE,
        )
    }

    /** Strip order: user tab pehle, phir login lane, guest aakhir. */
    fun stripOrder(userTabs: List<Entry.UserTab>): List<Entry> =
        userTabs + listOf(
            Entry.LaneTab("gemini", "login"),
            Entry.LaneTab("flow", "login"),
            Entry.LaneTab("chatgpt", "login"),
            Entry.LaneTab("aimode", "guest"),
        )

    fun chipLabel(entry: Entry): String = when (entry) {
        is Entry.UserTab -> "Tumhara tab"
        is Entry.LaneTab -> when (entry.provider) {
            "gemini" -> "Gemini"
            "flow" -> "Flow"
            "chatgpt" -> "ChatGPT"
            "aimode" -> "Guest (bina login)"
            else -> entry.provider
        }
    }

    /** Lane navigate provider host se bahar = roko + sach. */
    fun navigateAllowed(entry: Entry, url: String): Boolean {
        if (entry !is Entry.LaneTab) return true
        val host = runCatching { java.net.URI(url).host.orEmpty() }.getOrDefault("")
        if (host.isBlank()) return false
        val allowed = when (entry.provider) {
            "gemini" -> listOf("gemini.google.com", "accounts.google.com", "google.com")
            "flow" -> listOf("labs.google", "accounts.google.com", "google.com")
            "chatgpt" -> listOf("chatgpt.com", "auth.openai.com", "openai.com")
            "aimode" -> listOf("google.com", "www.google.com")
            else -> emptyList()
        }
        return allowed.any { host == it || host.endsWith(".$it") }
    }

    /** Controls route table: lane par kya chale, kya band-sach. */
    fun controlAllowed(entry: Entry, control: String): Boolean = when (control) {
        "back", "forward", "reload", "url" -> true
        "find", "desktop", "close" -> entry is Entry.UserTab
        else -> entry is Entry.UserTab
    }

    const val PARTIAL =
        "Partial: lane automation-user takraav pura rok-niyam, HUD mini asal lane bitmap, " +
        "Projects preview dedicated tab, lane renderer-crash recovery. " +
        "Terminal alag profile partial nahi — suraksha-faisla hai."
}
