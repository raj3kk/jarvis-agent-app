package com.jarvis.autonomous.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.util.Base64
import android.webkit.WebView
import com.jarvis.autonomous.agent.BrowserSearchAnswer
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * 2.4.5 Lane C R7 kaatna: BrowserScreen se pure helper /
 * top-level tukde alag file — vyavhaar bilkul wahi, sirf
 * move (private -> internal jahan caller dusri file me
 * hai; hostOfUrl ka object-wala roop hostOfUrl245 naam se,
 * kyunki BrowserUrl240 ka public hostOfUrl alag hai).
 * Koi composable state yahan nahi aaya: browse result,
 * tab-create timeout, foreground callbacks, popup faisla,
 * captcha jaanch/screenshot, pending extraction, process-
 * kill marker, search-card extraction aur JS eval — sab
 * param-only helper hain, JarvisBackgroundBrowser ki
 * haalat (tabs/scope) yahi BrowserScreen me kayam hai.
 * Caller wahi package (ui) me hain, isliye call-site
 * naam wahi rahe. Behaviour test Cycle245CTest.
 */

// ---------------------------------------------------------------------------
// Background-browse result (shared by mode (a) and the engine)
// ---------------------------------------------------------------------------

/** Outcome of one background browse. See the integration notes §5. */
enum class BrowserBrowseStatus {
    /** Page loaded and text extracted normally. */
    COMPLETED,

    /**
     * The browse job stopped before producing an answer — Android killed
     * the process mid-browse (detected on the next interaction via the
     * pending marker), or the job was cancelled while the app was alive.
     * The engine MUST speak the interrupted line and ask to retry; it
     * must NEVER invent page content for this result.
     */
    INTERRUPTED_PROCESS_KILLED,

    /** Load error or timeout (page never finished, JS stuck, etc.). */
    FAILED,

    /**
     * 3c (D3 human-assist-first): the page shows a captcha challenge.
     * No content is extracted from a challenge page — the assist
     * canvas takes over (CaptchaAssistCard) and the user solves it
     * in the Browser tab. Timeout = pause, never fail, never
     * auto-solve. The engine speaks the captcha line; the autonomous
     * loop must NOT retry the URL while it waits.
     */
    CAPTCHA
}

data class BrowserPageResult(
    val url: String,
    val title: String = "",
    val mainText: String = "",
    val isNonHttps: Boolean = false,
    val status: BrowserBrowseStatus = BrowserBrowseStatus.COMPLETED,
    val errorMessage: String = "",
    /**
     * 1.33.0 (search mode): raw JSON array of search-result cards
     * {title, url, snippet} from SEARCH_RESULTS_JS — "[]" when
     * none were found (the engine then falls back to [mainText]
     * or fails honestly). Empty for non-search browses.
     */
    val searchResultsJson: String = "",
    /**
     * 1.36.5 (Page Data) / 1.36.11 (unified): the full structured
     * JSON of this page (url/title/meta/headings/links/images/
     * forms/buttons/tables/text, plus searchResults when
     * searchMode) — the SAME JSON the browser tab's Data dialog
     * shows. One source of truth: collected once by
     * [JarvisBackgroundBrowser.collectPageInventory] and attached
     * here. Display-only: never spoken, never posted to chat
     * (the F1–F6 guards stay). "" when the collection failed
     * (the result is still COMPLETED — the page text is the
     * fallback, never a fabricated JSON).
     */
    val pageDataJson: String = ""
)

// ---------------------------------------------------------------------------
// URL helpers (used by the screen, the background engine, and the engine
// action spec — one normalisation rule everywhere)
// ---------------------------------------------------------------------------

/**
 * 1.28.1 (F2): a tab's WebView must be created within this long, or
 * the creation is treated as a provider stall — the chrome shows the
 * error + Retry instead of the app freezing on "Browser taiyaar ho
 * raha hai…" (G2). 15 s: long enough for a slow provider load on
 * slow data, short enough that the user never waits into an ANR.
 */
