package com.jarvis.autonomous.data

/**
 * 1.46.0 (Memory M3 — OSS OCR + on-device PDF): pure policy for the
 * OSS OCR path — model sources (pinned URLs + SHA-256 + sizes),
 * engine thresholds, mode parsing, engine choice, and the A/B
 * similarity score. No Android imports: harness-tested.
 *
 * VERIFIED PICKS (2026-12-09, see BUILD_NOTES §0):
 * - Tesseract4Android **4.9.0** (JitPack
 *   `cz.adaptech.tesseract4android:tesseract4android:4.9.0`) —
 *   the MEMORY_TOOLS_PLAN's "5.5.5" is the Tesseract ENGINE
 *   version, not the library version: no 5.5.5 library exists.
 *   4.9.0 bundles Tesseract **5.5.1** (verified by javap on the
 *   real AAR + its `getVersion()` API). Maven Central only carries
 *   the stale `tesseract4android-openmp:4.1.1a` — JitPack is the
 *   source, and the JitPack repo is already declared (DSBridge).
 * - PaddleOCR PP-OCRv6 **tiny** (det + rec ONNX, BOS tars below).
 *   The official `ppocr-sdk` is source/AAR-only (needs OpenCV
 *   4.5.3) — this release implements the det+rec pipeline
 *   directly on ONNX Runtime 1.21.1 instead (PaddleOcrEngine +
 *   PaddleOcrPostProcess), so no OpenCV lands in the APK.
 *   Thresholds come from the models' own `inference.yml`
 *   (DBPostProcess thresh 0.2 / box_thresh 0.4 / unclip 1.4),
 *   NOT the plan's generic defaults (0.3 / 0.6 / 1.5).
 * - PdfBox-Android **2.0.27.0** (`com.tom-roush:pdfbox-android`,
 *   Maven Central).
 * - ONNX Runtime **1.21.1** (`com.microsoft.onnxruntime:
 *   onnxruntime-android`, Maven Central).
 *
 * ML Kit STAYS shipped in this release (plan §2 verdict): the
 * OSS path must prove itself on the Vivo first. The A/B record
 * (OssOcrAbRecord) is that proof — ML Kit is removed only if a
 * later release's A/B run shows OSS equal-or-better.
 */
object OssOcrPolicy {

    // ---- Tesseract traineddata (tessdata_fast, GitHub raw) ----
    const val TESSDATA_BASE_URL =
        "https://github.com/tesseract-ocr/tessdata_fast/raw/main/"
    const val TESSDATA_ENG_FILE = "eng.traineddata"
    const val TESSDATA_HIN_FILE = "hin.traineddata"
    const val TESSDATA_ENG_SIZE = 4_113_088L
    const val TESSDATA_HIN_SIZE = 1_122_751L
    // SHA-256 of the files downloaded 2026-12-09 (tessdata_fast main).
    const val TESSDATA_ENG_SHA256 =
        "7d4322bd2a7749724879683fc3912cb542f19906c83bcc1a52132556427170b2"
    const val TESSDATA_HIN_SHA256 =
        "4c73ffc59d497c186b19d1e90f5d721d678ea6b2e277b719bee4e2af12271825"
    /** Languages passed to TessBaseAPI.init — English + Devanagari. */
    const val TESSERACT_LANGUAGES = "eng+hin"
    /** Tesseract gets a downscaled bitmap when the long side exceeds this. */
    const val TESSERACT_MAX_SIDE = 2000

    // ---- PaddleOCR PP-OCRv6 tiny (official BOS model tars) ----
    const val PADDLE_DET_TAR_URL =
        "https://paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model" +
            "/paddle3.0.0/PP-OCRv6_tiny_det_onnx_infer.tar"
    const val PADDLE_REC_TAR_URL =
        "https://paddle-model-ecology.bj.bcebos.com/paddlex/official_inference_model" +
            "/paddle3.0.0/PP-OCRv6_tiny_rec_onnx_infer.tar"
    const val PADDLE_DET_TAR_SIZE = 1_792_000L
    const val PADDLE_REC_TAR_SIZE = 4_526_080L
    const val PADDLE_DET_TAR_SHA256 =
        "ff6ab415b0a6e0c488550f2fb5d5046f1719848df220b2dc21b56402a65bc05d"
    const val PADDLE_REC_TAR_SHA256 =
        "1e13b22717b1edd89d4cde4fda272b6c17d5b505c97c2baea99da1a3a2d54b29"
    /** Files inside each tar (single top dir + inference.onnx/.yml). */
    const val PADDLE_DET_ONNX_IN_TAR = "PP-OCRv6_tiny_det_onnx_infer/inference.onnx"
    const val PADDLE_REC_ONNX_IN_TAR = "PP-OCRv6_tiny_rec_onnx_infer/inference.onnx"
    const val PADDLE_REC_YML_IN_TAR = "PP-OCRv6_tiny_rec_onnx_infer/inference.yml"
    /** The rec dict parsed from inference.yml has this many entries. */
    const val PADDLE_REC_DICT_SIZE = 6904
    /** Rec output classes = dict + 1 blank (CTC class 0). Checked at runtime. */
    const val PADDLE_REC_NUM_CLASSES = PADDLE_REC_DICT_SIZE + 1

