package com.jarvis.autonomous.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.46.0 (Memory M3 — OSS OCR): the A/B record — one image read by
 * every ready OCR engine, side by side, with timings and the
 * line-overlap of each OSS engine against ML Kit (the shipped
 * baseline). This record is the evidence the plan demands BEFORE
 * ML Kit may be removed: ML Kit stays until a later release's A/B
 * run shows OSS equal-or-better. Records live in
 * filesDir/oss-ocr-ab/ (cap 20, oldest first) and are shown in the
 * Trained Jarvis tab's OCR card. Pure except org.json (present in
 * the harness classpath, same as production's android org.json).
 */
data class OssOcrAbEngineResult(
    val engine: OcrEngineKind,
    val text: String,
    val msTaken: Long,
    val confidence: Int = -1,
    val ready: Boolean = true,
    val error: String? = null,
    /** Line-overlap vs the ML Kit text in the same record (0..1, -1 = n/a). */
    val overlapVsMlKit: Double = -1.0
)

data class OssOcrAbRecord(
    val createdAtMs: Long,
    val imageLabel: String,
    val results: List<OssOcrAbEngineResult>
) {
    fun mlKitText(): String =
        results.firstOrNull { it.engine == OcrEngineKind.MLKIT }?.text.orEmpty()

    /** Human-readable card text (also what the COPY button copies). */
    fun formatForDisplay(): String {
        val sb = StringBuilder()
        sb.append("OCR A/B — $imageLabel\n")
        for (r in results) {
            sb.append("\n[${r.engine.displayName}] ")
            if (!r.ready) {
                sb.append("model nahi hai")
            } else if (r.error != null) {
                sb.append("FAIL: ${r.error}")
            } else {
                sb.append("${r.text.length} akshar, ${r.msTaken} ms")
                if (r.confidence >= 0) sb.append(", confidence ${r.confidence}%")
                if (r.overlapVsMlKit >= 0 && r.engine != OcrEngineKind.MLKIT) {
                    sb.append(", ML Kit se milaan ${(r.overlapVsMlKit * 100).toInt()}%")
                }
                sb.append("\n${r.text.take(OssOcrPolicy.AB_TEXT_PREVIEW_CHARS)}")
            }
            sb.append("\n")
        }
        return sb.toString().trim()
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("createdAtMs", createdAtMs)
        put("imageLabel", imageLabel)
        val arr = JSONArray()
        for (r in results) {
            arr.put(JSONObject().apply {
                put("engine", r.engine.name)
                put("text", r.text)
                put("msTaken", r.msTaken)
                put("confidence", r.confidence)
                put("ready", r.ready)
                if (r.error != null) put("error", r.error)
                put("overlapVsMlKit", r.overlapVsMlKit)
            })
        }
        put("results", arr)
    }

    companion object {
        fun fromJson(json: JSONObject): OssOcrAbRecord? = runCatching {
            val results = ArrayList<OssOcrAbEngineResult>()
            val arr = json.optJSONArray("results") ?: return@runCatching null
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val kind = runCatching { OcrEngineKind.valueOf(o.optString("engine")) }
                    .getOrNull() ?: continue
                results.add(
                    OssOcrAbEngineResult(
                        engine = kind,
                        text = o.optString("text", ""),
                        msTaken = o.optLong("msTaken", 0L),
                        confidence = o.optInt("confidence", -1),
                        ready = o.optBoolean("ready", true),
                        error = if (o.has("error")) o.optString("error") else null,
                        overlapVsMlKit = o.optDouble("overlapVsMlKit", -1.0)
                    )
                )
            }
            OssOcrAbRecord(
                createdAtMs = json.optLong("createdAtMs", 0L),
                imageLabel = json.optString("imageLabel", ""),
                results = results
            )
        }.getOrNull()
    }
}