internal const val WEBVIEW_CREATE_TIMEOUT_MS: Long = 15_000L

/** Result of [createTabOffMainThread]. */
internal data class TabCreateResult(
    val tab: JarvisBackgroundBrowser.BrowserTab?,
    val timedOut: Boolean,
    val error: Exception?
)

/**
 * 1.28.1 (F2): run tab creation OFF the main thread with a timeout,
 * so a stalled System WebView provider degrades to an error instead
 * of freezing the app (ANR). A fast failure off the main thread
 * (this device needs UI-thread construction) falls back to the old
 * main-thread call once; a TIMEOUT never falls back — a main-thread
 * retry would stall identically. Returns null on timeout or on
 * failure of both attempts. Cancellation is never swallowed: a
 * cancelled creation rethrows [CancellationException].
 *
 * Phone proof still owed: whether DWebView construction works off
 * the main thread on this Vivo at all (B1/B5 checks). If it throws
 * fast on the device, the fallback keeps the 1.28.0 behaviour.
 */
internal suspend fun createTabOffMainThread(
    create: () -> JarvisBackgroundBrowser.BrowserTab?
): TabCreateResult {
    try {
        // 2.4.3 L2: list me lapeto — create() ka null
        // (profile fail) timeout nahi hai; bina lapete
        // dono null = profile fail par "15 second atka"
        // jhoothi wajah banti thi.
        val wrapped = withTimeoutOrNull(WEBVIEW_CREATE_TIMEOUT_MS) {
            withContext(Dispatchers.Default) { listOf(create()) }
        } ?: return TabCreateResult(null, true, null)
        return TabCreateResult(wrapped.firstOrNull(), false, null)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        val fallback = runCatching { create() }
        return TabCreateResult(
            fallback.getOrNull(), false,
            fallback.exceptionOrNull() as? Exception
        )
    }
}

/** Callbacks the visible Browser tab registers; cleared on tab dispose. */
data class ForegroundCallbacks(
    val onProgress: (Int) -> Unit,
    val onTitle: (String) -> Unit,
    val onUrlChanged: (String) -> Unit,
    val onError: (String) -> Unit,
    // 1.28.1 (F5/G8): console errors get their OWN channel. They
    // used to flow through onError into the load-error message,
    // where a "Page console error" could sit on screen and suppress
    // the watchdog stall error (the stall gate needs the load-error
    // text blank). A console error is page noise, not a load
    // failure — it must never block the stall path.
    val onConsoleError: (String) -> Unit = {}
)

/**
 * 2.4.4 G1 pure faisla: popup profile parent jaisa hi.
 * Guest parent ka popup guest jar me, login ka login me;
 * default jar (multi nahi, ek jar) = login. Ajnabi/
 * jaanch-fail (null) = popup band (null), login jar par
 * chupke kabhi nahi. Cap/fail par sach line, chup false
 * nahi. Tab id seq se takraav-band.
 */
internal object PopupTab244 {
    fun popupProfile(parentProfile: String?): String? =
        when (parentProfile?.trim()?.lowercase()) {
            "guest" -> "guest"
            "login", "default" -> "login"
            else -> null
        }

    fun capLine(maxTabs: Int): String =
        "$maxTabs live tabs pure hain bhai — popup nahi " +
            "khula, pehle ek tab band karo (partial sach)."

    fun failLine(wajah: String): String =
        "Popup nahi khula bhai — $wajah jaanch fail, " +
            "galat jar par nahi kholunga (partial sach)."

    fun nextTabId(
        prefix: String, millis: Long, seq: Long,
        existing: Set<String>
    ): String {
        var n = seq
        var id = "$prefix$millis-$n"
        while (id in existing) {
            n++
            id = "$prefix$millis-$n"
        }
        return id
    }
}

internal const val BROWSER_PENDING_PREFS245 = "jarvis_browser_pending"
internal const val BROWSER_PENDING_KEY245 = "pending_url"

