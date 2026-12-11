package com.jarvis.autonomous.agent

import com.jarvis.autonomous.data.OcrEngineResult

/**
 * See & Ask (demand-audit top slice, D7 / §2.1) — the PURE half.
 * No Android imports, no client instance: the local JVM harness
 * compiles and tests this file directly (same pattern as
 * [trimScreenTree] / [parseWaitMs] in LlmClient).
 *
 * The Android half lives in [SeeAskEngine]: it reads the photo,
 * downscales it, calls [LlmClient.answerWithVision], and falls back
 * to ML Kit OCR through this policy's prompt + label. Nothing here
 * knows about Bitmaps, Uris, or the network.
 */
object SeeAskPolicy {
    /** Longest side of the photo sent to vision (px). */
    const val MAX_SIDE_PX = 1024

    /** JPEG quality for the vision payload (0–100). */
    const val JPEG_QUALITY = 80

    /** Question used when the user asks with a blank question. */
    const val DEFAULT_QUESTION = "Is photo me kya hai, Hinglish me batao."

    /** Vision call budget — one attempt chain, never retried past this. */
    const val VISION_TIMEOUT_MS = 30_000L

    /**
     * Chat + spoken label when vision failed and the answer comes
     * from OCR text instead. The label is part of the answer in
     * BOTH channels (the UI must never present an OCR answer as a
     * seen answer).
     */
    const val OCR_FALLBACK_LABEL =
        "Vision nahi chala — photo ka text (OCR) padh kar jawab de raha hoon:"

    /** Privacy line shown in the See & Ask sheet (and APP_NOTES). */
    const val PRIVACY_LINE =
        "Photo sirf aapki Gemini key se Gemini ko jaati hai — memory me save nahi hoti."

    /** System instruction for the vision call (prose, Hinglish-first). */
    const val VISION_SYSTEM_PROMPT =
        "Tum Jarvis ho — user ki photo dekh kar uske sawal ka jawab Hinglish me do, " +
            "saaf aur chhota. Photo me jo dikhe usi ke baare me bolo — guess mat karo; " +
            "jo dikh nahi raha, saaf likho 'photo me dikh nahi raha'. " +
            "Jawab PLAIN TEXT me do, kabhi JSON object nahi."

    /** System instruction for the OCR-fallback call (text-only). */
    const val OCR_SYSTEM_PROMPT =
        "Tum Jarvis ho — neeche photo ka OCR text diya hai. Is text ke basis par " +
            "sawal ka jawab Hinglish me do, saaf aur chhota. Saaf likho ki jawab OCR " +
            "text se hai, photo dekh kar nahi. Jo text me nahi hai, uska guess mat karo. " +
            "Jawab PLAIN TEXT me do, kabhi JSON object nahi."
}

/** Result of [LlmClient.answerWithVision] — prose, never a decision. */
sealed interface VisionAnswer {
    data class Answered(val answer: String) : VisionAnswer
    data class Failed(val reason: String) : VisionAnswer
}

/**
 * The OCR call See & Ask falls back to: raw ARGB pixels in, one
 * engine result out. The production adapter is [mlKitSeeAskOcr]
 * (the shipped ML Kit path); [SeeAskEngine] takes it as a
 * constructor argument so the engine never imports an OCR SDK —
 * the local harness compiles the engine with [OcrEngineResult]
 * alone (pure) and CI compiles the real adapter.
 */
typealias SeeAskOcrFn = (pixels: IntArray, width: Int, height: Int) -> OcrEngineResult

/** Result of [SeeAskEngine.ask] — what the service posts + speaks. */
sealed interface SeeAskResult {
    /** Vision saw the photo and answered. */
    data class Vision(val answer: String) : SeeAskResult

    /** Vision failed; the answer comes from OCR text (labelled). */
    data class OcrFallback(val answer: String, val ocrText: String) : SeeAskResult

    /** Nothing worked — the reason is the honest chat line. */
    data class Failed(val reason: String) : SeeAskResult
}

/**
 * Target size for the vision payload: the longest side becomes
 * [SeeAskPolicy.MAX_SIDE_PX], the other side scales proportionally.
 * A photo that already fits comes back unchanged (never upscaled).
 * Pure — the Bitmap downscale in [SeeAskEngine] uses this.
 */
internal fun visionTargetSize(width: Int, height: Int): Pair<Int, Int> {
    val maxSide = SeeAskPolicy.MAX_SIDE_PX
    val longest = maxOf(width, height)
    if (longest <= maxSide || longest <= 0 || width <= 0 || height <= 0) {
        return width to height
    }
    val scale = maxSide.toDouble() / longest.toDouble()
    val w = maxOf(1, (width * scale).toInt())
    val h = maxOf(1, (height * scale).toInt())
    return w to h
}

/** The user prompt for the vision call: the question, nothing else. */
internal fun buildVisionUserPrompt(question: String): String {
    val q = question.ifBlank { SeeAskPolicy.DEFAULT_QUESTION }
    return "Sawal: $q"
}

/**
 * The user prompt for the OCR-fallback call: the question + the OCR
 * text. The OCR text is capped so a dense document cannot blow the
 * prompt budget — the cap is named in the prompt, so the model knows
 * the text is partial instead of assuming it saw everything.
 */
internal fun buildOcrFallbackQuestion(question: String, ocrText: String): String {
    val q = question.ifBlank { SeeAskPolicy.DEFAULT_QUESTION }
    val capped = ocrText.take(4000)
    val suffix = if (ocrText.length > 4000) "\n[… OCR text 4000 chars par kata hai]" else ""
    return "Sawal: $q\n\nPhoto ka OCR text:\n$capped$suffix"
}

/**
 * True when [e] is a vision-call failure (HTTP error, timeout,
 * network, empty/no-candidate response). The caller treats ANY such
 * failure as OCR-fallback-eligible — same rule as the decision
 * chain's A-M1 (any attempt failure falls back, never just 404/503).
 * Cancellation is never a vision failure (it rethrows upstream).
 */
internal fun isVisionFailure(e: Exception): Boolean {
    if (e is kotlinx.coroutines.CancellationException) return false
    return true
}

/**
 * The chat line for a [SeeAskResult]: the OCR label prefixes ONLY
 * the fallback answer; a vision answer and a failure post as-is.
 * The service speaks the same string it posts (one honest line in
 * both channels — the speaking rule: speak only the answer/result).
 */
internal fun seeAskChatLine(result: SeeAskResult): String = when (result) {
    is SeeAskResult.Vision -> result.answer
    is SeeAskResult.OcrFallback ->
        "${SeeAskPolicy.OCR_FALLBACK_LABEL}\n${result.answer}"
    is SeeAskResult.Failed -> result.reason
}
