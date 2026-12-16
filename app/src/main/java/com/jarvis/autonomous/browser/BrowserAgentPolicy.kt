package com.jarvis.autonomous.browser

import com.jarvis.autonomous.agent.BrowserParallelPolicy
import com.jarvis.autonomous.agent.TalkerReplyPolicy
import org.json.JSONArray
import org.json.JSONObject

/**
 * 1.36.8-PRO (vc 90) — the browser agent's rules.
 *
 * Three rules, all pure (zero Android imports) so they
 * unit-test on a plain JVM:
 *
 * 1. SPEAK ONLY WHAT MATTERS. The user ordered it plainly:
 *    "bina user ko bole link na padhe, sirf jo BAAT karne ki
 *    cheez ho Jarvis wahi bole" — do not read links aloud, speak
 *    only what needs speaking. During an autonomous browser task
 *    the driver speaks NOTHING for progress ([SpeakPhase.PROGRESS]
 *    never speaks); it speaks only the final RESULT, a genuine
 *    NEED_INFO question, a BLOCKER, or a CONFIRM. Progress is
 *    written to chat (and the Work tab reads the same task
 *    record) — visible, never spoken. A line that names a link
 *    or URL is mechanic ([isMechanicLine]) and is never spoken
 *    even as a result: the result is shown in chat, the voice
 *    stays silent on links (the speak() choke point enforces the
 *    same rule for every other reply — this policy is the
 *    agent's own half of it).
 *
 * 2. SAFETY GATES STAY. Money/payment, delete/irreversible,
 *    2FA/OTP, and captcha still need the user — the agent never
 *    pays, never deletes, never submits a payment form, never
 *    fills an OTP field, never solves a captcha. [requiresUser]
 *    is the single check the driver calls before executing a
 *    step; a gated step parks with a NEED_INFO question instead
 *    of executing.
 *
 * 3. THE STEP LANGUAGE. [BrowserAgentStep] is the small JSON the
 *    model returns for one agent step ([parseStep] validates it
 *    strictly — unknown action or missing field = null, never a
 *    guessed step). [stepToJobJson] converts an agent step into
 *    a JarvisJobEngine step, so the agent reuses the proven
 *    engine instead of a second executor.
 *
 * The catalog follow-up: the cookies steps below make
 * `cat-browser-cookies` executable (skills audit 0031 §3.1) —
 * the catalog row itself is a server-side step that follows
 * once this executor lands; it is NOT added here.
 *
 * 1.36.13-PRO (vc 95) — vision actions. The agent now SEES the
 * page (a screenshot rides with the sense round), so it can act
 * on what the text inventory cannot name: `tap_xy` taps a point
 * in the screenshot's 0-1000 coordinate space (icons, canvas,
 * sliders, map pins — a real MotionEvent tap, not a JS click),
 * `swipe` drags (carousels, sliders, maps — a real touch drag),
 * `copy` / `paste` move text through the clipboard. Coordinates
 * are validated 0-1000 here ([BrowserVision.isValidCoord]) and
 * again in the engine — a model coordinate outside the space
 * never becomes a tap. These are ordinary interaction, not
 * gated by themselves; the payment / destructive / OTP gates
 * above still own the dangerous cases (and the page-level OTP
 * gate parks before any step on an OTP page).
 */
object BrowserAgentPolicy {

    /** Hard cap on sense→plan→act rounds per autonomous task. */
    const val MAX_AGENT_STEPS = 12

    /** Driver deadline — the outer 15-min watchdog owns the task, this leaves margin. */
    const val AGENT_DEADLINE_MS = 12 * 60 * 1000L

