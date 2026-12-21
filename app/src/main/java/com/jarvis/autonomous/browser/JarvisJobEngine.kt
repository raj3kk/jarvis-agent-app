package com.jarvis.autonomous.browser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.webkit.JavascriptInterface
import android.webkit.URLUtil
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.FileProvider
import com.jarvis.autonomous.cafe.CafeCaseStore
import com.jarvis.autonomous.cafe.CafeFillResolver
import com.jarvis.autonomous.cafe.CafePortalPolicy
import com.jarvis.autonomous.cafe.CafeStatus
import com.jarvis.autonomous.data.FieldFillPolicy
import com.jarvis.autonomous.data.FieldStore
import com.jarvis.autonomous.data.FileFieldStorage
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import wendu.dsbridge.DWebView
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 2.4.4 G4: captcha marker ek hi soochi — JobEngine aur
 * BrowserScreen dono yahi JS chalate hain. Purani JobEngine
 * soochi me slider/geetest nahi tha, headless job me slider
 * captcha "none" ban ke kaam aage badh jata tha (fail-open).
 * Captcha242 HITS se mel: turnstile/recaptcha/hcaptcha/
 * geetest/slider/text/unknown. Detect hi, solve kabhi nahi.
 */
internal object JobCaptcha244 {
    val JS = """
        (function(){var d=document;function q(s){try{return !!d.querySelector(s)}catch(e){return false}}
        if(q('iframe[src*="challenges.cloudflare.com"],[class*="cf-turnstile"]'))return 'turnstile';
        if(q('iframe[src*="recaptcha"],.g-recaptcha'))return 'recaptcha';
        if(q('iframe[src*="hcaptcha"],.h-captcha'))return 'hcaptcha';
        if(q('iframe[src*="geetest"],[class*="geetest"]'))return 'geetest';
        if(q('[class*="slider-captcha"],[class*="slide-verify"],[class*="captcha-slider"],[id*="slider-captcha"]'))return 'slider';
        if(q('img[src*="captcha"],input[name*="captcha"],input[id*="captcha"]'))return 'text';
        if(q('[data-sitekey]'))return 'unknown';return 'none';})()
    """.trimIndent()

    /** Marker soochi puri hai ya nahi. 2.4.6 sach seema:
     * ye edit-guard hai, runtime jaanch nahi — JS const hai,
     * caller hamesha true dega; asal jaanch test me hai.
     * Caller-dead ghata ka daava isse nahi banta. */
    fun markersThik(js: String): Boolean =
        listOf("'turnstile'", "'recaptcha'", "'hcaptcha'",
            "'geetest'", "'slider'", "'text'", "'unknown'",
            "'none'", "slider-captcha", "slide-verify",
            "captcha-slider").all { js.contains(it) }
}

/**
 * 2.4.4 P16 pure faisla: bahari tab profile job se mel.
 * Jaanch-fail (null) / ajnabee job profile / guest job
 * default-login jar par / login job guest jar par = band.
 * Login job default jar (multi nahi, ek jar) chalega.
 */
internal object BahariTab244 {
    fun chale(jobProfile: String, asalTabProfile: String?): Boolean {
        if (!EkStrip236.validProfile(jobProfile)) return false
        val asal = asalTabProfile ?: return false
        return asal == jobProfile ||
            (jobProfile == EkStrip236.LOGIN_PROFILE && asal == "default")
    }

    fun sachLine(jobProfile: String, asalTabProfile: String?): String =
        "profile takraav: tab '${asalTabProfile ?: "jaanch-fail"}' " +
            "profile par hai, job '$jobProfile' mang raha hai — " +
            "guest/login ghulne nahi dunga bhai"
}

/**
 * 1.15.0-PRO (redesign R0) — WhopClip-style browser job engine on the
 * stock Android System WebView. Replicates WhopClip `JobEngine.kt`
 * (441 lines) + the AutoClip evolutions, adapted to Jarvis:
 *
 * - Engine: one [WebView] per job (headless, application context) or a
 *   caller-supplied Activity-hosted WebView (file-picker steps only).
 * - Channel: **DSBridge (MIT, wendux/DSBridge-Android)** — `DWebView` +
 *   `addJavascriptObject` (ONE method, `onResult`) + `evaluateJavascript`.
 *   The page-side half (`dsbridge.js` v3.1.3, MIT) is vendored in
 *   `app/src/main/assets/` and injected into each loaded page, so page
 *   JS calls `dsBridge.call("JarvisBridge.onResult", ...)` — no CDN load
 *   at runtime. There is no native-messaging port to die silently (the
 *   Gecko failure mode): JS throws come back as `{__err}`, a missing
 *   callback is a 20 s `JobFailed("js timeout")`. Do NOT add a second
 *   bridge implementation (lzyzsd/JsBridge is the documented backup,
 *   not a parallel bridge).
 * - Step language (JSON `steps[]`, from the Executor's BROWSER_JOB
 *   step): goto / wait / wait_text / assert_text / click_text
 *   (text-matched, never selectors) / type (execCommand insertText +
 *   bubbling input event) / js / extract / screenshot / upload /
 *   download (direct URL via DownloadManager, or click a selector
 *   and await the engine WebView's DownloadListener) / scroll /
 *   select / click_selector / check (1.30.0 Batch 2 — G3/G5).
 * - Resume (W9, 1.30.0): after a kill, ONLY a completed `goto`
 *   replays (a fresh WebView has no page); every other completed
 *   step is skipped, never re-executed — no double-submit.
 * - Desktop mode by default ([JarvisBrowserSetup]); renderer death is
 *   a `JobFailed("renderer_gone")`, never an app crash; camera/mic/
 *   geolocation are silently denied.
 * - Login truth is cookie-based ([JarvisCookieLogin]): a job may name
 *   `login_url` + `login_cookies`; a missing session fails fast as
 *   `session_expired` (first-class outcome — the Executor parks the
 *   plan and the user re-logs in). Cookies themselves never leave the
 *   device.
 * - Captcha is a first-class FAILURE (`captcha:<kind>` — human assist
 *   needed). D3 lock stands: this engine never auto-solves a captcha.
 * - Screenshot-as-evidence: `WebView.draw(canvas)` frames to
 *   `cacheDir/jarvis-frames/`, 480 px max width (the AutoClip OOM
 *   lesson — 1920x1080 bitmaps every few seconds OOM the process).
 *   `screenshot` with `upload:true` fails honestly in 1.15.0 — there
 *   is no hub `/api/frames` endpoint yet (R1); the local path is the
 *   evidence.
 * - Upload needs the app open: headless runs throw
 *   `needs_foreground` immediately (fail-fast, never a silent 90 s
 *   wait); foreground runs arm [JarvisUploadBridge], click the file
 *   input, and await the host's picker signal (R3 wires the host).
 *
 * Improvements over WhopClip (plan §3.2): `evalJs` is coroutine +
 * timeout (no raw-Thread 100 ms busy-poll — the bridge resumes the
 * continuation by id, a late result from a timed-out eval is dropped);
 * `run()` is serialised by a [Mutex] (one job per engine instance);
 * steps are validated BEFORE any WebView is created (fail fast).
 *
 * Result contract — `run()` returns
 * `{"ok":true,"steps":N,"finalUrl":"...","extract":{...},"frames":[...]}`.
 * (Before the step-persistence fix it returned the bare `extracted`
 * object, so the executor's finalUrl/extract reads were always empty.)
 *
 * Background (requirement (c), refined 2026-11-23 ~13:00 IST): the
 * engine runs inside the foreground service, so a job keeps running
 * while the user watches the app AND after the Activity dies — the
 * plan is persisted (AgentPlanStore) and the WorkManager backstop
 * (JarvisBackstopWorker, 15-min) re-starts the service when a plan is
 * unfinished. Per-step persistence ([JarvisBrowserJobStore]) means a
 * kill mid-job resumes from the next unfinished step (replaying from
 * the last completed goto, since a fresh WebView has no page) instead
 * of restarting the job — and the plan evidence is on disk, so the
 * result is visible when the user reopens the app. HONEST LIMIT: a
 * WebView cannot be driven with the app fully closed (Android needs
 * a foreground Activity; Vivo kills background aggressively) — the
 * backstop is the free alternative (work resumes in steps), not a
 * guarantee of headless driving. Do NOT claim background driving
 * works until phone test B-T13 proves it.
 *
 * Network (requirement (a)): the WebView uses the PHONE'S OWN
 * network directly — no proxy, no hub routing for browsing. Page
 * traffic never touches the hub (no proxy is configured anywhere in
 * the app; the browser package makes zero hub calls). The hub is
 * contacted only for LLM/plans, licence and cron APIs — never for
 * page content.
 *
 * DON'Ts (kept): no Whop/IG-specific code (service names, login URLs,
 * cookie-name lists, campaign templates, `__usProxy` relay, coins);
 * no server-side session-cookie store; no captcha auto-solve.
 */
class JarvisJobEngine(private val ctx: Context) {

    private val TAG = "JarvisJobEngine"

    // 1.45.0 (M2): the on-device FieldStore, for the deterministic
    // fill_form lookup (lazy — built only when a job actually runs a
    // fill). Same file as the engine/UI instances (no in-memory
    // cache, so all instances see the same data). NEVER hub-synced.
    private val fieldStore: FieldStore by lazy {
        FieldStore(FileFieldStorage(ctx.applicationContext))
    }

    class JobFailed(msg: String) : Exception(msg)

