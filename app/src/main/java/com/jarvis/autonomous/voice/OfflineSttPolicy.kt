package com.jarvis.autonomous.voice

/**
 * 1.49.0 (P3, offline STT) — sherpa-onnx + Moonshine Tiny
 * (Apache-2.0, plan §3.1: offline FALLBACK, not primary — cloud
 * STT stays primary). Pure Kotlin — zero Android imports — so it
 * unit-tests on a plain JVM.
 *
 * MODEL (verified live 2026-12-09 from the Hugging Face repo
 * `csukuangfj/sherpa-onnx-moonshine-tiny-en-int8` — the exact
 * repo sherpa-onnx's own v1.13.5 example uses as type 21):
 * Moonshine Tiny v1 int8 — preprocessor + encoder + uncached
 * decoder + cached decoder + tokens. Total 123,967,539 bytes
 * (~118.2 MiB). Sizes + SHA-256 below are the HF LFS oids
 * (LFS oid IS the file SHA-256) except tokens.txt, hashed from
 * the downloaded file.
 *
 * NEVER bundled in the APK — Wi-Fi-only, resumable (HTTP Range
 * into `.part`), SHA-256-verified, atomic rename (same rule as
 * the 1.40.0 embedder). Download starts only when the user
 * needs offline listening (or enables offline-first in prefs);
 * cloud STT is used whenever it works.
 *
 * HONEST LIMITS (v1): English only (the tiny-en model — Hinglish
 * code-switch transcribes as English approximation); the always-on
 * mic loop is NOT replaced (the offline path serves the one-shot
 * reply path only — VoiceManager.listenForSingleReply — the loop
 * replacement with AudioRecord + VAD segmentation is v2).
 */
object OfflineSttPolicy {

    /** Hugging Face repo hosting the model files. */
    const val MODEL_REPO = "csukuangfj/sherpa-onnx-moonshine-tiny-en-int8"

    /** On-device directory name under filesDir/offline-stt/. */
    const val MODEL_DIR = "sherpa-onnx-moonshine-tiny-en-int8"

    /** sherpa-onnx Android AAR (JitPack). 1.81.0: 2.0.4 — the
     *  2.x line removed the GPL-3.0 phonemizer upstream; the
     *  Moonshine OfflineRecognizer config is unchanged. */
    const val SHERPA_VERSION = "2.0.4"

    /** Sample rate the Moonshine model expects (16 kHz mono PCM). */
    const val SAMPLE_RATE = 16000

    /** Max one-shot offline listen (matches the system one-shot 12 s). */
    const val MAX_LISTEN_MS = 12_000L

    /** Silence after speech that ends an offline capture. */
    const val END_SILENCE_MS = 1_500L

    /** Max silence before any speech before the capture gives up. */
    const val MAX_LEADING_SILENCE_MS = 4_000L

    /** Energy-VAD speech threshold (RMS dBFS — above this is speech). */
    const val SPEECH_RMS_DB = -30.0f

    data class ModelFile(
        val name: String,
        val sizeBytes: Long,
        /** Lowercase hex SHA-256 of the file's exact bytes. */
        val sha256: String
    ) {
        fun url(): String =
            "https://huggingface.co/$MODEL_REPO/resolve/main/$name"
    }

    /** All five files, in download order (smallest first so a partial download still verifies early). */
    val MODEL_FILES: List<ModelFile> = listOf(
        ModelFile(
            "tokens.txt", 436_688L,
            "1165c2aeb9f72f457a83be2d459a09054f27490acd9b41bd43794dfd25e296ea"
        ),
        ModelFile(
            "preprocess.onnx", 6_800_738L,
            "f33addce61a143460fe753b5ee5b7db255e5140b5b779c065b94f6c83ff0bf4e"
        ),
        ModelFile(
            "encode.int8.onnx", 18_249_187L,
            "8774dfba578de027ec6595c2c654a0836434489bc963a0db124a7f181f571acb"
        ),
        ModelFile(
            "cached_decode.int8.onnx", 45_264_830L,
            "2aff28bba6a03d8dcf5c9feac45462629bae37317442299f28115ad09da773f6"
        ),
        ModelFile(
            "uncached_decode.int8.onnx", 53_216_096L,
            "216737000dd5881a17aa043f6bbd286add33e4c3b0ae257153e2ec15438bdc41"
        )
    )

    /** Total download size (bytes). */
    val TOTAL_BYTES: Long = MODEL_FILES.sumOf { it.sizeBytes }

    /** Model download state (pure transition helper below). */
    enum class DownloadState { NOT_STARTED, DOWNLOADING, VERIFYING, READY, FAILED }

    /**
     * Pure state transition: READY only when every file is
     * present at its exact size; DOWNLOADING while any file is
     * partial; VERIFYING while a file is complete-but-unverified
     * (the downloader verifies before the atomic rename, so this
     * state is transient); FAILED is sticky until a retry starts.
     * [fileSizes] maps file name → bytes present on disk.
     */
    fun stateFor(fileSizes: Map<String, Long>, failed: Boolean): DownloadState {
        if (failed) return DownloadState.FAILED
        if (fileSizes.isEmpty()) return DownloadState.NOT_STARTED
        var anyPartial = false
        for (file in MODEL_FILES) {
            val have = fileSizes[file.name] ?: return DownloadState.NOT_STARTED
            if (have < file.sizeBytes) anyPartial = true
            if (have > file.sizeBytes) return DownloadState.FAILED
        }
        if (anyPartial) return DownloadState.DOWNLOADING
        return DownloadState.READY
    }

    /** True when every model file is present at its exact size. */
    fun isComplete(fileSizes: Map<String, Long>): Boolean =
        stateFor(fileSizes, failed = false) == DownloadState.READY

    /** True when a hex string is a well-formed lowercase SHA-256. */
    fun isValidSha256(hex: String): Boolean =
        hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' }
}
