package com.jarvis.autonomous.data

import android.content.Context
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import android.graphics.Bitmap

/**
 * 1.46.0 (Memory M3 — OSS OCR): the shipped ML Kit OCR behind the
 * [OcrEngine] interface, so the A/B comparison runs the baseline
 * through the same call as the OSS engines. Same two-client merge
 * as TrainedIngestion.ingestImage (Latin + Devanagari, deduped by
 * line) — the ingest path itself is UNCHANGED; this wrapper only
 * serves the coordinator / A/B. Always ready (bundled models).
 */
class MlKitOcrEngine : OcrEngine {
    override val kind: OcrEngineKind = OcrEngineKind.MLKIT

    override fun isReady(): Boolean = true

    override fun readyNote(): String = "ML Kit taiyaar"

    override fun recognize(pixels: IntArray, width: Int, height: Int): OcrEngineResult {
        val started = System.currentTimeMillis()
        return try {
            val bitmap = Bitmap.createBitmap(
                pixels, width, height, Bitmap.Config.ARGB_8888
            )
            val image = InputImage.fromBitmap(bitmap, 0)
            val (latin, devanagari) = runBlocking {
                val latinText = runCatching {
                    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                        .process(image).await().text
                }.getOrDefault("")
                val devanagariText = runCatching {
                    TextRecognition.getClient(
                        DevanagariTextRecognizerOptions.Builder().build()
                    ).process(image).await().text
                }.getOrDefault("")
                latinText to devanagariText
            }
            runCatching { bitmap.recycle() }
            OcrEngineResult(
                kind,
                TrainedIngestion.mergeOcrTexts(latin, devanagari),
                System.currentTimeMillis() - started
            )
        } catch (e: Exception) {
            OcrEngineResult(
                kind, "", System.currentTimeMillis() - started,
                error = e.javaClass.simpleName
            )
        }
    }
}
