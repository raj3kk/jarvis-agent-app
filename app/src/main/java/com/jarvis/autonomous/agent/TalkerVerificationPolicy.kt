package com.jarvis.autonomous.agent

/**
 * Talker verification verdicts + user-facing wording (v2 Gap 2).
 *
 * DESIGN.md: expansion/talker-executor-v2/DESIGN.md §4.4–§4.7.
 * Release 1.9.0-PRO (vc 45). Pure Kotlin — ZERO Android imports.
 *
 * The one rule this file exists to enforce: only a VERIFIED DONE may
 * claim completion ("Ho gaya bhai!"). Two lines deliberately contain
 * the words "ho gaya" without claiming it: the UNVERIFIED line hedges
 * them ("Ho gaya lagta hai, par main verify nahi kar paya") and the
 * timeout line says the TIME ran out ("Time khatm ho gaya"). Every
 * other wording in this file is checked by test to NOT contain the
 * words at all. A DONE whose refs could not be checked is
 * UNVERIFIED (honest, not a failure); only a positive failure —
 * preview GET 404, commit SHA not found, file missing, draft still
 * in the input field — is a MISMATCH, and only a MISMATCH triggers
 * a FIX_REQUEST.
 */
object TalkerVerificationPolicy {

    /** Outcome of re-reading one evidence ref. */
    enum class RefOutcome { PASSED, FAILED, UNCHECKABLE }

    /** One ref's re-read result. */
    data class RefCheckResult(
        val refId: String,
        val outcome: RefOutcome,
        val detail: String = ""
    )

    enum class VerificationVerdict { VERIFIED, UNVERIFIED, MISMATCH }

    /**
     * Verdict table (DESIGN §4.4):
     * - any ref FAILED → MISMATCH (the claim is wrong about
     *   something concrete);
     * - no FAILED, ≥ 1 UNCHECKABLE → UNVERIFIED;
     * - zero refs (no-artifact DONE) → UNVERIFIED;
     * - every ref PASSED → VERIFIED.
     */
    fun decide(refResults: List<RefCheckResult>): VerificationVerdict {
        if (refResults.any { it.outcome == RefOutcome.FAILED }) return VerificationVerdict.MISMATCH
        if (refResults.isEmpty()) return VerificationVerdict.UNVERIFIED
        if (refResults.any { it.outcome == RefOutcome.UNCHECKABLE }) return VerificationVerdict.UNVERIFIED
        return VerificationVerdict.VERIFIED
    }

    /** The kinds of the refs that positively failed, in ref order. */
    fun failedKinds(refResults: List<RefCheckResult>): List<EvidenceKind> {
        val kinds = ArrayList<EvidenceKind>()
        for (result in refResults) {
            if (result.outcome != RefOutcome.FAILED) continue
            val kindName = result.refId.substringBefore(":").uppercase()
            val kind = EvidenceKind.entries.firstOrNull {
                it.wire.equals(kindName, ignoreCase = true)
            } ?: continue
            if (kind !in kinds) kinds.add(kind)
        }
        return kinds
    }

    /**
     * One short noun phrase per failed ref kind, from a FIXED map —
     * never free text from the Executor (DESIGN §4.7). Multiple
     * missing refs join with " aur ", max 2 named + "aur kuch
     * cheezein" for the rest.
     */
    fun missingPhrase(kind: EvidenceKind): String = when (kind) {
        EvidenceKind.PREVIEW_HTTP -> "preview nahi khul raha"
        EvidenceKind.FILE_LIST -> "kuch files nahi mili"
        EvidenceKind.GITHUB_COMMIT -> "GitHub par commit nahi mila"
        EvidenceKind.SUPABASE_TABLES -> "Supabase tables nahi mile"
        EvidenceKind.VERCEL_DEPLOY -> "Vercel deploy nahi mila"
        EvidenceKind.SCREEN_STATE -> "screen par confirm nahi hua"
        EvidenceKind.MESSAGE_SENT -> "screen par confirm nahi hua"
        // 1.11.0-PRO (self-extension, DESIGN §7): the candidate
        // skill's real-invocation test did not run / pass.
        EvidenceKind.SKILL_TEST -> "skill test nahi chala"
    }

    fun missingPhraseFor(kinds: List<EvidenceKind>): String {
        if (kinds.isEmpty()) return "kuch cheezein"
        val named = kinds.take(2).map { missingPhrase(it) }
        val joined = named.joinToString(" aur ")
        return if (kinds.size > 2) "$joined aur kuch cheezein" else joined
    }