internal data class CaptchaWait(
    val taskId: String,
    val site: String,
    val taskName: String,
    val url: String
)

/** D3 §3.2: challenge detection (DOM markers only — never a solver).
 *  'text' = a simple distorted-text captcha (img/input carrying
 *  "captcha" in src/name/id). reCAPTCHA/hCaptcha are checked
 *  first, so their pages never fall through to 'text'. */
// 2.4.4 G4: ek hi marker soochi JobCaptcha244 —
// JobEngine bhi wahi JS, slider/geetest dono jagah.
internal val CAPTCHA_CHECK_JS =
    com.jarvis.autonomous.browser.JobCaptcha244.JS

internal suspend fun checkCaptcha(webView: WebView, url: String): String {
    // 2.4.2 P2-2: eval fail/null/khaali = jaanch-fail,
    // "none" nahi (jhootha solved band), captcha daava
    // bhi nahi — caller Captcha243.faisla alag branch.
    // 2.4.3 L2: 'text' HITS set me HAI (purana comment
    // stale tha) aur 'unknown' bhi — dono jagah
    // (yahan + JobEngine) ek faisla CAPTCHA, yahan
    // text ko "none" karna band.
    val raw = runCatching { evaluateJs(webView, CAPTCHA_CHECK_JS, url) }.getOrNull()
    return com.jarvis.autonomous.agent.Captcha242.hitSach(raw)
}

/** WebView -> Base64 PNG, <=200KB (downscale until it fits, then
 *  null — the card degrades to text honestly, never blocks). */