    /** The actions the agent's model may emit (parseStep allowlist). */
    val AGENT_ACTIONS = setOf(
        "goto", "click_link", "fill_form", "type", "extract",
        "cookies_count", "cookies_clear", "done", "need_info",
        // 1.36.13 (vc 95): vision actions — tap_xy / swipe / copy /
        // paste. Coordinates are 0-1000 in the screenshot's space.
        "tap_xy", "swipe", "copy", "paste",
        // 1.36.16 (Audit 1 L4): two-finger pinch (zoom) and long
        // press (context menus / text selection) — the two gestures
        // the single-finger set could not express.
        "pinch", "long_press",
        // 1.41.0 (vc 106): tap_element — tap a NUMBERED element from
        // the SoM list (BrowserVision) instead of guessing
        // coordinates. The engine re-collects the inventory at act
        // time, so a stale number can never be tapped.
        "tap_element",
        // 1.44.0 (Browser agent P1): `batch` (one LLM call, several
        // actions) and `fan_out` (parallel background tabs for
        // independent sub-tasks). Both are driver-handled — see
        // stepToJobJson (null) and BrowserBatchPolicy /
        // BrowserParallelPolicy for the fail-closed rules.
        "batch", "fan_out",
        // 1.50.0 (vc 115): cross-tab synthesis — read 2-4 tabs and
        // build one comparison (the driver handles it; there is no
        // JobEngine step for it). Headless upload — upload a
        // PRE-STAGED file (Downloads/Jarvis) with no picker.
        "compare_tabs", "upload_file",
        // 2.1.0 F-23: form ke hisse agent bhasha me — JobEngine
        // me pehle se the, model ko milte nahi the.
        "select", "check", "click_selector", "scroll", "download"
    )

    // ---- 1. Speak rule -----------------------------------------

    enum class SpeakPhase { PROGRESS, RESULT, NEED_INFO, BLOCKER, CONFIRM }

    /** Progress is never spoken. Everything else is. */
    fun shouldSpeak(phase: SpeakPhase): Boolean = phase != SpeakPhase.PROGRESS

    /**
     * True when a line names a link/URL or an internal mechanism —
     * never spoken, even as a result. Delegates to the speak()
     * choke point's filter so the two can never drift apart.
     */
    fun isMechanicLine(text: String): Boolean = TalkerReplyPolicy.isInternalLine(text)

    // ---- 2. Safety gates ---------------------------------------

    /**
     * 1.36.18 (Unrestricted U7): narrowed payment words. The old
     * list matched SUBSTRINGS ("price", "amount", "order") — a
     * goal like "order track karo" or a form field "max price"
     * parked the agent as a payment. "price" / "amount" / "order"
     * describe DATA, not a payment action, so they are gone.
     * What remains are payment COMMIT words, matched on WORD
     * boundaries (so "pay" no longer fires on "payal", "card"
     * no longer fires on "cardamom"): pay/payment, card number,
     * CVV, UPI, buy/purchase, checkout, bill/billing, paisa.
     * The gate still only applies to fill_form + submit (see
     * [requiresUserForStep]) — reading a price never parks.
     */
    private val PAYMENT_WORDS_REGEX = Regex(
        "\\b(pay|payment|card|cvv|upi|buy|purchase|checkout|paisa|paise|bill|billing)\\b",
        RegexOption.IGNORE_CASE
    )

    private val DESTRUCTIVE_WORDS = listOf(
        "delete", "remove", "hatana", "hatao", "cancel order", "close account"
    )
    private val OTP_WORDS = listOf("otp", "one-time", "verification code", "verify code")

    fun isPaymentText(text: String): Boolean {
        return PAYMENT_WORDS_REGEX.containsMatchIn(text.lowercase())
    }

    fun isDestructiveText(text: String): Boolean {
        val lower = text.lowercase()
        return DESTRUCTIVE_WORDS.any { lower.contains(it) }
    }

    /** True when a form field asks for a one-time code. */
    fun isOtpField(field: InventoryField): Boolean {
        val hay = (field.label + " " + field.name + " " + field.placeholder + " " + field.id + " " + field.type).lowercase()
        return OTP_WORDS.any { hay.contains(it) }
    }

    /**
     * True when any form on the page asks for a one-time code.
     * Hidden fields are skipped: they are CSRF tokens / session
     * fields, never an OTP a human would type (and the fill_form
     * step never fills hidden fields). 1.36.11.
     */
    fun hasOtpField(inventory: PageInventory): Boolean =
        inventory.forms.any { form -> form.fields.any { !it.hidden && isOtpField(it) } }

    /**
     * True when this agent step must NOT execute without the user:
     * a need_info step (by definition), a submit that pays or
     * destroys, or a form fill that touches an OTP field. The
     * driver parks with a NEED_INFO question instead of executing.
     * Captcha is checked separately (browse status CAPTCHA) — the
     * agent never solves one.
     */
    fun requiresUserForStep(step: BrowserAgentStep, goal: String = ""): Boolean {
        if (step.action == "need_info") return true
        if (step.action == "fill_form" && step.submit) {
            val hay = goal + " " + step.fields.joinToString(" ") { it.match }
            if (isPaymentText(hay) || isDestructiveText(hay)) return true
        }
        return false
    }