    /**
     * The ONLY line in this file that claims completion ("Ho gaya bhai!", v1 line, unchanged).
     * Chat line: the summary IS carried (chat is where details live).
     * The spoken line is [verifiedSpokenLine] — the summary is never
     * spoken (1.32.0 SPK-2: a summary may carry a preview URL or
     * file list; none of that reaches TTS).
     */
    fun verifiedLine(summary: String, isLate: Boolean): String {
        val prefix = if (isLate) "Der se hi sahi — " else ""
        val clean = summary.trim().take(TalkerExecutorProtocol.MAX_SUMMARY_CHARS)
        return prefix + if (clean.isBlank()) "Ho gaya bhai!" else "Ho gaya bhai! $clean"
    }

    /**
     * 1.32.0 (SPK-2): the SPOKEN line for a verified result —
     * the fixed template only. The summary lives in chat via
     * [verifiedLine]; speech never repeats it. Implemented as a
     * delegation with a blank summary so the "Ho gaya bhai!"
     * literal stays inside [verifiedLine] — the CI guard
     * ("Verify no completion claim outside the VERIFIED line")
     * allows the claim in exactly one function.
     */
    fun verifiedSpokenLine(isLate: Boolean): String = verifiedLine("", isLate)

    /**
     * 1.36.14 (F2'') + NATURAL_SPEECH: the SPOKEN line for a
     * verified result — the RESULT itself, in its own words
     * (implicit confirmation), not a template in front of it.
     * SPK-2's safety concern is kept: the raw summary never
     * reaches TTS — only its [firstSpeakableSentence] (URLs, JSON
     * spans, and file paths stripped, first sentence, 160 chars).
     * When nothing speakable remains, the bare template
     * ([verifiedSpokenLine]) is the fallback. The "Ho gaya bhai!"
     * literal stays inside [verifiedLine] (one function), as the
     * CI guard requires.
     */
    fun verifiedResultSpokenLine(summary: String, isLate: Boolean): String {
        val sentence = firstSpeakableSentence(summary)
        // 1.75.0 (VOICE_FIX S2): filler first sentence = blank.
        if (sentence.isBlank() || TalkerReplyPolicy.isFillerSentence(sentence)) {
            return verifiedSpokenLine(isLate)
        }
        val prefix = if (isLate) "Der se hi sahi — " else ""
        return prefix + sentence
    }

    /** A file-path token (two or more /-segments, or a drive path)
     *  — never spoken; the extractor drops the sentence that
     *  carries one. A bare filename ("report.pdf") is speakable
     *  and is NOT matched here. */
    private val FILE_PATH_TOKEN = Regex(
        """(?:/[\w.\-]+){2,}|[A-Za-z]:\\""", RegexOption.IGNORE_CASE
    )

    /**
     * First speakable sentence of a DONE summary. URLs, JSON-ish
     * bracketed spans, and file paths are stripped (they never
     * reach TTS — SPK-2); then the first sentence is taken,
     * whitespace collapsed, capped at 160 chars. A sentence ends
     * at a . ! ? that is followed by whitespace or end-of-string
     * — a dot inside a word ("report.pdf", "com.jarvis") is not
     * a sentence end. Returns "" when nothing speakable remains —
     * the caller then speaks the bare "Ho gaya bhai!" template,
     * never a line TTS would block into silence. Pure, JVM-testable.
     */
    fun firstSpeakableSentence(summary: String): String {
        var s = summary.trim()
        if (s.isBlank()) return ""
        // Strip URLs (they never reach TTS). The URL match stops
        // at whitespace, a quote, or a closing brace/bracket — a
        // greedy \S+ would eat the JSON span's closing "}" and
        // the sentence's "." with it.
        s = s.replace(Regex("https?://[^\\s\"'}\\]]+"), "")
        s = s.replace(Regex("www\\.[^\\s\"'}\\]]+"), "")
        s = s.replace(Regex("\\{[^}]*\\}"), "")
        s = s.replace(Regex("\\[[^\\]]*\\]"), "")
        var end = -1
        for (i in s.indices) {
            val c = s[i]
            if ((c == '.' || c == '!' || c == '?') &&
                (i + 1 >= s.length || s[i + 1].isWhitespace())
            ) {
                end = i
                break
            }
            if (c == '\n') {
                end = i
                break
            }
        }
        val first = if (end >= 0) s.substring(0, end) else s
        val clean = first.replace(Regex("\\s+"), " ").trim().take(160)
        if (clean.isBlank()) return ""
        // Fail-closed: anything that still looks internal, JSON,
        // URL, or path-like yields "" (bare template instead).
        if (clean.contains('{') || clean.contains('}') ||
            clean.contains('[') || clean.contains(']')
        ) return ""
        val lower = clean.lowercase()
        if (lower.contains("http") || lower.contains("www.") ||
            lower.contains("localhost")
        ) return ""
        if (FILE_PATH_TOKEN.containsMatchIn(clean)) return ""
        return clean
    }

