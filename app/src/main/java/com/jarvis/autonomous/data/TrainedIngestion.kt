package com.jarvis.autonomous.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.jarvis.autonomous.agent.LlmClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/**
 * R2.1 (1.17.0-PRO) — TrainedIngestion: how a document / PDF / image /
 * link / voice note becomes a memory Jarvis can work from.
 *
 * Every path ends the same way: the text is saved on-device in
 * DocumentMemoryStore (I1, caps 500 docs / 100k chars / 20 MB, M4 —
 * pinned docs never evicted, evicted docs archived) and a summary
 * is pushed to the hub's shared memory (MemoryClient.storeMemory,
 * kind "document", first ~3,500 chars — the hub caps a memory at
 * 4,000 chars). A failed hub push never blocks the on-device save;
 * the result says so honestly. M4: when the save evicted older docs
 * to make room, their redacted summaries are pushed to the hub too
 * (same redaction, same best-effort rule) so nothing is silently lost.
 *
 * Paths:
 * - Text / paste / voice transcript -> saveDocument directly.
 * - Link -> plain HTTP GET, strip tags, then saveDocument.
 * - PDF -> on-device PdfBox-Android text extraction FIRST
 *   (1.46.0, M3); when the text is empty/short (a scanned PDF)
 *   -> the doc worker (Vercel, no auth): /doc/extract first, then
 *   /doc/ocr. On-device extraction removes a server dependency
 *   for text-layer PDFs; scanned PDFs still need the worker.
 * - Image / camera photo -> ML Kit OCR by default (Latin +
 *   Devanagari, bundled, offline). When the `oss_ocr_mode` pref
 *   names an OSS engine (1.46.0, M3), the photo goes to
 *   OssOcrCoordinator instead — Tesseract (screenshots/clean
 *   docs) or PaddleOCR PP-OCRv6 tiny (photos) — and a missing OSS
 *   model fails honestly instead of silently falling back to
 *   ML Kit (a silent fallback would hide that OSS is not running).
 * - Audio -> the UI captures a transcript with the system
 *   SpeechRecognizer (RecognizerIntent) and hands the text here.
 *
 * Privacy note (F4, 1.31.0): these are the USER's own documents,
 * given to Jarvis to remember, stored in their own tenant. The
 * ON-DEVICE save keeps the FULL text (the user reads their own doc
 * back verbatim). The D1 summary push is REDACTED first
 * (DocRedactor.redactForHub — structured identifiers only, the
 * surrounding text stays intact), because trained docs may carry
 * owner personal details and an unredacted hub sync is not allowed.
 * Honest limit: personal NAMES cannot be reliably pattern-matched
 * — name redaction is best-effort only via the structured patterns;
 * a doc that names the owner in plain words still carries that name
 * to the hub. (Unlike the event log, which nukes the whole text when
 * any sensitive word appears — far too coarse for documents.)
 * Nothing here ever leaves the phone except the D1 summary push.
 *
 * 1.45.0 (M2): every ingest also extracts (name, value) fields
 * into the on-device FieldStore (FieldExtractor: structured
 * identifiers + Label: value, LLM fallback only when the regex
 * found nothing). The FieldStore is on-device only — never synced,
 * never in the hub push above. Secrets (OTP / password / PIN / CVV)
 * are never extracted and never stored.
 */
