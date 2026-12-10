package com.jarvis.autonomous.data

import android.content.Context
import java.io.File

/**
 * 1.46.0 (Memory M3 — OSS OCR): routes one image to the OCR engine
 * the user's mode asks for, and runs the A/B comparison (every ready
 * engine, side by side) whose record is the proof the plan demands
 * before ML Kit may ever be removed.
 *
 * Modes (pref `oss_ocr_mode`, default "mlkit" — ML Kit stays the
 * shipped OCR in this release): ML Kit / Tesseract / PaddleOCR /
 * AUTO (PaddleOCR if ready, else Tesseract if ready, else ML Kit).
 * A mode that names an OSS engine whose models are not on the phone
 * yet fails HONESTLY (the engine's readyNote) instead of silently
 * falling back to ML Kit — a silent fallback would hide that the
 * OSS path is not actually running.
 *
 * The coordinator never imports an engine SDK: engines arrive as
 * [OcrEngine]s (real ones built by [getInstance], fakes in tests).
 * Blocking calls — run on Dispatchers.IO. A/B records are plain
 * JSON files under [abDir] (cap [OssOcrPolicy.AB_MAX_RECORDS]).
 */
class OssOcrCoordinator(
    private val engines: Map<OcrEngineKind, OcrEngine>,
    private val abDir: File
) {
    companion object {
        @Volatile
        private var instance: OssOcrCoordinator? = null

        fun getInstance(context: Context): OssOcrCoordinator =
            instance ?: synchronized(this) {
                instance ?: OssOcrCoordinator(
                    mapOf(
                        OcrEngineKind.MLKIT to MlKitOcrEngine(),
                        OcrEngineKind.TESSERACT to
                            TesseractOcrEngine(context.applicationContext),
                        OcrEngineKind.PADDLE to
                            PaddleOcrEngine(context.applicationContext)
                    ),
                    File(context.filesDir, "oss-ocr-ab")
                ).also { instance = it }
            }
    }

    /** Engines that can run right now. */
    fun readyEngines(): Set<OcrEngineKind> =
        engines.filter { it.value.isReady() }.keys

    /** One human-readable readiness line per engine (for the OCR card). */
    fun engineStatus(): Map<OcrEngineKind, String> =
        engines.mapValues { (_, e) ->
            if (e.isReady()) "${e.kind.displayName}: taiyaar" else e.readyNote()
        }

    /**
     * Recognise one image with the mode's engine. Returns the
     * engine's result — including its error — never a silent
     * fallback to another engine.
     */
    fun recognize(
        pixels: IntArray, width: Int, height: Int, mode: OcrMode
    ): OcrEngineResult {
        val kind = OssOcrPolicy.chooseEngine(mode, readyEngines())
            ?: run {
                val wanted = when (mode) {
                    OcrMode.TESSERACT -> OcrEngineKind.TESSERACT
                    OcrMode.PADDLE -> OcrEngineKind.PADDLE
                    else -> OcrEngineKind.MLKIT
                }
                val engine = engines[wanted]
                return OcrEngineResult(
                    engine = wanted,
                    text = "",
                    msTaken = 0,
                    error = engine?.readyNote()
                        ?: "Engine nahi mila."
                )
            }
        val engine = engines[kind]
            ?: return OcrEngineResult(kind, "", 0, error = "Engine nahi mila.")
        return runCatching { engine.recognize(pixels, width, height) }
            .getOrElse { e ->
                OcrEngineResult(
                    engine = kind, text = "", msTaken = 0,
                    error = e.javaClass.simpleName
                )
            }
    }

    /**
     * A/B: run every ready engine on the same pixels (ML Kit first,
     * as the baseline), record timings + line-overlap vs ML Kit,
     * persist the record, and return it. An engine that throws
     * still appears in the record (ready=true, error set) — a
     * missing engine never silently vanishes from the comparison.
     */
    fun abCompare(
        pixels: IntArray, width: Int, height: Int, imageLabel: String
    ): OssOcrAbRecord {
        val order = listOf(
            OcrEngineKind.MLKIT, OcrEngineKind.TESSERACT, OcrEngineKind.PADDLE
        )
        val raw = ArrayList<OssOcrAbEngineResult>()
        for (kind in order) {
            val engine = engines[kind]
            if (engine == null) {
                raw.add(
                    OssOcrAbEngineResult(
                        engine = kind, text = "", msTaken = 0,
                        ready = false, error = "Engine nahi mila."
                    )
                )
                continue
            }
            if (!engine.isReady()) {
                raw.add(
                    OssOcrAbEngineResult(
                        engine = kind, text = "", msTaken = 0,
                        ready = false, error = engine.readyNote()
                    )
                )
                continue
            }
            val r = runCatching { engine.recognize(pixels, width, height) }
                .getOrElse { e ->
                    OcrEngineResult(
                        engine = kind, text = "", msTaken = 0,
                        error = e.javaClass.simpleName
                    )
                }
            raw.add(
                OssOcrAbEngineResult(
                    engine = kind, text = r.text, msTaken = r.msTaken,
                    confidence = r.confidence, ready = true, error = r.error
                )
            )
        }
        val baseline = raw.firstOrNull { it.engine == OcrEngineKind.MLKIT }?.text.orEmpty()
        val withOverlap = raw.map { r ->
            if (r.engine == OcrEngineKind.MLKIT || !r.ready || r.error != null) r
            else r.copy(overlapVsMlKit = OssOcrPolicy.lineOverlap(baseline, r.text))
        }
        val record = OssOcrAbRecord(
            createdAtMs = System.currentTimeMillis(),
            imageLabel = imageLabel,
            results = withOverlap
        )
        saveRecord(record)
        return record
    }

    /** Newest-first A/B records (best-effort; corrupt files skipped). */
    fun listAbRecords(): List<OssOcrAbRecord> {
        val files = runCatching { abDir.listFiles() }.getOrNull() ?: return emptyList()
        return files.filter { it.name.endsWith(".json") }
            .sortedByDescending { it.name }
            .mapNotNull { f ->
                runCatching {
                    OssOcrAbRecord.fromJson(
                        org.json.JSONObject(f.readText(Charsets.UTF_8))
                    )
                }.getOrNull()
            }
    }

    private fun saveRecord(record: OssOcrAbRecord) {
        runCatching {
            abDir.mkdirs()
            val file = File(abDir, "${record.createdAtMs}.json")
            val tmp = File(abDir, "${record.createdAtMs}.tmp")
            tmp.writeText(record.toJson().toString(), Charsets.UTF_8)
            tmp.renameTo(file)
            val files = abDir.listFiles()
                ?.filter { it.name.endsWith(".json") }
                ?.sortedBy { it.name } ?: emptyList()
            if (files.size > OssOcrPolicy.AB_MAX_RECORDS) {
                files.dropLast(OssOcrPolicy.AB_MAX_RECORDS).forEach { it.delete() }
            }
        }
    }
}
