package com.jarvis.autonomous.agent

/**
 * 1.28.0 (F15/F2): split a streamed-text buffer into complete
 * sentences + the incomplete tail. A sentence ends at `.` /
 * `!` / `?` / `।` followed by whitespace or end-of-buffer — a
 * terminator mid-token ("3.5") is not a boundary. Pure function,
 * unit-tested in LlmStreamTest.
 *
 * Its own file (not a member of LlmClient) so the pure helper
 * compiles and tests on a plain JVM — the client needs Android
 * prefs and its full data-layer closure. The client calls it
 * from the same package, no import needed.
 */
internal fun splitStreamSentences(buffer: String): Pair<List<String>, String> {
    val done = mutableListOf<String>()
    var start = 0
    var i = 0
    while (i < buffer.length) {
        val c = buffer[i]
        if (c == '.' || c == '!' || c == '?' || c == '।') {
            val next = buffer.getOrNull(i + 1)
            if (next == null || next.isWhitespace()) {
                done.add(buffer.substring(start, i + 1).trim())
                var j = i + 1
                while (j < buffer.length && buffer[j].isWhitespace()) j++
                start = j
                i = j
                continue
            }
        }
        i++
    }
    return done to buffer.substring(start)
}