class TrainedIngestion(
    private val context: Context,
    private val documentMemory: DocumentMemoryStore,
    private val memoryClient: MemoryClient,
    // 1.40.0 (M1): local semantic memory — null when the caller
    // has no coordinator (the engine's rememberDocument path has
    // its own). Best-effort: embedding never blocks the save.
    private val semanticMemory: SemanticMemoryCoordinator? = null
) {
    sealed class IngestResult {
        data class Ok(
            val docId: String,
            val title: String,
            val chars: Int,
            val d1Pushed: Boolean,
            val d1Note: String,
            // 1.45.0 (M2): how many (name, value) details were pulled
            // out of the text into the on-device FieldStore.
            val fieldsSaved: Int = 0,
            /** How the text was read, e.g. "PdfBox se padha". */
            val detail: String = "",
            /** M4: docs this save evicted (archive), and how many of
             *  their redacted summaries reached the hub. */
            val archivedCount: Int = 0,
            val archivedPushed: Int = 0
        ) : IngestResult()

        data class Err(val reason: String) : IngestResult()
    }

    companion object {
        const val DOC_WORKER_URL = "https://omnijarvis-render.vercel.app"
        const val MAX_UPLOAD_BYTES = 4 * 1024 * 1024 // == worker 4 MB cap
        const val OCR_FALLBACK_MIN_CHARS = 100 // less text than this -> try OCR
        const val D1_SUMMARY_CHARS = 3500

        /** Pure: strip tags + collapse whitespace (link ingestion). */
        fun stripHtml(html: String): String {
            var text = html.replace(Regex("(?is)<script.*?</script>"), " ")
            text = text.replace(Regex("(?is)<style.*?</style>"), " ")
            text = text.replace(Regex("<[^>]+>"), " ")
            text = text.replace(Regex("&nbsp;|&#160;"), " ")
                .replace(Regex("&amp;"), "&")
                .replace(Regex("&lt;"), "<")
                .replace(Regex("&gt;"), ">")
                .replace(Regex("&quot;"), "\"")
            return text.replace(Regex("\\s+"), " ").trim()
        }

        /** Pure: merge Latin + Devanagari OCR output, deduped by line. */
        fun mergeOcrTexts(latin: String, devanagari: String): String {
            val seen = LinkedHashSet<String>()
            val out = StringBuilder()
            for (text in listOf(latin, devanagari)) {
                for (line in text.lines()) {
                    val trimmed = line.trim()
                    if (trimmed.isNotEmpty() && seen.add(trimmed)) {
                        if (out.isNotEmpty()) out.append('\n')
                        out.append(trimmed)
                    }
                }
            }
            return out.toString()
        }
    }

    private val httpClient = OkHttpClient.Builder().build()

    // 1.45.0 (M2): the on-device FieldStore (lazy — built only when
    // a doc is actually ingested) and the LLM client for the
    // best-effort free-form extraction fallback (lazy — built only
    // when the regex extractor found nothing). Both are separate
    // instances from the engine's — the stores read from disk on
    // every call, so all instances see the same data (same pattern
    // as DocumentMemoryStore's engine + UI instances).
    private val fieldStore: FieldStore by lazy {
        FieldStore(FileFieldStorage(context.applicationContext))
    }
    private val llmClient: LlmClient by lazy {
        LlmClient(JarvisPreferences(context.applicationContext))
    }

    /** Text (paste / voice transcript / link body) -> on-device + D1. */
    suspend fun ingestText(
        title: String, text: String, source: String, detail: String = ""
    ): IngestResult {
        val clean = text.trim()
        if (clean.isEmpty()) return IngestResult.Err("Khaali text — kuch likha hi nahi.")
        // 2.3.9 checker M4 HARD ROK: password/OTP/key/Aadhaar
        // jaisa doc save/hub/field-extract KABHI nahi — dobara
        // dabane par bhi nahi. Ye funnel hai: paste/file/link/
        // PDF/image sab ingestText se guzarte hain, isliye har
        // rasta band hai. Wajah line me secret value kabhi nahi.
        // RE-GATE-3 M4-bacha2: title bhi jaancho — title me
        // password ho to save + hub summary dono jate the.
        com.jarvis.autonomous.agent.TrainedSach239
            .personalDetailWajah("$title\n$clean")?.let { wajah ->
                return IngestResult.Err(
                    com.jarvis.autonomous.agent.TrainedSach239
                        .rokLine(wajah))
            }
        val saved = withContext(Dispatchers.IO) {
            runCatching { documentMemory.saveDocument(title, clean, source) }.getOrNull()
        } ?: return IngestResult.Err("Phone par save nahi ho paya.")
        if (!saved.ok) return IngestResult.Err("Save nahi hua: ${saved.reason}")
        val docId = saved.id ?: ""
        // 1.40.0 (M1): embed the doc's chunks in the background
        // (no-op when the model is not ready — the backfill picks
        // it up later). Evicted docs lose their vectors too. The
        // chunks are the store's own (same as backfill).
        if (docId.isNotBlank()) {
            val chunks = documentMemory.getDocument(docId)?.chunks
            if (!chunks.isNullOrEmpty()) {
                semanticMemory?.indexDocumentAsync(docId, chunks, source)
            }
        }
        for (evictedId in saved.evictedIds) {
            semanticMemory?.deleteForRefAsync(evictedId)
        }
        // 1.45.0 (M2): pull (name, value) details out of the text
        // into the on-device FieldStore — every ingest path (text /
        // link / PDF / image) funnels through here, so every seen
        // detail becomes a fillable field. Never blocks the save or
        // the hub push (fail-closed, count only).
        val fieldsSaved = extractAndSaveFields(docId, clean, source)
        val d1 = pushSummaryToHub(saved.title, clean)
        // M4 — archive: this save may have evicted older docs to make
        // room. Their redacted summaries go to the hub too (same
        // redaction, same best-effort rule); the local archive index
        // already recorded them at eviction time, and the pushed ones
        // are marked there. A failed archive push never fails the
        // ingest — the local archive entry is the proof, and the hub
        // copy is a second copy, not the only one.
        var archivedPushed = 0
        if (saved.evictedRecords.isNotEmpty()) {
            val pushedIds = archiveEvictedToHub(saved.evictedRecords)
            archivedPushed = pushedIds.size
            if (pushedIds.isNotEmpty()) {
                runCatching {
                    withContext(Dispatchers.IO) {
                        documentMemory.markArchivedPushed(pushedIds)
                    }
                }
            }
        }
        return IngestResult.Ok(docId, saved.title, saved.charCount, d1.first, d1.second, fieldsSaved, detail, archivedCount = saved.evictedRecords.size, archivedPushed = archivedPushed)
    }

    /**
     * 1.45.0 (M2) — field extraction on ingest. Regex first
     * (structured identifiers + Label: value); the LLM leg runs only
     * when the regex found nothing for this doc, best-effort (no key
     * / network failure / unparseable reply = zero fields, never an
     * ingest failure). Returns how many fields landed in the store.
     */
    private suspend fun extractAndSaveFields(
        docId: String,
        text: String,
        source: String
    ): Int = withContext(Dispatchers.IO) {
        runCatching {
            val regexFields = FieldExtractor.extract(text, docId)
            var saved = fieldStore.saveExtracted(regexFields, source)
            if (regexFields.isEmpty()) {
                val llmFields = runCatching {
                    llmClient.extractFieldsFromText(text.take(4000), docId)
                }.getOrDefault(emptyList())
                saved += fieldStore.saveExtracted(llmFields, source)
            }
            saved
        }.getOrDefault(0)
    }

    /** Link -> fetch the page, strip tags, ingest as text. */
    suspend fun ingestLink(url: String): IngestResult {
        val cleanUrl = url.trim()
        if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
            return IngestResult.Err("Link http(s) se shuru hona chahiye.")
        }
        val html = withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url(cleanUrl)
                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 15) Jarvis/1.20.0")
                    .build()
                httpClient.newCall(request).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    resp.body?.string()
                }
            }.getOrNull()
        } ?: return IngestResult.Err("Link khul nahi paya — network ya page check karo.")
        val text = stripHtml(html)
        if (text.length < 50) return IngestResult.Err("Page se padhne layak text nahi mila.")
        val title = runCatching {
            Regex("(?is)<title>(.*?)</title>").find(html)?.groupValues?.get(1)?.trim()
        }.getOrNull().orEmpty().ifBlank { cleanUrl }
        return ingestText(title, text, "link")
    }

    /** PDF -> on-device PdfBox first, worker fallback when text is thin. */
    suspend fun ingestPdf(uri: Uri, title: String): IngestResult {
        val bytes = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            }.getOrNull()
        } ?: return IngestResult.Err("PDF khul nahi payi.")
        if (bytes.size > MAX_UPLOAD_BYTES) {
            return IngestResult.Err("PDF 4 MB se badi hai — worker limit hai.")
        }
        val fileName = title.ifBlank { "document.pdf" }.take(120)
        // 1.46.0 (M3): on-device PdfBox text extraction first — no
        // network, no worker round-trip for text-layer PDFs. A thin
        // result (scanned PDF) falls through to the worker below.
        val local = withContext(Dispatchers.IO) {
            runCatching { PdfTextExtractor(context).extract(bytes) }.getOrNull()
        }
        if (local != null && local.error == null && PdfTextPolicy.isSufficient(local.text)) {
            val note = if (local.truncated) "PdfBox se padha (pehle ${PdfTextPolicy.MAX_PAGES} pages)."
            else "PdfBox se phone par padha — worker nahi chahiye tha."
            return ingestText(fileName, local.text, "pdf", note)
        }
        val extracted = callDocWorker("/doc/extract", bytes, fileName)
        var text = extracted.first
        if (extracted.second != null) return IngestResult.Err(extracted.second!!)
        if (text.length < OCR_FALLBACK_MIN_CHARS) {
            // Scanned PDF (no text layer) — OCR the pages.
            val ocr = callDocWorker("/doc/ocr", bytes, fileName)
            if (ocr.second != null) return IngestResult.Err(ocr.second!!)
            text = ocr.first
        }
        if (text.isBlank()) {
            return IngestResult.Err("PDF se koi text nahi mila — scanned ho to OCR bhi fail hua.")
        }
        return ingestText(fileName, text, "pdf")
    }

    /** Image / camera photo -> ML Kit OCR by default, OSS engine when the pref says so. */
    suspend fun ingestImage(uri: Uri, title: String): IngestResult {
        // 1.46.0 (M3): a non-default OCR mode routes the photo to
        // the OSS coordinator. The default ("mlkit") runs the exact
        // old ML Kit path below — zero behaviour change for it.
        val mode = runCatching { JarvisPreferences(context).ossOcrMode }
            .getOrDefault("mlkit")
        if (OssOcrPolicy.parseMode(mode) != OcrMode.MLKIT) {
            return ingestImageOss(uri, title, mode)
        }
        val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrNull()
            ?: return IngestResult.Err("Photo khul nahi payi.")
        val latinText = runCatching {
            TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                .process(image).await().text
        }.getOrDefault("")
        val devanagariText = runCatching {
            TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
                .process(image).await().text
        }.getOrDefault("")
        val merged = mergeOcrTexts(latinText, devanagariText)
        if (merged.isBlank()) {
            return IngestResult.Err("Photo se koi text nahi padha — saaf photo dobara lo.")
        }
        return ingestText(title.ifBlank { "photo" }, merged, "image")
    }

    /** OSS OCR path for a photo (1.46.0, M3). Never falls back silently. */
    private suspend fun ingestImageOss(uri: Uri, title: String, modeRaw: String): IngestResult {
        val mode = OssOcrPolicy.parseMode(modeRaw)
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it)
                }
            }.getOrNull()
        } ?: return IngestResult.Err("Photo khul nahi payi.")
        // Cap the pixel array (12 MP camera frames are 48 MB as ints).
        val scaled = downscaleBitmap(bitmap, OssOcrPolicy.TESSERACT_MAX_SIDE)
        val sw = scaled.width
        val sh = scaled.height
        val pixels = IntArray(sw * sh)
        scaled.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        runCatching { scaled.recycle() }
        if (bitmap !== scaled) runCatching { bitmap.recycle() }
        val result = withContext(Dispatchers.IO) {
            OssOcrCoordinator.getInstance(context)
                .recognize(pixels, sw, sh, mode)
        }
        if (!result.isOk()) {
            return IngestResult.Err(
                "OSS OCR nahi chala (${result.engine.displayName}): " +
                    (result.error ?: "koi text nahi padha") +
                    " — ML Kit abhi bhi chalu hai, OCR mode wapas badlo."
            )
        }
        return ingestText(
            title.ifBlank { "photo" }, result.text, "image",
            "${result.engine.displayName} se padha (${result.msTaken} ms)."
        )
    }

    /** Downscale so the long side is ≤ maxSide (returns the input when already small). */
    private fun downscaleBitmap(bitmap: Bitmap, maxSide: Int): Bitmap {
        val longSide = maxOf(bitmap.width, bitmap.height)
        if (longSide <= maxSide) return bitmap
        val scale = maxSide.toFloat() / longSide
        return Bitmap.createScaledBitmap(
            bitmap,
            (bitmap.width * scale).toInt(),
            (bitmap.height * scale).toInt(),
            true
        )
    }

    // ---- Doc worker (Vercel, no auth) ----

    /** Returns (text, errorReason?) — errorReason null on success. */
    private suspend fun callDocWorker(
        path: String,
        bytes: ByteArray,
        fileName: String
    ): Pair<String, String?> = withContext(Dispatchers.IO) {
        runCatching {
            val body = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file", fileName,
                    bytes.toRequestBody("application/pdf".toMediaType())
                ).build()
            val request = Request.Builder().url("$DOC_WORKER_URL$path").post(body).build()
            httpClient.newCall(request).execute().use { resp ->
                val text = resp.body?.string() ?: ""
                val json = runCatching { JSONObject(text) }.getOrNull()
                if (json == null || !json.optBoolean("ok", false)) {
                    val err = json?.optString("error", "") ?: ""
                    val reason = when {
                        resp.code == 413 -> "File 4 MB se badi hai."
                        resp.code == 504 -> "OCR timeout — PDF chhota karke dobara try karo."
                        err.isNotBlank() -> "Worker error: $err"
                        else -> "Worker se jawab nahi mila (HTTP ${resp.code})."
                    }
                    return@runCatching "" to reason
                }
                (json.optString("text", "")) to null
            }
        }.getOrElse { e ->
            "" to "Worker se connect nahi ho paya: ${e.javaClass.simpleName}"
        }
    }

    // ---- Hub push (best-effort, never blocks the on-device save) ----

    /**
     * M4 — archive evicted docs to the hub. Each record gets the same
     * redacted-summary push as a fresh ingest ([pushSummaryToHub]).
     * Returns the ids whose push succeeded (the caller marks them in
     * the archive index). Never throws; a failure is a missing id,
     * never an exception — the local archive entry survives either way.
     */
    private suspend fun archiveEvictedToHub(
        evicted: List<DocumentRecord>
    ): List<String> {
        val pushed = ArrayList<String>()
        for (record in evicted) {
            val ok = runCatching {
                pushSummaryToHub(record.title, record.text).first
            }.getOrDefault(false)
            if (ok) pushed.add(record.id)
        }
        return pushed
    }

    /** Returns (pushed, note). F4 (1.31.0): the summary AND the
     *  title are redacted (DocRedactor) before the hub push — the
     *  on-device save above already kept the FULL text. */
    private suspend fun pushSummaryToHub(title: String, text: String): Pair<Boolean, String> {
        // RE-GATE-3 M4-bacha2: hub push par bhi wahi rok —
        // evicted archive re-push purana doc bina jaanch hub
        // bhej deta tha. Wajah mile to push nahi (local
        // archive entry rehta hai, hub copy nahi jati).
        if (com.jarvis.autonomous.agent.TrainedSach239
                .personalDetailWajah("$title\n$text") != null) {
            return false to "Hub sync nahi hua — personal detail jaisi cheez hai, hub par nahi bheja."
        }
        val summary = "[Doc: ${DocRedactor.redactForHub(title)}]\n" +
            DocRedactor.redactForHub(text).take(D1_SUMMARY_CHARS)
        return when (val r = runCatching { memoryClient.storeMemory(summary, "document") }.getOrNull()) {
            is MemoryClient.StoreResult.Ok -> true to "Hub par bhi save ho gaya."
            is MemoryClient.StoreResult.Err -> {
                val note = when (r.reason) {
                    "device_not_paired" -> "Hub sync nahi hua — phone paired nahi hai."
                    "byok_required" -> "Hub sync nahi hua — AI key chahiye (BYOK)."
                    else -> "Hub sync nahi hua (${r.reason}) — phone par save hai."
                }
                false to note
            }
            null -> false to "Hub sync nahi hua — network ya pairing check karo."
        }
    }
}