    companion object {
        /** In-memory tracker of the currently running job, for the Live tab (R3 reads it). */
        @Volatile
        private var currentJobDesc: String? = null

        fun setCurrentJob(desc: String?) {
            currentJobDesc = desc
        }

        fun currentJobInfo(): String? = currentJobDesc

        /** Actions the step language accepts. Unknown actions fail the job, never skip. */
        val ACTIONS = setOf(
            "goto", "wait", "wait_text", "assert_text", "click_text",
            "type", "js", "extract", "screenshot", "upload",
            "download", "scroll", "select", "click_selector", "check",
            // 1.36.8 (vc 90): autonomous browser agent — link/form/
            // cookie steps. `list_links` reads the page inventory's
            // links; `click_link` clicks by inventory index or text;
            // `fill_form` fills a whole form in one step; the cookie
            // steps wire JarvisCookieLogin to the agent (audit 0031
            // §3.1 — previously only the manual Cookies dialog).
            "list_links", "click_link", "fill_form",
            "cookies_count", "cookies_clear",
            // 1.36.13 (vc 95): vision actions — a real MotionEvent
            // tap at screenshot coordinates, a real touch drag,
            // and clipboard copy/paste. tap_xy / swipe are the
            // agent's answer to elements JS clicks cannot reach
            // (icons, canvas, sliders, maps); copy/paste move text
            // through the clipboard (no new permission).
            // 1.36.16 (Audit 1 L4): pinch (two-finger zoom) and
            // long_press (hold for context menus / selection).
            "tap_xy", "swipe", "copy", "paste", "pinch", "long_press",
            // 1.41.0 (vc 106): SoM — tap a NUMBERED element (the
            // engine re-collects the inventory at act time) and
            // list the page's numbered elements into `extract`.
            "tap_element", "list_elements",
            // 1.50.0 (vc 115): headless upload via a pre-staged
            // file (no picker — the file must already be in
            // Downloads/Jarvis; HeadlessUploadPolicy owns the
            // boundary). The old "upload" step keeps its
            // foreground-picker behaviour.
            "upload_staged",
            // 1.50.0 (vc 115): virtual-display spike probe as a
            // job step — the probe is runnable on the phone
            // through the normal job path, no UI change; the
            // result lands in `extracted` under `key`.
            "probe_virtual_display"
        )

        /**
         * Validates a steps array BEFORE any WebView is created — a bad
         * job fails fast with a named reason instead of dying mid-run.
         * Pure (no Android calls) — covered by unit tests.
         *
         * @param requireGotoFirst when true (headless jobs — the only
         *   R0 caller), step 0 must be `goto`: a fresh WebView has no
         *   page, and the resume rule replays from the last completed
         *   goto, so a job with no goto has nothing to restore from.
         *   A future foreground-host caller (R3, page already open)
         *   passes false.
         * @param requireAssertion 1.31.0 (P4.1): when true, a
         *   non-empty job must contain at least one `wait_text` /
         *   `assert_text` step — a job that only navigates/clicks
         *   proves nothing and must not report DONE on dispatch
         *   alone. Defaults false so the validator's other rules
         *   keep their existing tests; every real BROWSER_JOB path
         *   (run() below + the executor's upfront W1 check) passes
         *   true. Empty step lists are exempt (nothing to prove).
         */
        fun validateSteps(
            steps: JSONArray,
            requireGotoFirst: Boolean = true,
            requireAssertion: Boolean = false
        ) {
            for (i in 0 until steps.length()) {
                val s = steps.optJSONObject(i)
                    ?: throw JobFailed("step $i: not a JSON object")
                when (val action = s.optString("action")) {
                    "goto" -> if (s.optString("url").isBlank())
                        throw JobFailed("step $i (goto): url missing")
                    "wait" -> Unit
                    "wait_text", "assert_text", "click_text" ->
                        if (s.optString("text").isBlank())
                            throw JobFailed("step $i ($action): text missing")
                    "type" -> {
                        if (s.optString("selector").isBlank())
                            throw JobFailed("step $i (type): selector missing")
                        if (!s.has("text"))
                            throw JobFailed("step $i (type): text missing")
                    }
                    "js" -> if (s.optString("code").isBlank())
                        throw JobFailed("step $i (js): code missing")
                    "extract" -> {
                        if (s.optString("key").isBlank())
                            throw JobFailed("step $i (extract): key missing")
                        if (s.optString("code").isBlank())
                            throw JobFailed("step $i (extract): code missing")
                    }
                    "screenshot", "upload" -> Unit
                    // 1.50.0 (vc 115): upload_staged needs the
                    // staged file (bare name or path under
                    // Downloads/Jarvis); the selector defaults to
                    // input[type=file] in the step itself.
                    "upload_staged" -> {
                        if (s.optString("file").isBlank())
                            throw JobFailed("step $i (upload_staged): file missing")
                    }
                    // 1.50.0 (vc 115): the virtual-display probe
                    // takes no params — the result is the report.
                    "probe_virtual_display" -> Unit
                    // 1.30.0 (G3): download by direct URL, or by
                    // clicking a selector and awaiting the engine
                    // WebView's DownloadListener. At least one of
                    // the two is required; when both are given the
                    // URL wins.
                    "download" -> {
                        if (s.optString("url").isBlank() &&
                            s.optString("selector").isBlank()
                        ) throw JobFailed("step $i (download): url or selector missing")
                    }
                    // 1.30.0 (G5): scroll needs exactly one target —
                    // an absolute y, a relative dy, a selector to
                    // scroll into view, or to=top/bottom.
                    "scroll" -> {
                        if (!s.has("y") && !s.has("dy") &&
                            s.optString("selector").isBlank() &&
                            s.optString("to").isBlank()
                        ) throw JobFailed("step $i (scroll): y, dy, selector or to missing")
                    }
                    // 1.30.0 (G5): select sets the value and fires
                    // input + change (frameworks listen to those).
                    "select" -> {
                        if (s.optString("selector").isBlank())
                            throw JobFailed("step $i (select): selector missing")
                        if (!s.has("value"))
                            throw JobFailed("step $i (select): value missing")
                    }
                    // 1.30.0 (G5): click by CSS selector — the
                    // escape hatch for icon-only buttons and
                    // div-clickables that click_text never matches.
                    "click_selector" ->
                        if (s.optString("selector").isBlank())
                            throw JobFailed("step $i (click_selector): selector missing")
                    // 1.30.0 (G5): checkbox/radio. `checked`
                    // defaults to true; already-correct state is a
                    // no-op, never a second click.
                    "check" ->
                        if (s.optString("selector").isBlank())
                            throw JobFailed("step $i (check): selector missing")
                    // 1.36.8 (vc 90): autonomous browser agent steps.
                    "list_links" -> Unit // no params — reads the page inventory
                    // click by inventory index OR by exact visible
                    // text (one of the two must be present).
                    "click_link" -> {
                        if (!s.has("index") && s.optString("text").isBlank())
                            throw JobFailed("step $i (click_link): index or text missing")
                    }
                    // fill a whole form in one step: `fields` is a
                    // non-empty array of {match, value}; each field
                    // needs both, or the step fails fast instead of
                    // half-filling a form.
                    "fill_form" -> {
                        val fields = s.optJSONArray("fields")
                            ?: throw JobFailed("step $i (fill_form): fields missing")
                        if (fields.length() == 0)
                            throw JobFailed("step $i (fill_form): fields empty")
                        for (j in 0 until fields.length()) {
                            val f = fields.optJSONObject(j)
                                ?: throw JobFailed("step $i (fill_form): field $j not an object")
                            if (f.optString("match").isBlank() || !f.has("value"))
                                throw JobFailed("step $i (fill_form): field $j needs match + value")
                        }
                    }
                    // Cookie steps (audit 0031 §3.1): count / clear
                    // for one URL. COUNT only — names and values
                    // never leave the cookie store (same privacy
                    // boundary as JarvisCookieLogin).
                    "cookies_count", "cookies_clear" ->
                        if (s.optString("url").isBlank())
                            throw JobFailed("step $i ($action): url missing")
                    // 1.36.13 (vc 95): vision actions. Coordinates
                    // are 0-1000 in the screenshot's space — the
                    // policy parse already enforces the range, this
                    // is the engine's own check (a job built by
                    // hand, not by the agent, is validated the same
                    // way). swipe takes two points or a direction;
                    // copy takes a selector or literal text; paste
                    // takes an optional selector (blank = focused).
                    "tap_xy" -> {
                        val x = s.optInt("x", -1)
                        val y = s.optInt("y", -1)
                        if (!BrowserVision.isValidCoord(x) || !BrowserVision.isValidCoord(y))
                            throw JobFailed("step $i (tap_xy): x and y must be 0-1000")
                    }
                    "swipe" -> {
                        val direction = s.optString("direction", "").trim().lowercase()
                        if (direction.isNotBlank()) {
                            if (direction !in setOf("up", "down", "left", "right"))
                                throw JobFailed("step $i (swipe): direction must be up/down/left/right")
                        } else {
                            val x1 = s.optInt("x1", -1)
                            val y1 = s.optInt("y1", -1)
                            val x2 = s.optInt("x2", -1)
                            val y2 = s.optInt("y2", -1)
                            if (!BrowserVision.isValidCoord(x1) || !BrowserVision.isValidCoord(y1) ||
                                !BrowserVision.isValidCoord(x2) || !BrowserVision.isValidCoord(y2)
                            ) throw JobFailed("step $i (swipe): x1/y1/x2/y2 must be 0-1000")
                            if (x1 == x2 && y1 == y2)
                                throw JobFailed("step $i (swipe): start and end are the same point")
                        }
                    }
                    "copy" -> {
                        if (s.optString("selector").isBlank() && !s.has("text"))
                            throw JobFailed("step $i (copy): selector or text missing")
                    }
                    "paste" -> Unit // selector optional — blank = focused field
                    // 1.36.16 (Audit 1 L4): pinch needs a centre
                    // point + a scale (0.25–4.0; 1.0 is a no-op);
                    // long_press needs a point to hold.
                    "pinch" -> {
                        val x = s.optInt("x", -1)
                        val y = s.optInt("y", -1)
                        if (!BrowserVision.isValidCoord(x) || !BrowserVision.isValidCoord(y))
                            throw JobFailed("step $i (pinch): x and y must be 0-1000")
                        if (!s.has("scale"))
                            throw JobFailed("step $i (pinch): scale missing")
                        val scale = s.optDouble("scale", 1.0)
                        if (scale.isNaN() || scale < 0.25 || scale > 4.0 || scale == 1.0)
                            throw JobFailed("step $i (pinch): scale must be 0.25-4.0 and not 1.0")
                    }
                    "long_press" -> {
                        val x = s.optInt("x", -1)
                        val y = s.optInt("y", -1)
                        if (!BrowserVision.isValidCoord(x) || !BrowserVision.isValidCoord(y))
                            throw JobFailed("step $i (long_press): x and y must be 0-1000")
                    }
                    // 1.41.0 (vc 106): tap_element needs the SoM
                    // element number (≥ 0); list_elements takes no
                    // params — it reads the page inventory.
                    "tap_element" -> {
                        val element = s.optInt("element", -1)
                        if (element < 0)
                            throw JobFailed("step $i (tap_element): element missing (must be >= 0)")
                    }
                    "list_elements" -> Unit
                    else -> throw JobFailed("step $i: unknown action: $action")
                }
            }
            if (requireGotoFirst && steps.length() > 0 &&
                steps.optJSONObject(0)?.optString("action") != "goto"
            ) {
                throw JobFailed("step 0 must be goto — a headless job starts by loading a page")
            }
            // 1.31.0 (P4.1): a job that never asserts anything proves
            // nothing. Checked AFTER the per-step and goto rules so
            // their specific errors still win for a malformed job.
            if (requireAssertion && steps.length() > 0) {
                var sawAssertion = false
                for (i in 0 until steps.length()) {
                    val action = steps.optJSONObject(i)?.optString("action")
                    if (action == "wait_text" || action == "assert_text") {
                        sawAssertion = true
                        break
                    }
                }
                if (!sawAssertion) {
                    throw JobFailed(
                        "job needs at least one wait_text or assert_text step — " +
                            "a job that only navigates/clicks proves nothing"
                    )
                }
            }
        }

        /**
         * Substitutes `{{key}}` placeholders in a goto URL from values
         * an earlier `extract` step produced. Fail closed: an
         * unresolved placeholder never navigates to a literal `{{...}}`.
         * Pure — covered by unit tests.
         */
        fun resolveGotoUrl(url: String, extracted: JSONObject): String {
            var out = url
            val re = Regex("\\{\\{([A-Za-z0-9_.-]+)\\}\\}")
            for (m in re.findAll(url)) {
                val key = m.groupValues[1]
                val value = extracted.optString(key, "")
                if (value.isBlank())
                    throw JobFailed("goto: placeholder {{$key}} unresolved — extract '$key' first")
                out = out.replace("{{$key}}", value)
            }
            return out
        }

        /** Safe file name for a screenshot key. Pure — covered by unit tests. */
        fun sanitizeFrameKey(key: String): String =
            key.replace(Regex("[^A-Za-z0-9._-]"), "_")

        /**
         * Decodes one evaluateJavascript result. JS string results arrive
         * as a JSON-quoted string literal, so parsing `{"v":<raw>}`
         * unescapes them; numbers/booleans/objects pass through as
         * text; `null` decodes to "". Pure — covered by unit tests.
         */
        fun decodeJsResult(raw: String?): String {
            if (raw.isNullOrBlank()) return ""
            val t = raw.trim()
            return runCatching {
                val v = JSONObject("{\"v\":$t}").opt("v")
                if (v == null || v === JSONObject.NULL) "" else v.toString()
            }.getOrDefault(t.trim('"'))
        }

        /** 1.28.5 (E5): a browser job must never outrun the plan's
         *  15-min watchdog silently — the watchdog is checked only
         *  between plan steps and a BROWSER_JOB is a single step, so
         *  an uncapped job ran for hours while the plan looked
         *  stuck. Overall job timeout; the plan still gets its
         *  watchdog verdict right after the job fails. */
        const val JOB_TIMEOUT_MS = 600_000L
        /** 1.28.5 (E5): one `wait` step waits at most 60 s. */
        const val MAX_WAIT_MS_PER_STEP = 60_000L

        /** Clamp one `wait` step's ms into [0, MAX_WAIT_MS_PER_STEP]. Pure — covered by unit tests. */
        fun capWaitMs(requestedMs: Long): Long = requestedMs.coerceIn(0L, MAX_WAIT_MS_PER_STEP)

        /** 2.3.9 checker RE-GATE-3 B2-bacha2: JS single-quote
         * string ke andar jaane wala text escape — backslash
         * PEHLE, phir quote/newline/CR/U+2028/U+2029. Sirf
         * `'` escape karne se text `x\');EVIL();//` string
         * tod kar manchaaha code chala deta tha (wait_text/
         * assert_text padhna maane jate hain, isliye ye
         * injection hidden paisa-act ban sakta tha). Pure —
         * unit test hai. Har jagah jahan step text/selector
         * JS string me jata hai yahi lagta hai. */
        fun jsStringEscape(text: String): String = text
            .replace("\\", "\\\\")
            .replace("'", "\\'")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\u2028", "\\u2028")
            .replace("\u2029", "\\u2029")

        /** True when an extract decoded value carries no data: blank,
         *  JS `undefined`, or a JS error object. Pure — covered by
         *  unit tests. */
        fun isExtractEmpty(decoded: String): Boolean =
            decoded.isBlank() || decoded == "undefined" || decoded.startsWith("{\"__err\"")

        /** 1.30.0 (E3): a `js` step result that proves nothing — JS
         *  null (decodes to ""), JS `undefined`, or the `{__err}`
         *  object evalJs returns for a thrown exception. Same rule
         *  as [isExtractEmpty]: a js step whose result is empty
         *  fails instead of counting as Done. Pure — covered by
         *  unit tests. */
        fun isJsResultEmpty(decoded: String): Boolean = isExtractEmpty(decoded)

        /** 1.30.0 (W9): only a `goto` replays after a kill — it
         *  restores the page a fresh WebView lacks. Every other
         *  completed step is skipped, never re-executed, so a kill
         *  mid-submit cannot double-submit. Pure — covered by unit
         *  tests. */
        fun replaysOnResume(action: String): Boolean = action == "goto"
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val runMutex = Mutex()

    // -- DSBridge eval channel (id-matched, no polling thread) ----------
    // Each eval gets a fresh id; the JS wrapper echoes it back via
    // dsBridge.call("JarvisBridge.onResult", "<id>:<json>"). A late
    // result from a timed-out eval carries a stale id and is dropped,
    // so it can never resume the NEXT eval's continuation with old data.
    // DSBridge invokes Java API methods on the main thread.
    private val jsCounter = AtomicLong(0)
    @Volatile
    private var pendingJsId: Long = -1
    @Volatile
    private var pendingJsCont: kotlinx.coroutines.CancellableContinuation<String>? = null

    /**
     * The ONE Java API object DSBridge exposes to the page, under the
     * namespace "JarvisBridge". DSBridge requires the argument type to
     * be Object and the method to carry @JavascriptInterface. The JS
     * side calls it ONLY through dsBridge.call (the vendored dsbridge.js
     * wrapper) — never as a bare global, so the page cannot reach any
     * other native method: this object has exactly one method.
     */
    private inner class JsApi {
        @JavascriptInterface
        fun onResult(msg: Any?): String {
            val value = msg?.toString() ?: ""
            val sep = value.indexOf(':')
            if (sep < 0) return "ok"
            val id = value.substring(0, sep).toLongOrNull() ?: return "ok"
            if (id != pendingJsId) return "ok"
            val cont = pendingJsCont
            pendingJsCont = null
            if (cont != null && cont.isActive) cont.resume(value.substring(sep + 1))
            return "ok"
        }
    }

    // -- dsbridge.js injection (page-side half of the bridge) -----------
    // The vendored dsbridge.js (assets/dsbridge.js, MIT) defines the
    // global `dsBridge` in the page. A page navigation wipes the JS
    // context, so the flag resets on every goto and the library is
    // re-injected. The trailing `module.exports=bridge` (UMD tail) is
    // wrapped in a local `module` object so it cannot throw in a plain
    // page (no module loader).
    // 2.3.7 L3: is job ki strip entry + profile sach.
    // run() job ke "profile"/"lane_provider" se tay karta
    // hai; goto/cookie/crash faisle EkStrip236 se hote hain.
    @Volatile
    private var jobEntry: EkStrip236.Entry =
        EkStrip236.Entry.TaskTab("job")
    @Volatile
    private var jobProfileSach: String = ""

    @Volatile
    private var dsBridgeInjected = false
    @Volatile
    private var dsBridgeJsSource: String? = null

    // -- download state (1.30.0 G3) -------------------------------------
    // The engine WebView's DownloadListener (set in makeWebView) fills
    // these in; a `download` step with a selector awaits the latch.
    // The latch is armed fresh per step, so a download from an earlier
    // navigation can never release a later step's wait.
    @Volatile
    private var engineUserAgent: String = ""
    @Volatile
    private var downloadLatch: CountDownLatch? = null
    @Volatile
    private var lastDownloadId: Long? = null
    @Volatile
    private var lastDownloadName: String? = null

    private fun loadDsBridgeJs(): String {
        dsBridgeJsSource?.let { return it }
        val source = runCatching {
            ctx.assets.open("dsbridge.js").bufferedReader().use { it.readText() }
        }.getOrDefault("")
        dsBridgeJsSource = source
        return source
    }

    /** Raw platform evaluateJavascript (ValueCallback path) — used ONLY to check the injection, never for steps. */
    private suspend fun evalJsRaw(wv: WebView, code: String, timeoutMs: Long = 8000): String? =
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<String?> { cont ->
                mainHandler.post {
                    wv.evaluateJavascript(code) { result -> if (cont.isActive) cont.resume(result) }
                }
            }
        }

