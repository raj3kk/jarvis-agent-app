package com.jarvis.autonomous.skills.podcasts

/**
 * 1.49.0 (P3, N12 podcasts-audiobooks) — pure podcast command
 * parsing. Standalone skill (plan §6 Q3: coordinator's call) —
 * the manifest is its own, but execution rides the music-media
 * path: MediaSession transport for resume/pause/next + the
 * platform media-search intent for "play <show> by name"
 * (the user's own podcast app / YouTube Music handles it — no
 * account, no key, no GPL podcast player embedded).
 *
 * Pure Kotlin — zero Android imports — so it unit-tests on a
 * plain JVM.
 */
object PodcastPolicy {

    /** What the user wants the podcast player to do. */
    enum class PodcastCommand { RESUME, PAUSE, NEXT, PREVIOUS, WHAT_IS_PLAYING, PLAY_SHOW }

    data class ParsedCommand(
        val command: PodcastCommand,
        /** Show / episode query for PLAY_SHOW, "" otherwise. */
        val query: String = ""
    )

    /** "Continue my podcast" / "dobara chalao" — resume, never a fresh search. */
    private val RESUME_WORDS: List<Regex> = listOf(
        Regex("continue|resume|dobara|phir se|wapas", RegexOption.IGNORE_CASE),
        Regex("mera podcast|my podcast", RegexOption.IGNORE_CASE)
    )

    private val PAUSE_WORDS = Regex("pause|roko|ruko|band karo|stop", RegexOption.IGNORE_CASE)
    private val NEXT_WORDS = Regex("next|agli|aage|age wala", RegexOption.IGNORE_CASE)
    private val PREVIOUS_WORDS = Regex("previous|pichli|pichhla|peeche", RegexOption.IGNORE_CASE)
    private val PLAYING_WORDS = Regex("what.?s playing|kya baj raha|kaun sa (podcast|episode)|konsa", RegexOption.IGNORE_CASE)

    /** Wrappers stripped from a "play <show>" request (English + Hinglish). */
    private val PLAY_WRAPPERS: List<Regex> = listOf(
        Regex("^\\s*play\\s+", RegexOption.IGNORE_CASE),
        Regex("^\\s*(bajao|chalao|sunao|suna do|play karo)\\s+", RegexOption.IGNORE_CASE),
        Regex("\\s+(bajao|chalao|sunao|suna do|play karo)\\s*$", RegexOption.IGNORE_CASE),
        Regex("\\s+podcast\\s*$", RegexOption.IGNORE_CASE),
        Regex("^\\s*podcast\\s+", RegexOption.IGNORE_CASE)
    )

    /**
     * The user's words → one command. Blank / resume words → RESUME
     * (the last podcast, or the paused session — never a search).
     * Anything else with words left after stripping the play
     * wrappers → PLAY_SHOW with the show name. Never throws.
     */
    fun parse(raw: String): ParsedCommand {
        val text = raw.trim()
        if (text.isBlank()) return ParsedCommand(PodcastCommand.RESUME)
        if (PLAYING_WORDS.containsMatchIn(text)) return ParsedCommand(PodcastCommand.WHAT_IS_PLAYING)
        if (PAUSE_WORDS.containsMatchIn(text)) return ParsedCommand(PodcastCommand.PAUSE)
        if (PREVIOUS_WORDS.containsMatchIn(text)) return ParsedCommand(PodcastCommand.PREVIOUS)
        if (NEXT_WORDS.containsMatchIn(text)) return ParsedCommand(PodcastCommand.NEXT)
        if (RESUME_WORDS.any { it.containsMatchIn(text) }) return ParsedCommand(PodcastCommand.RESUME)
        var query = text
        for (wrapper in PLAY_WRAPPERS) query = wrapper.replace(query, "")
        query = query.trim().replace(Regex("\\s+"), " ")
        // A bare media noun with no show name ("podcast chalao",
        // "podcast bajao") is a resume, never a search for a show
        // literally called "podcast".
        if (query.isBlank() || query.equals("podcast", ignoreCase = true) ||
            query.equals("episode", ignoreCase = true)
        ) return ParsedCommand(PodcastCommand.RESUME)
        return ParsedCommand(PodcastCommand.PLAY_SHOW, query)
    }

    /** True when [query] is worth remembering as "the last podcast" (a real show name, not a command word). */
    fun isRememberableQuery(query: String): Boolean = query.trim().length >= 2
}
