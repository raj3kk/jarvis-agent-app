package com.jarvis.autonomous.data

/**
 * 1.46.0 (Memory M3 — OSS OCR): pure policy for on-device PDF text
 * extraction (PdfBox-Android). The extractor itself is CI-gated
 * (PdfTextExtractor); the thresholds and the cleanup live here so
 * they are harness-tested.
 *
 * Rules: a text layer counts as "read" only when it yields at
 * least [MIN_TEXT_CHARS] characters — the same bar TrainedIngestion
 * already uses for the Vercel worker (OCR_FALLBACK_MIN_CHARS).
 * Anything thinner falls back to the worker, then to worker OCR
 * (scanned PDF). Page and char caps bound PdfBox's CPU/memory on
 * big PDFs (plan §2: "CPU/memory heavy on big PDFs").
 */
object PdfTextPolicy {
    /** Same bar as TrainedIngestion.OCR_FALLBACK_MIN_CHARS. */
    const val MIN_TEXT_CHARS = 100
    /** PdfBox reads at most this many pages (first pages win). */
    const val MAX_PAGES = 100
    /** Extracted text is capped to the doc store's per-doc cap. */
    const val MAX_CHARS = 100_000

    fun isSufficient(text: String): Boolean = text.trim().length >= MIN_TEXT_CHARS

    /** Collapse 3+ blank lines, trim, cap to [MAX_CHARS]. */
    fun cleanText(text: String): String {
        val collapsed = text.replace(Regex("\n{3,}"), "\n\n").trim()
        return if (collapsed.length > MAX_CHARS) collapsed.take(MAX_CHARS) else collapsed
    }
}