    private suspend fun ensureDsBridge(wv: WebView) {
        if (dsBridgeInjected) return
        val source = loadDsBridgeJs()
        if (source.isBlank()) throw JobFailed("dsbridge.js asset missing — bridge cannot start")
        val wrapped = "(function(){var module={exports:{}};\n$source\n})();"
        mainHandler.post { wv.evaluateJavascript(wrapped) {} }
        // 1.43.0 (F-7): the fixed 300 ms sleep is a poll of the
        // injection check instead (same 300 ms ceiling).
        val dsBridgeT0 = System.currentTimeMillis()
        var check = ""
        while (System.currentTimeMillis() - dsBridgeT0 < 300) {
            check = evalJsRaw(wv, "typeof dsBridge!=='undefined'") ?: ""
            if (decodeJsResult(check) == "true") break
            delay(50)
        }
        if (decodeJsResult(check) != "true")
            throw JobFailed("dsbridge.js injection failed — page JS bridge unavailable")
        dsBridgeInjected = true
    }

    /** Captcha DOM markers — 2.4.4 G4 ek hi soochi
     * [JobCaptcha244] (BrowserScreen bhi wahi), slider/
     * geetest samet. D3: detect only, never solve. */
    private val CAPTCHA_CHECK_JS = JobCaptcha244.JS

