package com.jarvis.autonomous.data

import android.content.Context
import android.graphics.Bitmap
import com.googlecode.tesseract.android.TessBaseAPI
import java.io.File

/**
 * 1.46.0 (Memory M3 — OSS OCR): Tesseract 5.5.1 via Tesseract4Android
 * 4.9.0 (JitPack). CI-gated (native lib) — the harness stubs this
 * class; the pure policy (URLs, SHAs, thresholds) is OssOcrPolicy.
 *
 * Traineddata lives in filesDir/tessdata/ (eng + hin, tessdata_fast,
 * Wi-Fi-only download by OssOcrModelDownloader, SHA-256-verified).
 * TessBaseAPI.init takes the dir CONTAINING the "tessdata" subdir,
 * so init(filesDir, "eng+hin"). One instance for the app lifetime
 * (init is expensive); TessBaseAPI is not thread-safe, so every
 * call is synchronized. Bitmaps are downscaled to a 2000px long
 * side first — Tesseract is slow on full camera frames.
 */
class TesseractOcrEngine(private val appContext: Context) : OcrEngine {
    override val kind: OcrEngineKind = OcrEngineKind.TESSERACT

    private val tessdataDir: File
        get() = File(appContext.filesDir, "tessdata")

    private val lock = Any()
    private var api: TessBaseAPI? = null
    private var initFailed: String? = null

    override fun isReady(): Boolean =
        File(tessdataDir, OssOcrPolicy.TESSDATA_ENG_FILE).exists() &&
            File(tessdataDir, OssOcrPolicy.TESSDATA_HIN_FILE).exists()

    override fun readyNote(): String {
        val missing = listOf(
            OssOcrPolicy.TESSDATA_ENG_FILE to
                File(tessdataDir, OssOcrPolicy.TESSDATA_ENG_FILE).exists(),
            OssOcrPolicy.TESSDATA_HIN_FILE to
                File(tessdataDir, OssOcrPolicy.TESSDATA_HIN_FILE).exists()
        ).filter { !it.second }.map { it.first }
        return if (missing.isEmpty()) "Tesseract taiyaar"
        else "Tesseract model nahi hai (${missing.joinToString(", ")}) — " +
            "OCR card se download karo (Wi-Fi)."
    }

    override fun recognize(pixels: IntArray, width: Int, height: Int): OcrEngineResult {
        val started = System.currentTimeMillis()
        if (!isReady()) {
            return OcrEngineResult(kind, "", 0, error = readyNote())
        }
        return try {
            val bitmap = downscaleIfNeeded(
                Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
            )
            val text: String
            val confidence: Int
            synchronized(lock) {
                val tess = ensureApi()
                    ?: return OcrEngineResult(
                        kind, "", System.currentTimeMillis() - started,
                        error = initFailed ?: "Tesseract init nahi hua."
                    )
                tess.setImage(bitmap)
                // NOTE: call getUTF8Text() explicitly — the Kotlin
                // property spelling `uTF8Text` does NOT resolve
                // (Kotlin keeps the leading "UT" uppercase for a
                // getUTF8Text getter); CI run 48394789960 caught it.
                text = tess.getUTF8Text().orEmpty()
                confidence = runCatching { tess.meanConfidence() }.getOrDefault(-1)
            }
            runCatching { bitmap.recycle() }
            OcrEngineResult(
                kind, text.trim(), System.currentTimeMillis() - started,
                confidence = confidence
            )
        } catch (e: Exception) {
            OcrEngineResult(
                kind, "", System.currentTimeMillis() - started,
                error = e.javaClass.simpleName
            )
        }
    }

    private fun ensureApi(): TessBaseAPI? {
        api?.let { return it }
        initFailed?.let { return null }
        val tess = TessBaseAPI()
        val ok = runCatching {
            tess.init(appContext.filesDir.absolutePath, OssOcrPolicy.TESSERACT_LANGUAGES)
        }.getOrDefault(false)
        if (!ok) {
            initFailed = "Tesseract init fail — traineddata check karo."
            runCatching { tess.recycle() }
            return null
        }
        api = tess
        return tess
    }

    private fun downscaleIfNeeded(bitmap: Bitmap): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= OssOcrPolicy.TESSERACT_MAX_SIDE) return bitmap
        val scale = OssOcrPolicy.TESSERACT_MAX_SIDE.toFloat() / maxSide
        val scaled = Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt(),
            (bitmap.height * scale).toInt(),
            true
        )
        runCatching { bitmap.recycle() }
        return scaled
    }
}
