package com.jarvis.autonomous.agent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * See & Ask (demand-audit top slice, D7 / §2.1) — the ANDROID half.
 * The pure policy lives in [SeeAskPolicy] (harness-tested); this
 * class only orchestrates: read the photo, downscale it, call
 * [LlmClient.answerWithVision], fall back to ML Kit OCR.
 *
 * Privacy (P8 — also in the sheet and APP_NOTES): the photo is
 * read from the Uri the user picked, downscaled in memory, and
 * sent as base64 ONLY to the user's own BYOK Gemini endpoint
 * (the user's key, `x-goog-api-key` header — see
 * [LlmClient.callGeminiApi]). It is NEVER written to the Jarvis
 * Store, NEVER ingested as memory, NEVER logged. The camera cache
 * file is deleted by the caller after [ask] returns (see
 * [JarvisForegroundService.ACTION_SEE_ASK]); a gallery Uri is
 * read-only and never copied.
 *
 * [ocr] is the injected OCR call (production: [mlKitSeeAskOcr]) —
 * the engine never imports an OCR SDK, so the local harness can
 * compile it with the pure [OcrEngineResult] type alone.
 */
class SeeAskEngine(
    private val context: Context,
    private val llmClient: LlmClient,
    private val ocr: SeeAskOcrFn
) {

    /**
     * Photo + question → [SeeAskResult]. Runs on Dispatchers.IO.
     * Every failure is a [SeeAskResult.Failed] with an honest
     * Hinglish reason — never a throw (except cancellation, which
     * rethrows like every other LLM path).
     */
    suspend fun ask(photoUri: Uri, question: String): SeeAskResult =
        withContext(Dispatchers.IO) {
            val q = question.ifBlank { SeeAskPolicy.DEFAULT_QUESTION }
            runCatching {
                JarvisStateRepository.addDiagnostic(
                    "see-ask", "SEE_ASK_START", "questionChars=${q.length}"
                )
            }
            val bytes = runCatching {
                context.contentResolver.openInputStream(photoUri)?.use { it.readBytes() }
            }.getOrNull()
                ?: return@withContext failed("Photo khul nahi payi — dobara photo lo.")
            val bitmap = runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }.getOrNull()
                ?: return@withContext failed("Photo khul nahi payi — dobara photo lo.")
            // One decode, one downscale: the SAME downscaled
            // bitmap feeds vision (base64 JPEG) and the OCR
            // fallback (pixels) — never the full camera frame.
            val (targetW, targetH) = visionTargetSize(bitmap.width, bitmap.height)
            val scaled = if (targetW == bitmap.width && targetH == bitmap.height) {
                bitmap
            } else {
                Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            }
            if (bitmap !== scaled) runCatching { bitmap.recycle() }
            try {
                val imageBase64 = runCatching {
                    val out = ByteArrayOutputStream()
                    scaled.compress(
                        Bitmap.CompressFormat.JPEG,
                        SeeAskPolicy.JPEG_QUALITY,
                        out
                    )
                    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                }.getOrNull()
                if (imageBase64.isNullOrBlank()) {
                    return@withContext failed(
                        "Photo taiyaar nahi hui — dobara photo lo."
                    )
                }
                // The image is never logged (not even its size in
                // diagnostics — only the outcome is recorded).
                when (val vision = llmClient.answerWithVision(imageBase64, q)) {
                    is VisionAnswer.Answered -> {
                        runCatching {
                            JarvisStateRepository.addDiagnostic(
                                "see-ask", "SEE_ASK_VISION_OK", "answered"
                            )
                        }
                        SeeAskResult.Vision(vision.answer)
                    }
                    is VisionAnswer.Failed -> ocrFallback(scaled, q, vision.reason)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                // answerWithVision returns Failed instead of
                // throwing; this catch is belt-and-braces for a
                // Bitmap/IO failure mid-turn.
                failed("Photo ka jawab nahi mila: ${(e.message ?: "error").take(120)}")
            } finally {
                runCatching { scaled.recycle() }
            }
        }

    /**
     * Vision failed → ML Kit OCR (Latin + Devanagari, the shipped
     * path behind the injected [ocr] call) → text-only Gemini
     * answer. Blank OCR text = honest failure, never a guessed
     * answer. The [SeeAskResult.OcrFallback] carries the OCR text
     * so the chat line can be labelled (see [seeAskChatLine]).
     */
    private suspend fun ocrFallback(
        scaled: Bitmap,
        question: String,
        visionReason: String
    ): SeeAskResult {
        val pixels = IntArray(scaled.width * scaled.height)
        scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
        val ocrResult = runCatching { ocr(pixels, scaled.width, scaled.height) }
            .getOrNull()
        if (ocrResult == null || !ocrResult.isOk()) {
            return failed(
                "Vision nahi chala, aur photo se text bhi nahi padha — " +
                    "saaf photo dobara lo. (${visionReason.take(100)})"
            )
        }
        runCatching {
            JarvisStateRepository.addDiagnostic(
                "see-ask", "SEE_ASK_OCR_FALLBACK",
                "ocrChars=${ocrResult.text.length} visionReason=${visionReason.take(80)}"
            )
        }
        return when (
            val answer = llmClient.answerWithVision(
                imageBase64 = null,
                question = question,
                ocrText = ocrResult.text
            )
        ) {
            is VisionAnswer.Answered -> SeeAskResult.OcrFallback(answer.answer, ocrResult.text)
            is VisionAnswer.Failed -> failed(
                "Vision nahi chala, aur OCR se jawab bhi nahi mila: " +
                    answer.reason.take(120)
            )
        }
    }

    private fun failed(reason: String): SeeAskResult {
        runCatching {
            JarvisStateRepository.addDiagnostic("see-ask", "SEE_ASK_FAIL", reason.take(120))
        }
        return SeeAskResult.Failed(reason)
    }
}