    /** True when the page itself needs the user (OTP field present). */
    fun requiresUserForPage(inventory: PageInventory): Boolean = hasOtpField(inventory)

    // ---- 3. Step language --------------------------------------

    data class FieldValue(val match: String, val value: String)

    data class BrowserAgentStep(
        val action: String,
        val linkIndex: Int = -1,
        val linkText: String = "",
        val url: String = "",
        val selector: String = "",
        val text: String = "",
        val fields: List<FieldValue> = emptyList(),
        val submit: Boolean = false,
        val key: String = "",
        val code: String = "",
        val result: String = "",
        val question: String = "",
        // 1.36.13 (vc 95): vision coordinates (0-1000 in the
        // screenshot's space) and swipe direction. -1 = absent.
        val x: Int = -1,
        val y: Int = -1,
        val x2: Int = -1,
        val y2: Int = -1,
        val direction: String = "",
        // 1.36.16 (Audit 1 L4): pinch target scale (> 1 zoom in,
        // < 1 zoom out; 1.0 = no-op, rejected by parseStep).
        val scale: Double = 1.0,
        // 1.41.0 (vc 106): SoM element number (tap_element) — the
        // id from the numbered element list. -1 = absent.
        val element: Int = -1,
        // 1.44.0 (Browser agent P1): a validated `batch` step's
        // sub-steps, and a validated `fan_out` step's sub-tasks.
        // Empty for every other action.
        val batchSteps: List<BrowserAgentStep> = emptyList(),
        val fanOutTasks: List<BrowserParallelPolicy.FanOutTask> = emptyList(),
        // 1.50.0 (vc 115): compare_tabs — the URLs to read (2-4)
        // + the question the comparison answers; upload_file —
        // the staged file (bare name in Downloads/Jarvis, or a
        // path under it) + the file input's selector.
        val urls: List<String> = emptyList(),
        val file: String = "",
        // 2.1.0 F-23: select value / check checked / scroll to.
        val value: String = "",
        val checked: Boolean = true,
        val scrollTo: String = ""
    )

