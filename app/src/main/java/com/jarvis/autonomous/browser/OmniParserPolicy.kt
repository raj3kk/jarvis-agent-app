package com.jarvis.autonomous.browser

import org.json.JSONObject

/**
 * 1.50.0-PRO (vc 115) — Browser agent P2: OmniParser v2 EVALUATION
 * (plan §2, §8 P2(b)). This file is the evaluation, not an
 * adoption: no model is bundled, no dependency is added, no
 * network call is made from here.
 *
 * VERDICT: DEFER (hub-side only, not on the phone).
 *
 * Evidence (verified live 2026-12-09; sources in BUILD_NOTES §2):
 * - Pipeline: fine-tuned detector (icon boxes) + fine-tuned
 *   Florence-2-base captioner (what each icon DOES) + OCR for
 *   text. Output = Set-of-Mark numbered boxes + JSON — exactly
 *   the SoM stage P0 built on DOM data.
 * - Accuracy: 39.6 average on ScreenSpot-Pro (Microsoft, v2.0).
 *   Strong for pixels-only grounding — but Jarvis's web pages
 *   HAVE a DOM, and DOM SoM (P0 SOM_JS / P1 SCREEN_MAP_JS) is
 *   exact, not 39.6% — the model only wins where there is NO
 *   DOM: canvas, maps, other apps' screens via Shizuku screencap.
 * - Size: icon_detect ~50 MB; Florence-2-base ~230 MB; the MIT
 *   detector (icon_detect_v3, YOLOv9-E) ~57–117 MB; captioner
 *   ~224 MB + 75 MB embedding. Total ~300–580 MB of weights,
 *   plus ~0.3–2.2 GB peak RAM at inference. Latency 0.6 s/frame
 *   on an A100, 0.8 s on a single RTX 4090 — on a phone CPU/GPU
 *   it is seconds per frame, per sense round.
 * - Licence: code MIT. Weights SPLIT — the original icon_detect
 *   (YOLOv8) is AGPL-3.0 (viral copyleft, a blocker for a
 *   commercial app); icon_detect_v3 (YOLOv9-E) + icon_caption
 *   (Florence-2) are BOTH MIT, so a fully-MIT pipeline exists —
 *   the licence blocker is resolved, the size/latency blocker
 *   is not.
 * - Fit: ONNX on-device is the wrong shape for this phone (the
 *   1.40.0 M1 embedder is 35 MB; OmniParser is 10× that, before
 *   RAM). The right shape is HUB-SIDE: the phone sends the
 *   screencap, the hub runs the pipeline, the phone gets boxes
 *   back. That needs a hub endpoint + a per-frame round trip —
 *   follow-up work, not this release.
 *
 * What this file DOES ship: the hub-side request/response
 * contract ([requestJson]/[parseResponse]) and the prompt text
 * ([somContextText]), so the future hub endpoint plugs in
 * without changing the agent. [shouldUseOnDevice] is false and
 * stays false until the size/latency numbers change.
 */
object OmniParserPolicy {

    /** The verdict. DEFER = hub-side evaluation only, not adopted on-device. */
    const val VERDICT: String = "DEFER"

    /** Model + evidence constants (the numbers the verdict rests on). */
    const val MODEL_VERSION: String = "microsoft/OmniParser-v2.0"
    const val SCREENSPOT_PRO: Double = 39.6
    const val LATENCY_A100_MS: Int = 600
    const val DETECTOR_MB: Int = 50
    const val CAPTIONER_MB: Int = 230
    const val ESTIMATED_TOTAL_MB: Int = 300

    /** The SoM stage caps at 60 elements, same as P0 SOM_JS. */
    const val MAX_ELEMENTS: Int = 60

    data class OmniElement(
        val id: Int,
        val x: Int,
        val y: Int,
        val x2: Int,
        val y2: Int,
        val label: String
    )

    data class OmniResponse(val elements: List<OmniElement>, val modelVersion: String)

    /** On-device use is refused: the weights + RAM do not fit this phone. */
    fun shouldUseOnDevice(): Boolean = false

    /**
     * The hub-side request body: the screencap (base64 JPEG) + the
     * screen size the boxes are normalised against (0–1000).
     * The phone sends pixels only — never page text, never cookies.
     */
    fun requestJson(imageBase64: String, width: Int = 1080, height: Int = 1920): JSONObject? {
        if (imageBase64.isBlank() || width <= 0 || height <= 0) return null
        return JSONObject().apply {
            put("model", MODEL_VERSION)
            put("image_base64", imageBase64)
            put("width", width)
            put("height", height)
        }
    }

    /**
     * Strict parse of the hub response: {"model": "...",
     * "elements": [{"id","x","y","x2","y2","label"}]}. Coordinates
     * are 0–1000 normalised; anything outside, any missing field,
     * or a non-array body is null — a bad parse never becomes a
     * tap. Capped at [MAX_ELEMENTS]; extra elements are dropped,
     * not trusted.
     */
    fun parseResponse(rawJson: String): OmniResponse? {
        return try {
            val obj = JSONObject(rawJson)
            val arr = obj.optJSONArray("elements") ?: return null
            val elements = ArrayList<OmniElement>()
            for (i in 0 until minOf(arr.length(), MAX_ELEMENTS)) {
                val e = arr.optJSONObject(i) ?: return null
                val x = e.optInt("x", -1)
                val y = e.optInt("y", -1)
                val x2 = e.optInt("x2", -1)
                val y2 = e.optInt("y2", -1)
                val label = e.optString("label", "").trim()
                if (!BrowserVision.isValidCoord(x) || !BrowserVision.isValidCoord(y) ||
                    !BrowserVision.isValidCoord(x2) || !BrowserVision.isValidCoord(y2) ||
                    x2 <= x || y2 <= y || label.isEmpty()
                ) return null
                elements.add(OmniElement(e.optInt("id", i), x, y, x2, y2, label))
            }
            OmniResponse(elements, obj.optString("model", MODEL_VERSION))
        } catch (e: Exception) {
            null
        }
    }

    /** Numbered list for the LLM prompt — same shape as P0's somContextText. */
    fun somContextText(elements: List<OmniElement>): String {
        if (elements.isEmpty()) return ""
        return buildString {
            appendLine("Numbered elements on screen (tap by number, never guess coordinates):")
            for (e in elements) {
                appendLine("[${e.id}] ${e.label} at (${e.x},${e.y})-(${e.x2},${e.y2})")
            }
        }.trimEnd()
    }
}