    // ---- PP-OCRv6 tiny thresholds (from the models' inference.yml) ----
    const val DET_THRESH = 0.2f // DBPostProcess.thresh
    const val DET_BOX_THRESH = 0.4f // DBPostProcess.box_thresh
    const val DET_UNCLIP_RATIO = 1.4f // DBPostProcess.unclip_ratio
    const val DET_MAX_CANDIDATES = 3000 // DBPostProcess.max_candidates
    const val DET_MAX_SIDE = 960 // det input long side (DetResizeForTest)
    const val DET_MIN_COMPONENT_PIXELS = 10
    const val DET_MIN_BOX_SIDE = 3 // px, after scaling back to the image
    const val REC_HEIGHT = 48 // RecResizeImg image_shape [3, 48, 320]
    const val REC_MAX_WIDTH = 320
    const val REC_MIN_WIDTH = 8

    // ---- A/B ----
    /** Max A/B records kept on the phone (filesDir/oss-ocr-ab/). */
    const val AB_MAX_RECORDS = 20
    /** Chars of each engine's text shown in the A/B card. */
    const val AB_TEXT_PREVIEW_CHARS = 400

    /** Parse the `oss_ocr_mode` pref; anything unknown means ML Kit. */
    fun parseMode(raw: String?): OcrMode = when (raw?.trim()?.lowercase()) {
        "tesseract" -> OcrMode.TESSERACT
        "paddle" -> OcrMode.PADDLE
        "auto" -> OcrMode.AUTO
        else -> OcrMode.MLKIT
    }

    /**
     * Which engine a mode resolves to, given the engines that are
     * ready right now. Null = the requested OSS engine is not ready
     * (caller reports the engine's [OcrEngine.readyNote] honestly).
     * AUTO prefers PaddleOCR (photos) over Tesseract (clean docs),
     * ML Kit last — AUTO never silently stays on ML Kit when an OSS
     * engine is ready.
     */
    fun chooseEngine(mode: OcrMode, ready: Set<OcrEngineKind>): OcrEngineKind? = when (mode) {
        OcrMode.MLKIT -> OcrEngineKind.MLKIT
        OcrMode.TESSERACT ->
            if (ready.contains(OcrEngineKind.TESSERACT)) OcrEngineKind.TESSERACT else null
        OcrMode.PADDLE ->
            if (ready.contains(OcrEngineKind.PADDLE)) OcrEngineKind.PADDLE else null
        OcrMode.AUTO -> when {
            ready.contains(OcrEngineKind.PADDLE) -> OcrEngineKind.PADDLE
            ready.contains(OcrEngineKind.TESSERACT) -> OcrEngineKind.TESSERACT
            else -> OcrEngineKind.MLKIT
        }
    }

    /** Normalise one OCR line for comparison (case + space-insensitive). */
    fun normaliseLine(line: String): String =
        line.trim().lowercase().replace(Regex("\\s+"), " ")

    /** Lines of a text, normalised, non-empty, de-duplicated (order kept). */
    fun textLines(text: String): List<String> {
        val seen = LinkedHashSet<String>()
        for (line in text.lines()) {
            val n = normaliseLine(line)
            if (n.isNotEmpty()) seen.add(n)
        }
        return seen.toList()
    }

    /**
     * Jaccard similarity (0..1) between two OCR texts over their
     * normalised lines. 1.0 = same lines; 0.0 = nothing in common.
     * Two empty texts score 1.0 (both read nothing); one empty
     * scores 0.0. Used by the A/B record to say how close an OSS
     * engine's read is to ML Kit's — it is a similarity, never a
     * verdict: a higher score does not by itself mean "better".
     */
    fun lineOverlap(a: String, b: String): Double {
        val la = textLines(a).toSet()
        val lb = textLines(b).toSet()
        if (la.isEmpty() && lb.isEmpty()) return 1.0
        if (la.isEmpty() || lb.isEmpty()) return 0.0
        val inter = la.intersect(lb).size.toDouble()
        val union = la.union(lb).size.toDouble()
        return inter / union
    }
}
