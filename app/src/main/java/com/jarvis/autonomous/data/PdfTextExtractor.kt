package com.jarvis.autonomous.data

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.ByteArrayInputStream
import kotlin.math.min

/**
 * 1.46.0 (Memory M3 — OSS OCR): on-device PDF text extraction via
 * PdfBox-Android 2.0.27.0. CI-gated (PdfBox AAR) — the harness stubs
 * this class; thresholds live in PdfTextPolicy.
 *
 * Replaces the Vercel doc worker (/doc/extract) for text-layer
 * PDFs — one less server dependency. Scanned PDFs (no text layer)
 * still fall back to the worker + worker OCR in TrainedIngestion.
 * Reads at most [PdfTextPolicy.MAX_PAGES] pages and caps text at
 * [PdfTextPolicy.MAX_CHARS]; a corrupt/encrypted PDF fails closed
 * with an error string, never a crash.
 */
class PdfTextExtractor(private val appContext: Context) {

    data class PdfExtractResult(
        val text: String,
        val pages: Int,
        val truncated: Boolean,
        val error: String? = null
    )

    fun extract(bytes: ByteArray): PdfExtractResult {
        return try {
            if (!PDFBoxResourceLoader.isReady()) {
                PDFBoxResourceLoader.init(appContext)
            }
            ByteArrayInputStream(bytes).use { input ->
                PDDocument.load(input).use { doc ->
                    val pages = doc.numberOfPages
                    val stripper = PDFTextStripper()
                    stripper.startPage = 1
                    stripper.endPage = min(pages, PdfTextPolicy.MAX_PAGES)
                    val text = stripper.getText(doc)
                    PdfExtractResult(
                        text = PdfTextPolicy.cleanText(text),
                        pages = pages,
                        truncated = pages > PdfTextPolicy.MAX_PAGES
                    )
                }
            }
        } catch (e: Exception) {
            PdfExtractResult("", 0, false, e.javaClass.simpleName)
        }
    }
}