    /**
     * UNVERIFIED DONE (DESIGN §4.7, Q3 wording): honest, not a
     * failure. `artifact` is one short noun phrase naming what the
     * user should check (e.g. "preview", "project ki files").
     */
    fun unverifiedLine(artifact: String): String {
        val what = artifact.trim().take(80).ifBlank { "kaam" }
        return "Ho gaya lagta hai, par main verify nahi kar paya — $what check kar lo."
    }

    /** Chat-only detail for an UNVERIFIED verdict: which checks could not run. */
    fun unverifiedDetail(uncheckable: List<RefCheckResult>): String {
        if (uncheckable.isEmpty()) return "Verify nahi hua: koi checkable evidence nahi mila."
        val parts = uncheckable.map { result ->
            val why = result.detail.trim().take(80).ifBlank { "check nahi chal paya" }
            "${result.refId} ($why)"
        }
        return "Verify nahi hua: ${parts.joinToString("; ")}."
    }

    /** MISMATCH, fix attempt starting. NATURAL_SPEECH: CHAT-ONLY
     *  (process) — the engine posts it, never speaks it; the fix
     *  result / exhaustion line is what gets spoken. */
    fun fixStartLine(missingKinds: List<EvidenceKind>): String =
        "Ek cheez abhi poori nahi hui — ${missingPhraseFor(missingKinds)} dobara theek kar raha hoon."

    /** MISMATCH, attempt 1 failed, attempt 2 starting. CHAT-ONLY. */
    fun fixRetryLine(missingKinds: List<EvidenceKind>): String =
        "Abhi bhi ${missingPhraseFor(missingKinds)} nahi hua — ek aur baar try kar raha hoon."

    /** MISMATCH, attempts exhausted (DESIGN §4.7). Never "ho gaya". */
    fun fixExhaustedLine(missingKinds: List<EvidenceKind>): String =
        "Kaam poora nahi ho paya — ${missingPhraseFor(missingKinds)} abhi bhi nahi hua. Dobara bolo to phir se karunga."

    /** Fix window exceeded (timeout) — attempts count against the 15-min budget. */
    fun fixTimeoutLine(missingKinds: List<EvidenceKind>): String =
        "Time khatm ho gaya — ${missingPhraseFor(missingKinds)} theek nahi ho paya. Dobara bolo to phir se karunga."

    /** Chat-only detail for a MISMATCH: ref ids + reasons. */
    fun mismatchDetail(failed: List<RefCheckResult>): String {
        if (failed.isEmpty()) return "Missing: kuch verify nahi hua."
        val parts = failed.map { result ->
            val why = result.detail.trim().take(100).ifBlank { "check fail hua" }
            "${result.refId} ($why)"
        }
        return "Missing: ${parts.joinToString("; ")}."
    }

    /** Short artifact phrase for the UNVERIFIED line, from the refs
     *  that could not be checked (first one wins). */
    fun artifactPhraseFor(refResults: List<RefCheckResult>): String {
        val first = refResults.firstOrNull { it.outcome == RefOutcome.UNCHECKABLE }
            ?: refResults.firstOrNull()
            ?: return "kaam"
        val kindName = first.refId.substringBefore(":").uppercase()
        val kind = EvidenceKind.entries.firstOrNull { it.wire.equals(kindName, ignoreCase = true) }
        return when (kind) {
            EvidenceKind.PREVIEW_HTTP -> "preview"
            EvidenceKind.FILE_LIST -> "project ki files"
            EvidenceKind.GITHUB_COMMIT -> "GitHub commit"
            EvidenceKind.SUPABASE_TABLES -> "Supabase tables"
            EvidenceKind.VERCEL_DEPLOY -> "Vercel deploy"
            EvidenceKind.SKILL_TEST -> "skill test"
            EvidenceKind.SCREEN_STATE, EvidenceKind.MESSAGE_SENT -> "screen"
            null -> "kaam"
        }
    }
}
