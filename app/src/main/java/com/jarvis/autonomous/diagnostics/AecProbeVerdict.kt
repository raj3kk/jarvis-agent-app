package com.jarvis.autonomous.diagnostics

/**
 * AEC probe — pure verdict logic (no Android imports, JVM-testable).
 *
 * DIAGNOSTICS BUILD ONLY. Answers the one question the 1.36.0 AEC
 * pipeline depends on: does Google's SpeechRecognizer on this phone
 * honor RecognizerIntent.EXTRA_AUDIO_SOURCE (API 33+)?
 *
 * The discriminator is the bundled clip (res/raw/aec_probe_clip.pcm,
 * 16 kHz mono PCM16, 4.2 s, phrase [CLIP_PHRASE]). The clip is fed
 * through a pipe while the room is SILENT. If the recognizer returns
 * the clip's words, it used the supplied audio (PASS). If it opens
 * the mic itself, a silent room yields no transcript (FAIL) — that
 * is exactly how an ignored extra is detected.
 *
 * Research: work/AEC_OPEN_SOURCE_RESEARCH_2026-12-07.md (§6–§7).
 */
object AecProbeVerdict {

    /** The phrase spoken in the bundled clip. */
    const val CLIP_PHRASE = "Hello Jarvis, this is a probe test, one two three four five"

    /** Distinctive words of the clip phrase. */
    val CLIP_KEYWORDS = listOf("jarvis", "probe", "one", "two", "three", "four", "five")

    /** Minimum keyword hits for a PASS — tolerant of a garbled or partial recognition. */
    const val CLIP_MIN_KEYWORD_HITS = 2

    /** The bundled clip: 4.2 s at 16 kHz mono PCM16. */
    const val CLIP_BYTES = 134400
    const val CLIP_SAMPLE_RATE_HZ = 16000

    /** How many of [CLIP_KEYWORDS] appear as whole words in [transcript] (case-insensitive). */
    fun keywordHits(transcript: String): Int {
        val words = transcript.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() }
            .toSet()
        return CLIP_KEYWORDS.count { it in words }
    }

    /** SpeechRecognizer error code → name (android.speech.SpeechRecognizer constants). */
    fun errorName(code: Int): String = when (code) {
        1 -> "ERROR_NETWORK_TIMEOUT"
        2 -> "ERROR_NETWORK"
        3 -> "ERROR_AUDIO"
        4 -> "ERROR_SERVER"
        5 -> "ERROR_CLIENT"
        6 -> "ERROR_SPEECH_TIMEOUT"
        7 -> "ERROR_NO_MATCH"
        8 -> "ERROR_RECOGNIZER_BUSY"
        9 -> "ERROR_INSUFFICIENT_PERMISSIONS"
        10 -> "ERROR_TOO_MANY_REQUESTS"
        11 -> "ERROR_SERVER_DISCONNECTED"
        12 -> "ERROR_LANGUAGE_NOT_SUPPORTED"
        13 -> "ERROR_LANGUAGE_UNAVAILABLE"
        else -> "ERROR_UNKNOWN($code)"
    }

    /**
     * Clip-test verdict. PASS means the recognizer returned words from
     * the audio WE fed it — i.e. it honored EXTRA_AUDIO_SOURCE.
     */
    fun evaluateClip(
        finalTranscript: String?,
        errorCode: Int?,
        timedOut: Boolean
    ): Pair<AecProbeStatus, String> {
        if (timedOut) {
            return AecProbeStatus.FAIL to
                "Timeout — 25s me recognizer se koi final result ya error nahi aaya."
        }
        if (errorCode != null) {
            return AecProbeStatus.FAIL to
                "Recognizer error ${errorName(errorCode)} — supplied audio transcribe nahi hua."
        }
        val text = finalTranscript.orEmpty()
        if (text.isBlank()) {
            return AecProbeStatus.FAIL to
                "Koi transcript nahi aaya — recognizer ne supplied audio ignore kiya."
        }
        val hits = keywordHits(text)
        return if (hits >= CLIP_MIN_KEYWORD_HITS) {
            AecProbeStatus.PASS to
                "Transcript me clip ke $hits shabd mile — recognizer ne supplied audio use kiya."
        } else {
            AecProbeStatus.FAIL to
                "Transcript aaya par clip ke shabd nahi mile ($hits/${CLIP_KEYWORDS.size}) — \"$text\"."
        }
    }

    /** Live-mic verdict: any non-empty final transcript means audio flowed end to end. */
    fun evaluateLiveMic(
        finalTranscript: String?,
        errorCode: Int?,
        timedOut: Boolean
    ): Pair<AecProbeStatus, String> {
        if (timedOut) {
            return AecProbeStatus.FAIL to
                "Timeout — 30s me recognizer se koi final result ya error nahi aaya."
        }
        if (errorCode != null) {
            return AecProbeStatus.FAIL to "Recognizer error ${errorName(errorCode)}."
        }
        val text = finalTranscript.orEmpty()
        return if (text.isNotBlank()) {
            AecProbeStatus.PASS to "Mic audio recognizer tak pahuncha — transcript: \"$text\"."
        } else {
            AecProbeStatus.FAIL to "Koi transcript nahi aaya."
        }
    }

    /**
     * Silence verdict: a clean terminal callback (empty results or a
     * no-match error) means the held-open pipe session ends cleanly.
     */
    fun evaluateSilence(
        hadTerminalCallback: Boolean,
        errorCode: Int?,
        timedOut: Boolean
    ): Pair<AecProbeStatus, String> {
        if (timedOut || !hadTerminalCallback) {
            return AecProbeStatus.FAIL to
                "Session latki rahi — 20s me koi terminal callback nahi aaya."
        }
        return if (errorCode != null) {
            AecProbeStatus.PASS to
                "Session cleanly khatm hui (error ${errorName(errorCode)} — khaamoshi par expected hai)."
        } else {
            AecProbeStatus.PASS to "Session cleanly khatm hui — khaamoshi par koi transcript nahi."
        }
    }

    /** One-line-per-result text summary (for Copy + prefs persistence). */
    fun summarize(results: List<AecProbeResult>): String {
        val sb = StringBuilder()
        sb.appendLine("AEC Probe results:")
        for (r in results) {
            sb.append("[${r.status}] ${r.id} — ${r.title}: ${r.detail}")
            if (r.raw.isNotBlank()) sb.append(" | ${r.raw.take(200)}")
            sb.appendLine()
        }
        return sb.toString().trimEnd()
    }

    /** Overall GO/NO-GO for the 1.36.0 AEC pipeline: the clip test (P0-1a) decides it. */
    fun overallVerdict(results: List<AecProbeResult>): String {
        val clip = results.firstOrNull { it.id == "P0-1a" }
        return when (clip?.status) {
            AecProbeStatus.PASS ->
                "GO — EXTRA_AUDIO_SOURCE kaam karta hai, 1.36.0 pipeline ban sakta hai."
            AecProbeStatus.FAIL ->
                "NO-GO — recognizer ne supplied audio ignore kiya, pipeline is phone par nahi ban sakta."
            else -> "UNKNOWN — clip test ka result nahi mila, dobara chalao."
        }
    }
}

/** Probe result status. */
enum class AecProbeStatus { PASS, FAIL, UNKNOWN }

/** One probe test's result, shown as a row in the card. */
data class AecProbeResult(
    val id: String,
    val title: String,
    val status: AecProbeStatus,
    val detail: String,
    val raw: String = ""
)