internal fun captureCaptchaScreenshot(webView: WebView): String? {
    return runCatching {
        val w = webView.width
        val h = webView.height
        if (w <= 0 || h <= 0) return null
        var scale = 1.0f
        while (scale >= 0.25f) {
            val bw = (w * scale).toInt().coerceAtLeast(1)
            val bh = (h * scale).toInt().coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(scale, scale)
            webView.draw(canvas)
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            bitmap.recycle()
            val bytes = out.toByteArray()
            if (bytes.size <= 200 * 1024) {
                return Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
            scale *= 0.5f
        }
        null
    }.getOrNull()
}

internal fun hostOfUrl245(url: String): String? = runCatching {
    Uri.parse(url).host
}.getOrNull()?.takeIf { it.isNotBlank() }

internal class PendingExtraction(
    val tabId: String,
    val url: String,
    val deferred: CompletableDeferred<BrowserPageResult>,
    // 1.33.0: search mode rides on the pending extraction so
    // BOTH start sites (already-loaded shortcut in
    // loadAndExtract AND onPageFinished for a fresh load)
    // extract result cards, not just page text.
    val searchMode: Boolean = false
) {
    // 1.36.2 (F7): the URL actually being extracted. Starts as
    // the requested [url]; an accepted login redirect updates
    // it to the final URL (same-host + login flag). [url] itself
    // never mutates — browse() cleanup and the pending marker
    // still match on the requested URL.
    var effectiveUrl: String = url

    // onPageFinished can fire for sub-frames too; only the first win
    // starts extraction.
    val extractionStarted = AtomicBoolean(false)
}

// -- Process-kill marker (FULL CHECK spec, notes §5) -------------------

// B-M10: commit(), not apply(), for the pending-browse marker —
// mark AND clear. apply() is async: a process kill in the gap
// after browse() "cleared" the marker could resurrect a finished
// browse as "interrupted" on the next launch (or lose a genuinely
// pending one). commit() is synchronous and tiny; the cost is nil.
internal fun markPending(context: Context, url: String) {
    context.applicationContext
        .getSharedPreferences(BROWSER_PENDING_PREFS245, Context.MODE_PRIVATE)
        .edit().putString(BROWSER_PENDING_KEY245, url).commit()
}

internal fun clearPendingIfMine(context: Context, url: String) {
    val prefs = context.applicationContext
        .getSharedPreferences(BROWSER_PENDING_PREFS245, Context.MODE_PRIVATE)
    // B-M3: clear only if the marker is still OURS — never null
    // out another browse's marker (the cross-browse nulling bug).
    if (prefs.getString(BROWSER_PENDING_KEY245, null) == url) {
        prefs.edit().remove(BROWSER_PENDING_KEY245).commit()
    }
}

/** Fails the pending browse when the displayed URL is no longer
 *  the requested one (nonce-ignored: a preview "?v=" bump is not a
 *  navigation). Compares against the EFFECTIVE url (1.36.2 F7) —
 *  an accepted login redirect updated it to the final URL.
 *  Returns true when it failed the browse (caller stops), false
 *  when the URL is still ours. */
internal fun failIfUrlMoved(webView: WebView, pending: PendingExtraction, why: String): Boolean {
    if (urlsEqualIgnoringPreviewNonce(webView.url, pending.effectiveUrl)) return false
    pending.deferred.complete(
        BrowserPageResult(
            url = pending.url,
            status = BrowserBrowseStatus.FAILED,
            errorMessage = why
        )
    )
    return true
}

/**
 * 1.33.0 — extract search-result cards from the loaded results
 * page. At most 3 extractions, all inside the browse timeout:
 * initial, then ONE consent-wall accept click + re-extract
 * (Google's "Before you continue"), then ONE scroll +
 * re-extract (lazy-loaded cards). Returns the raw JSON array
 * string, or "[]" when no cards were found. Never throws —
 * a failed eval is an empty result, and the engine answers
 * from the page text or fails honestly.
 */
internal suspend fun extractSearchCards(
    webView: WebView,
    pending: PendingExtraction,
    pageText: String
): String {
    var cards = runCatching {
        evaluateJs(webView, BrowserSearchAnswer.SEARCH_RESULTS_JS, pending.effectiveUrl)
    }.getOrDefault("")
    if (cards.isBlank() || cards.trim() == "[]") {
        if (BrowserSearchAnswer.looksLikeConsentWall(pageText)) {
            runCatching {
                evaluateJs(webView, BrowserSearchAnswer.CONSENT_ACCEPT_JS, pending.effectiveUrl)
            }
            delay(1200L)
            if (pending.deferred.isCompleted) return "[]"
            if (failIfUrlMoved(
                    webView, pending,
                    "Consent accept ke baad page badal gaya — galat page ka text nahi liya."
                )
            ) {
                return "[]"
            }
            cards = runCatching {
                evaluateJs(webView, BrowserSearchAnswer.SEARCH_RESULTS_JS, pending.effectiveUrl)
            }.getOrDefault("")
        }
    }
    if (cards.isBlank() || cards.trim() == "[]") {
        runCatching {
            evaluateJs(webView, BrowserSearchAnswer.SCROLL_DOWN_JS, pending.effectiveUrl)
        }
        delay(800L)
        if (pending.deferred.isCompleted) return "[]"
        if (failIfUrlMoved(
                webView, pending,
                "Scroll ke baad page badal gaya — galat page ka text nahi liya."
            )
        ) {
            return "[]"
        }
        cards = runCatching {
            evaluateJs(webView, BrowserSearchAnswer.SEARCH_RESULTS_JS, pending.effectiveUrl)
        }.getOrDefault("")
    }
    return if (cards.isBlank()) "[]" else cards.trim()
}

internal suspend fun evaluateJs(
    webView: WebView,
    script: String,
    expectedUrl: String? = null
): String {
    // B-C4: the URL is re-checked immediately before the call, not
    // just at the start of extraction (nonce-ignored, as above).
    if (expectedUrl != null && !urlsEqualIgnoringPreviewNonce(webView.url, expectedUrl)) return ""
    return suspendCancellableCoroutine { continuation ->
        webView.evaluateJavascript(script) { raw ->
            if (continuation.isActive) {
                continuation.resume(decodeJsString(raw))
            }
        }
    }
}
