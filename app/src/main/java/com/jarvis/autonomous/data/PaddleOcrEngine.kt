package com.jarvis.autonomous.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import java.io.File
import java.lang.reflect.Array
import java.nio.FloatBuffer

/**
 * 1.46.0 (Memory M3 — OSS OCR): PaddleOCR PP-OCRv6 tiny on ONNX
 * Runtime 1.21.1 — det + rec sessions, no OpenCV (the official
 * ppocr-sdk needs it; this engine implements the pipeline directly
 * on ORT + the pure PaddleOcrPostProcess). CI-gated (ORT native
 * lib) — the harness stubs this class.
 *
 * Models live in filesDir/oss-ocr/paddle/ (Wi-Fi-only download by
 * OssOcrModelDownloader, SHA-256-verified, from the official BOS
 * tars): det/inference.onnx, rec/inference.onnx, rec/dict.txt
 * (parsed from the rec inference.yml — 6904 entries). Sessions are
 * built once, lazily, on first use; recognise is synchronized
 * (one ORT session, one image at a time — the Vivo has 6–8 GB and
 * the embedder/STT/TTS/LLM must never all be resident at once).
 *
 * HONEST LIMITS (v1): no angle classifier (rotated text relies on
 * the min-area-rect warp); the v6-tiny rec dict is Latin/CJK —
 * Devanagari photos stay with Tesseract (hin) / ML Kit until the
 * PP-OCRv5 mobile Devanagari recognizer lands (deferred, see
 * BUILD_NOTES). A dict/model mismatch fails closed with a clear
 * error instead of garbage text.
 */
class PaddleOcrEngine(private val appContext: Context) : OcrEngine {
    override val kind: OcrEngineKind = OcrEngineKind.PADDLE

    private val modelDir: File
        get() = File(appContext.filesDir, "oss-ocr/paddle")
    private val detFile: File
        get() = File(modelDir, "det/inference.onnx")
    private val recFile: File
        get() = File(modelDir, "rec/inference.onnx")
    private val dictFile: File
        get() = File(modelDir, "rec/dict.txt")

    private val lock = Any()

    private data class Sessions(
        val env: OrtEnvironment,
        val det: OrtSession,
        val rec: OrtSession,
        val dict: List<String>,
        val detInput: String,
        val detOutput: String,
        val recInput: String,
        val recOutput: String,
        val recNumClasses: Int
    )

    @Volatile
    private var sessions: Sessions? = null

    override fun isReady(): Boolean =
        detFile.exists() && recFile.exists() && dictFile.exists()

    override fun readyNote(): String {
        val missing = listOf(
            "det model" to detFile.exists(),
            "rec model" to recFile.exists(),
            "rec dict" to dictFile.exists()
        ).filter { !it.second }.map { it.first }
        return if (missing.isEmpty()) "PaddleOCR taiyaar"
        else "PaddleOCR model nahi hai (${missing.joinToString(", ")}) — " +
            "OCR card se download karo (Wi-Fi)."
    }

    override fun recognize(pixels: IntArray, width: Int, height: Int): OcrEngineResult {
        val started = System.currentTimeMillis()
        if (!isReady()) {
            return OcrEngineResult(kind, "", 0, error = readyNote())
        }
        return try {
            val lines: List<String>
            var confSum = 0.0
            var confCount = 0
            synchronized(lock) {
                val s = ensureSessions()
                    ?: return OcrEngineResult(
                        kind, "", System.currentTimeMillis() - started,
                        error = "PaddleOCR session nahi bana."
                    )
                val (detInput, detW, detH) =
                    PaddleOcrPostProcess.normalizeDetInput(pixels, width, height)
                val prob = runDet(s, detInput, detW, detH)
                val boxes = PaddleOcrPostProcess.extractBoxes(
                    prob, detW, detH, width, height
                )
                val out = ArrayList<String>()
                for (box in boxes) {
                    val (crop, size) = PaddleOcrPostProcess.warpCrop(pixels, width, height, box)
                    val (recInput, recW) =
                        PaddleOcrPostProcess.normalizeRecInput(crop, size.first, size.second)
                    val decoded = runRec(s, recInput, recW)
                    if (decoded.text.isNotBlank()) {
                        out.add(decoded.text)
                        confSum += decoded.confidence.toDouble()
                        confCount++
                    }
                }
                lines = out
            }
            val confidence = if (confCount == 0) -1
            else (confSum / confCount * 100).toInt().coerceIn(0, 100)
            OcrEngineResult(
                kind, lines.joinToString("\n"),
                System.currentTimeMillis() - started, confidence = confidence
            )
        } catch (e: Exception) {
            OcrEngineResult(
                kind, "", System.currentTimeMillis() - started,
                error = e.javaClass.simpleName
            )
        }
    }

