package com.jarvis.autonomous.data

/**
 * 1.46.0 (Memory M3 — OSS OCR + on-device PDF): the engine-neutral
 * OCR types. Every OCR engine — ML Kit (proprietary, shipped),
 * Tesseract (OSS), PaddleOCR PP-OCRv6 tiny (OSS, ONNX Runtime) —
 * speaks this interface, so the coordinator, the A/B comparison and
 * the harness fakes never import an engine SDK directly.
 *
 * Engines take raw ARGB pixels, never a Bitmap: the pure post-
 * processing (PaddleOcrPostProcess) and every harness test run on
 * IntArray, and each engine converts to its own input type at its
 * boundary (Tesseract/ML Kit build a Bitmap; PaddleOCR reads the
 * pixels directly). Blocking calls — callers run them on
 * Dispatchers.IO; a slow engine must never block a turn thread.
 */
enum class OcrEngineKind(val prefKey: String, val displayName: String) {
    MLKIT("mlkit", "ML Kit"),
    TESSERACT("tesseract", "Tesseract"),
    PADDLE("paddle", "PaddleOCR")
}

/** Which OCR path an ingest uses. Parsed from the `oss_ocr_mode` pref. */
enum class OcrMode(val prefKey: String) {
    MLKIT("mlkit"),
    TESSERACT("tesseract"),
    PADDLE("paddle"),
    AUTO("auto")
}

/** One engine's answer for one image. `error` null = the engine ran. */
data class OcrEngineResult(
    val engine: OcrEngineKind,
    val text: String,
    val msTaken: Long,
    /** 0..100 mean confidence when the engine reports one, else -1. */
    val confidence: Int = -1,
    val error: String? = null
) {
    fun isOk(): Boolean = error == null && text.isNotBlank()
}

interface OcrEngine {
    val kind: OcrEngineKind
    /** True when the engine can run right now (models on the phone). */
    fun isReady(): Boolean
    /** One line the UI can show when [isReady] is false. */
    fun readyNote(): String
    /** Blocking OCR over ARGB pixels (row-major, width * height). */
    fun recognize(pixels: IntArray, width: Int, height: Int): OcrEngineResult
}