    /**
     * Strict parse of one agent-step JSON. Returns null on
     * malformed JSON, an unknown action, or a missing required
     * field — the driver parks honestly instead of guessing.
     * Required per action: goto → url; click_link → index or
     * text; fill_form → fields (≥1 with match; value may be blank for remembered details); type →
     * selector + text; extract → key + code; cookies_count /
     * cookies_clear → url; done → result; need_info → question.
     */
    fun parseStep(rawJson: String): BrowserAgentStep? {
        return try {
            val obj = JSONObject(rawJson)
            val action = obj.optString("action", "").trim()
            if (action !in AGENT_ACTIONS) return null
            when (action) {
                "goto" -> {
                    val url = obj.optString("url", "").trim()
                    if (url.isEmpty()) return null
                    BrowserAgentStep(action = action, url = url)
                }
                "click_link" -> {
                    val index = obj.optInt("index", -1)
                    val text = obj.optString("text", "").trim()
                    if (index < 0 && text.isEmpty()) return null
                    BrowserAgentStep(action = action, linkIndex = index, linkText = text)
                }
                "fill_form" -> {
                    val arr = obj.optJSONArray("fields") ?: return null
                    val fields = ArrayList<FieldValue>()
                    for (i in 0 until arr.length()) {
                        val f = arr.optJSONObject(i) ?: return null
                        val match = f.optString("match", "").trim()
                        val value = f.optString("value", "")
                        // Samajhdar P2: blank value is allowed —
                        // Jarvis fills remembered details from the
                        // FieldStore deterministically (JobEngine
                        // resolveFillFields). Match is still required.
                        if (match.isEmpty()) return null
                        fields.add(FieldValue(match, value))
                    }
                    if (fields.isEmpty()) return null
                    BrowserAgentStep(action = action, fields = fields, submit = obj.optBoolean("submit", false))
                }
                "type" -> {
                    val selector = obj.optString("selector", "").trim()
                    val text = obj.optString("text", "")
                    if (selector.isEmpty() || !obj.has("text")) return null
                    BrowserAgentStep(action = action, selector = selector, text = text)
                }
                "extract" -> {
                    val key = obj.optString("key", "").trim()
                    val code = obj.optString("code", "").trim()
                    if (key.isEmpty() || code.isEmpty()) return null
                    BrowserAgentStep(action = action, key = key, code = code)
                }
                "cookies_count", "cookies_clear" -> {
                    val url = obj.optString("url", "").trim()
                    if (url.isEmpty()) return null
                    BrowserAgentStep(action = action, url = url)
                }
                // 1.36.13 (vc 95): vision actions. Coordinates are
                // 0-1000 in the screenshot's space — outside the
                // space is a malformed step (null), never a clamped
                // guess: the model must report a point it actually
                // saw. swipe takes either two points or a direction.
                "tap_xy" -> {
                    val x = obj.optInt("x", -1)
                    val y = obj.optInt("y", -1)
                    if (!BrowserVision.isValidCoord(x) || !BrowserVision.isValidCoord(y)) return null
                    BrowserAgentStep(action = action, x = x, y = y)
                }
                "swipe" -> {
                    val direction = obj.optString("direction", "").trim().lowercase()
                    if (direction.isNotBlank()) {
                        if (direction !in setOf("up", "down", "left", "right")) return null
                        BrowserAgentStep(action = action, direction = direction)
                    } else {
                        val x1 = obj.optInt("x1", -1)
                        val y1 = obj.optInt("y1", -1)
                        val x2 = obj.optInt("x2", -1)
                        val y2 = obj.optInt("y2", -1)
                        if (!BrowserVision.isValidCoord(x1) || !BrowserVision.isValidCoord(y1) ||
                            !BrowserVision.isValidCoord(x2) || !BrowserVision.isValidCoord(y2)
                        ) return null
                        if (x1 == x2 && y1 == y2) return null
                        BrowserAgentStep(action = action, x = x1, y = y1, x2 = x2, y2 = y2)
                    }
                }
                "copy" -> {
                    val selector = obj.optString("selector", "").trim()
                    val text = obj.optString("text", "")
                    if (selector.isEmpty() && text.isEmpty()) return null
                    BrowserAgentStep(action = action, selector = selector, text = text)
                }
                // 1.36.16 (Audit 1 L4): pinch — a centre point +
                // a target scale (0.25–4.0; 1.0 is a no-op, so it
                // is rejected); long_press — a point to hold.
                "pinch" -> {
                    val x = obj.optInt("x", -1)
                    val y = obj.optInt("y", -1)
                    if (!BrowserVision.isValidCoord(x) || !BrowserVision.isValidCoord(y)) return null
                    if (!obj.has("scale")) return null
                    val scale = obj.optDouble("scale", 1.0)
                    if (scale.isNaN() || scale < 0.25 || scale > 4.0 || scale == 1.0) return null
                    BrowserAgentStep(action = action, x = x, y = y, scale = scale)
                }
                "long_press" -> {
                    val x = obj.optInt("x", -1)
                    val y = obj.optInt("y", -1)
                    if (!BrowserVision.isValidCoord(x) || !BrowserVision.isValidCoord(y)) return null
                    BrowserAgentStep(action = action, x = x, y = y)
                }
                // 1.41.0 (vc 106): tap_element — the SoM number from
                // the "Elements (numbered)" list. A negative number
                // is a malformed step (null), never a guessed tap.
                "tap_element" -> {
                    val element = obj.optInt("element", -1)
                    if (element < 0) return null
                    BrowserAgentStep(action = action, element = element)
                }
                "paste" -> {
                    // Selector optional — blank pastes into the
                    // focused field (the agent tapped it first).
                    BrowserAgentStep(action = action, selector = obj.optString("selector", "").trim())
                }
                // 1.50.0 (vc 115): compare_tabs — 2-4 distinct
                // http(s) URLs + the question the comparison
                // answers. One tab is a read, not a comparison;
                // more than 4 tabs would blow the tab cap and the
                // sense budget. The driver handles it (no
                // JobEngine step), so stepToJobJson returns null.
                "compare_tabs" -> {
                    val arr = obj.optJSONArray("urls") ?: return null
                    if (arr.length() < CrossTabSynthesisPolicy.MIN_TABS ||
                        arr.length() > CrossTabSynthesisPolicy.MAX_TABS
                    ) return null
                    val urls = ArrayList<String>()
                    for (i in 0 until arr.length()) {
                        val u = arr.optString(i, "").trim()
                        if (!u.startsWith("http://") && !u.startsWith("https://")) return null
                        if (u in urls) return null
                        urls.add(u)
                    }
                    val question = obj.optString("question", "").trim()
                    if (question.isEmpty() || question.length > 500) return null
                    BrowserAgentStep(action = action, urls = urls, question = question)
                }
                // 1.50.0 (vc 115): upload_file — a PRE-STAGED file
                // (bare name in Downloads/Jarvis, or a path under
                // it) + the file input's selector. The staging
                // boundary (HeadlessUploadPolicy) is the consent:
                // the file must already be in Downloads/Jarvis.
                // Uploading is not payment/destructive/OTP, so it
                // is not gated by itself.
                "upload_file" -> {
                    val file = obj.optString("file", "").trim()
                    if (file.isEmpty() || file.length > 500) return null
                    val selector = obj.optString("selector", "input[type=file]").trim()
                    if (selector.isEmpty()) return null
                    BrowserAgentStep(action = action, file = file, selector = selector)
                }
                "select" -> {
                    val selector = obj.optString("selector", "").trim()
                    if (selector.isEmpty() || !obj.has("value")) return null
                    BrowserAgentStep(action = action, selector = selector,
                        value = obj.optString("value", ""))
                }
                "check" -> {
                    val selector = obj.optString("selector", "").trim()
                    if (selector.isEmpty()) return null
                    BrowserAgentStep(action = action, selector = selector,
                        checked = obj.optBoolean("checked", true))
                }
                "click_selector" -> {
                    val selector = obj.optString("selector", "").trim()
                    if (selector.isEmpty()) return null
                    BrowserAgentStep(action = action, selector = selector)
                }
                "scroll" -> {
                    val to = obj.optString("to", "").trim().lowercase()
                    val selector = obj.optString("selector", "").trim()
                    if (to.isEmpty() && selector.isEmpty() &&
                        !obj.has("y") && !obj.has("dy")) return null
                    BrowserAgentStep(action = action, selector = selector,
                        scrollTo = to,
                        y = obj.optInt("y", -1), y2 = obj.optInt("dy", 0))
                }
                "download" -> {
                    val url = obj.optString("url", "").trim()
                    val selector = obj.optString("selector", "").trim()
                    if (url.isEmpty() && selector.isEmpty()) return null
                    BrowserAgentStep(action = action, url = url,
                        selector = selector, key = obj.optString("key", "download"))
                }
                "done" -> {
                    val result = obj.optString("result", "").trim()
                    if (result.isEmpty()) return null
                    BrowserAgentStep(action = action, result = result)
                }
                "need_info" -> {
                    val question = obj.optString("question", "").trim()
                    if (question.isEmpty()) return null
                    BrowserAgentStep(action = action, question = question)
                }
                // 1.44.0 (Browser agent P1): `batch` — one LLM call,
                // several actions. The fail-closed rules live in
                // BrowserBatchPolicy.parseBatch (1..5 sub-steps, no
                // nesting, no terminal/destructive inside, goto
                // only last); a null there is a malformed step.
                "batch" -> {
                    val steps = BrowserBatchPolicy.parseBatch(rawJson) ?: return null
                    BrowserAgentStep(action = action, batchSteps = steps)
                }
                // 1.44.0 (Browser agent P1): `fan_out` — parallel
                // background tabs for independent sub-tasks. The
                // fail-closed rules live in
                // BrowserParallelPolicy.validate (2..3 tasks,
                // distinct http(s) URLs, ≤ 2 per host).
                "fan_out" -> {
                    val arr = obj.optJSONArray("tasks") ?: return null
                    val tasks = ArrayList<BrowserParallelPolicy.FanOutTask>()
                    for (i in 0 until arr.length()) {
                        val t = arr.optJSONObject(i) ?: return null
                        tasks.add(
                            BrowserParallelPolicy.FanOutTask(
                                goal = t.optString("goal", "").trim(),
                                url = t.optString("url", "").trim()
                            )
                        )
                    }
                    val valid = BrowserParallelPolicy.validate(tasks) ?: return null
                    BrowserAgentStep(action = action, fanOutTasks = valid)
                }
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Convert an agent step into a JarvisJobEngine step JSON.
     * Null for `done` / `need_info` (terminal — no engine step)
     * and for `batch` / `fan_out` (1.44.0: the DRIVER handles
     * them separately — a batch runs its sub-steps in one
     * JobEngine run, a fan_out fans out to parallel sub-tasks;
     * there is no single job step for either).
     * The engine's `validateSteps` still owns the final check.
     */
    fun stepToJobJson(step: BrowserAgentStep): JSONObject? {
        return when (step.action) {
            "goto" -> JSONObject().apply {
                put("action", "goto"); put("url", step.url)
            }
            "click_link" -> JSONObject().apply {
                put("action", "click_link")
                if (step.linkIndex >= 0) put("index", step.linkIndex)
                if (step.linkText.isNotBlank()) put("text", step.linkText)
            }
            "fill_form" -> JSONObject().apply {
                put("action", "fill_form")
                put(
                    "fields", JSONArray().apply {
                        for (f in step.fields) {
                            put(JSONObject().apply { put("match", f.match); put("value", f.value) })
                        }
                    }
                )
                put("submit", step.submit)
            }
            "type" -> JSONObject().apply {
                put("action", "type"); put("selector", step.selector); put("text", step.text)
            }
            "extract" -> JSONObject().apply {
                put("action", "extract"); put("key", step.key); put("code", step.code)
            }
            "cookies_count" -> JSONObject().apply {
                put("action", "cookies_count"); put("url", step.url)
            }
            "cookies_clear" -> JSONObject().apply {
                put("action", "cookies_clear"); put("url", step.url)
            }
            // 1.36.13 (vc 95): vision actions — the engine owns
            // the MotionEvent / clipboard work.
            "tap_xy" -> JSONObject().apply {
                put("action", "tap_xy"); put("x", step.x); put("y", step.y)
            }
            // 1.36.16 (Audit 1 L4): pinch + long_press.
            "pinch" -> JSONObject().apply {
                put("action", "pinch"); put("x", step.x); put("y", step.y); put("scale", step.scale)
            }
            "long_press" -> JSONObject().apply {
                put("action", "long_press"); put("x", step.x); put("y", step.y)
            }
            // 1.41.0 (vc 106): tap_element — the engine re-collects
            // the SoM inventory at act time (the re-read).
            "tap_element" -> JSONObject().apply {
                put("action", "tap_element"); put("element", step.element)
            }
            "swipe" -> JSONObject().apply {
                put("action", "swipe")
                if (step.direction.isNotBlank()) put("direction", step.direction)
                else {
                    put("x1", step.x); put("y1", step.y)
                    put("x2", step.x2); put("y2", step.y2)
                }
            }
            "copy" -> JSONObject().apply {
                put("action", "copy")
                if (step.selector.isNotBlank()) put("selector", step.selector)
                if (step.text.isNotEmpty()) put("text", step.text)
            }
            "paste" -> JSONObject().apply {
                put("action", "paste")
                if (step.selector.isNotBlank()) put("selector", step.selector)
            }
            // 1.50.0 (vc 115): compare_tabs is driver-handled
            // (null — the driver opens the tabs itself, no
            // JobEngine step exists for it). upload_file maps to
            // the engine's upload_staged step (pre-staged file,
            // no picker — headless or foreground alike).
            "upload_file" -> JSONObject().apply {
                put("action", "upload_staged")
                put("file", step.file)
                put("selector", step.selector)
            }
            "select" -> JSONObject().apply {
                put("action", "select"); put("selector", step.selector)
                put("value", step.value)
            }
            "check" -> JSONObject().apply {
                put("action", "check"); put("selector", step.selector)
                put("checked", step.checked)
            }
            "click_selector" -> JSONObject().apply {
                put("action", "click_selector"); put("selector", step.selector)
            }
            "scroll" -> JSONObject().apply {
                put("action", "scroll")
                if (step.scrollTo.isNotBlank()) put("to", step.scrollTo)
                if (step.selector.isNotBlank()) put("selector", step.selector)
                if (step.y >= 0) put("y", step.y)
                if (step.y2 != 0) put("dy", step.y2)
            }
            "download" -> JSONObject().apply {
                put("action", "download")
                if (step.url.isNotBlank()) put("url", step.url)
                if (step.selector.isNotBlank()) put("selector", step.selector)
                put("key", step.key.ifBlank { "download" })
            }
            else -> null
        }
    }
}
