package com.jarvis.autonomous.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.49.0-PRO (vc 114) — OfflineSttPolicy pure unit tests (JVM,
 * no Android, no network). Offline STT: model file list (sizes +
 * SHA-256, verified live from Hugging Face 2026-12-09) + the
 * download-state machine.
 */
class OfflineSttPolicyTest {

    @Test
    fun modelFileListIsFiveFilesWithValidHashes() {
        assertEquals(5, OfflineSttPolicy.MODEL_FILES.size)
        for (file in OfflineSttPolicy.MODEL_FILES) {
            assertTrue(file.name.isNotBlank())
            assertTrue("${file.name} size", file.sizeBytes > 0)
            assertTrue("${file.name} sha", OfflineSttPolicy.isValidSha256(file.sha256))
            assertTrue(file.url().startsWith("https://huggingface.co/csukuangfj/sherpa-onnx-moonshine-tiny-en-int8/resolve/main/"))
        }
    }

    @Test
    fun totalBytesMatchSumOfFiles() {
        assertEquals(
            6_800_738L + 18_249_187L + 53_216_096L + 45_264_830L + 436_688L,
            OfflineSttPolicy.TOTAL_BYTES
        )
        assertEquals(123_967_539L, OfflineSttPolicy.TOTAL_BYTES)
    }

    @Test
    fun tokensShaMatchesDownloadedFile() {
        // Hashed from the file downloaded from the repo on 2026-12-09.
        val tokens = OfflineSttPolicy.MODEL_FILES.first { it.name == "tokens.txt" }
        assertEquals(436_688L, tokens.sizeBytes)
        assertEquals(
            "1165c2aeb9f72f457a83be2d459a09054f27490acd9b41bd43794dfd25e296ea",
            tokens.sha256
        )
    }

    @Test
    fun stateForEmptyIsNotStarted() {
        assertEquals(
            OfflineSttPolicy.DownloadState.NOT_STARTED,
            OfflineSttPolicy.stateFor(emptyMap(), failed = false)
        )
    }

    @Test
    fun stateForPartialIsDownloading() {
        val sizes = OfflineSttPolicy.MODEL_FILES.associate { it.name to it.sizeBytes }
            .toMutableMap()
        sizes["encode.int8.onnx"] = 1_000L
        assertEquals(
            OfflineSttPolicy.DownloadState.DOWNLOADING,
            OfflineSttPolicy.stateFor(sizes, failed = false)
        )
    }

    @Test
    fun stateForCompleteIsReady() {
        val sizes = OfflineSttPolicy.MODEL_FILES.associate { it.name to it.sizeBytes }
        assertEquals(
            OfflineSttPolicy.DownloadState.READY,
            OfflineSttPolicy.stateFor(sizes, failed = false)
        )
        assertTrue(OfflineSttPolicy.isComplete(sizes))
    }

    @Test
    fun stateForOversizeIsFailed() {
        val sizes = OfflineSttPolicy.MODEL_FILES.associate { it.name to it.sizeBytes }
            .toMutableMap()
        sizes["tokens.txt"] = 999_999L
        assertEquals(
            OfflineSttPolicy.DownloadState.FAILED,
            OfflineSttPolicy.stateFor(sizes, failed = false)
        )
    }

    @Test
    fun stateForFailedFlagIsFailed() {
        val sizes = OfflineSttPolicy.MODEL_FILES.associate { it.name to it.sizeBytes }
        assertEquals(
            OfflineSttPolicy.DownloadState.FAILED,
            OfflineSttPolicy.stateFor(sizes, failed = true)
        )
    }

    @Test
    fun isValidSha256RejectsBadHex() {
        assertTrue(!OfflineSttPolicy.isValidSha256(""))
        assertTrue(!OfflineSttPolicy.isValidSha256("ABCDEF"))
        assertTrue(!OfflineSttPolicy.isValidSha256("g".repeat(64)))
        assertTrue(!OfflineSttPolicy.isValidSha256("a".repeat(63)))
        assertTrue(OfflineSttPolicy.isValidSha256("a".repeat(64)))
    }

    @Test
    fun rmsDbFormulaSanity() {
        // Full-scale sine-ish PCM: RMS ~ -9 dB (speech); silence: -120 dB.
        val loud = ShortArray(1600) { (20000 * Math.sin(it * 0.1)).toInt().toShort() }
        val loudDb = OfflineMicListener.rmsDb(loud, loud.size)
        assertTrue("loud $loudDb should be speech", loudDb > OfflineSttPolicy.SPEECH_RMS_DB)
        val quiet = ShortArray(1600) { 10 }
        val quietDb = OfflineMicListener.rmsDb(quiet, quiet.size)
        assertTrue("quiet $quietDb should be silence", quietDb < OfflineSttPolicy.SPEECH_RMS_DB)
        assertEquals(-120f, OfflineMicListener.rmsDb(ShortArray(0), 0))
    }
}
