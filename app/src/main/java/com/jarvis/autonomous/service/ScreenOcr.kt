package com.jarvis.autonomous.service

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.jarvis.autonomous.data.TrainedIngestion
import kotlinx.coroutines.tasks.await

/**
 * 1.36.18 (Unrestricted U8) — shared on-device OCR, extracted
 * from [LiveScreenWatcher.readScreen] so the SHOW_SCREEN fallback
 * (browser tab, no Accessibility) OCRs with the EXACT same
 * pipeline and the EXACT same sensitive exclusions as the watch
 * path. One source of truth for the keyword lists: the watcher
 * and the fallback can never drift apart (an OTP screen must be
 * excluded on both paths, never read on either).
 *
 * Pipeline (identical to the watcher's): ML Kit OCR Latin +
 * Devanagari on the bitmap → [TrainedIngestion.mergeOcrTexts] →
 * sensitive-keyword check on the merged text (AFTER OCR, BEFORE
 * use). An excluded result carries the kind and NO text/boxes.
 * Pixels never leave the phone on this path — only OCR text.
 */
object ScreenOcr {

    /** Banking-app package hints (node-tree check only). */
    val BANKING_PACKAGE_HINTS = listOf(
        "bank", "paytm", "phonepe", "gpay", "bhim", "upi",
        "wallet", "finance", "payzapp", "amazonpay"
    )

    val OTP_KEYWORDS = listOf(
        "otp", "one-time password", "verification code", "verify code"
    )

    val PASSWORD_KEYWORDS = listOf(
        "password", "passcode", "pin", "cvv", "card number", "card no"
    )

    val PAYMENT_KEYWORDS = listOf(
        "confirm payment", "proceed to pay", "pay ₹", "send money",
        "upi pin", "enter pin", "payment"
    )

    data class OcrResult(
        val text: String,
        val boxes: List<OcrBox>,
        /** "otp" | "password" | "payment" when sensitive, else null. */
        val excludedKind: String?
    )

    /** "otp" | "password" | "payment" when [text] is sensitive, else null. */
    fun classifyText(text: String): String? {
        val lower = text.lowercase()
        if (OTP_KEYWORDS.any { lower.contains(it) }) return "otp"
        if (PASSWORD_KEYWORDS.any { lower.contains(it) }) return "password"
        if (PAYMENT_KEYWORDS.any { lower.contains(it) }) return "payment"
        return null
    }

    /**
     * OCRs [bitmap] (Latin + Devanagari) and returns the merged
     * text + boxes, or an excluded result when the text is
     * sensitive. Never throws (a failure returns empty text).
     * The caller owns [bitmap] (recycle after this returns).
     */
    suspend fun recognize(
        bitmap: Bitmap,
        maxTextChars: Int = 2_000,
        maxBoxes: Int = 60
    ): OcrResult {
        val image = InputImage.fromBitmap(bitmap, 0)
        val latin = runCatching {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .process(image).await()
        }.getOrNull()
        val devanagari = runCatching {
            TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
                .process(image).await()
        }.getOrNull()
        val merged = TrainedIngestion.mergeOcrTexts(
            latin?.text ?: "", devanagari?.text ?: ""
        )
        val excludedKind = classifyText(merged)
        if (excludedKind != null) {
            return OcrResult(text = "", boxes = emptyList(), excludedKind = excludedKind)
        }
        val boxes = buildList {
            for (block in (latin?.textBlocks.orEmpty() + devanagari?.textBlocks.orEmpty())) {
                for (line in block.lines) {
                    val label = line.text.trim()
                    val rect = line.boundingBox ?: continue
                    if (label.isEmpty()) continue
                    add(OcrBox(rect.left, rect.top, rect.width(), rect.height(), label))
                    if (size >= maxBoxes) break
                }
                if (size >= maxBoxes) break
            }
        }
        return OcrResult(
            text = merged.take(maxTextChars),
            boxes = boxes,
            excludedKind = null
        )
    }
}