    @SuppressLint("SetJavaScriptEnabled")
    private fun makeWebView(
        profile: String = EkStrip236.LOGIN_PROFILE
    ): DWebView {
        val wv = EkHost239.createDWebView(ctx.applicationContext)
        // 2.3.7 L3: headless wahi profile jo job ne manga —
        // login job login session me, guest job guest jar me
        // (login cookie guest me kabhi nahi). Load se pehle
        // set+verify; fail chup nahi, sach jobProfileSach me.
        // 2.4.2 P2-1: jaanch throw = multi null =
        // fail-closed (purana false login fail-open tha).
        val multi = runCatching {
            androidx.webkit.WebViewFeature.isFeatureSupported(
                androidx.webkit.WebViewFeature.MULTI_PROFILE)
        }.getOrNull()
        val asalProfile = runCatching {
            if (multi == true) {
                androidx.webkit.ProfileStore.getInstance()
                    .getOrCreateProfile(profile)
                androidx.webkit.WebViewCompat.setProfile(wv, profile)
                androidx.webkit.WebViewCompat.getProfile(wv).name
            } else "default"
        }.getOrDefault("default")
        val profileOk = asalProfile == profile
        jobProfileSach = if (multi == null)
            com.jarvis.autonomous.agent.Profile241
                .jaanchFailSachLine(profile)
        else EkStrip236.profileFailSachLine(
            profile, asalProfile, multi)
        com.jarvis.autonomous.data.JarvisStateRepository.addDiagnostic(
            "browser", "EK_JOBENGINE_PROFILE",
            "profile=$profile asal=$asalProfile ok=$profileOk")
        if (!com.jarvis.autonomous.agent.Profile241
                .chaleJaanch(multi, profile, asalProfile)) {
            // 2.4.1 R1 fail-closed dono taraf: guest fail =
            // login jar me guest kaam; login fail = default
            // jar par alag session, ek-login jhooth. Dono
            // haal job yahi roko, sach ke saath. Multi hi
            // na ho to ek jar = ek-login pakka, chale.
            runCatching { wv.destroy() }
            throw JobFailed("profile_fail: $jobProfileSach")
        }
        wv.settings.javaScriptEnabled = true
        wv.settings.domStorageEnabled = true
        wv.settings.mediaPlaybackRequiresUserGesture = false
        JarvisBrowserSetup.applyDesktopMode(wv)
        engineUserAgent = wv.settings.userAgentString ?: ""
        // DSBridge: the ONE Java API object, namespace "JarvisBridge".
        wv.addJavascriptObject(JsApi(), "JarvisBridge")
        wv.webViewClient = JarvisBrowserSetup.renderGoneClient()
        // 1.50.0 (vc 115): the staged-upload chrome client — the
        // silent-deny behaviour PLUS onShowFileChooser answering
        // from a pre-staged Uri (JarvisUploadBridge). Without the
        // override the headless WebView never fires the chooser
        // and upload_staged could never attach a file.
        wv.webChromeClient = JarvisBrowserSetup.stagedUploadChromeClient()
        // 1.30.0 (G3): the headless engine WebView had NO
        // DownloadListener, so a click on a download link saved
        // nothing. The listener enqueues via the same FileHost the
        // visible tab uses (DownloadManager → Downloads/Jarvis/ —
        // no new permission). A `download` step with a selector
        // awaits it via downloadLatch below.
        wv.setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
            val id = JarvisBrowserFileHost.download(
                ctx.applicationContext, url, userAgent, contentDisposition, mimeType, contentLength
            )
            lastDownloadId = id
            lastDownloadName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            downloadLatch?.countDown()
        }
        return wv
    }

    private suspend fun evalJs(wv: WebView, code: String, timeoutMs: Long = 20000): String {
        // Self-healing: a navigation wipes the injected dsbridge.js, so
        // the first eval after any goto re-injects it (no-op otherwise).
        if (!dsBridgeInjected) ensureDsBridge(wv)
        val id = jsCounter.incrementAndGet()
        val result = withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<String> { cont ->
                pendingJsId = id
                pendingJsCont = cont
                cont.invokeOnCancellation {
                    if (pendingJsId == id) pendingJsCont = null
                }
                mainHandler.post {
                    wv.evaluateJavascript(
                        "(function(){try{var r=($code);dsBridge.call(\"JarvisBridge.onResult\",$id+':'+JSON.stringify(r));}" +
                            "catch(e){dsBridge.call(\"JarvisBridge.onResult\",$id+':'+JSON.stringify({__err:String(e)}));}})()"
                    ) {}
                }
            }
        } ?: throw JobFailed("js timeout: ${code.take(80)}")
        return result
    }

    private suspend fun waitFor(wv: WebView, jsCondition: String, timeoutMs: Long, label: String) {
        val t0 = System.currentTimeMillis()
        while (System.currentTimeMillis() - t0 < timeoutMs) {
            val r = evalJs(wv, jsCondition, 8000)
            if (r == "true") return
            // 1.43.0 (F-7): poll 700 -> 250 ms.
            delay(250)
        }
        throw JobFailed("wait timeout: $label")
    }

    /**
     * 1.43.0 (F-7): readiness probes replacing the fixed post-action
     * sleeps (300–2000 ms after every browser action). Every probe is
     * best-effort and capped at 300 ms — a probe that cannot read the
     * page (navigation in flight, renderer busy) just returns at the
     * cap, never fails the step. The cap is the ceiling, not the
     * wait: a settled page returns in ~50 ms.
     */
    private suspend fun waitForSettled(wv: WebView, capMs: Long = 300L) {
        val t0 = System.currentTimeMillis()
        while (true) {
            val ready = runCatching {
                decodeJsResult(evalJsRaw(wv, "document.readyState", 300))
            }.getOrDefault("")
            if (ready == "complete") return
            if (System.currentTimeMillis() - t0 >= capMs) return
            delay(50)
        }
    }

    /** Cheap DOM fingerprint (title + body length + URL) for change detection. */
    private suspend fun pageFingerprint(wv: WebView): String {
        val raw = runCatching {
            evalJsRaw(
                wv,
                "(function(){try{return document.title+'|'+(document.body?document.body.innerText.length:0)+'|'+location.href;}catch(e){return '';}})()",
                300
            )
        }.getOrNull()
        return decodeJsResult(raw)
    }

    /** Return when the page fingerprint changes (navigation / re-render), or at the cap. */
    private suspend fun waitForPageChange(wv: WebView, before: String, capMs: Long = 300L) {
        if (before.isEmpty()) {
            waitForSettled(wv, capMs)
            return
        }
        val t0 = System.currentTimeMillis()
        while (true) {
            if (pageFingerprint(wv) != before) return
            if (System.currentTimeMillis() - t0 >= capMs) return
            delay(50)
        }
    }

    /** Return when window.scrollY is stable across two reads, or at the cap. */
    private suspend fun waitForScrollSettled(wv: WebView, capMs: Long = 300L) {
        val t0 = System.currentTimeMillis()
        var lastY: String? = null
        var stableSinceMs = t0
        while (true) {
            val y = runCatching { decodeJsResult(evalJsRaw(wv, "window.scrollY", 300)) }.getOrDefault("")
            val now = System.currentTimeMillis()
            if (y != lastY) {
                lastY = y
                stableSinceMs = now
            }
            if (now - stableSinceMs >= 50) return
            if (now - t0 >= capMs) return
            delay(50)
        }
    }

    private suspend fun checkCaptcha(wv: WebView): String {
        // 2.4.2 P2-2 + 2.4.3 L2: eval fail = jaanch-fail,
        // "none" nahi aur captcha daava bhi nahi — caller
        // Captcha243.faisla se alag branch lega, page par
        // chupke aage nahi badhega (fail-closed).
        // 'text'/'unknown' dono jagah CAPTCHA faisla hai.
        // 2.4.5: markersThik asal caller — marker soochi adhoori
        // ho (JS badla/kata) to eval hi nahi, jaanch-fail
        // fail-closed; adhoori soochi par "none" jhooth nahi.
        if (!JobCaptcha244.markersThik(CAPTCHA_CHECK_JS)) {
            return com.jarvis.autonomous.agent.Captcha242
                .hitSach(null)
        }
        val raw = runCatching { evalJs(wv, CAPTCHA_CHECK_JS, 8000) }.getOrNull()
        return com.jarvis.autonomous.agent.Captcha242
            .hitSach(raw?.let { decodeJsResult(it) })
    }

    private suspend fun currentUrl(wv: WebView): String? =
        suspendCancellableCoroutine { cont ->
            mainHandler.post { cont.resume(wv.url) }
        }

    /**
     * Captures the WebView's current visible content as a PNG in the app
     * cache (jarvis-frames/). Max 480 px wide — full-size 1920x1080
     * bitmaps OOM the process when taken repeatedly (AutoClip lesson).
     * Returns the absolute file path. The bitmap draw itself hops to the
     * UI thread. 1.28.5 (E4): a failed draw throws JobFailed — the old
     * 1x1 blank PNG was saved as "evidence" and the step marked Done.
     */
    private suspend fun captureScreenshot(wv: WebView, key: String): String =
        withContext(Dispatchers.IO) {
            val safeName = sanitizeFrameKey(key)
            val dir = File(ctx.cacheDir, "jarvis-frames").apply { mkdirs() }
            val out = File(dir, safeName)
            var drawError: Exception? = null
            val bmp = suspendCancellableCoroutine<Bitmap?> { cont ->
                mainHandler.post {
                    try {
                        val w = wv.width.coerceAtLeast(1)
                        val h = wv.height.coerceAtLeast(1)
                        val scale = (480f / w).coerceAtMost(1f)
                        val bw = (w * scale).toInt().coerceAtLeast(1)
                        val bh = (h * scale).toInt().coerceAtLeast(1)
                        val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
                        val canvas = Canvas(b)
                        canvas.scale(scale, scale)
                        wv.draw(canvas)
                        cont.resume(b)
                    } catch (e: Exception) {
                        // 2.4.2 P2-4: wajah sirf Log me nahi,
                        // JobFailed me class+wajah naam se.
                        drawError = e
                        Log.w(TAG, "screenshot capture failed: ${e.message}")
                        cont.resume(null)
                    }
                }
            } ?: throw JobFailed(
                com.jarvis.autonomous.agent.Generic242
                    .wajahLine("Screenshot draw ($key)", drawError))
            try {
                FileOutputStream(out).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 90, fos)
                }
            } finally {
                bmp.recycle()
            }
            Log.i(TAG, "screenshot saved: ${out.absolutePath} (${out.length()} bytes)")
            out.absolutePath
        }

    /**
     * 1.36.13 (vc 95) — vision gesture helpers. All dispatch on the
     * main thread (View methods) and assume the WebView is laid out
     * — callers read [viewSizeOnMain] first (it lays a background
     * tab out to the vision viewport when it has no size yet).
     * A real touch, not a JS click: the WebView's own gesture
     * handling runs (touchstart handlers, :active states, sliders,
     * canvas, maps) — the things `element.click()` never reaches.
     * No Accessibility, no new permission.
     */
    private suspend fun viewSizeOnMain(wv: WebView): Pair<Int, Int> =
        suspendCancellableCoroutine { cont ->
            mainHandler.post {
                try {
                    BrowserVision.ensureLaidOut(wv)
                    cont.resume(wv.width.coerceAtLeast(1) to wv.height.coerceAtLeast(1))
                } catch (e: Exception) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        }

    /**
     * 1.41.0 (vc 106) — RE-READ-BEFORE-ACT: before a blind
     * coordinate tap/swipe/pinch/long-press, check the target is
     * still there. `document.elementFromPoint` at the viewport
     * point returns the topmost element — null (or body/html for a
     * tap) means the page moved or never loaded, and the step fails
     * honestly ("target moved — page dobara sense karo") instead of
     * tapping empty space. The agent re-senses and retries with
     * fresh coordinates. `strict` = tap/pinch/long_press (body/html
     * is not a target); swipe only fails on null (a drag starts on
     * the page itself). Returns the tag name of the element found.
     */
    private suspend fun verifyPointTarget(wv: WebView, nx: Int, ny: Int, strict: Boolean): String {
        val code = "(function(){var x=${nx}/1000*window.innerWidth,y=${ny}/1000*window.innerHeight;" +
            "var el=document.elementFromPoint(x,y);if(!el)return '';return el.tagName;})()"
        val tag = decodeJsResult(evalJs(wv, code)).trim().uppercase()
        if (tag.isEmpty()) {
            throw JobFailed("target moved: point ($nx,$ny) par kuch nahi hai — page dobara sense karo")
        }
        if (strict && (tag == "BODY" || tag == "HTML")) {
            throw JobFailed("target moved: point ($nx,$ny) par sirf $tag hai — element hat gaya, dobara sense karo")
        }
        return tag
    }

    /**
     * 1.41.0 (vc 106) — collect the SoM inventory AT ACT TIME
     * (never a stale sense-round list). The `tap_element` step's
     * re-read: the element is re-found on the live page, so a page
     * that moved between sense and act cannot be mis-tapped.
     * Returns an empty list (never throws) when the inventory
     * cannot be read — the caller fails honestly.
     */
    private suspend fun collectSomElements(wv: WebView): List<BrowserVision.SomElement> {
        val decoded = runCatching { decodeJsResult(evalJs(wv, BrowserVision.SOM_JS)) }.getOrNull()
            ?: return emptyList()
        return BrowserVision.parseSomElements(decoded)
    }

    /**
     * A real two-finger pinch: finger 0 goes down, finger 1 joins,
     * both move apart (scale > 1, zoom in) or together (scale < 1,
     * zoom out) in 12 interpolated MOVEs (16 ms apart, like the
     * swipe), finger 1 lifts, finger 0 lifts. The start span is a
     * fixed 100 px around the centre; the end span is start ×
     * scale. 1.36.16 (Audit 1 L4).
     */
    private suspend fun dispatchPinch(wv: WebView, xPx: Float, yPx: Float, scale: Double) {
        suspendCancellableCoroutine<Unit> { cont ->
            mainHandler.post {
                try {
                    val downTime = SystemClock.uptimeMillis()
                    val startSpan = 100f
                    val endSpan = (startSpan * scale).toFloat()
                    val steps = 12
                    fun props(id: Int) = MotionEvent.PointerProperties().apply {
                        this.id = id
                        toolType = MotionEvent.TOOL_TYPE_FINGER
                    }
                    fun coords(x: Float) = MotionEvent.PointerCoords().apply {
                        this.x = x
                        this.y = yPx
                        pressure = 1f
                        size = 1f
                    }
                    fun spanAt(t: Float) = startSpan + (endSpan - startSpan) * t
                    val p0 = props(0)
                    val p1 = props(1)
                    val down = MotionEvent.obtain(
                        downTime, downTime, MotionEvent.ACTION_DOWN, 1,
                        arrayOf(p0), arrayOf(coords(xPx - startSpan / 2)),
                        0, 0, 1f, 1f, 0, 0, 0, 0
                    )
                    try {
                        wv.dispatchTouchEvent(down)
                        val pointerDownAction = MotionEvent.ACTION_POINTER_DOWN or
                            (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                        val pointerDown = MotionEvent.obtain(
                            downTime, downTime + 16L, pointerDownAction, 2,
                            arrayOf(p0, p1),
                            arrayOf(coords(xPx - startSpan / 2), coords(xPx + startSpan / 2)),
                            0, 0, 1f, 1f, 0, 0, 0, 0
                        )
                        try {
                            wv.dispatchTouchEvent(pointerDown)
                            for (i in 1..steps) {
                                val t = i.toFloat() / steps
                                val span = spanAt(t)
                                val move = MotionEvent.obtain(
                                    downTime, downTime + (i + 1) * 16L, MotionEvent.ACTION_MOVE, 2,
                                    arrayOf(p0, p1),
                                    arrayOf(coords(xPx - span / 2), coords(xPx + span / 2)),
                                    0, 0, 1f, 1f, 0, 0, 0, 0
                                )
                                try {
                                    wv.dispatchTouchEvent(move)
                                } finally {
                                    move.recycle()
                                }
                            }
                            val pointerUpAction = MotionEvent.ACTION_POINTER_UP or
                                (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
                            val pointerUp = MotionEvent.obtain(
                                downTime, downTime + (steps + 2) * 16L, pointerUpAction, 2,
                                arrayOf(p0, p1),
                                arrayOf(coords(xPx - endSpan / 2), coords(xPx + endSpan / 2)),
                                0, 0, 1f, 1f, 0, 0, 0, 0
                            )
                            try {
                                wv.dispatchTouchEvent(pointerUp)
                            } finally {
                                pointerUp.recycle()
                            }
                        } finally {
                            pointerDown.recycle()
                        }
                        val up = MotionEvent.obtain(
                            downTime, downTime + (steps + 3) * 16L, MotionEvent.ACTION_UP,
                            xPx - endSpan / 2, yPx, 0
                        )
                        try {
                            wv.dispatchTouchEvent(up)
                        } finally {
                            up.recycle()
                        }
                    } finally {
                        down.recycle()
                    }
                    cont.resume(Unit)
                } catch (e: Exception) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        }
    }

    /**
     * A real long press: ACTION_DOWN, hold 500 ms (the platform's
     * long-press threshold), ACTION_UP — the gesture that opens
     * context menus and starts text selection. 1.36.16 (Audit 1 L4).
     */
    private suspend fun dispatchLongPress(wv: WebView, xPx: Float, yPx: Float) {
        suspendCancellableCoroutine<Unit> { cont ->
            mainHandler.post {
                try {
                    val downTime = SystemClock.uptimeMillis()
                    val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, xPx, yPx, 0)
                    val up = MotionEvent.obtain(downTime, downTime + 500, MotionEvent.ACTION_UP, xPx, yPx, 0)
                    try {
                        wv.dispatchTouchEvent(down)
                        wv.dispatchTouchEvent(up)
                    } finally {
                        down.recycle()
                        up.recycle()
                    }
                    cont.resume(Unit)
                } catch (e: Exception) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        }
    }
    /** A real tap: ACTION_DOWN + ACTION_UP at (xPx, yPx). */
    private suspend fun dispatchTap(wv: WebView, xPx: Float, yPx: Float) {
        suspendCancellableCoroutine<Unit> { cont ->
            mainHandler.post {
                try {
                    val downTime = SystemClock.uptimeMillis()
                    val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, xPx, yPx, 0)
                    val up = MotionEvent.obtain(downTime, downTime + 60, MotionEvent.ACTION_UP, xPx, yPx, 0)
                    try {
                        wv.dispatchTouchEvent(down)
                        wv.dispatchTouchEvent(up)
                    } finally {
                        down.recycle()
                        up.recycle()
                    }
                    cont.resume(Unit)
                } catch (e: Exception) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        }
    }

    /**
     * A real drag: DOWN, interpolated MOVEs (16 ms apart — the
     * WebView's gesture pipeline reads eventTime, so the spacing
     * is what makes it a drag, not wall-clock delays), UP.
     */
    private suspend fun dispatchSwipe(wv: WebView, x1: Float, y1: Float, x2: Float, y2: Float) {
        suspendCancellableCoroutine<Unit> { cont ->
            mainHandler.post {
                try {
                    val downTime = SystemClock.uptimeMillis()
                    val steps = 12
                    val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x1, y1, 0)
                    try {
                        wv.dispatchTouchEvent(down)
                        for (i in 1..steps) {
                            val t = i.toFloat() / steps
                            val x = x1 + (x2 - x1) * t
                            val y = y1 + (y2 - y1) * t
                            val move = MotionEvent.obtain(
                                downTime, downTime + i * 16L, MotionEvent.ACTION_MOVE, x, y, 0
                            )
                            try {
                                wv.dispatchTouchEvent(move)
                            } finally {
                                move.recycle()
                            }
                        }
                        val up = MotionEvent.obtain(
                            downTime, downTime + (steps + 1) * 16L, MotionEvent.ACTION_UP, x2, y2, 0
                        )
                        try {
                            wv.dispatchTouchEvent(up)
                        } finally {
                            up.recycle()
                        }
                    } finally {
                        down.recycle()
                    }
                    cont.resume(Unit)
                } catch (e: Exception) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            }
        }
    }

    /**
     * Enqueues a download via [JarvisBrowserFileHost] on the main
     * thread — the FileHost shows Toasts, so calling it from the
     * step loop (Dispatchers.IO) would throw. Returns the
     * DownloadManager id, or null when the request could not be
     * enqueued. 1.30.0 (G3).
     *
     * HONEST LIMIT: DownloadManager uses its own network stack
     * WITHOUT the WebView's cookies — a direct-URL download of a
     * login-gated file fails server-side (401 / login redirect).
     * For authenticated files use the selector form (the click goes
     * through the WebView, cookies included).
     */
    private suspend fun enqueueDownload(
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        contentLength: Long
    ): Long? =
        suspendCancellableCoroutine { cont ->
            mainHandler.post {
                cont.resume(
                    JarvisBrowserFileHost.download(
                        ctx.applicationContext, url, userAgent,
                        contentDisposition, mimeType, contentLength
                    )
                )
            }
        }

    /**
     * Runs all steps; returns `{"ok":true,"steps":N,"finalUrl":"...",
     * "extract":{...},"frames":[...]}`. Must be called off the main thread.
     * Per-step progress is persisted ([JarvisBrowserJobStore]) — a kill
     * mid-job resumes from the next unfinished step (replaying from the
     * last completed goto) instead of restarting. A job id is required
     * for persistence (the executor passes the plan step id); without
     * one the job still runs, but cannot resume.
     * @param job `{"id": "...", "steps": [...], "login_url": "...", "login_cookies": ["..."]}`
     * @param externalWebView when a foreground host supplies its DWebView (file-chooser
     *   steps only) — the engine uses it and does NOT destroy it afterwards.
     *   It MUST be a DWebView (plain WebView has no DSBridge object to register).
     * @param onStep optional live callback (step index, action) — the R3 live loop hooks here.
     * @param onFrame optional live callback (screenshot path) — the R3 live loop hooks here.
     */
    /**
     * @param requireGotoFirst 1.36.8 (vc 90): when false, the job
     *   runs its steps on an ALREADY-LOADED tab (the autonomous
     *   agent driver: its first browse loaded the page, and a
     *   goto per step would RELOAD the page and wipe form state).
     *   Default true — every existing caller (executor BROWSER_JOB)
     *   keeps goto-first. A goto-less job resumes from its first
     *   uncompleted step (replaysOnResume is goto-only).
     * @param requireAssertion 1.36.8 (vc 90): when false, the job
     *   needs no assert_text/wait_text step. Default true — every
     *   existing caller keeps the P4.1 proof rule. The agent driver
     *   passes false because it verifies by SENSING (it reads the
     *   page after every step and only proceeds when the state
     *   changed) instead of a static assert.
     */
    suspend fun run(
        job: JSONObject,
        externalWebView: DWebView? = null,
        onStep: ((Int, String) -> Unit)? = null,
        onFrame: ((String) -> Unit)? = null,
        requireGotoFirst: Boolean = true,
        requireAssertion: Boolean = true
    ): JSONObject = runMutex.withLock {
        withContext(Dispatchers.IO) {
            val extracted = JSONObject()
            val steps: JSONArray = job.optJSONArray("steps") ?: JSONArray()
            // Validate BEFORE creating any WebView — a bad job fails fast.
            // 1.31.0 (P4.1): every executed job must assert something.
            validateSteps(steps, requireGotoFirst = requireGotoFirst, requireAssertion = requireAssertion)
            val ownsWebView = externalWebView == null
            val jobId = job.optString("id", "").trim()
            val jobDesc = "job ${jobId.take(8)}"
            setCurrentJob("Chal raha: $jobDesc (${steps.length()} steps)")
            Log.i(TAG, "job start: $jobDesc")

            // Step persistence (requirement (c)): a kill mid-job must
            // NOT restart from step 0. Reload the saved progress (if
            // the steps array changed since, the save is stale — run
            // fresh instead of resuming against a different job).
            val framePaths = mutableListOf<String>()
            var lastFinalUrl = ""
            val completed = mutableSetOf<Int>()
            var resumeFrom = 0
            if (jobId.isNotBlank()) {
                val progress = JarvisBrowserJobStore.load(ctx, jobId)
                if (progress != null && progress.totalSteps == steps.length()) {
                    progress.extracted.keys().forEach { k -> extracted.put(k, progress.extracted.get(k)) }
                    lastFinalUrl = progress.finalUrl
                    completed.addAll(progress.completed)
                    resumeFrom = JarvisBrowserJobStore.resumeStartIndex(steps, completed)
                    if (resumeFrom < steps.length()) {
                        Log.i(TAG, "job resume: $jobDesc from step $resumeFrom (${completed.size} done)")
                        JarvisStateRepository.addDiagnostic(
                            "browser", "BROWSER_JOB_RESUME",
                            "Browser job dobara shuru — step $resumeFrom se continue ho raha hai " +
                                "(kill se pehle ${completed.size} steps ho gaye the)."
                        )
                    }
                } else if (progress != null) {
                    Log.w(TAG, "job progress stale (steps changed) — fresh run: $jobDesc")
                    JarvisBrowserJobStore.clear(ctx, jobId)
                }
            }

            // Session pre-check (cookie login truth): a job that names a
            // login_url must have the session BEFORE any step runs —
            // otherwise the first goto lands on a login wall and every
            // later step fails confusingly. First-class outcome.
            // 1.51.0 (P1-3): a missing session no longer fails
            // immediately — the auto-login driver gets one attempt
            // first (after the WebView exists below), with the saved
            // vault record for the login_url's host. Only when the
            // driver cannot produce a session does the original
            // session_expired throw fire, with the driver's outcome
            // appended (the Executor matches on the
            // "session_expired" substring, so the prefix is kept
            // byte-identical).
            val loginUrl = job.optString("login_url", "").trim()
            val loginCookieNames = job.optJSONArray("login_cookies")?.let { arr ->
                (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
            } ?: emptyList()
            // 2.3.7 L3 strip entry: job "lane_provider" de to
            // lane niyam (navigate sirf provider host), warna
            // task tab. "profile":"guest" = guest jar; ajnabee
            // profile naam job fail (chup login nahi banega).
            val jobProfile = job.optString("profile", "")
                .trim().lowercase()
                .ifBlank { EkStrip236.LOGIN_PROFILE }
            if (!EkStrip236.validProfile(jobProfile)) {
                setCurrentJob(null)
                throw JobFailed(
                    "galat profile '$jobProfile' — sirf login ya guest chalta hai")
            }
            val laneProvider = job.optString("lane_provider", "")
                .trim().lowercase()
            jobEntry = if (laneProvider.isNotBlank())
                EkStrip236.Entry.LaneTab(laneProvider,
                    if (jobProfile == EkStrip236.GUEST_PROFILE)
                        "guest" else "login")
            else if (jobProfile == EkStrip236.GUEST_PROFILE)
                EkStrip236.Entry.HiddenGuestTab
            else EkStrip236.Entry.TaskTab(jobId.ifBlank { "job" })
            if (jobProfile == EkStrip236.GUEST_PROFILE &&
                loginUrl.isNotBlank()) {
                // Guest job me login session mangna suraksha
                // tod hai — login cookie guest me nahi ghusegi.
                setCurrentJob(null)
                throw JobFailed(
                    "guest job me login_url nahi chalega bhai — " +
                        "guest bina login ke hai, login kaam login profile me karo")
            }
            var needsAutoLogin = false
            if (loginUrl.isNotBlank()) {
                JarvisCookieLogin.flush(jobProfile)
                if (!JarvisCookieLogin.hasSessionCookiesFor(
                        jobProfile, loginUrl,
                        *loginCookieNames.toTypedArray())) {
                    needsAutoLogin = true
                }
            }

            val wv: WebView = if (externalWebView != null) {
                // 2.3.7: bahari tab ka asal profile padho —
                // guest tab par login job (ya ulta) chupke
                // nahi chalega, sach ke saath roko.
                // 2.4.3 L2: jaanch throw = null = job band
                // (purana "default" login job ko guest jar
                // me ghusa sakta tha + "ek hi jar" jhooth).
                // Multi sach me na ho tabhi "default" kayam.
                val tabProfile = suspendCancellableCoroutine<String?> { cont ->
                    mainHandler.post {
                        cont.resume(runCatching {
                            if (androidx.webkit.WebViewFeature
                                    .isFeatureSupported(
                                        androidx.webkit.WebViewFeature
                                            .MULTI_PROFILE))
                                androidx.webkit.WebViewCompat
                                    .getProfile(externalWebView).name
                            else "default"
                        }.getOrNull())
                    }
                }
                if (!com.jarvis.autonomous.agent.Profile243
                        .bahariTabChale(tabProfile)) {
                    jobProfileSach = com.jarvis.autonomous.agent
                        .Profile241.jaanchFailSachLine(jobProfile)
                    setCurrentJob(null)
                    throw JobFailed(jobProfileSach)
                }
                val asalTabProfile = tabProfile
                    ?: throw JobFailed(jobProfileSach)
                // B2 fail-closed: bahari tab "default" jar par
                // ho to guest job kabhi nahi (default me login
                // cookie ho sakti hai). Login job default par
                // chal sakta hai (wahi purana login jar).
                // 2.4.4 P16: faisla BahariTab244, har kadam
                // pehle dobara jaanch neeche step loop me.
                if (!BahariTab244.chale(jobProfile, asalTabProfile)) {
                    setCurrentJob(null)
                    throw JobFailed(BahariTab244.sachLine(
                        jobProfile, asalTabProfile))
                }
                jobProfileSach = EkStrip236.profileFailSachLine(
                    jobProfile, asalTabProfile, asalTabProfile != "default")
                suspendCancellableCoroutine { cont ->
                    mainHandler.post {
                        externalWebView.addJavascriptObject(JsApi(), "JarvisBridge")
                        // 1.30.0 (G3): direct-URL downloads from a
                        // foreground-driven job send the tab's UA.
                        engineUserAgent = externalWebView.settings.userAgentString ?: ""
                        cont.resume(Unit)
                    }
                }
                externalWebView
            } else {
                var created: WebView? = null
                var createError: String? = null
                suspendCancellableCoroutine<Unit> { cont ->
                    mainHandler.post {
                        // Guest-profile fail yahi throw hota
                        // hai — main thread par crash nahi,
                        // pakad ke job fail banao.
                        try {
                            created = makeWebView(jobProfile)
                        } catch (e: JobFailed) {
                            createError = e.message
                        } catch (e: Exception) {
                            // 2.4.2 P2-4: non-JobFailed main
                            // thread par crash karta tha —
                            // class+wajah ke saath job fail.
                            createError = com.jarvis.autonomous
                                .agent.Generic242.wajahLine(
                                    "WebView banana", e)
                        }
                        cont.resume(Unit)
                    }
                }
                createError?.let {
                    setCurrentJob(null)
                    throw JobFailed(it)
                }
                created ?: throw JobFailed(
                    com.jarvis.autonomous.agent.Generic242
                        .wajahLine("WebView banana", null))
            }

            // 2.3.7: profile sach result me bhi — caller/UI
            // ko dikhe, sirf diagnostic me chhupa na rahe.
            extracted.put("profile", jobProfile)
            extracted.put("profile_sach", jobProfileSach)

            // 1.51.0 (P1-3): auto-login attempt (see the pre-check
            // above). One attempt on this job's WebView; Google hosts
            // never reach the fill step (the driver reports the
            // hub-OAuth / blocked route instead), OTP/captcha stop
            // it, and a missing vault record skips straight to the
            // original failure. The session is re-checked with the
            // job's own cookie names, exactly as before.
            if (needsAutoLogin) {
                val outcome = AutoLoginRunner.attemptLogin(ctx, wv, loginUrl, loadFirst = true)
                JarvisCookieLogin.flush(jobProfile)
                if (!JarvisCookieLogin.hasSessionCookiesFor(
                        jobProfile, loginUrl,
                        *loginCookieNames.toTypedArray())) {
                    setCurrentJob(null)
                    throw JobFailed(
                        "session_expired: no session cookies for $loginUrl — " +
                            "user ko pehle login karna hoga (Browser tab me)." +
                            // 2.4.5: sachLineFor asal caller — usi
                            // profile jar ki haalat login-fail line
                            // me hi dikhe (guest fail login ko,
                            // login fail guest ko na mitaye).
                            " Jar haalat: " +
                            JarvisCookieLogin.sachLineFor(jobProfile) +
                            " (Auto-login: ${AutoLoginDriver.hintLine(outcome)})"
                    )
                }
            }

            // 1.28.5 (E5): the whole step loop runs under one overall
            // timeout — a job with long waits used to run past the
            // 15-min plan watchdog (checked only between plan steps)
            // and sit silent for hours. On timeout the finally below
            // still destroys the WebView and clears the job, and the
            // null check after turns it into an honest JobFailed.
            // (The loop body keeps its indentation — Kotlin does not
            // care — so the diff stays reviewable.)
            val finished = withTimeoutOrNull(JOB_TIMEOUT_MS) {
            try {
                // 1.44.0 (Browser agent P1 — captcha minimisation):
                // human pacing runs BETWEEN executed steps, never
                // before the first one of this run. Skipped
                // (resumed) steps do not flip the flag.
                var firstStepExecuted = false
                for (i in 0 until steps.length()) {
                    val s = steps.getJSONObject(i)
                    val action = s.optString("action")
                    // Resume (W9, 1.30.0): steps before the replay
                    // point are already done (their extracts are
                    // restored above) — skip them, do not
                    // re-click/re-type. And a completed step AT or
                    // AFTER the replay point replays ONLY when it is
                    // a `goto` (a fresh WebView has no page, so the
                    // last page load must re-run). Every other
                    // completed step is SKIPPED, never re-executed —
                    // the old rule replayed click/type/submit after
                    // the last goto, so a kill mid-submit submitted
                    // twice. `completed` here only holds steps from
                    // a previous run: each index is visited once,
                    // and a step is added to `completed` only after
                    // it executes below.
                    if (i < resumeFrom) {
                        onStep?.invoke(i, "$action:skipped")
                        continue
                    }
                    if (i in completed && !replaysOnResume(action)) {
                        onStep?.invoke(i, "$action:skipped")
                        continue
                    }
                    // 2.4.4 P16: bahari tab profile har chalte
                    // kadam se pehle dobara jaanch — lambi job
                    // me tab profile badle (crash-recovery/
                    // dusra kaam) to purani ek-baar jaanch par
                    // guest/login ghul sakta tha. Badla/
                    // jaanch-fail = job band sach ke saath.
                    if (externalWebView != null) {
                        val asalAb = suspendCancellableCoroutine<String?> { cont ->
                            mainHandler.post {
                                cont.resume(runCatching {
                                    if (androidx.webkit.WebViewFeature
                                            .isFeatureSupported(
                                                androidx.webkit.WebViewFeature
                                                    .MULTI_PROFILE))
                                        androidx.webkit.WebViewCompat
                                            .getProfile(externalWebView).name
                                    else "default"
                                }.getOrNull())
                            }
                        }
                        if (!BahariTab244.chale(jobProfile, asalAb)) {
                            jobProfileSach = BahariTab244
                                .sachLine(jobProfile, asalAb)
                            throw JobFailed(jobProfileSach)
                        }
                    }
                    // 1.44.0 (Browser agent P1 — captcha
                    // minimisation, SL-4 stands): human pacing
                    // BETWEEN steps — a bot fires steps
                    // back-to-back; a human pauses (longer before a
                    // navigation or a submit, a beat before a click,
                    // nothing before a read). Never before the first
                    // executed step: the LLM call + the sense round
                    // already spaced the rounds seconds apart.
                    if (!firstStepExecuted) {
                        firstStepExecuted = true
                    } else {
                        val paceMs = BrowserPacingPolicy.delayForMs(
                            action, submit = s.optBoolean("submit", false)
                        )
                        if (paceMs > 0) delay(paceMs)
                    }
                    onStep?.invoke(i, action)
                    when (action) {
                        "goto" -> {
                            val url = resolveGotoUrl(s.getString("url"), extracted)
                            // 2.3.7 L3 asal route: navigate
                            // faisla EkStrip se — lane job
                            // provider se bahar nahi jayega,
                            // javascript:/file: har jagah roko.
                            val nav = EkStrip236.navigateDecision(
                                jobEntry, url)
                            if (!nav.allowed)
                                throw JobFailed(
                                    "navigate roka: ${nav.sach}")
                            lastFinalUrl = url
                            if (ownsWebView) {
                                val latch = CountDownLatch(1)
                                // Plain var, deliberately NOT @Volatile
                                // (@Volatile is field-only — it does not
                                // compile on a local). The latch supplies
                                // the visibility: the callback writes
                                // loadError BEFORE countDown(), and the
                                // reader reads it AFTER await() returns —
                                // that is a happens-before edge (JMM), so
                                // no volatile is needed.
                                var loadError: String? = null
                                // Navigation wipes the page JS context — the
                                // injected dsbridge.js is gone with it; the
                                // next evalJs re-injects (self-healing flag).
                                dsBridgeInjected = false
                                mainHandler.post {
                                    wv.webViewClient = object : WebViewClient() {
                                        override fun onPageFinished(view: WebView?, u: String?) {
                                            latch.countDown()
                                        }

                                        override fun onReceivedError(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                            error: WebResourceError?
                                        ) {
                                            if (request?.isForMainFrame == true) {
                                                loadError = error?.description?.toString()
                                                    ?: "Page load error"
                                                latch.countDown()
                                            }
                                        }

                                        override fun onRenderProcessGone(
                                            view: WebView?,
                                            detail: android.webkit.RenderProcessGoneDetail
                                        ): Boolean {
                                            JarvisBrowserSetup.markRenderGone()
                                            latch.countDown()
                                            return true
                                        }
                                    }
                                    // 1.36.17: WhopClip sign-in UA
                                    // for a Google sign-in URL (the
                                    // engine WebView has no
                                    // shouldOverrideUrlLoading, so the
                                    // switch happens here, before the
                                    // load); a non-sign-in URL
                                    // restores the desktop UA.
                                    JarvisBrowserSetup.ensureSignInMode(wv, url)
                                    wv.loadUrl(url)
                                }
                                if (!latch.await(45, TimeUnit.SECONDS))
                                    throw JobFailed("goto timeout: $url")
                                loadError?.let { throw JobFailed("goto failed: $it ($url)") }
                            } else {
                                // External WebView: the host owns its client —
                                // never replace it. Load and poll the URL until
                                // it leaves about:blank for the target host
                                // (redirects change the exact URL, so the host
                                // match — not string equality — is the signal).
                                // Navigation wipes the injected dsbridge.js —
                                // the next evalJs re-injects (self-healing).
                                dsBridgeInjected = false
                                // 1.36.17: WhopClip sign-in UA for a
                                // Google sign-in URL (same as the
                                // internal branch above — the external
                                // host WebView has no Jarvis client
                                // to switch it, so it happens here).
                                mainHandler.post {
                                    JarvisBrowserSetup.ensureSignInMode(wv, url)
                                    wv.loadUrl(url)
                                }
                                val targetHost = runCatching {
                                    android.net.Uri.parse(url).host?.lowercase()
                                }.getOrNull()
                                val t0 = System.currentTimeMillis()
                                var arrived = false
                                while (System.currentTimeMillis() - t0 < 45000) {
                                    val now = currentUrl(wv)
                                    val nowHost = now?.let {
                                        runCatching {
                                            android.net.Uri.parse(it).host?.lowercase()
                                        }.getOrNull()
                                    }
                                    if (!now.isNullOrBlank() && now != "about:blank" &&
                                        (now == url || (targetHost != null && nowHost == targetHost))
                                    ) { arrived = true; break }
                                    // 1.43.0 (F-7): arrival poll 500 -> 250 ms.
                                    delay(250)
                                }
                                if (!arrived) throw JobFailed("goto timeout: $url")
                            }
                            // 1.43.0 (F-7): fixed 1500 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                            // Captcha is a first-class failure (D3: never auto-solve).
                            // 2.4.3 L2: jaanch-fail alag branch —
                            // captcha hai daava bina saboot nahi;
                            // asal captcha par wahi purani rok.
                            val captcha = checkCaptcha(wv)
                            when (com.jarvis.autonomous.agent
                                .Captcha243.faisla(captcha)) {
                                com.jarvis.autonomous.agent.Captcha243
                                    .Faisla.JAANCH_FAIL ->
                                    throw JobFailed(
                                        com.jarvis.autonomous.agent
                                            .Captcha243
                                            .jaanchFailJobLine())
                                com.jarvis.autonomous.agent.Captcha243
                                    .Faisla.CAPTCHA ->
                                    throw JobFailed(
                                        "captcha:$captcha — page par captcha hai; " +
                                            "user ko khud solve karna hoga (auto-solve nahi hota)."
                                    )
                                com.jarvis.autonomous.agent.Captcha243
                                    .Faisla.NONE -> Unit
                            }
                            if (JarvisBrowserSetup.consumeRenderGone())
                                throw JobFailed("renderer_gone: browser renderer crash ho gaya ($url)")
                        }
                        "wait" -> delay(capWaitMs(s.optLong("ms", 2000)))
                        "wait_text" -> {
                            val t = jsStringEscape(s.getString("text"))
                            waitFor(
                                wv,
                                "document.body && document.body.innerText.includes('$t')",
                                s.optLong("timeout_ms", 30000), "text:$t"
                            )
                        }
                        "assert_text" -> {
                            val t = jsStringEscape(s.getString("text"))
                            val r = evalJs(
                                wv,
                                "!!(document.body && document.body.innerText.includes('$t'))"
                            )
                            if (r != "true") throw JobFailed("assert_text missing: $t")
                        }
                        "click_text" -> {
                            val t = jsStringEscape(s.getString("text"))
                            val timeout = s.optLong("timeout_ms", 15000)
                            // 1.43.0 (F-7): baseline for the post-click change probe.
                            val beforeClick = pageFingerprint(wv)
                            val clicked = withTimeoutOrNull(timeout) {
                                while (true) {
                                    val r = evalJs(
                                        wv, """
                                        (function(){
                                          var els=[...document.querySelectorAll('button,a,[role=button]')];
                                          for(var e of els){ if((e.innerText||'').trim().toLowerCase()==='${t.lowercase()}'){e.click();return true;} }
                                          return false;
                                        })()
                                        """.trimIndent(), 8000
                                    )
                                    if (r == "true") return@withTimeoutOrNull true
                                    // 1.43.0 (F-7): element poll 800 -> 250 ms.
                                    delay(250)
                                }
                                @Suppress("UNREACHABLE_CODE") false
                            } ?: throw JobFailed("click_text not found: $t")
                            if (!clicked) throw JobFailed("click_text failed: $t")
                            // 1.43.0 (F-7): fixed 1500 ms -> page-change probe, 300 ms ceiling.
                            waitForPageChange(wv, beforeClick)
                        }
                        "type" -> {
                            val sel = jsStringEscape(s.getString("selector"))
                            val text = jsStringEscape(s.getString("text"))
                            // 1.28.5 (E1): the eval result used to be
                            // discarded — a missing field returned
                            // 'no-el' and the step was still marked
                            // Done ("Form bhar diya" while nothing
                            // was filled). Only 'ok' passes now.
                            val typeResult = decodeJsResult(
                                evalJs(
                                    wv, """
                                    (function(){var el=document.querySelector('$sel');if(!el)return 'no-el';
                                    el.focus();document.execCommand('selectAll',false,null);
                                    document.execCommand('insertText',false,'$text');
                                    el.dispatchEvent(new Event('input',{bubbles:true}));return 'ok';})()
                                    """.trimIndent()
                                )
                            )
                            if (typeResult != "ok") {
                                throw JobFailed("type failed: field nahi mila ($sel)")
                            }
                            // 1.43.0 (F-7): fixed 1000 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                        }
                        "js" -> {
                            // 1.30.0 (E3): the result used to be
                            // discarded — a JS error or `undefined`
                            // counted as Done. Null/undefined/error
                            // results fail now, unless the step
                            // explicitly allows undefined
                            // (fire-and-forget side-effect JS, e.g.
                            // a bare element.click() — which returns
                            // undefined — now belongs in
                            // click_selector instead).
                            val decoded = decodeJsResult(evalJs(wv, s.getString("code")))
                            if (isJsResultEmpty(decoded) && !s.optBoolean("allowUndefined", false)) {
                                throw JobFailed("js failed: result empty/undefined ya JS error (${decoded.take(120)})")
                            }
                        }
                        "extract" -> {
                            val key = s.getString("key")
                            val rawValue = decodeJsResult(evalJs(wv, s.getString("code")))
                            // 1.50.0 (vc 115): prompt-injection guard —
                            // an extract feeds {{placeholders}} into
                            // later goto URLs, so an injected URL in
                            // page text would redirect the job. The
                            // guard strips instruction-like spans
                            // before the value is stored; a hit is a
                            // diagnostic, never a silent rewrite.
                            val guard = PromptInjectionGuard.scan(rawValue)
                            if (guard.hadInjection) {
                                JarvisStateRepository.addDiagnostic(
                                    "browser", "BROWSER_PROMPT_INJECTION",
                                    "Extract '$key' me instruction jaisa page content mila " +
                                        "(${guard.blockedCount} blocked, ${guard.suspiciousCount} suspicious) — saaf karke store kiya."
                                )
                            }
                            val value = guard.cleanedText
                            // 1.28.5 (E2): a missing element used to
                            // store "" as a success and the plan
                            // finished Done with blank data. Empty /
                            // undefined / JS-error values fail now,
                            // unless the step explicitly allows empty.
                            if (isExtractEmpty(value) && !s.optBoolean("allowEmpty", false)) {
                                throw JobFailed("extract empty: '$key' — element/data nahi mila")
                            }
                            extracted.put(key, value)
                        }
                        "screenshot" -> {
                            val key = s.optString("key", "frame_$i.png")
                            val path = captureScreenshot(wv, key)
                            extracted.put(key, path)
                            framePaths.add(path)
                            onFrame?.invoke(path)
                            if (s.optBoolean("upload", false)) {
                                // No hub /api/frames endpoint in 1.15.0 (R1) —
                                // fail honestly instead of pretending to upload.
                                throw JobFailed(
                                    "screenshot upload not supported in 1.15.0 " +
                                        "(no hub frames endpoint yet) — local path saved: $path"
                                )
                            }
                        }
                        "upload" -> {
                            // Headless: no activity, no picker — fail fast so
                            // the caller reports needs_foreground honestly
                            // (no pointless 90 s wait here).
                            if (ownsWebView)
                                throw JobFailed("needs_foreground: upload needs the app open (file picker)")
                            // Arm BEFORE the JS click: the host's
                            // onShowFileChooser signals the latch that
                            // awaitFile() is waiting on.
                            JarvisUploadBridge.arm()
                            val sel = jsStringEscape(s.optString("selector", "input[type=file]"))
                            val r = evalJs(
                                wv,
                                "(function(){var el=document.querySelector('$sel');if(!el)return 'no-el';el.click();return 'clicked';})()"
                            )
                            if (decodeJsResult(r) != "clicked")
                                throw JobFailed("upload: file input not found ($sel)")
                            if (!JarvisUploadBridge.awaitFile(90000))
                                throw JobFailed("needs_foreground: upload needs the app open (file picker)")
                            // 1.43.0 (F-7): fixed 2000 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                        }
                        // 1.50.0 (vc 115): headless upload via a
                        // PRE-STAGED file — no picker, headless or
                        // foreground alike. The file must already be
                        // in Downloads/Jarvis (the staging boundary
                        // IS the consent — HeadlessUploadPolicy).
                        // The bridge is armed with the staged file's
                        // FileProvider Uri BEFORE the click; the
                        // chooser is answered from it (headless:
                        // stagedUploadChromeClient in makeWebView;
                        // foreground: SharedWebChromeClient's
                        // pending-Uri fallback). Verified, not
                        // assumed: the input's files.length must
                        // become 1 — a click that answers nothing
                        // fails the step honestly.
                        "upload_staged" -> {
                            val fileArg = s.optString("file").trim()
                            val downloadsRoot = Environment.getExternalStoragePublicDirectory(
                                Environment.DIRECTORY_DOWNLOADS
                            )
                            val stagingRoot = File(downloadsRoot, HeadlessUploadPolicy.DEFAULT_ROOT_RELATIVE)
                            val staged = HeadlessUploadPolicy.stage(
                                fileArg, listOf(stagingRoot.absolutePath)
                            )
                            if (!staged.ok || staged.file == null) {
                                throw JobFailed("upload_staged: ${staged.reason}")
                            }
                            val uri = FileProvider.getUriForFile(
                                ctx, "${ctx.packageName}.fileprovider", File(staged.file.canonicalPath)
                            )
                            ctx.grantUriPermission(
                                ctx.packageName, uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                            JarvisUploadBridge.armWithUri(uri)
                            val sel = jsStringEscape(s.optString("selector", "input[type=file]"))
                            val r = decodeJsResult(
                                evalJs(
                                    wv,
                                    "(function(){var el=document.querySelector('$sel');if(!el)return 'no-el';el.click();return 'clicked';})()"
                                )
                            )
                            if (r != "clicked") {
                                JarvisUploadBridge.disarm()
                                throw JobFailed("upload_staged: file input not found ($sel)")
                            }
                            val attached = withTimeoutOrNull(10_000) {
                                while (true) {
                                    val n = decodeJsResult(
                                        evalJs(
                                            wv,
                                            "(function(){var el=document.querySelector('$sel');return el&&el.files?el.files.length:0;})()",
                                            8000
                                        )
                                    ).toIntOrNull() ?: 0
                                    if (n > 0) return@withTimeoutOrNull true
                                    delay(500)
                                }
                                @Suppress("UNREACHABLE_CODE") false
                            } ?: false
                            JarvisUploadBridge.disarm()
                            if (!attached) {
                                throw JobFailed("upload_staged: file chooser ne staged file accept nahi ki (${staged.file.name})")
                            }
                            extracted.put(s.optString("key", "upload"), staged.file.name)
                            delay(1000)
                        }
                        // 1.50.0 (vc 115): virtual-display SPIKE
                        // probe as a job step — runnable on the
                        // phone with no UI change. A failed probe
                        // IS the result (created=false + reason),
                        // never a JobFailed: the spike answers
                        // "can this phone create a hidden display",
                        // and "no" is an answer, not a crash.
                        // 1.65.0: when a helper display EXISTS, the
                        // step reports the REAL host state (live
                        // display id / trusted or degraded / helper
                        // alive) instead of the spike's
                        // create-and-release result — the spike
                        // only runs when there is no helper yet.
                        "probe_virtual_display" -> {
                            val phoneState = com.jarvis.autonomous.data.PhoneControlStore.load(ctx)
                            val report = if (phoneState.helperAlive && phoneState.helperDisplayId >= 0) {
                                VirtualDisplayProbe(ctx).reportHostState(
                                    displayId = phoneState.helperDisplayId,
                                    trusted = phoneState.helperTrusted,
                                    helperAlive = true,
                                    reason = "Phone Control store"
                                )
                            } else {
                                VirtualDisplayProbe(ctx).probe()
                            }
                            val probeJson = JSONObject().apply {
                                put("created", report.created)
                                put("displayId", report.displayId)
                                put("width", report.width)
                                put("height", report.height)
                                put("reason", report.reason)
                            }
                            extracted.put(
                                s.optString("key", "virtual_display_probe"),
                                probeJson.toString()
                            )
                            Log.i(
                                TAG,
                                "virtual display probe: created=${report.created} " +
                                    "id=${report.displayId} — ${report.reason}"
                            )
                        }
                        // ---- 1.30.0 Batch 2 (G3/G5) ----
                        "download" -> {
                            // Two forms (validateSteps enforces at
                            // least one; url wins when both given).
                            // The downloaded path is stored under
                            // `key` (default "download") so a later
                            // goto/upload step can use it.
                            val key = s.optString("key", "download")
                            val fileName: String
                            if (s.optString("url").isNotBlank()) {
                                // (a) Direct URL — resolve
                                // {{placeholders}} like goto, then
                                // enqueue via DownloadManager. No
                                // WebView round-trip, so it works
                                // headless and foreground alike.
                                // See enqueueDownload for the cookie
                                // limit on login-gated files.
                                val url = resolveGotoUrl(s.getString("url"), extracted)
                                val id = enqueueDownload(url, engineUserAgent, "", "", 0L)
                                    ?: throw JobFailed("download failed: enqueue nahi hua ($url)")
                                fileName = URLUtil.guessFileName(url, null, null)
                                Log.i(TAG, "download enqueued: $fileName (id=$id)")
                            } else {
                                // (b) Selector — click the element
                                // and await the engine WebView's
                                // DownloadListener (set in
                                // makeWebView). The latch is armed
                                // fresh per step, BEFORE the click.
                                val sel = jsStringEscape(s.getString("selector"))
                                val clickJs = "(function(){var el=document.querySelector('$sel');if(!el)return 'no-el';el.click();return 'clicked';})()"
                                if (!ownsWebView) {
                                    // External tab: the tab's own
                                    // DownloadListener (BrowserScreen)
                                    // owns the download — click and
                                    // trust it; the engine listener
                                    // is not attached to that
                                    // WebView, so there is nothing
                                    // to await and no file name to
                                    // report (folder only).
                                    val r = decodeJsResult(evalJs(wv, clickJs))
                                    if (r != "clicked")
                                        throw JobFailed("download failed: element nahi mila ($sel)")
                                    fileName = ""
                                } else {
                                    val latch = CountDownLatch(1)
                                    downloadLatch = latch
                                    lastDownloadName = null
                                    val r = decodeJsResult(evalJs(wv, clickJs))
                                    if (r != "clicked")
                                        throw JobFailed("download failed: element nahi mila ($sel)")
                                    if (!latch.await(30, TimeUnit.SECONDS))
                                        throw JobFailed("download failed: download shuru nahi hua ($sel)")
                                    fileName = lastDownloadName ?: ""
                                }
                            }
                            extracted.put(
                                key,
                                if (fileName.isNotBlank()) "Downloads/Jarvis/$fileName"
                                else "Downloads/Jarvis/"
                            )
                            // 1.43.0 (F-7): fixed 500 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                        }
                        "scroll" -> {
                            // One target only (validateSteps enforces
                            // at least one): absolute y, relative dy,
                            // a selector to scroll into view, or
                            // to=top/bottom. IIFE form — evalJs wraps
                            // the code as an expression, so bare
                            // statements would be a syntax error.
                            val code = when {
                                s.has("y") -> "(function(){window.scrollTo(0,${s.optLong("y")});return 'scrolled';})()"
                                s.has("dy") -> "(function(){window.scrollBy(0,${s.optLong("dy")});return 'scrolled';})()"
                                s.optString("to").isNotBlank() -> when (s.optString("to").lowercase()) {
                                    "top" -> "(function(){window.scrollTo(0,0);return 'scrolled';})()"
                                    "bottom" -> "(function(){window.scrollTo(0,document.body.scrollHeight);return 'scrolled';})()"
                                    else -> throw JobFailed("scroll failed: to must be top/bottom, got '${s.optString("to")}'")
                                }
                                else -> {
                                    val sel = jsStringEscape(s.getString("selector"))
                                    "(function(){var el=document.querySelector('$sel');if(!el)return 'no-el';el.scrollIntoView();return 'scrolled';})()"
                                }
                            }
                            val r = decodeJsResult(evalJs(wv, code))
                            if (r == "no-el")
                                throw JobFailed("scroll failed: element nahi mila (${s.optString("selector")})")
                            if (r.startsWith("{\"__err\""))
                                throw JobFailed("scroll failed: $r")
                            // 1.43.0 (F-7): fixed 500 ms -> scroll-settle probe, 300 ms ceiling.
                            waitForScrollSettled(wv)
                        }
                        "select" -> {
                            // Set the value, verify it stuck (a
                            // <select> with no such option silently
                            // keeps its old value), then fire input +
                            // change so frameworks notice.
                            val sel = jsStringEscape(s.getString("selector"))
                            val value = jsStringEscape(s.optString("value"))
                            val r = decodeJsResult(
                                evalJs(
                                    wv, """
                                    (function(){var el=document.querySelector('$sel');if(!el)return 'no-el';
                                    el.value='$value';
                                    if(el.value!=='$value')return 'bad-value';
                                    el.dispatchEvent(new Event('input',{bubbles:true}));
                                    el.dispatchEvent(new Event('change',{bubbles:true}));return 'ok';})()
                                    """.trimIndent()
                                )
                            )
                            if (r != "ok") {
                                throw JobFailed(
                                    "select failed: " + if (r == "no-el")
                                        "element nahi mila ($sel)"
                                    else "value '${s.optString("value")}' option me nahi hai ($sel)"
                                )
                            }
                            // 1.43.0 (F-7): fixed 500 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                        }
                        "click_selector" -> {
                            // click_text's escape hatch: icon-only
                            // buttons, div-clickables, any element a
                            // text match never finds. Polls like
                            // click_text (the element may render late).
                            val sel = jsStringEscape(s.getString("selector"))
                            val timeout = s.optLong("timeout_ms", 15000)
                            // 1.43.0 (F-7): baseline for the post-click change probe.
                            val beforeClick = pageFingerprint(wv)
                            val clicked = withTimeoutOrNull(timeout) {
                                while (true) {
                                    val r = evalJs(
                                        wv,
                                        "(function(){var el=document.querySelector('$sel');if(!el)return false;el.click();return true;})()",
                                        8000
                                    )
                                    if (r == "true") return@withTimeoutOrNull true
                                    // 1.43.0 (F-7): element poll 800 -> 250 ms.
                                    delay(250)
                                }
                                @Suppress("UNREACHABLE_CODE") false
                            } ?: throw JobFailed("click_selector not found: $sel")
                            if (!clicked) throw JobFailed("click_selector failed: $sel")
                            // 1.43.0 (F-7): fixed 1500 ms -> page-change probe, 300 ms ceiling.
                            waitForPageChange(wv, beforeClick)
                        }
                        "check" -> {
                            // Checkbox/radio: click only when the
                            // state is wrong — a real click fires the
                            // page's handlers; setting .checked
                            // directly would not. Already-correct
                            // state is a no-op, never a second click.
                            val sel = jsStringEscape(s.getString("selector"))
                            val want = s.optBoolean("checked", true)
                            val r = decodeJsResult(
                                evalJs(
                                    wv, """
                                    (function(){var el=document.querySelector('$sel');if(!el)return 'no-el';
                                    if(el.checked!==$want){el.click();}
                                    return el.checked===$want?'ok':'mismatch';})()
                                    """.trimIndent()
                                )
                            )
                            if (r != "ok") {
                                throw JobFailed(
                                    "check failed: " + if (r == "no-el")
                                        "element nahi mila ($sel)"
                                    else "checkbox state set nahi hui ($sel)"
                                )
                            }
                            // 1.43.0 (F-7): fixed 500 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                        }
                        // ---- 1.36.8 (vc 90): autonomous browser agent ----
                        "list_links" -> {
                            // One source of truth with the 1.36.5
                            // inspector: the inventory JS returns
                            // links + forms + buttons; this step
                            // stores only the links (the agent's
                            // sense round reads the rest directly).
                            val decoded = decodeJsResult(
                                evalJs(wv, BrowserPageInventory.PAGE_INVENTORY_JS)
                            )
                            val pageUrl = readCurrentUrl(wv) ?: lastFinalUrl
                            val inv = BrowserPageInventory.parse(decoded, pageUrl, "")
                                ?: throw JobFailed("list_links failed: page inventory parse nahi hua")
                            extracted.put(
                                "links",
                                JSONArray().apply {
                                    for (l in inv.links) {
                                        put(
                                            JSONObject().apply {
                                                put("i", l.index); put("t", l.text); put("h", l.href)
                                            }
                                        )
                                    }
                                }
                            )
                            extracted.put("links_count", inv.links.size)
                        }
                        "click_link" -> {
                            // click_text's link-only twin: by
                            // inventory index (the agent's pick) or
                            // by exact visible text. Polls like
                            // click_text (the link may render late).
                            val index = s.optInt("index", -1)
                            val text = jsStringEscape(s.optString("text", ""))
                            val timeout = s.optLong("timeout_ms", 15000)
                            // 1.43.0 (F-7): baseline for the post-click change probe.
                            val beforeClick = pageFingerprint(wv)
                            val clicked = withTimeoutOrNull(timeout) {
                                while (true) {
                                    val code = if (index >= 0) {
                                        "(function(){var as=document.querySelectorAll('a[href]');if($index>=as.length)return false;as[$index].click();return true;})()"
                                    } else {
                                        """
                                        (function(){
                                          var as=document.querySelectorAll('a[href]');
                                          for(var e of as){ if((e.innerText||'').trim().toLowerCase()==='${text.lowercase()}'){e.click();return true;} }
                                          return false;
                                        })()
                                        """.trimIndent()
                                    }
                                    val r = evalJs(wv, code, 8000)
                                    if (r == "true") return@withTimeoutOrNull true
                                    // 1.43.0 (F-7): element poll 800 -> 250 ms.
                                    delay(250)
                                }
                                @Suppress("UNREACHABLE_CODE") false
                            } ?: throw JobFailed(
                                "click_link not found: ${if (index >= 0) "index $index" else text}"
                            )
                            if (!clicked) throw JobFailed(
                                "click_link failed: ${if (index >= 0) "index $index" else text}"
                            )
                            // 1.43.0 (F-7): fixed 1500 ms -> page-change probe, 300 ms ceiling.
                            waitForPageChange(wv, beforeClick)
                        }
                        "fill_form" -> {
                            // Fill a whole form in ONE step: the
                            // fields array [{match, value}] is
                            // embedded as a JSON literal; the JS
                            // finds each input by its <label> text,
                            // then aria-label / placeholder / name /
                            // id (the same matching the agent's
                            // matchFormFields does in Kotlin). A
                            // field that matches nothing FAILS the
                            // step (missing:...) — a half-filled
                            // form is never reported as done. A
                            // <select> is set by value (verified it
                            // stuck); text inputs use execCommand
                            // insertText like the `type` step.
                            // 1.45.0 (M2): deterministic fill — each
                            // field's value is resolved against the
                            // on-device FieldStore BEFORE filling (a
                            // confirmed field always wins; an
                            // extracted field wins when the job left
                            // the value blank or already matches;
                            // secrets are never filled from memory).
                            // A lookup failure keeps the job's value
                            // — the step never fails on the store.
                            val rawFields = s.getJSONArray("fields")
                            val inputs = (0 until rawFields.length()).mapNotNull { i ->
                                val f = rawFields.optJSONObject(i) ?: return@mapNotNull null
                                FieldFillPolicy.FieldInput(
                                    f.optString("match", ""),
                                    f.optString("value", "")
                                )
                            }
                            // Cafe 1 (audit R-1): on a Cafe portal
                            // with an active non-self case, owner
                            // FieldStore values never override the
                            // fill — resolution is bound to the
                            // case person, secret-class fields are
                            // never auto-filled.
                            val cafeHost = CafePortalPolicy.hostOf(
                                readCurrentUrl(wv) ?: lastFinalUrl
                            )
                            val cafeCase = if (cafeHost != null &&
                                CafePortalPolicy.verdictForHost(cafeHost) ==
                                CafePortalPolicy.HostVerdict.OFFICIAL
                            ) {
                                runCatching { CafeCaseStore.list(ctx) }
                                    .getOrDefault(emptyList())
                                    .firstOrNull {
                                        it.portalHost == cafeHost && !it.isSelf &&
                                            it.status !in setOf(
                                                CafeStatus.DONE, CafeStatus.CLOSED
                                            )
                                    }
                            } else null
                            val resolved = runCatching {
                                if (cafeCase != null) {
                                    val fields = inputs.map { input ->
                                        val key = FieldFillPolicy
                                            .resolveCanonicalName(input.match)
                                            ?: input.match.lowercase().trim()
                                        val value = CafeFillResolver.resolve(
                                            cafeCase, key
                                        )
                                        FieldFillPolicy.ResolvedField(
                                            input.match,
                                            value ?: input.value,
                                            value != null
                                        )
                                    }
                                    FieldFillPolicy.FillResolution(
                                        fields,
                                        fields.count { it.fromMemory },
                                        fields.filter { it.fromMemory }
                                            .map { it.match }
                                    )
                                } else {
                                    FieldFillPolicy.resolveFillFields(
                                        inputs,
                                        currentUserTurn = job.optString("user_turn", "")
                                    ) { match ->
                                        fieldStore.lookup(match)
                                    }
                                }
                            }.getOrNull()
                            val fieldsJson = if (resolved != null) {
                                JSONArray().apply {
                                    for (f in resolved.fields) {
                                        put(JSONObject().apply {
                                            put("match", f.match)
                                            put("value", f.value)
                                        })
                                    }
                                }.toString()
                            } else {
                                rawFields.toString()
                            }
                            // Samajhdar P2: a blank value that the
                            // FieldStore could not resolve must fail
                            // honestly, naming the field — never a
                            // silent empty "filled".
                            val unresolved = (resolved?.fields?.map { it.match to it.value }
                                ?: inputs.map { it.match to it.value })
                                .filter { it.second.isBlank() }
                                .map { it.first }
                            if (unresolved.isNotEmpty()) {
                                throw JobFailed(
                                    "fill_form failed: in fields ki value yaad me nahi hai " +
                                        "(${unresolved.joinToString(", ")}) — user se poochho"
                                )
                            }
                            val submit = s.optBoolean("submit", false)
                            // 1.43.0 (F-7): baseline for the post-submit change probe.
                            val beforeFill = pageFingerprint(wv)
                            val r = decodeJsResult(
                                evalJs(
                                    wv, """
                                    (function(){
                                      var fields=$fieldsJson;
                                      var filled=0; var missing=[];
                                      function findEl(match){
                                        var m=match.toLowerCase();
                                        var labels=document.querySelectorAll('label');
                                        for(var i=0;i<labels.length;i++){
                                          var lt=(labels[i].innerText||'').toLowerCase();
                                          if(lt.indexOf(m)>=0){
                                            var el=labels[i].control||document.getElementById(labels[i].getAttribute('for'));
                                            if(el)return el;
                                          }
                                        }
                                        var els=document.querySelectorAll('input,select,textarea');
                                        for(var j=0;j<els.length;j++){
                                          var el=els[j];
                                          var hay=((el.getAttribute('aria-label')||'')+' '+(el.placeholder||'')+' '+el.name+' '+el.id).toLowerCase();
                                          if(hay.indexOf(m)>=0)return el;
                                        }
                                        return null;
                                      }
                                      for(var k=0;k<fields.length;k++){
                                        var f=fields[k]; var el=findEl(f.match);
                                        if(!el){missing.push(f.match);continue;}
                                        el.focus();
                                        if(el.tagName==='SELECT'){
                                          el.value=f.value;
                                          if(el.value!==f.value){missing.push(f.match);continue;}
                                        } else {
                                          document.execCommand('selectAll',false,null);
                                          document.execCommand('insertText',false,f.value);
                                        }
                                        el.dispatchEvent(new Event('input',{bubbles:true}));
                                        el.dispatchEvent(new Event('change',{bubbles:true}));
                                        filled++;
                                      }
                                      if(missing.length)return 'missing:'+missing.join(',');
                                      return 'ok:'+filled;
                                    })()
                                    """.trimIndent()
                                )
                            )
                            if (r.startsWith("missing:")) {
                                throw JobFailed(
                                    "fill_form failed: field nahi mila (${r.removePrefix("missing:")})"
                                )
                            }
                            if (!r.startsWith("ok:")) {
                                throw JobFailed("fill_form failed: $r")
                            }
                            extracted.put("fields_filled", r.removePrefix("ok:").toIntOrNull() ?: 0)
                            // 1.45.0 (M2): how many of the filled
                            // fields came from the remembered
                            // FieldStore — the agent loop's card says
                            // "yaad se bhara" when this is > 0.
                            if (resolved != null && resolved.fromMemoryCount > 0) {
                                extracted.put("fields_from_memory", resolved.fromMemoryCount)
                            }
                            if (submit) {
                                val sub = decodeJsResult(
                                    evalJs(
                                        wv,
                                        "(function(){var b=document.querySelector('form button[type=submit],form input[type=submit],form button:not([type])');if(!b)return 'no-el';b.click();return 'ok';})()"
                                    )
                                )
                                if (sub != "ok") throw JobFailed("fill_form submit failed: submit button nahi mila")
                                // 1.43.0 (F-7): fixed 1500 ms -> page-change probe, 300 ms ceiling.
                                waitForPageChange(wv, beforeFill)
                            }
                            // 1.43.0 (F-7): fixed 500 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                        }
                        // Cookie steps (audit 0031 §3.1): the same
                        // JarvisCookieLogin functions the Cookies
                        // dialog uses, now callable from a job.
                        // COUNT only — names and values never leave
                        // the cookie store.
                        "cookies_count" -> {
                            val url = resolveGotoUrl(s.getString("url"), extracted)
                            // 2.3.7: usi jar ka count jo job
                            // ka profile hai — guest count
                            // login jar se nahi.
                            extracted.put("cookies_count",
                                JarvisCookieLogin.cookieCountFor(
                                    jobProfile, url))
                        }
                        "cookies_clear" -> {
                            val url = resolveGotoUrl(s.getString("url"), extracted)
                            extracted.put("cookies_cleared",
                                JarvisCookieLogin.clearSiteCookiesFor(
                                    jobProfile, url))
                        }
                        // ---- 1.36.13 (vc 95): vision actions ----
                        "tap_xy" -> {
                            // A REAL tap at the screenshot point
                            // (normalized 0-1000 → view pixels). The
                            // WebView converts to page coordinates
                            // internally (scroll + scale). The next
                            // sense round verifies the state changed.
                            val nx = s.optInt("x")
                            val ny = s.optInt("y")
                            // 1.41.0 (vc 106): re-read-before-act —
                            // the target must still be there.
                            verifyPointTarget(wv, nx, ny, strict = true)
                            val (vw, vh) = viewSizeOnMain(wv)
                            val (px, py) = BrowserVision.toViewPoint(nx, ny, vw, vh)
                            // 1.43.0 (F-7): baseline for the post-tap change probe.
                            val beforeTap = pageFingerprint(wv)
                            dispatchTap(wv, px, py)
                            extracted.put("tap_xy", "$nx,$ny")
                            // 1.43.0 (F-7): fixed 800 ms -> page-change probe, 300 ms ceiling.
                            waitForPageChange(wv, beforeTap)
                        }
                        "swipe" -> {
                            // A REAL touch drag. Direction form uses
                            // the viewport centre ±40% (up = finger
                            // moves up, content scrolls down).
                            val direction = s.optString("direction", "").trim().lowercase()
                            val sx: Int
                            val sy: Int
                            val ex: Int
                            val ey: Int
                            if (direction.isNotBlank()) {
                                when (direction) {
                                    "up" -> { sx = 500; sy = 700; ex = 500; ey = 300 }
                                    "down" -> { sx = 500; sy = 300; ex = 500; ey = 700 }
                                    "left" -> { sx = 700; sy = 500; ex = 300; ey = 500 }
                                    else -> { sx = 300; sy = 500; ex = 700; ey = 500 }
                                }
                            } else {
                                sx = s.optInt("x1"); sy = s.optInt("y1")
                                ex = s.optInt("x2"); ey = s.optInt("y2")
                            }
                            // 1.41.0 (vc 106): re-read-before-act —
                            // the drag must start on something (a
                            // lenient check: body/html is a page).
                            verifyPointTarget(wv, sx, sy, strict = false)
                            val (vw, vh) = viewSizeOnMain(wv)
                            val (px1, py1) = BrowserVision.toViewPoint(sx, sy, vw, vh)
                            val (px2, py2) = BrowserVision.toViewPoint(ex, ey, vw, vh)
                            dispatchSwipe(wv, px1, py1, px2, py2)
                            extracted.put("swipe", "$sx,$sy->$ex,$ey")
                            // 1.43.0 (F-7): fixed 800 ms -> scroll-settle probe, 300 ms ceiling.
                            waitForScrollSettled(wv)
                        }
                        // ---- 1.36.16 (Audit 1 L4): pinch + long press ----
                        "pinch" -> {
                            val nx = s.optInt("x")
                            val ny = s.optInt("y")
                            val scale = s.optDouble("scale", 1.0)
                            // 1.41.0 (vc 106): re-read-before-act.
                            verifyPointTarget(wv, nx, ny, strict = true)
                            val (vw, vh) = viewSizeOnMain(wv)
                            val (px, py) = BrowserVision.toViewPoint(nx, ny, vw, vh)
                            dispatchPinch(wv, px, py, scale)
                            extracted.put("pinch", "$nx,$ny x$scale")
                            // 1.43.0 (F-7): fixed 800 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                        }
                        "long_press" -> {
                            val nx = s.optInt("x")
                            val ny = s.optInt("y")
                            // 1.41.0 (vc 106): re-read-before-act.
                            verifyPointTarget(wv, nx, ny, strict = true)
                            val (vw, vh) = viewSizeOnMain(wv)
                            val (px, py) = BrowserVision.toViewPoint(nx, ny, vw, vh)
                            dispatchLongPress(wv, px, py)
                            extracted.put("long_press", "$nx,$ny")
                            // 1.43.0 (F-7): fixed 800 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                        }
                        // ---- 1.41.0 (vc 106): SoM actions ----
                        "tap_element" -> {
                            // Tap a NUMBERED element — re-collected
                            // AT ACT TIME (the re-read): the sense
                            // round's list is a hint, never the
                            // authority. A number that is gone fails
                            // honestly instead of tapping the wrong
                            // thing.
                            val id = s.optInt("element")
                            val elements = collectSomElements(wv)
                            val el = elements.firstOrNull { it.id == id }
                                ?: throw JobFailed("tap_element failed: element $id nahi mila — page badal gaya, dobara sense karo")
                            val (vw, vh) = viewSizeOnMain(wv)
                            val (px, py) = BrowserVision.toViewPoint(el.centerX, el.centerY, vw, vh)
                            dispatchTap(wv, px, py)
                            extracted.put("tap_element", "$id:${el.label}")
                            delay(800)
                        }
                        "list_elements" -> {
                            // The page's numbered elements into
                            // `extract` (for BROWSER_JOB flows that
                            // read the inventory without a sense
                            // round). Same shape as list_links.
                            val elements = collectSomElements(wv)
                            extracted.put(
                                "elements",
                                JSONArray().apply {
                                    for (el in elements) {
                                        put(
                                            JSONObject().apply {
                                                put("id", el.id); put("tag", el.tag)
                                                put("role", el.role); put("label", el.label)
                                                put("x", el.x); put("y", el.y)
                                                put("w", el.w); put("h", el.h)
                                            }
                                        )
                                    }
                                }
                            )
                            extracted.put("elements_count", elements.size)
                        }
                        "copy" -> {
                            // Page text → clipboard. `text` (when
                            // given) is literal; otherwise the
                            // selector's innerText/value is read.
                            // The extract stores only the char count
                            // — the text itself lives on the
                            // clipboard, never in the job record.
                            val text = if (s.has("text")) {
                                s.optString("text", "")
                            } else {
                                val sel = jsStringEscape(s.getString("selector"))
                                decodeJsResult(
                                    evalJs(
                                        wv,
                                        "(function(){var el=document.querySelector('$sel');if(!el)return '';return (el.innerText||el.value||'');})()"
                                    )
                                )
                            }
                            if (text.isEmpty()) throw JobFailed("copy failed: kuch copy karne layak nahi mila")
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("JarvisCopy", text))
                            extracted.put("copied_chars", text.length)
                            // 1.43.0 (F-7): fixed 300 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                        }
                        "paste" -> {
                            // Clipboard → field. The clipboard READ
                            // can be blocked when the app is fully
                            // backgrounded (Android 10+); a null or
                            // empty clip fails honestly instead of
                            // pasting nothing and reporting Done.
                            // The agent can fall back to `type` with
                            // literal text when paste is blocked.
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = cm.primaryClip
                            val text = if (clip != null && clip.itemCount > 0) {
                                clip.getItemAt(0)?.coerceToText(ctx)?.toString() ?: ""
                            } else {
                                ""
                            }
                            if (text.isEmpty()) {
                                throw JobFailed(
                                    "paste failed: clipboard khaali hai ya background me read nahi ho raha"
                                )
                            }
                            val t = jsStringEscape(text)
                            val selector = s.optString("selector", "")
                            val r = if (selector.isNotBlank()) {
                                val sel = jsStringEscape(selector)
                                decodeJsResult(
                                    evalJs(
                                        wv, """
                                        (function(){var el=document.querySelector('$sel');if(!el)return 'no-el';
                                        el.focus();document.execCommand('selectAll',false,null);
                                        document.execCommand('insertText',false,'$t');
                                        el.dispatchEvent(new Event('input',{bubbles:true}));
                                        el.dispatchEvent(new Event('change',{bubbles:true}));return 'ok';})()
                                        """.trimIndent()
                                    )
                                )
                            } else {
                                decodeJsResult(
                                    evalJs(
                                        wv, """
                                        (function(){var el=document.activeElement;
                                        if(!el||(el.tagName!=='INPUT'&&el.tagName!=='TEXTAREA'&&!el.isContentEditable))return 'no-el';
                                        el.focus();document.execCommand('selectAll',false,null);
                                        document.execCommand('insertText',false,'$t');
                                        el.dispatchEvent(new Event('input',{bubbles:true}));
                                        el.dispatchEvent(new Event('change',{bubbles:true}));return 'ok';})()
                                        """.trimIndent()
                                    )
                                )
                            }
                            if (r != "ok") {
                                throw JobFailed(
                                    "paste failed: field nahi mila (${if (selector.isNotBlank()) selector else "focused"})"
                                )
                            }
                            extracted.put("pasted_chars", text.length)
                            // 1.43.0 (F-7): fixed 500 ms -> readiness probe, 300 ms ceiling.
                            waitForSettled(wv)
                        }
                        else -> throw JobFailed("unknown action: $action")
                    }
                    // 2.3.7: click/js/redirect se lane bahar
                    // gaya to wahi pakdo — goto check akela
                    // kaafi nahi. Sirf lane/hidden entry par.
                    if (jobEntry is EkStrip236.Entry.LaneTab ||
                        jobEntry is EkStrip236.Entry.HiddenGuestTab) {
                        val nowUrl = readCurrentUrl(wv).orEmpty()
                        if (nowUrl.isNotBlank() &&
                            nowUrl != "about:blank") {
                            val navNow = EkStrip236
                                .navigateDecision(jobEntry, nowUrl)
                            if (!navNow.allowed)
                                throw JobFailed(
                                    "lane bahar gaya: ${navNow.sach}")
                        }
                    }
                    if (JarvisBrowserSetup.consumeRenderGone()) {
                        // 2.3.7 crash sach EkStrip se: wahi
                        // profile me phir banega, guest login
                        // par nahi utrega. Job yahan fail —
                        // lane/tab registry recovery UI hook
                        // partial naam se (L3 note).
                        val rec = EkStrip236.crashRecovery(
                            jobEntry, lastFinalUrl, 0)
                        throw JobFailed(
                            "renderer_gone: ${rec.sach} " +
                                "(step $i: $action)")
                    }
                    Log.i(TAG, "step $i ok: $action")
                    // Per-step persistence: the step is DONE only once
                    // it is on disk — a kill one second later resumes
                    // after it, never before it.
                    completed.add(i)
                    if (jobId.isNotBlank()) {
                        JarvisBrowserJobStore.save(
                            ctx, jobId, steps.length(), completed, extracted, lastFinalUrl
                        )
                    }
                }
                // Final URL, read on the main thread before the WebView
                // is destroyed (wv.url is a main-thread getter). Only
                // when a step actually ran — when everything was
                // already complete (all steps skipped), the WebView is
                // still blank and reading it would clobber the saved
                // URL with about:blank. Falls back to the last goto
                // target on any failure.
                if (resumeFrom < steps.length()) {
                    lastFinalUrl = readCurrentUrl(wv) ?: lastFinalUrl
                }
            } finally {
                if (ownsWebView) mainHandler.post { wv.destroy() }
                setCurrentJob(null)
                Log.i(TAG, "job done: $jobDesc")
            }
            true
            }
            if (finished == null) {
                throw JobFailed(
                    "job timeout: ${JOB_TIMEOUT_MS / 1000}s se zyada lag gaya — " +
                        "plan watchdog ke andar poora nahi hua, isliye ruk gaya."
                )
            }
            // Success: the progress file is cleared (a re-run starts
            // fresh) and the real result contract is returned — the
            // executor reads ok/steps/finalUrl/extract/frames from it.
            // (Before this fix run() returned the bare `extracted`
            // object, so the executor's finalUrl/extract reads were
            // always empty — a contract bug, not a crash.)
            if (jobId.isNotBlank()) JarvisBrowserJobStore.clear(ctx, jobId)
            JSONObject().apply {
                put("ok", true)
                put("steps", steps.length())
                put("finalUrl", lastFinalUrl)
                put("extract", extracted)
                put("frames", JSONArray(framePaths))
            }
        }
    }

    /** Current URL from the main thread (WebView getters are main-thread only). Null on any failure. */
    private suspend fun readCurrentUrl(wv: WebView): String? =
        suspendCancellableCoroutine { cont ->
            mainHandler.post { cont.resume(runCatching { wv.url }.getOrNull()) }
        }
}
