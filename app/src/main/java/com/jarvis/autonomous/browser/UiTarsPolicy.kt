package com.jarvis.autonomous.browser

import org.json.JSONObject

/**
 * 1.50.0-PRO (vc 115) — Browser agent P2: UI-TARS EVALUATION
 * (plan §2, §8 P2(c)). This file is the evaluation, not an
 * adoption: no model is bundled, no dependency is added, no
 * network call is made from here.
 *
 * VERDICT: REJECT on-device; DEFER hub-side (API use only).
 *
 * Evidence (verified live 2026-12-09; sources in BUILD_NOTES §2):
 * - UI-TARS-1.5-7B (ByteDance Seed, Apache-2.0, Qwen2.5-VL base,
 *   released 2025-04-17): end-to-end GUI grounding VLM — screenshot
 *   + instruction in, `Thought:` + an action out
 *   (`click(start_box='(x,y)')`, type, scroll, long_press…).
 *   Vendor-reported: 49.6 ScreenSpot-Pro, 27.5 OSWorld for the 7B
 *   (the full 1.5 model scores 61.6 / 42.5 but is NOT publicly
 *   released — only the 7B is downloadable). Independent
 *   aggregators report lower (35.7–39.0 ScreenSpot-Pro), so the
 *   vendor numbers are the ceiling, not the floor. A 2B variant
 *   exists; UI-TARS-2 supersedes the line.
 * - Size: ~8B parameters in the safetensors metadata despite the
 *   "7B" name — ~15 GB in fp16, ~4–5 GB in int4 quantisation.
 *   That is a single-GPU server model. On a phone it does not
 *   fit RAM, does not fit a Wi-Fi-only download budget, and
 *   cannot run per sense round. The 2B variant is still ~4 GB
 *   fp16 — also too big. There is no on-device shape for this
 *   model on this phone.
 * - Fit: the ONLY viable shape is hub-side via an API (the model
 *   card documents vLLM/SGLang OpenAI-compatible serving;
 *   hosted from ~$0.10/1M input tokens). Use-case: a grounding
 *   fallback when DOM + SoM + OCR all fail (canvas, maps, other
 *   apps' screens) — the hub grounds the screenshot, the phone
 *   taps the returned point. That needs a hub endpoint + the
 *   tenant's own key (BYOK — Jarvis never pays for inference) —
 *   follow-up work, not this release.
 * - Coordinate trap (documented so the future wiring does not
 *   re-learn it): UI-TARS outputs coordinates in the RESIZED
 *   image's space (smart_resize, sides multiples of 28), not
 *   the original screenshot's. The request MUST ask for 0–1000
 *   normalised coordinates ([groundingRequestJson] does), and
 *   [parseAction] rejects anything outside 0–1000.
 *
 * What this file DOES ship: the hub-side grounding request
 * contract and the strict action parser, so the future hub
 * endpoint plugs in without changing the agent.
 */
object UiTarsPolicy {

    /** The verdict. REJECT on-device; hub-side API use is DEFERRED, not built. */
    const val VERDICT: String = "REJECT_ON_DEVICE"

    /** Model + evidence constants (the numbers the verdict rests on). */
    const val MODEL_ID: String = "ByteDance-Seed/UI-TARS-1.5-7B"
    const val LICENSE: String = "Apache-2.0"
    const val PARAMS_BILLIONS: Int = 8
    const val SCREENSPOT_PRO_VENDOR: Double = 49.6
    const val OSWORLD_VENDOR: Double = 27.5
    const val ESTIMATED_FP16_GB: Int = 15
    const val ESTIMATED_INT4_GB: Int = 5

    /** The only action this release parses: a grounded click. */
    data class GroundedAction(val action: String, val x: Int, val y: Int)

    /** On-device use is refused: ~8B parameters do not fit this phone. */
    fun shouldUseOnDevice(): Boolean = false

    /**
     * The hub-side grounding request: instruction + screencap, with
     * the model told to return 0–1000 normalised coordinates (see
     * the coordinate trap in the file doc). The phone sends pixels
     * + one instruction — never page text, never cookies.
     */
    fun groundingRequestJson(instruction: String, imageBase64: String): JSONObject? {
        if (instruction.isBlank() || imageBase64.isBlank()) return null
        return JSONObject().apply {
            put("model", MODEL_ID)
            put("instruction", instruction.trim())
            put("image_base64", imageBase64)
            put("coordinate_space", "0-1000")
            put("template", "GROUNDING")
        }
    }

    /**
     * Strict parse of a UI-TARS action reply: an optional
     * `Thought:` line, then exactly one action. This release
     * accepts ONLY `click(start_box='(x,y)')` — type/scroll/
     * long_press/wait replies are null (the agent already has
     * those actions from its own step language; a hub grounding
     * call exists to FIND a point, not to plan). Coordinates
     * must be 0–1000; anything else is null, never clamped.
     */
    fun parseAction(raw: String): GroundedAction? {
        if (raw.isBlank()) return null
        val m = Regex(
            """click\s*\(\s*start_box\s*=\s*'\(\s*(\d+)\s*,\s*(\d+)\s*\)'\s*\)""",
            RegexOption.IGNORE_CASE
        ).find(raw) ?: return null
        val x = m.groupValues[1].toIntOrNull() ?: return null
        val y = m.groupValues[2].toIntOrNull() ?: return null
        if (!BrowserVision.isValidCoord(x) || !BrowserVision.isValidCoord(y)) return null
        return GroundedAction("click", x, y)
    }
}