    private fun ensureSessions(): Sessions? {
        sessions?.let { return it }
        val env = OrtEnvironment.getEnvironment()
        val det = env.createSession(detFile.absolutePath)
        val rec = env.createSession(recFile.absolutePath)
        val dict = dictFile.readLines(Charsets.UTF_8).filter { it.isNotEmpty() }
        val detInput = det.inputNames.first()
        val detOutput = det.outputNames.first()
        val recInput = rec.inputNames.first()
        val recOutput = rec.outputNames.first()
        val recClasses = runCatching {
            val info = rec.outputInfo[recOutput]?.info as? TensorInfo
            val shape = info?.shape
            shape?.lastOrNull()?.toInt() ?: -1
        }.getOrDefault(-1)
        if (dict.size + 1 != recClasses) {
            runCatching { det.close() }
            runCatching { rec.close() }
            throw IllegalStateException(
                "rec model/dict mismatch: dict ${dict.size}, classes $recClasses"
            )
        }
        val s = Sessions(
            env, det, rec, dict, detInput, detOutput, recInput, recOutput, recClasses
        )
        sessions = s
        return s
    }

    /** Det run: returns the prob map [detH, detW] (row-major). */
    private fun runDet(
        s: Sessions, input: FloatArray, w: Int, h: Int
    ): FloatArray {
        val tensor = OnnxTensor.createTensor(
            s.env, FloatBuffer.wrap(input), longArrayOf(1, 3, h.toLong(), w.toLong())
        )
        tensor.use {
            s.det.run(mapOf(s.detInput to it)).use { result ->
                val flat = flattenFloat(result[0].value)
                require(flat.size == w * h) { "det output size ${flat.size} != ${w * h}" }
                return flat
            }
        }
    }

    /** Rec run: returns the CTC-decoded line for one crop. */
    private fun runRec(
        s: Sessions, input: FloatArray, w: Int
    ): PaddleOcrPostProcess.CtcResult {
        val tensor = OnnxTensor.createTensor(
            s.env, FloatBuffer.wrap(input),
            longArrayOf(1, 3, OssOcrPolicy.REC_HEIGHT.toLong(), w.toLong())
        )
        tensor.use {
            s.rec.run(mapOf(s.recInput to it)).use { result ->
                val flat = flattenFloat(result[0].value)
                val timeSteps = flat.size / s.recNumClasses
                require(timeSteps > 0 && flat.size % s.recNumClasses == 0) {
                    "rec output size ${flat.size} not divisible by ${s.recNumClasses}"
                }
                return PaddleOcrPostProcess.ctcDecode(
                    flat, timeSteps, s.recNumClasses, s.dict
                )
            }
        }
    }

    /**
     * ORT Java returns multi-dim float arrays (float[][][]...);
     * flatten them depth-first to a row-major FloatArray.
     */
    fun flattenFloat(value: Any?): FloatArray {
        if (value == null) return FloatArray(0)
        if (value is FloatArray) return value
        if (value is Number) return floatArrayOf(value.toFloat())
        val cls = value.javaClass
        if (!cls.isArray) return FloatArray(0)
        val len = Array.getLength(value)
        val parts = ArrayList<FloatArray>(len)
        var total = 0
        for (i in 0 until len) {
            val part = flattenFloat(Array.get(value, i))
            parts.add(part)
            total += part.size
        }
        val out = FloatArray(total)
        var at = 0
        for (part in parts) {
            part.copyInto(out, at)
            at += part.size
        }
        return out
    }
}
