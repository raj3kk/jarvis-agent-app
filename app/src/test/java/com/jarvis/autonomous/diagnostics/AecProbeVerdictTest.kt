package com.jarvis.autonomous.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AEC probe — verdict logic. Pure JVM: [AecProbeVerdict] has no
 * Android imports, so these tests run in the local kotlinc+JUnit
 * harness (CI remains the gate for the engine / card).
 *
 * The verdict rules pinned here:
 * - CLIP test PASS needs >= 2 of the clip's distinctive keywords in
 *   the returned transcript (tolerant of a garbled/partial result);
 * - an empty transcript, a recognizer error, or a timeout is FAIL
 *   (the supplied audio was NOT used);
 * - LIVE MIC PASS needs any non-empty final transcript;
 * - SILENCE PASS needs a clean terminal callback (no hang).
 */
class AecProbeVerdictTest {

    @Test
    fun clipPassOnExactPhrase() {
        val (status, _) = AecProbeVerdict.evaluateClip(
            "Hello Jarvis, this is a probe test, one two three four five", null, false
        )
        assertEquals(AecProbeStatus.PASS, status)
    }

    @Test
    fun clipPassOnPartialPhrase() {
        // Endpointing cut the clip short — still proof the fed audio came back.
        val (status, _) = AecProbeVerdict.evaluateClip("one two three", null, false)
        assertEquals(AecProbeStatus.PASS, status)
    }

    @Test
    fun clipPassOnLowercasePunctuationVariant() {
        val (status, _) = AecProbeVerdict.evaluateClip(
            "HELLO JARVIS! probe test... one, two.", null, false
        )
        assertEquals(AecProbeStatus.PASS, status)
    }

    @Test
    fun clipFailOnSingleKeywordOnly() {
        // One word is not enough — it could be a coincidence from room noise.
        val (status, _) = AecProbeVerdict.evaluateClip("jarvis", null, false)
        assertEquals(AecProbeStatus.FAIL, status)
    }

    @Test
    fun clipFailOnUnrelatedTranscript() {
        val (status, _) = AecProbeVerdict.evaluateClip("hello world, how are you", null, false)
        assertEquals(AecProbeStatus.FAIL, status)
    }

    @Test
    fun clipFailOnEmptyTranscript() {
        val (status, _) = AecProbeVerdict.evaluateClip("", null, false)
        assertEquals(AecProbeStatus.FAIL, status)
        val (statusNull, _) = AecProbeVerdict.evaluateClip(null, null, false)
        assertEquals(AecProbeStatus.FAIL, statusNull)
    }

    @Test
    fun clipFailOnError() {
        val (status, detail) = AecProbeVerdict.evaluateClip(null, 7, false)
        assertEquals(AecProbeStatus.FAIL, status)
        assertTrue(detail.contains("ERROR_NO_MATCH"))
    }

    @Test
    fun clipFailOnTimeout() {
        val (status, _) = AecProbeVerdict.evaluateClip(null, null, true)
        assertEquals(AecProbeStatus.FAIL, status)
    }

    @Test
    fun keywordHitsCountsWholeWords() {
        // "probe" inside "probing" must NOT count (whole-word match only).
        assertEquals(0, AecProbeVerdict.keywordHits("probing the jarvisx system"))
        assertEquals(2, AecProbeVerdict.keywordHits("Jarvis probe"))
    }

    @Test
    fun errorNamesKnownCodes() {
        assertEquals("ERROR_NO_MATCH", AecProbeVerdict.errorName(7))
        assertEquals("ERROR_RECOGNIZER_BUSY", AecProbeVerdict.errorName(8))
        assertEquals("ERROR_INSUFFICIENT_PERMISSIONS", AecProbeVerdict.errorName(9))
        assertTrue(AecProbeVerdict.errorName(99).startsWith("ERROR_UNKNOWN"))
    }

    @Test
    fun liveMicPassAndFail() {
        val (pass, _) = AecProbeVerdict.evaluateLiveMic("hello jarvis one two three", null, false)
        assertEquals(AecProbeStatus.PASS, pass)
        val (failEmpty, _) = AecProbeVerdict.evaluateLiveMic("", null, false)
        assertEquals(AecProbeStatus.FAIL, failEmpty)
        val (failError, _) = AecProbeVerdict.evaluateLiveMic(null, 8, false)
        assertEquals(AecProbeStatus.FAIL, failError)
        val (failTimeout, _) = AecProbeVerdict.evaluateLiveMic(null, null, true)
        assertEquals(AecProbeStatus.FAIL, failTimeout)
    }

    @Test
    fun silencePassOnTerminalCallback() {
        val (passResults, _) = AecProbeVerdict.evaluateSilence(true, null, false)
        assertEquals(AecProbeStatus.PASS, passResults)
        val (passError, _) = AecProbeVerdict.evaluateSilence(true, 7, false)
        assertEquals(AecProbeStatus.PASS, passError)
    }

    @Test
    fun silenceFailOnHang() {
        val (fail, _) = AecProbeVerdict.evaluateSilence(false, null, true)
        assertEquals(AecProbeStatus.FAIL, fail)
        val (failNoCallback, _) = AecProbeVerdict.evaluateSilence(false, null, false)
        assertEquals(AecProbeStatus.FAIL, failNoCallback)
    }

    @Test
    fun overallVerdictGoNoGo() {
        val go = listOf(
            AecProbeResult("P0-1a", "CLIP (cloud recognizer)", AecProbeStatus.PASS, "ok")
        )
        assertTrue(AecProbeVerdict.overallVerdict(go).startsWith("GO"))
        val noGo = listOf(
            AecProbeResult("P0-1a", "CLIP (cloud recognizer)", AecProbeStatus.FAIL, "no transcript")
        )
        assertTrue(AecProbeVerdict.overallVerdict(noGo).startsWith("NO-GO"))
        assertTrue(AecProbeVerdict.overallVerdict(emptyList()).startsWith("UNKNOWN"))
    }

    @Test
    fun summarizeContainsAllResults() {
        val results = listOf(
            AecProbeResult("P0-1a", "CLIP", AecProbeStatus.PASS, "ok", "raw-a"),
            AecProbeResult("P0-1b", "LIVE MIC", AecProbeStatus.FAIL, "nope", "")
        )
        val text = AecProbeVerdict.summarize(results)
        assertTrue(text.contains("[PASS] P0-1a"))
        assertTrue(text.contains("[FAIL] P0-1b"))
        assertTrue(text.contains("raw-a"))
    }

    @Test
    fun clipConstantsMatchBundledAsset() {
        // The bundled clip (res/raw/aec_probe_clip.pcm) is 4.2 s of
        // 16 kHz mono PCM16. If the asset is ever re-generated, this
        // constant and the asset must be updated together.
        assertEquals(134400, AecProbeVerdict.CLIP_BYTES)
        assertEquals(16000, AecProbeVerdict.CLIP_SAMPLE_RATE_HZ)
        assertEquals(2, AecProbeVerdict.CLIP_MIN_KEYWORD_HITS)
    }
}
