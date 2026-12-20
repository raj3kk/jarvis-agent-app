package com.jarvis.autonomous.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Message
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebView.HitTestResult
import android.webkit.WebViewClient
import wendu.dsbridge.DWebView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import com.jarvis.autonomous.agent.BrowserRecovery1910
import com.jarvis.autonomous.agent.JarvisBrain
import com.jarvis.autonomous.agent.OwnBrainPolicy
import com.jarvis.autonomous.agent.OwnLaneEngine
import com.jarvis.autonomous.agent.SigninCoordinator
import com.jarvis.autonomous.browser.BrowserLane233
import com.jarvis.autonomous.browser.EkStrip236
import com.jarvis.autonomous.agent.BrowserSearchAnswer
import com.jarvis.autonomous.browser.BrowserFlowTrace
import com.jarvis.autonomous.browser.BrowserFlowTracer
import com.jarvis.autonomous.browser.BrowserLoginCapture
import com.jarvis.autonomous.browser.AutoLoginRunner
import com.jarvis.autonomous.browser.BrowserPageInventory
import com.jarvis.autonomous.browser.BrowserVision
import com.jarvis.autonomous.browser.BrowserModePolicy
import com.jarvis.autonomous.browser.BrowserScreenMap
import com.jarvis.autonomous.browser.CaptchaHudSurfacePolicy
import com.jarvis.autonomous.browser.BrowserSignInPolicy
import com.jarvis.autonomous.browser.TabPurposePolicy
import com.jarvis.autonomous.browser.FlowStepStatus
import com.jarvis.autonomous.browser.GoogleSignInGuard
import com.jarvis.autonomous.browser.JarvisBrowserFileHost
import com.jarvis.autonomous.browser.JarvisCookieLogin
import com.jarvis.autonomous.browser.JarvisUploadBridge
import com.jarvis.autonomous.browser.PageInventory
import com.jarvis.autonomous.browser.JarvisBrowserSetup
import com.jarvis.autonomous.data.AgentPlanStore
import com.jarvis.autonomous.data.CredentialVault
import com.jarvis.autonomous.data.CaptchaAssistState
import com.jarvis.autonomous.data.CaptchaSource
import com.jarvis.autonomous.data.CaptchaStatus
import com.jarvis.autonomous.data.HubWsClient
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.BrowserHistoryEntry
import com.jarvis.autonomous.data.BrowserHistoryStore
import com.jarvis.autonomous.data.BrowserTabKind
import com.jarvis.autonomous.data.BrowserTabState
import com.jarvis.autonomous.data.BrowserTabStore
import com.jarvis.autonomous.data.JarvisStore
import com.jarvis.autonomous.service.JarvisAccessibilityService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * S3 — In-app browser for JarvisAgentApp 1.4.0.
 *
 * Self-contained screen + shared browser engine. This file is the ONLY
 * place browser code lives (coordinator wires it in; it does not edit
 * MainActivity / JarvisAgentEngine / LlmClient itself — see
 * INTEGRATION_NOTES_Browser.md at the repo root for the wiring spec).
 *
 * TWO MODES, ONE WebView ENGINE (user refinement 2026-11-02 23:00 IST):
 *  (a) BACKGROUND (default for question-answering): Jarvis loads the page
 *      in the shared, headless WebView owned by [JarvisBackgroundBrowser]
 *      — no Chrome, no leaving the app, no visible page load the user
 *      has to watch — extracts title + main text, and the engine speaks
 *      / shows the ANSWER directly.
 *  (b) FOREGROUND show: only when the user explicitly wants to SEE the
 *      page, the SAME already-loaded WebView is shown in the Browser tab
 *      via [BrowserHostState.showLoadedPage] — no reload, because the
 *      screen only calls loadUrl when webView.url differs from the target.
 *
 * SAFETY RULE (miss-analysis item 11, enforced by the ENGINE, not by
 * this screen alone): Jarvis opens only URLs the user asked for, or
 * URLs Jarvis explicitly proposed AND the user approved. This screen
 * never auto-loads an unapproved URL — manual typing is the user
 * asking, by definition. See the integration notes for the exact rule.
 *
 * THEME (miss-analysis item 10): AUREON theme (1.68.0), same as the rest
 * of the app — beige background, black primary, maroon accent, black
 * text, black-60% muted. No default grey screens.
 *
 * SHARED RENDERING ENGINE (preview decision 2026-11-02 23:09 IST):
 * the WebView setup here is NOT tab-only. [JarvisWebView] is the
 * reusable composable the Projects localhost preview renders through
 * too, and [JarvisBackgroundBrowser.obtainWebView] is the shared
 * factory/configuration (full HTML + CSS + JS execution, DOM storage,
 * image loading, multi-page navigation). "Open in Browser" is
 * [BrowserHostState.openInBrowser]: a preview URL opens full-screen in
 * the Browser tab through the same instance, without reloading where
 * possible. See INTEGRATION_NOTES_Browser.md §14.
 *
 * The browser NEVER leaves the app on its own: links stay in the
 * WebView (shouldOverrideUrlLoading returns false only for http/https),
 * and the external-browser / share buttons fire ONLY on an explicit
 * user tap. External open is OFF by default — there is no automatic
 * ACTION_VIEW anywhere in this file.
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
private const val WEBVIEW_CREATE_TIMEOUT_MS: Long = 15_000L

/** Result of [createTabOffMainThread]. */
private data class TabCreateResult(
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
private suspend fun createTabOffMainThread(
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

// 2.4.0 R7: URL helpers -> BrowserUrl240.kt (behaviour test Cycle240Test).
// 2.3.9 R7: BrowserHostState/JarvisBrowserHost -> BrowserHost239.kt (host-state alag file).

// ---------------------------------------------------------------------------
// Shared WebView engine (background mode + foreground screen share it)
// ---------------------------------------------------------------------------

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

/**
 * Retained, headless-capable browser engine.
 *
 * HOSTING (refinement spec, R3.4 tabs): one DWebView instance per
 * tab, owned by this singleton — NOT by any Compose tab. Tab
 * WebViews are created lazily with the application context,
 * survive tab switches and tab disposal, and are destroyed only by
 * [closeTab] or an explicit [destroy] call at app shutdown. The
 * foreground tab borrows the ACTIVE tab's instance through
 * AndroidView (and returns it without destroying it in onRelease),
 * which is exactly how mode (b) shows an already-loaded page
 * without reloading.
 *
 * Multi-tab trade-off (honest limitation, see notes §11): a
 * background browse drives the ACTIVE tab's WebView, so it
 * navigates the visible page away. The engine must therefore only
 * background-browse when the Browser tab is not currently visible,
 * or tell the user the visible page will change. Foreground jobs
 * (JobEngine with the active tab) are the exception by design —
 * the user watches Jarvis work live in the Browser tab.
 */
object JarvisBackgroundBrowser {

    private const val PREFS_NAME = "jarvis_browser_pending"
    private const val KEY_PENDING_URL = "pending_url"

    // -- R3.4: browser tabs (max 5) -------------------------------------
    // Each tab owns its own DWebView (a WebView subclass — the
    // foreground tab AND the JobEngine drive the ACTIVE tab through
    // the same DWebView, so the user watches Jarvis work live in
    // the Browser tab). Tabs are created on demand, destroyed on
    // close (WebView.destroy()), and never survive app shutdown.
    // The old single `sharedWebView` is now tab 0 of this registry;
    // obtainWebView() still returns the ACTIVE tab's WebView, so
    // every existing caller (browse(), recheckCaptcha(),
    // JarvisWebView, Projects preview) keeps working unchanged.
    // RAM note (honest): each WebView holds its own renderer
    // process memory; the cap of 5 bounds it. Per-tab RAM is not
    // measurable from the app — the U7 diagnostics RAM sample
    // (whole-process) is the only number; a 5-tab session that
    // feels heavy is a phone-test observation (O-T10).
    // 1.34.0 (multitask §1.1): two tab kinds. A FOREGROUND tab is
    // the tab the user sees in the Browser tab — driven only by the
    // user directly, or by a foreground job the user is watching.
    // A BACKGROUND tab is a headless DWebView owned by ONE task —
    // created by the engine, never shown as "active", never
    // navigated by the user. Background work gets its OWN tabs;
    // the active (user-visible) tab is NEVER navigated by
    // background work. `taskId` binds a background tab to its task
    // (null = no task bound — an idle finished-task tab).
    data class BrowserTab(
        val id: String,
        val webView: DWebView,
        val kind: BrowserTabKind = BrowserTabKind.FOREGROUND,
        var taskId: String? = null,
        // Samajhdar P3: what this tab is for (short label, set
        // from the task goal at acquire time; persisted via
        // BrowserTabState.purpose).
        var purpose: String = "",
        var lastUsedMs: Long = System.currentTimeMillis(),
        // 1.65.0 (Phone Control): the display this tab lives on
        // (Display.DEFAULT_DISPLAY = the main screen; a helper
        // display id = the trusted virtual display). A background
        // tab on the virtual display is hosted by
        // [virtualDisplayHost] (Presentation); the host is
        // released when the tab closes (a leaked Presentation
        // keeps the display alive).
        val displayId: Int = android.view.Display.DEFAULT_DISPLAY,
        var virtualDisplayHost: com.jarvis.autonomous.browser.VirtualDisplayHost? = null,
        // 2.4.4 G1: tab ka asal profile tab par bandha —
        // guest popup persist/restore/crash par login tab
        // banke na uthe. Guest tab save hi nahi hota.
        val profile: String =
            com.jarvis.autonomous.browser.EkBrowser235.LOGIN_PROFILE
    )

    const val MAX_TABS = 5

    // 2.4.4 G1: tab id seq — purana millis+tabs.size band-
    // khol par takra sakta tha (ek hi millis, wahi size).
    private val tabSeq244 =
        java.util.concurrent.atomic.AtomicLong(0L)

    private fun nayaTabId(prefix: String): String =
        PopupTab244.nextTabId(
            prefix, System.currentTimeMillis(),
            tabSeq244.incrementAndGet(),
            tabs.map { it.id }.toSet() +
                savedTabStates.map { it.tabId }.toSet())

    /** Live tabs (a loaded WebView each). The invariant is live WebViews ≤ 5 (§1.2). */
    private val tabs = mutableListOf<BrowserTab>()

    /**
     * 1.34.0 (multitask §2.2): SAVED tabs — persisted records with
     * no WebView (unlimited). A tab beyond the live cap is a saved
     * record; tapping it, or its task needing it, loads it into a
     * live slot (lazy restore). The UI must say this in one line
     * ("5 live tabs — baaki saved hain, tap karte hi khul jayenge"),
     * never pretend 20 tabs are all live.
     */
    private val savedTabStates = mutableListOf<BrowserTabState>()

    private var activeTabId: String? = null

    /** Per-tab serialisation (§1.1): each background tab has its own mutex; different tabs run concurrently, the same tab never runs two steps at once. Replaces the global browseMutex for tab-scoped work. */
    private val tabMutexes = mutableMapOf<String, Mutex>()

    /** The mutex for one tab (created on demand). */
    fun tabMutex(tabId: String): Mutex = synchronized(tabMutexes) {
        tabMutexes.getOrPut(tabId) { Mutex() }
    }

    /** Snapshot of a live tab as a persistable state (URL/title read live from the WebView). */
    private fun BrowserTab.toState(): BrowserTabState = BrowserTabState(
        tabId = id,
        kind = kind,
        url = webView.url ?: "",
        title = webView.title ?: "",
        taskId = taskId,
        purpose = purpose,
        createdAtMs = 0L,
        lastUsedMs = lastUsedMs
    )

    /** Live + saved tab states, most-recently-used first (the tab strip reads this). */
    fun listTabStates(): List<BrowserTabState> {
        // 1.76.0: hidden backend tabs never appear anywhere.
        val live = tabs
            .filter { it.kind != BrowserTabKind.HIDDEN_BACKEND }
            .map { it.toState() }
        val liveIds = live.map { it.tabId }.toSet()
        val saved = savedTabStates.filterNot { it.tabId in liveIds }
        return (live + saved).sortedByDescending { it.lastUsedMs }
    }

    /** A live tab by id, or null. */
    fun tabById(tabId: String): BrowserTab? = tabs.firstOrNull { it.id == tabId }

    /** The tab bound to one task (background tabs only), or null. */
    fun tabForTask(taskId: String): BrowserTab? =
        tabs.firstOrNull { it.kind == BrowserTabKind.BACKGROUND && it.taskId == taskId }

    /**
     * 1.34.0 (multitask §1.2): get or create the background tab for
     * one task. Reuses the tab already bound to the task; else
     * creates a new background tab; when the live cap is hit, an
     * idle background tab is evicted first (its state is saved
     * before destroy, so nothing is lost). Returns null when no
     * slot can be freed — the caller WAITS (the task stays queued,
     * chat line says so). Never evicts a foreground/user tab and
     * never evicts a background tab whose step is in flight (its
     * per-tab mutex is locked).
     * 1.65.0: [displayId] is the virtual-display target — a
     * background browse for a hidden-display run gets a tab
     * hosted ON the helper's display (via Presentation) instead
     * of an unattached application-context WebView. A tab is
     * reused only when its task AND its display match; a
     * main-display tab is never handed to a hidden run.
     */
    fun acquireBackgroundTab(
        context: Context,
        taskId: String,
        displayId: Int = android.view.Display.DEFAULT_DISPLAY,
        // Samajhdar P3: the task goal — distilled into the tab's
        // purpose label so the tab is named work, not plumbing.
        goal: String = ""
    ): BrowserTab? {
        tabForTask(taskId)?.let {
            if (it.displayId == displayId) {
                it.lastUsedMs = System.currentTimeMillis()
                if (goal.isNotBlank()) {
                    it.purpose = TabPurposePolicy.labelFor(goal)
                }
                return it
            }
            // Same task, wrong display: unbind the old tab (it
            // becomes an idle finished-task tab, evictable) and
            // create a fresh one on the right display — two tabs
            // must never be bound to one task.
            it.taskId = null
        }
        if (tabs.size < MAX_TABS) return newBackgroundTab(context, taskId, displayId, goal)
        val states = tabs.map { it.toState() }
        val finishedIds = tabs.filter { it.kind == BrowserTabKind.BACKGROUND && it.taskId == null }
            .map { it.id }.toSet()
        val queuedIds = tabs.filter {
            it.kind == BrowserTabKind.BACKGROUND && it.taskId != null && !tabMutex(it.id).isLocked
        }.map { it.id }.toSet()
        val midStepIds = tabs.filter { tabMutex(it.id).isLocked }.map { it.id }.toSet()
        val victim = BrowserTabStore.evictionCandidate(states, finishedIds, queuedIds, midStepIds)
            ?: return null
        evictTabToSaved(victim.tabId)
        return newBackgroundTab(context, taskId, displayId, goal)
    }

    /** Evict one live background tab to a saved record (state saved before destroy — nothing is lost). */
    private fun evictTabToSaved(tabId: String) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx < 0) return
        // 2.3.7 L3: lane/hidden evict kabhi nahi (EkStrip faisla)
        val evict = EkStrip236.evictDecision(
            EkStrip236.entryForTabKind(tabs[idx].kind.name, tabId))
        if (!evict.allowed) {
            JarvisStateRepository.addDiagnostic(
                "browser", "EK_STRIP_EVICT_ROKA", evict.sach)
            return
        }
        val tab = tabs.removeAt(idx)
        savedTabStates.removeAll { it.tabId == tabId }
        if (tab.profile == com.jarvis.autonomous.browser
                .EkBrowser235.GUEST_PROFILE) {
            // 2.4.4 G1: guest tab saved record nahi banta
            // (restore login jar par khulta) — destroy hi.
            runCatching { tab.webView.stopLoading() }
            runCatching { tab.webView.destroy() }
            if (activeTabId == tabId) {
                activeTabId = tabs.firstOrNull()?.id
            }
            tabsVersion++
            profileSach237 = PopupTab244.capLine(MAX_TABS)
            return
        }
        savedTabStates.add(tab.toState().copy(lastUsedMs = System.currentTimeMillis()))
        runCatching { tab.virtualDisplayHost?.release() }
        runCatching { tab.webView.stopLoading() }
        runCatching { tab.webView.destroy() }
        if (activeTabId == tabId) {
            activeTabId = tabs.firstOrNull()?.id
        }
        tabsVersion++
    }

    /** Create a background tab (not active, never shown in the strip as active). Null at the cap with no evictable tab. */
    private fun newBackgroundTab(
        context: Context,
        taskId: String,
        displayId: Int = android.view.Display.DEFAULT_DISPLAY,
        goal: String = ""
    ): BrowserTab? {
        if (tabs.size >= MAX_TABS) return null
        val id = nayaTabId("tab-bg-")
        // 1.65.0: a virtual-display tab's WebView is created with
        // the display's context and hosted via Presentation; when
        // the display is gone (helper down) the tab falls back to
        // the headless application-context WebView — never a crash,
        // never a main-display tab for a hidden run (the caller
        // checks displayId on the returned tab).
        var host: com.jarvis.autonomous.browser.VirtualDisplayHost? = null
        val webViewOrNull = if (displayId != android.view.Display.DEFAULT_DISPLAY) {
            val dm = context.getSystemService(android.hardware.display.DisplayManager::class.java)
            val display = dm?.getDisplay(displayId)
            if (display != null) {
                val displayContext = context.createDisplayContext(display)
                val wv = createTabWebView(displayContext, id)
                if (wv != null) {
                    host = com.jarvis.autonomous.browser.VirtualDisplayHost(context, displayId)
                    if (!host.host(wv)) {
                        host = null
                    }
                }
                wv
            } else {
                createTabWebView(context.applicationContext, id)
            }
        } else {
            createTabWebView(context.applicationContext, id)
        }
        // B2: guest profile fail = tab hi nahi (login/default
        // jar par guest kaam kabhi nahi); sach profileSach237 me.
        val webView = webViewOrNull ?: return null
        val tab = BrowserTab(
            id = id,
            webView = webView,
            kind = BrowserTabKind.BACKGROUND,
            taskId = taskId,
            purpose = TabPurposePolicy.labelFor(goal),
            displayId = displayId,
            virtualDisplayHost = host
        )
        tabs.add(tab)
        tabsVersion++
        return tab
    }

    /**
     * 1.76.0 (vc141): the separate hidden backend browser tab
     * for AI Mode / live search. One dedicated DWebView,
     * application-context (headless), JS-bridge extraction via
     * browse(), no Accessibility, never active, never listed,
     * never mini-screen. Cookies/session persist through the
     * shared WebView cookie store (permanent policy); the
     * visible browser's tabs/history are untouched. Process
     * kill recovery: the tab is recreated on next use and the
     * session record (engine) decides reuse vs new chat.
     * Background JS throttling risk: extraction waits for
     * page-finish + settle inside browse(); a throttled/
     * blank result classifies EMPTY and falls back honestly.
     */
    fun acquireHiddenBackendTab(context: Context): BrowserTab? {
        tabs.firstOrNull { it.kind == BrowserTabKind.HIDDEN_BACKEND }
            ?.let { existing ->
                // B2: zinda hidden tab bhi guest profile par
                // pakka ho tabhi reuse — warna hatao, AI Mode
                // login jar par kabhi nahi chalega.
                val asal = runCatching {
                    androidx.webkit.WebViewCompat
                        .getProfile(existing.webView).name
                }.getOrDefault("default")
                if (asal != com.jarvis.autonomous.browser
                        .EkBrowser235.GUEST_PROFILE) {
                    tabs.remove(existing)
                    runCatching { existing.webView.destroy() }
                    profileSach237 = EkStrip236
                        .profileFailSachLine(
                            EkStrip236.GUEST_PROFILE, asal, true)
                    return null
                }
                existing.lastUsedMs = System.currentTimeMillis()
                return existing
            }
        if (tabs.size >= MAX_TABS) {
            // Evict an idle background tab; never foreground,
            // never another hidden backend tab.
            val victim = tabs.firstOrNull {
                it.kind == BrowserTabKind.BACKGROUND &&
                    it.taskId == null && !tabMutex(it.id).isLocked
            } ?: return null
            evictTabToSaved(victim.id)
        }
        val id = "tab-hidden-backend"
        // 2.3.6: hidden-backend AI Mode guest profile par
        // (login pehchan chhupe kaam me nahi). Zinda purana tab
        // restart tak purane profile par — partial naam se.
        // B2 fail-closed: guest profile na lage to hidden tab
        // hi nahi banta, AI Mode login jar par kabhi nahi
        // chalega. Sach profileSach237 UI line me hai.
        val webView = createTabWebView(context.applicationContext, id,
            profile = com.jarvis.autonomous.browser.EkBrowser235.GUEST_PROFILE)
            ?: return null
        val tab = BrowserTab(
            id = id,
            webView = webView,
            kind = BrowserTabKind.HIDDEN_BACKEND,
            taskId = "ai-mode-backend",
            purpose = "ai-mode",
            profile = com.jarvis.autonomous.browser
                .EkBrowser235.GUEST_PROFILE
        )
        tabs.add(tab)
        return tab
    }

    /** Bumped on every tab add/close/switch so the tab strip recomposes. */
    var tabsVersion by mutableStateOf(0)
        private set

    // 2.3.7 L3 hook7: profile-fail sach line (createTabWebView
    // set kare, BrowserScreen laneSach ke neeche dikhaye).
    var profileSach237 by mutableStateOf("")
        private set

    // 1.91.0: bumped when a crashed tab's WebView is recreated,
    // so the AndroidView re-keys and hosts the NEW WebView
    // instead of the dead one.
    var recoveryGeneration by mutableStateOf(0)
        private set
    private val recoveryTimesByTab = mutableMapOf<String, MutableList<Long>>()

    /** The ACTIVE tab's current URL (null when no tab). */
    fun activeTabUrl(): String? =
        tabs.firstOrNull { it.id == activeTabId }?.webView?.url

    /** Snapshot of the tabs (id + live WebView; url/title read live from the WebView). */
    fun listTabs(): List<BrowserTab> = tabs.toList()

    fun activeTabId(): String? = activeTabId

    /**
     * 1.27.0 (B2): create the first tab BEFORE the first
     * composition reads [activeTabId], so the Browser tab's
     * tabKey is the real tab id from the very first frame —
     * never "" -> "tab-..." mid-load. That flip re-keyed the
     * AndroidView and detached the WebView while Google was
     * still loading, losing the load entirely. Idempotent:
     * returns the existing (active) tab when one already
     * exists. WebViewBrowserScreen calls this in `remember`
     * before the tab strip reads the active tab id.
     */
    /** Pehla tab na bane (profile fail-closed) to null —
     * crash nahi, sach line profileSach237 me dikhegi. */
    fun ensureFirstTab(context: Context): BrowserTab? =
        runCatching { activeTab(context) }.getOrNull()

    /** The ACTIVE tab's DWebView (null when no tab exists yet). */
    fun activeTabDWebView(context: Context): DWebView? {
        if (tabs.isEmpty()) return null
        return activeTab(context).webView
    }

    /**
     * 1.36.8 (vc 90) — one tab's DWebView by id (null when the tab
     * is gone). The autonomous agent driver runs JobEngine steps
     * on the task's OWN background tab through this — the visible
     * tab is never touched by agent work.
     */
    fun tabDWebView(tabId: String): DWebView? =
        tabs.firstOrNull { it.id == tabId }?.webView

    private fun activeTab(context: Context): BrowserTab {
        val current = tabs.firstOrNull { it.id == activeTabId }
        if (current != null) return current
        val first = tabs.firstOrNull()
        if (first != null) {
            activeTabId = first.id
            return first
        }
        return newTab(context) ?: throw IllegalStateException(
            profileSach237.ifBlank {
                "Browser tab nahi bana bhai — profile jaanch " +
                    "fail, sach line upar hai." })
    }

    /**
     * Open a new tab (returns null at the cap of 5 — the caller
     * shows the live-tabs line). The new tab becomes active. The
     * tab starts blank (Google on first load, same as the old
     * single-tab behaviour in JarvisWebView).
     */
    fun newTab(
        context: Context, isPopup: Boolean = false,
        purpose: String = "",
        // 2.4.4 G1: profile param — guest popup guest jar
        // me hi khulega, purana default LOGIN fail-open band.
        profile: String = com.jarvis.autonomous.browser
            .EkBrowser235.LOGIN_PROFILE,
        activate: Boolean = true,
        kind: BrowserTabKind = BrowserTabKind.FOREGROUND,
        taskId: String? = null
    ): BrowserTab? {
        if (!com.jarvis.autonomous.browser.EkStrip236
                .validProfile(profile)) {
            profileSach237 = PopupTab244.failLine("profile")
            JarvisStateRepository.addDiagnostic(
                "browser", "POPUP_PROFILE_GALAT",
                "galat profile '$profile', tab roka")
            return null
        }
        if (tabs.size >= MAX_TABS) {
            // Cap par chup null nahi — sach line UI me.
            profileSach237 = PopupTab244.capLine(MAX_TABS)
            JarvisStateRepository.addDiagnostic(
                "browser", "TAB_CAP",
                "tab cap $MAX_TABS, naya tab roka")
            return null
        }
        val id = nayaTabId("tab-")
        val wv = createTabWebView(
            context.applicationContext, id, isPopup,
            profile = profile) ?: return null
        val tab = BrowserTab(
            id = id,
            webView = wv,
            kind = kind,
            taskId = taskId,
            purpose = purpose.take(TabPurposePolicy.MAX_PURPOSE_CHARS),
            profile = profile
        )
        tabs.add(tab)
        if (activate) activeTabId = tab.id
        // Cap sach line safal tab ke baad stale na rahe
        // (profile-fail sach line createTabWebView ki hai,
        // wo nahi mit ti).
        if (profileSach237 == PopupTab244.capLine(MAX_TABS)) {
            profileSach237 = ""
        }
        tabsVersion++
        startTabSaveTimer(context)
        // Guest tab persist nahi (saveTabsNow bhi rokta hai).
        if (profile != com.jarvis.autonomous.browser
                .EkBrowser235.GUEST_PROFILE) {
            persistTabsSoon(context)
        }
        return tab
    }

    /** Close a tab: destroy its WebView, activate a neighbour. A saved (not yet live) tab closes from its record. */
    fun closeTab(tabId: String) {
        val idx = tabs.indexOfFirst { it.id == tabId }
        // 2.3.7 L3: hidden guest tab band kabhi nahi (suraksha);
        // task tab ka x-guard TabStripRow me hai — engine ka
        // TAB_CLOSE khatm hue background tab ko band kar sake.
        if (idx >= 0 && tabs[idx].kind ==
            BrowserTabKind.HIDDEN_BACKEND) {
            JarvisStateRepository.addDiagnostic(
                "browser", "EK_STRIP_CLOSE_ROKA",
                EkStrip236.closeDecision(
                    EkStrip236.Entry.HiddenGuestTab).sach)
            return
        }
        if (idx < 0) {
            // Saved tab: drop the record (kept in recently-closed for re-open).
            val saved = savedTabStates.firstOrNull { it.tabId == tabId }
            if (saved != null && saved.kind ==
                BrowserTabKind.HIDDEN_BACKEND) return
            if (saved != null) {
                savedTabStates.removeAll { it.tabId == tabId }
                recordClosedTab(saved)
                tabsVersion++
            }
            return
        }
        val tab = tabs.removeAt(idx)
        val ctx = tab.webView.context
        // 2.4.4 G1: guest tab recently-closed me nahi —
        // wahan se restore login jar par khulta.
        if (tab.profile != com.jarvis.autonomous.browser
                .EkBrowser235.GUEST_PROFILE) {
            recordClosedTab(tab.toState())
        }
        runCatching { tab.virtualDisplayHost?.release() }
        runCatching { tab.webView.stopLoading() }
        runCatching { tab.webView.destroy() }
        if (activeTabId == tabId) {
            activeTabId = tabs.getOrNull((idx - 1).coerceAtLeast(0))?.id
                ?: tabs.firstOrNull()?.id
        }
        tabsVersion++
        persistTabsSoon(ctx)
    }

    /** 2.1.0 F-28: window.close() wala popup tab band karo. */
    fun closeTabByWebView(webView: WebView) {
        val tab = tabs.firstOrNull { it.webView === webView } ?: return
        closeTab(tab.id)
    }

    /** Keep a closed tab in the recently-closed list (last 10, §2.4) so a mistaken close re-opens by tap. */
    private fun recordClosedTab(state: BrowserTabState) {
        if (state.url.isBlank()) return
        runCatching {
            val section = JarvisStore.getSection(JarvisStore.SEC_BROWSER_HISTORY)
            val entries = BrowserHistoryStore.decodeEntries(section)
            val closed = BrowserHistoryStore.recordClosed(
                BrowserHistoryStore.decodeRecentlyClosed(section), state
            )
            JarvisStore.setSection(
                JarvisStore.SEC_BROWSER_HISTORY,
                BrowserHistoryStore.encode(entries, closed)
            )
        }
    }

    /** Re-open a recently-closed tab (creates a live tab from its saved record). */
    fun reopenClosedTab(context: Context, tabId: String) {
        val state = loadRecentlyClosed().firstOrNull { it.tabId == tabId } ?: return
        savedTabStates.removeAll { it.tabId == tabId }
        savedTabStates.add(state)
        restoreSavedTab(context, tabId)
    }

    /** Switch the active tab (no-op for an unknown id; saved tabs use [restoreSavedTab]). */
    fun switchTab(tabId: String) {
        if (tabs.none { it.id == tabId }) return
        if (activeTabId != tabId) {
            activeTabId = tabId
            tabs.firstOrNull { it.id == tabId }?.lastUsedMs = System.currentTimeMillis()
            tabsVersion++
            persistTabsSoon(tabs.firstOrNull { it.id == tabId }?.webView?.context)
        }
    }

    /** Samajhdar P3: name a tab's purpose (persisted). */
    fun setTabPurpose(tabId: String, purpose: String) {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return
        tab.purpose = purpose.take(TabPurposePolicy.MAX_PURPOSE_CHARS)
        tabsVersion++
        persistTabsSoon(tab.webView.context)
    }

    /**
     * Samajhdar P2: drop a task binding without closing the tab
     * (automation session check borrows a tab, then frees it so
     * the real task can reuse it by purpose/host).
     */
    fun releaseTaskBinding(taskId: String) {
        var changed = false
        tabs.forEach {
            if (it.taskId == taskId) {
                it.taskId = null
                changed = true
            }
        }
        if (changed) {
            tabsVersion++
            persistTabsSoon(tabs.firstOrNull()?.webView?.context)
        }
    }

    /** Samajhdar P3: tabs with a step in flight (mutex locked). */
    fun midStepTabIds(): Set<String> =
        tabs.filter { tabMutex(it.id).isLocked }.map { it.id }.toSet()

    /**
     * Samajhdar P3 — purpose-aware foreground show. Before this,
     * every show loaded into whichever tab was active, overwriting
     * the user's (or another task's) visible page. Now: reuse the
     * live tab with this purpose/host (switch to it), else open a
     * new tab when a slot is free, else — only at the cap with no
     * evictable tab — overwrite the active tab AND say so in the
     * returned note. The caller then sets the host foreground URL
     * (BrowserHostState.showLoadedPage), which loads into the now
     * -active tab only when the URL differs.
     */
    fun prepareForegroundShow(context: Context, url: String, purpose: String): String {
        val label = TabPurposePolicy.labelFor(purpose)
        val liveStates = tabs.map { it.toState() }
        val reusable = TabPurposePolicy.findReusableTab(
            liveStates, label, TabPurposePolicy.hostOf(url),
            allowTaskBound = true
        )
        if (reusable != null) {
            switchTab(reusable.tabId)
            if (label.isNotBlank()) setTabPurpose(reusable.tabId, label)
            return "usi kaam wala tab khola (${reusable.tabId})"
        }
        if (tabs.size < MAX_TABS) {
            val created = newTab(context, purpose = label)
            if (created != null) return "naya tab khola (${created.id})"
        }
        // At cap: evict a purpose-less idle background tab if one
        // exists, then open fresh; only with nothing evictable
        // does the active tab get overwritten — and the note
        // says so plainly.
        val victim = TabPurposePolicy.evictionOrder(
            liveStates, midStepTabIds()
        ).firstOrNull { it.taskId == null }
        if (victim != null) {
            evictTabToSaved(victim.tabId)
            val created = newTab(context, purpose = label)
            if (created != null) {
                return "purana khaali tab hata ke naya tab khola (${created.id})"
            }
        }
        val active = tabs.firstOrNull { it.id == activeTabId }
        if (active != null && label.isNotBlank()) {
            setTabPurpose(active.id, label)
        }
        return "saare 5 tab band hain — khula hua tab hi badalna pada"
    }

    /**
     * 1.34.0 (multitask §2.2): open a SAVED tab — its WebView is
     * created on demand (lazy restore) and its URL re-loaded with
     * the saved scroll position (one retry). A live tab just
     * switches. Creation runs off-main with the same timeout +
     * main-thread fallback as new tabs.
     */
    fun restoreSavedTab(context: Context, tabId: String) {
        if (tabs.any { it.id == tabId }) {
            switchTab(tabId)
            return
        }
        val state = savedTabStates.firstOrNull { it.tabId == tabId } ?: return
        scope.launch {
            val result = createTabOffMainThread { createLiveTabFromState(context, state) }
            val tab = result.tab
            if (tab != null) {
                activeTabId = tab.id
                tabsVersion++
                persistTabsSoon(context)
            }
        }
    }

    /** Create a live tab from a saved record (URL re-loaded, scroll restore armed). Null at the live cap with no evictable tab. */
    private fun createLiveTabFromState(context: Context, state: BrowserTabState): BrowserTab? {
        if (tabs.size >= MAX_TABS) {
            val states = tabs.map { it.toState() }
            val finishedIds = tabs.filter { it.kind == BrowserTabKind.BACKGROUND && it.taskId == null }
                .map { it.id }.toSet()
            val queuedIds = tabs.filter {
                it.kind == BrowserTabKind.BACKGROUND && it.taskId != null && !tabMutex(it.id).isLocked
            }.map { it.id }.toSet()
            val midStepIds = tabs.filter { tabMutex(it.id).isLocked }.map { it.id }.toSet()
            val victim = BrowserTabStore.evictionCandidate(states, finishedIds, queuedIds, midStepIds)
                ?: return null
            evictTabToSaved(victim.tabId)
        }
        // B2: saved guest tab guest profile fail par uthega hi
        // nahi (record saved me bacha rahega, login jar par
        // guest page kabhi nahi khulega).
        val wv = createTabWebView(
            context.applicationContext, state.tabId,
            profile = EkStrip236.profileFor(
                EkStrip236.entryForTabKind(
                    state.kind.name, state.tabId))) ?: return null
        val tab = BrowserTab(
            id = state.tabId,
            webView = wv,
            kind = state.kind,
            taskId = state.taskId,
            purpose = state.purpose,
            lastUsedMs = System.currentTimeMillis(),
            profile = EkStrip236.profileFor(
                EkStrip236.entryForTabKind(
                    state.kind.name, state.tabId))
        )
        tabs.add(tab)
        savedTabStates.removeAll { it.tabId == state.tabId }
        if (state.url.isNotBlank()) {
            runCatching { tab.webView.loadUrl(state.url) }
            if (state.scrollY != 0 || state.scrollX != 0) {
                pendingScrollRestores[state.tabId] = state.scrollX to state.scrollY
            }
        }
        return tab
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var foregroundCallbacks: ForegroundCallbacks? = null
    // 1.28.4 (G2): the Browser tab sets this to receive long-press
    // hits from the tab WebViews (copy link / open in new tab /
    // download / save image / share). Null when no screen is
    // listening — a hit then does nothing (the native text menu
    // still works for plain text).
    @Volatile
    var onLongPress: ((BrowserLongPressTarget) -> Unit)? = null
    // 1.34.0 (multitask §1.1): per-tab pending extractions, keyed by
    // tab id. The old single `pendingExtraction` slot + global
    // `browseMutex` serialised ALL background browses (one at a
    // time); each tab now has its own slot and its own mutex
    // ([tabMutex]), so different tabs browse concurrently and the
    // same tab never runs two browses at once.
    private val pendingExtractions = mutableMapOf<String, PendingExtraction>()
    // 1.34.0 (multitask §2.2): scroll restores armed by a lazy
    // restore — consumed in onPageFinished (scrollTo + one retry).
    private val pendingScrollRestores = mutableMapOf<String, Pair<Int, Int>>()

    // -- 1.34.0 (multitask §2): tab persistence + history -----------
    // Save triggers (§2.1): on navigation commit (onPageFinished),
    // on tab switch, on tab close, on app backgrounding
    // (MainActivity.onPause → persistTabsSoon), and every 30 s
    // while any tab is live (the timer below, in the FGS scope —
    // not per navigation). CookieManager.flush() runs on the same
    // triggers so the newest cookies survive a kill.

    /** Fire-and-forget tab save (null context = no-op). */
    fun persistTabsSoon(context: Context?) {
        val ctx = context ?: return
        scope.launch { saveTabsNow(ctx) }
    }

    /** The 30 s periodic save while any tab is live (§2.1). Started once, on the first tab. */
    private var tabSaveTimerStarted = false
    fun startTabSaveTimer(context: Context) {
        if (tabSaveTimerStarted) return
        tabSaveTimerStarted = true
        scope.launch {
            while (true) {
                delay(30_000L)
                if (tabs.isEmpty() && savedTabStates.isEmpty()) continue
                runCatching { saveTabsNow(context.applicationContext) }
            }
        }
    }

    /**
     * Write the live + saved tab states to the `browser_tabs`
     * section (atomic Store path) and flush cookies. URL/title are
     * main-thread WebView getters — this runs on the Main scope.
     * Scroll is read by JS eval per live tab (best-effort: a tab
     * that fails its eval keeps its last saved scroll).
     */
    suspend fun saveTabsNow(context: Context) {
        val states = ArrayList<BrowserTabState>()
        for (tab in tabs.toList()) {
            // 2.3.7 L3: hidden guest/lane persist nahi (restart
            // par login tab banke na uthe).
            if (!EkStrip236.persistDecision(
                    EkStrip236.entryForTabKind(
                        tab.kind.name, tab.id)).allowed) continue
            // 2.4.4 G1: guest-profile tab (guest popup) bhi
            // persist nahi — restart par login tab banke
            // na uthe.
            if (tab.profile == com.jarvis.autonomous.browser
                    .EkBrowser235.GUEST_PROFILE) continue
            val scroll = runCatching {
                val raw = evaluateJs(tab.webView, "(window.scrollX||0)+'|'+(window.scrollY||0)")
                val parts = raw.split("|")
                (parts.getOrNull(0)?.toIntOrNull() ?: 0) to (parts.getOrNull(1)?.toIntOrNull() ?: 0)
            }.getOrDefault(0 to 0)
            val prev = savedTabStates.firstOrNull { it.tabId == tab.id }
            val state = tab.toState().copy(
                scrollX = scroll.first, scrollY = scroll.second,
                historyStack = prev?.historyStack ?: tab.toState().historyStack,
                historyIndex = prev?.historyIndex ?: -1,
                createdAtMs = prev?.createdAtMs ?: tab.lastUsedMs
            )
            states.add(state)
        }
        val liveIds = states.map { it.tabId }.toSet()
        states.addAll(savedTabStates.filter {
            it.tabId !in liveIds && EkStrip236.persistDecision(
                EkStrip236.entryForTabKind(
                    it.kind.name, it.tabId)).allowed
        })
        // 1.36.2 (F5b): the cookie flush is its own step — a
        // Store-write failure must never silently skip it (the old
        // single runCatching skipped the flush when setSection
        // threw, so a login's cookies could stay in memory until
        // the next 30 s tick or navigation).
        try {
            JarvisStore.setSection(JarvisStore.SEC_BROWSER_TABS, BrowserTabStore.encode(states))
        } finally {
            // 2.3.7 L3: dono jar flush (login+guest), default
            // jar akela nahi.
            runCatching { JarvisCookieLogin.flushAll() }
        }
    }

    /**
     * Lazy restore (§2.2): rebuild tabs from `browser_tabs`. The
     * most-recently-used FOREGROUND tab gets its WebView now (URL
     * re-loaded, scroll restore armed); every other tab stays a
     * saved record until tapped or its task resumes. Idempotent —
     * a second call is a no-op while tabs exist.
     */
    fun restoreTabsFromStore(context: Context) {
        if (tabs.isNotEmpty() || savedTabStates.isNotEmpty()) return
        val states = runCatching {
            BrowserTabStore.decode(JarvisStore.getSection(JarvisStore.SEC_BROWSER_TABS))
        }.getOrDefault(emptyList())
        if (states.isEmpty()) return
        val active = states.filter { it.kind == BrowserTabKind.FOREGROUND }
            .maxByOrNull { it.lastUsedMs } ?: states.maxByOrNull { it.lastUsedMs } ?: return
        savedTabStates.addAll(states.filterNot { it.tabId == active.tabId })
        val tab = createLiveTabFromState(context, active)
        if (tab != null) {
            activeTabId = tab.id
            tabsVersion++
        }
        startTabSaveTimer(context)
    }

    /** Record one navigation in the on-device history (§2.3: last 500, consecutive duplicates deduped). */
    fun recordHistory(context: Context, url: String, title: String, tabId: String) {
        if (url.isBlank()) return
        runCatching {
            val section = JarvisStore.getSection(JarvisStore.SEC_BROWSER_HISTORY)
            val entries = BrowserHistoryStore.add(
                BrowserHistoryStore.decodeEntries(section), url, title, tabId
            )
            val closed = BrowserHistoryStore.decodeRecentlyClosed(section)
            JarvisStore.setSection(
                JarvisStore.SEC_BROWSER_HISTORY,
                BrowserHistoryStore.encode(entries, closed)
            )
        }
    }

    /** History entries, newest-first, for the History UI (§2.3). */
    fun loadHistoryEntries(): List<BrowserHistoryEntry> = runCatching {
        BrowserHistoryStore.newestFirst(
            BrowserHistoryStore.decodeEntries(JarvisStore.getSection(JarvisStore.SEC_BROWSER_HISTORY))
        )
    }.getOrDefault(emptyList())

    /** Long-press delete of one history entry (§2.3). */
    fun deleteHistoryEntry(url: String, visitedAtMs: Long) {
        runCatching {
            val section = JarvisStore.getSection(JarvisStore.SEC_BROWSER_HISTORY)
            val entries = BrowserHistoryStore.deleteOne(
                BrowserHistoryStore.decodeEntries(section), url, visitedAtMs
            )
            val closed = BrowserHistoryStore.decodeRecentlyClosed(section)
            JarvisStore.setSection(
                JarvisStore.SEC_BROWSER_HISTORY,
                BrowserHistoryStore.encode(entries, closed)
            )
        }
    }

    /** "Clear all" for history (§2.3) — the UI confirms first. */
    fun clearHistory() {
        runCatching {
            val section = JarvisStore.getSection(JarvisStore.SEC_BROWSER_HISTORY)
            val closed = BrowserHistoryStore.decodeRecentlyClosed(section)
            JarvisStore.setSection(
                JarvisStore.SEC_BROWSER_HISTORY,
                BrowserHistoryStore.encode(emptyList(), closed)
            )
        }
    }

    /** Last-10 recently-closed tabs, re-openable by tap (§2.4). */
    fun loadRecentlyClosed(): List<BrowserTabState> = runCatching {
        BrowserHistoryStore.decodeRecentlyClosed(JarvisStore.getSection(JarvisStore.SEC_BROWSER_HISTORY))
    }.getOrDefault(emptyList())

    /**
     * 1.34.0 (multitask §1.4, BRW-4): read a background tab's DOM
     * into the loop's context — title, innerText (truncated, same
     * prioritised truncation as the extraction path), current URL —
     * without Accessibility. Null when the tab has no live WebView
     * (a saved tab must be restored first).
     */
    data class TabDomSnapshot(val url: String, val title: String, val text: String)

    suspend fun readTabDom(tabId: String): TabDomSnapshot? {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return null
        val webView = tab.webView
        val url = withContext(Dispatchers.Main) { runCatching { webView.url }.getOrNull() } ?: return null
        val title = runCatching { evaluateJs(webView, "document.title") }.getOrDefault("")
        val text = runCatching {
            evaluateJs(webView, "(document.body?document.body.innerText:'').slice(0,2000)")
        }.getOrDefault("")
        return TabDomSnapshot(url = url, title = title, text = text)
    }

    // -- 1.36.5 (Page Data / JSON inspector) + 1.36.11 (unified) --
    // The full structured data of a page, collected ONCE from the
    // live DOM ([BrowserPageInventory.PAGE_INVENTORY_JS]) and kept
    // IN MEMORY per tab only — never persisted to the Store, never
    // synced, never in a training payload. One collection feeds
    // BOTH consumers: the agent extraction result
    // (BrowserPageResult.pageDataJson), the agent sense layer
    // ([readPageInventory], same function — the driver loop's
    // sense updates the stored snapshot the dialog shows), and
    // the UI Data dialog — that is the one source of truth. A
    // killed app / restored tab re-collects on open. Display
    // only: the JSON is never spoken or posted to chat (F1–F6
    // guards stay), and form field VALUES are never collected
    // (BrowserPageInventory.kt — name/type/placeholder/required/
    // label/id only; hidden inputs are marked, never filled).
    private val pageInventoryByTab = mutableMapOf<String, PageInventory>()

    /**
     * Collect the current page's structured data from [webView]
     * and store it for that tab. Returns the fresh PageInventory,
     * or null when the eval failed / the page yielded nothing
     * (the stored entry is left untouched, so the dialog can
     * still show the last good collection with its collected
     * time). Best-effort by design — callers never fail a browse
     * on it. [searchResultsJson] attaches the search-cards JSON
     * when the browse was a search (1.36.5's Data dialog showed
     * no search results because the JS never emitted them — the
     * extraction path passes them in here); null keeps the
     * previously stored value (a Refresh must not wipe them).
     */
    suspend fun collectPageInventory(
        webView: WebView,
        url: String,
        searchResultsJson: String? = null
    ): PageInventory? {
        val tabId = tabs.firstOrNull { it.webView == webView }?.id
        val raw = runCatching {
            evaluateJs(webView, BrowserPageInventory.PAGE_INVENTORY_JS, url)
        }.getOrDefault("")
        val parsed = BrowserPageInventory.parse(raw, url, "")
        if (parsed != null && tabId != null) {
            val stored = pageInventoryByTab[tabId]
            val merged = when {
                searchResultsJson != null -> parsed.copy(searchResultsJson = searchResultsJson)
                stored != null -> parsed.copy(searchResultsJson = stored.searchResultsJson)
                else -> parsed
            }
            pageInventoryByTab[tabId] = merged
            return merged
        }
        return parsed
    }

    /** The last collected PageInventory for a tab (null = never collected). */
    fun latestPageInventory(tabId: String): PageInventory? = pageInventoryByTab[tabId]

    /**
     * The one compact line the agent loop sees for a tab
     * ([com.jarvis.autonomous.agent.JarvisAgentEngine.backgroundTabDomContext])
     * — the same structured data the UI shows, summarised. ""
     * when nothing was collected yet.
     */
    fun pageInventorySummary(tabId: String): String =
        pageInventoryByTab[tabId]?.summaryLine() ?: ""

    /**
     * 1.36.8 (vc 90) / 1.36.11 (unified) — the browser agent's
     * sense layer: a tab's full page data via one JS eval. This
     * is the SAME function the inspector uses
     * ([collectPageInventory]) — the agent's sense updates the
     * stored snapshot, so what the user sees in the Data dialog
     * is what the agent just worked with. Null when the tab has
     * no live WebView or the inventory does not parse.
     */
    suspend fun readPageInventory(tabId: String): PageInventory? {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return null
        val webView = tab.webView
        val url = withContext(Dispatchers.Main) { runCatching { webView.url }.getOrNull() } ?: return null
        return collectPageInventory(webView, url)
    }

    /**
     * 1.36.13 (vc 95) — VISION: a base64 JPEG of the tab's current
     * page for the agent's sense round (the agent SEES the page —
     * no Accessibility). The capture lays a background tab out to
     * the vision viewport first (it has no size until then) and
     * returns null when the tab never rendered — the driver falls
     * back to text-only. In-memory only: the frame is never written
     * to disk, never to the Store, never synced, never in chat,
     * never spoken. Best-effort by design — callers never fail a
     * sense round on it.
     */
    suspend fun captureTabVision(tabId: String): String? {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return null
        return runCatching { BrowserVision.capture(tab.webView) }.getOrNull()
    }

    /**
     * 1.41.0 (vc 106) — SoM: the tab's interactable elements,
     * numbered (BrowserVision.SOM_JS). Returns an empty list when
     * the tab is gone or the inventory cannot be read — the sense
     * round falls back to the plain frame. Labels only, never
     * `input.value` (same privacy boundary as the inventory).
     */
    suspend fun readSomElements(tabId: String): List<BrowserVision.SomElement> {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return emptyList()
        val raw = runCatching { evaluateJs(tab.webView, BrowserVision.SOM_JS) }.getOrNull()
            ?: return emptyList()
        return BrowserVision.parseSomElements(raw)
    }

    /**
     * 1.41.0 (vc 106) — the vision frame with the SoM numbered
     * boxes drawn on it. An empty element list is the plain frame.
     * Best-effort by design — callers never fail a sense round on
     * it (null = text-only this round).
     */
    suspend fun captureTabVisionMarked(tabId: String, elements: List<BrowserVision.SomElement>): String? {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return null
        return runCatching {
            if (elements.isEmpty()) BrowserVision.capture(tab.webView)
            else BrowserVision.captureMarked(tab.webView, elements)
        }.getOrNull()
    }

    /**
     * 1.44.0 (Browser agent P1 — Screen Map): the tab's current
     * actionable elements via one JS eval ([BrowserScreenMap.
     * SCREEN_MAP_JS]) — the live half of the map the engine
     * reuses/persists each sense round. Null when the tab has no
     * live WebView or the eval yields nothing (the engine treats
     * null as "no map this round", never a failure). Best-effort
     * by design — callers never fail a sense round on it.
     */
    suspend fun readScreenMapElements(tabId: String): List<BrowserScreenMap.ScreenMapElement>? {
        val tab = tabs.firstOrNull { it.id == tabId } ?: return null
        val raw = runCatching {
            evaluateJs(tab.webView, BrowserScreenMap.SCREEN_MAP_JS)
        }.getOrNull()
        return BrowserScreenMap.parseElements(raw)
    }
    // -- 3c (D3 human-assist-first): captcha wait state ---------------
    // A URL with a live challenge is never re-loaded by the engine
    // loop — every browse short-circuits to CAPTCHA until the user
    // solves (recheckCaptcha) or aborts (markCaptchaAborted).
    private data class CaptchaWait(
        val taskId: String,
        val site: String,
        val taskName: String,
        val url: String
    )

    private val captchaWaiting = mutableMapOf<String, CaptchaWait>()
    private val captchaBlocked = mutableSetOf<String>()

    // 1.44.0 (Browser agent P1 — captcha HUD surfacing): taskIds
    // already surfaced to the HUD once (one surface per challenge
    // — the user is interrupted once, never spammed). In-memory
    // only: a process restart re-surfaces a still-active challenge,
    // which is correct (the user still needs to solve it).
    private val captchaHudSurfacedTaskIds = mutableSetOf<String>()

    /**
     * 1.44.0 (Browser agent P1 — captcha HUD surfacing, SL-4
     * stands): publish one HUD nudge for a live challenge — the
     * payload the 1.38.0 HUD shows (it reads
     * JarvisStateRepository.captchaHudNudge at rebase). Deduped
     * by CaptchaHudSurfacePolicy.shouldSurface (ACTIVE only, one
     * surface per taskId, 3-assist budget). Surfacing is
     * human-assist, never auto-solve: ANY challenge type surfaces,
     * including the NEVER-auto ones (slider / GeeTest / Turnstile
     * / v3). Best-effort — a nudge failure never fails the browse.
     */
    private fun publishCaptchaHudNudge(state: CaptchaAssistState) {
        runCatching {
            if (!CaptchaHudSurfacePolicy.shouldSurface(state, captchaHudSurfacedTaskIds)) return@runCatching
            val payload = CaptchaHudSurfacePolicy.build(state) ?: return@runCatching
            captchaHudSurfacedTaskIds.add(state.taskId)
            JarvisStateRepository.setCaptchaHudNudge(CaptchaHudSurfacePolicy.toJson(payload))
        }
    }

    // -- Captcha: 2.1.2 auto-solve rasta PURA hata diya gaya.
    // Captcha kabhi khud solve nahi hoga (opt-in bhi nahi) —
    // visible card/HUD me user khud solve karega, session
    // yaad rahega. Neeche sirf detection + human card hai.

    /** D3 §3.2: challenge detection (DOM markers only — never a solver).
     *  'text' = a simple distorted-text captcha (img/input carrying
     *  "captcha" in src/name/id). reCAPTCHA/hCaptcha are checked
     *  first, so their pages never fall through to 'text'. */
    // 2.4.4 G4: ek hi marker soochi JobCaptcha244 —
    // JobEngine bhi wahi JS, slider/geetest dono jagah.
    private val CAPTCHA_CHECK_JS =
        com.jarvis.autonomous.browser.JobCaptcha244.JS

    private suspend fun checkCaptcha(webView: WebView, url: String): String {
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
    private fun captureCaptchaScreenshot(webView: WebView): String? {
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

    private fun hostOfUrl(url: String): String? = runCatching {
        Uri.parse(url).host
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /**
     * 2.1.2: challenge mila — auto-solve kabhi nahi. Human
     * card + HUD nudge turant, pending browse CAPTCHA haalat
     * me pura hota hai, user solve kare to recheck se kaam
     * wahi se aage badhta hai. Hamesha false (extraction
     * yahi rukti hai, chup-chaap aage nahi).
     */
    private suspend fun handleCaptchaFound(webView: WebView, pending: PendingExtraction, challenge: String): Boolean {
        val url = pending.url
        val site = hostOfUrl(url) ?: url
        val taskName = "Browser task: $site"
        val taskId = "bt-" + UUID.randomUUID().toString().replace("-", "").take(16)
        val screenshotB64 = captureCaptchaScreenshot(webView)
        val assistState = CaptchaAssistState(
            taskId = taskId, site = site, taskName = taskName, url = url,
            screenshotB64 = screenshotB64, receivedAtMs = System.currentTimeMillis(),
            status = CaptchaStatus.ACTIVE, source = CaptchaSource.LOCAL_WEBVIEW, assistCount = 1,
            challengeType = challenge
        )
        JarvisStateRepository.setCaptchaAssist(assistState)
        publishCaptchaHudNudge(assistState)
        captchaWaiting[url] = CaptchaWait(taskId = taskId, site = site, taskName = taskName, url = url)
        HubWsClient.instance?.sendCaptchaDetected(taskId, site, taskName, screenshotB64)
        runCatching {
            AgentPlanStore.markRunningStepAwaitingUser(webView.context.applicationContext, site, taskName)
        }
        JarvisStateRepository.addDiagnostic(
            "browser", "BROWSER_CAPTCHA",
            "Captcha mila ($challenge) — $site par user khud solve karega, auto-solve band hai"
        )
        pending.deferred.complete(
            BrowserPageResult(
                url = url,
                status = BrowserBrowseStatus.CAPTCHA,
                errorMessage = com.jarvis.autonomous.agent.Gap212Policy.captchaLine(site)
            )
        )
        return false
    }

    /**
     * 3c: re-check a waiting captcha (card's [Dobara check karo]).
     * Returns true only when the challenge is GONE from the
     * displayed page. On gone: publishes SOLVED, reports a signed
     * CAPTCHA_RESOLVED to the hub, clears the wait, and re-runs the
     * browse so the page content lands in chat. The displayed URL
     * must still be the task URL (or the task's site for hub events)
     * — a different page can never "prove" the captcha is gone.
     */
    suspend fun recheckCaptcha(context: Context, taskId: String): Boolean {
        // 2.4.2 P2-2: obtain/browse throw par SOLVED mark
        // ke baad khamoshi/crash band — partial sach line
        // chat me, false wapas. Cancellation upar jayega.
        return try {
            recheckCaptchaInner(context, taskId)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (e: Exception) {
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                com.jarvis.autonomous.agent.Captcha242
                    .recheckFailLine(
                        com.jarvis.autonomous.agent.Generic242
                            .wajahLine("Captcha recheck", e)))
            false
        }
    }

    private suspend fun recheckCaptchaInner(context: Context, taskId: String): Boolean {
        // 2.4.3 L2: state/task jaanch PEHLE, phir maujood
        // tab hi — obtainWebView naya khaali tab bana deta
        // tha (galat page par jaanch ka bhram). Tab hi na
        // raha ho to sach line + false, naya tab kabhi nahi.
        val state = JarvisStateRepository.captchaAssist.value
        if (!com.jarvis.autonomous.agent.Recheck243.recheckChale(
                tabHai = tabs.isNotEmpty(),
                stateHai = state != null,
                taskMel = state?.taskId == taskId)) {
            if (state != null && state.taskId == taskId) {
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    com.jarvis.autonomous.agent.Recheck243
                        .tabNahiLine())
            }
            return false
        }
        val webView = activeTabDWebView(context) ?: run {
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                com.jarvis.autonomous.agent.Recheck243.tabNahiLine())
            return false
        }
        if (state == null) return false
        val shown = webView.url ?: return false
        val url = if (state.url.isNotBlank()) state.url else shown
        if (state.url.isNotBlank() && !urlsEqualIgnoringPreviewNonce(shown, url)) return false
        if (state.url.isBlank() && hostOfUrl(url) != state.site) return false
        val hit = checkCaptcha(webView, url)
        when (com.jarvis.autonomous.agent.Captcha243.faisla(hit)) {
            com.jarvis.autonomous.agent.Captcha243.Faisla
                .JAANCH_FAIL -> {
                JarvisStateRepository.addChatMessage(
                    "Jarvis",
                    com.jarvis.autonomous.agent.Captcha242
                        .recheckFailLine("jaanch eval fail"))
                return false
            }
            // Asal captcha (text/unknown samet) abhi hai —
            // card kayam, solved daava nahi.
            com.jarvis.autonomous.agent.Captcha243.Faisla
                .CAPTCHA -> return false
            com.jarvis.autonomous.agent.Captcha243.Faisla
                .NONE -> Unit
        }
        val durationS = ((System.currentTimeMillis() - state.receivedAtMs) / 1000L).coerceAtLeast(0L)
        captchaWaiting.remove(url)
        JarvisStateRepository.setCaptchaAssist(state.copy(status = CaptchaStatus.SOLVED))
        HubWsClient.instance?.sendCaptchaResolved(taskId, state.site, solved = true, aborted = false, durationS = durationS)
        JarvisStateRepository.addChatMessage(
            "Jarvis",
            "✓ Captcha solve ho gaya — ${state.site} ka page dobara padh raha hoon."
        )
        val result = browse(context, url)
        if (result.status == BrowserBrowseStatus.COMPLETED) {
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                listOf(result.title, result.mainText).filter { it.isNotBlank() }.joinToString("\n")
            )
        } else {
            // 2.4.2 P2-2: browse jawab khaali/errorMessage
            // blank = partial sach line, khaali fail nahi.
            JarvisStateRepository.addChatMessage(
                "Jarvis",
                if (result.errorMessage.isBlank())
                    com.jarvis.autonomous.agent.Captcha242
                        .browseKhaaliLine()
                else "Page dobara padhne me fail: ${result.errorMessage}"
            )
        }
        return true
    }

    /**
     * 3c: the user tapped [Task rok do] — clear the wait and block
     * this URL for the rest of the process. Foreground tab loads
     * bypass this block (the user may still open the page by hand).
     */
    fun markCaptchaAborted(taskId: String, url: String) {
        captchaWaiting.entries.removeAll { it.value.taskId == taskId }
        if (url.isNotBlank()) captchaBlocked.add(url)
        val current = JarvisStateRepository.captchaAssist.value
        if (current?.taskId == taskId) {
            JarvisStateRepository.setCaptchaAssist(current.copy(status = CaptchaStatus.ABORTED))
        }
    }

    private class PendingExtraction(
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

    /** Foreground tab registers its callbacks; tab dispose clears them. */
    fun setForegroundCallbacks(callbacks: ForegroundCallbacks?) {
        foregroundCallbacks = callbacks
    }

    /**
     * Returns the ACTIVE tab's WebView, creating tab 0 on first use.
     * Callers must NEVER destroy this instance on tab dispose — use
     * [closeTab] for a tab and [destroy] only at app shutdown, on Main.
     * (R3.4: was the single shared WebView; now the active tab of
     * the registry — same contract, same callers.)
     */
    /** Throw kar sakta hai: tab na bane (profile fail) to
     * activeTab IllegalStateException deta hai, sach
     * profileSach237 me. Caller runCatching/state-pehle
     * rakhe (factory + browse + recheck waisa hi karte
     * hain); naya tab chahiye hi na ho to
     * activeTabDWebView use karo (null, throw nahi). */
    fun obtainWebView(context: Context): WebView {
        return activeTab(context).webView
    }

    /**
     * R3.4: build one tab's DWebView with the safe settings below.
     * DWebView IS a WebView (wendu.dsbridge) — every WebView API and
     * client works unchanged; the DSBridge is only attached when the
     * JobEngine drives this tab (foreground jobs). No
     * addJavascriptInterface is ever added here, so page JS cannot
     * call into the app on its own.
     */
    @SuppressLint("SetJavaScriptEnabled")
    /** Fail-closed dono taraf (2.4.1): guest ya login,
     * multi ho aur asal profile chaha na ho to null —
     * caller rokega, sach line profileSach237 me. Guest
     * multi na ho tab bhi nahi chalega; login multi na
     * ho to ek jar = ek-login pakka. */
    private fun createTabWebView(
        appContext: Context, tabId: String, isPopup: Boolean = false,
        profile: String = com.jarvis.autonomous.browser.EkBrowser235.LOGIN_PROFILE,
    ): DWebView? {
        val created = com.jarvis.autonomous.browser.EkHost239
            .createDWebView(appContext)
        // Ek hi browser shareer: aam tab "login" profile par
        // (signin lane wahi session), hidden-backend AI Mode
        // tab "guest" par (login pehchan chhupe kaam me nahi).
        // Param asal lagta hai — pehle ignore hota tha, guest
        // tab bhi login ban jata tha (2.3.6 CI fix). Load se
        // pehle set, verify diagnostic me (silent-fail nahi).
        val profileOk = runCatching {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(
                    androidx.webkit.WebViewFeature.MULTI_PROFILE)) {
                val store = androidx.webkit.ProfileStore.getInstance()
                store.getOrCreateProfile(profile)
                androidx.webkit.WebViewCompat.setProfile(
                    created, profile)
                androidx.webkit.WebViewCompat.getProfile(created)
                    .name == profile
            } else false
        }.getOrDefault(false)
        JarvisStateRepository.addDiagnostic(
            "browser", "EK_BROWSER_TAB_PROFILE",
            "tab=$tabId profile=$profile ok=$profileOk")
        // 2.3.7 L3 hook7: fail par sach line UI ke liye state
        // me (jhootha "ek jagah" daava kabhi nahi).
        if (!profileOk) {
            // 2.4.2 P2-1: jaanch throw = multi null =
            // fail-closed (purana false login fail-open tha).
            val multi = runCatching {
                androidx.webkit.WebViewFeature.isFeatureSupported(
                    androidx.webkit.WebViewFeature.MULTI_PROFILE)
            }.getOrNull()
            val asal = runCatching {
                androidx.webkit.WebViewCompat.getProfile(created).name
            }.getOrDefault("default")
            profileSach237 = if (multi == null)
                com.jarvis.autonomous.agent.Profile241
                    .jaanchFailSachLine(profile)
            else EkStrip236.profileFailSachLine(
                profile, asal, multi)
            // 2.4.1 R1 fail-closed dono taraf: multi ho aur
            // asal profile chaha na ho to login tab bhi
            // default jar par chupke nahi chalega — tab
            // nahi banega, sach line profileSach237 me.
            // Multi hi na ho to ek jar = ek-login pakka.
            if (!com.jarvis.autonomous.agent.Profile241
                    .chaleJaanch(multi, profile, asal)) {
                runCatching { created.destroy() }
                return null
            }
        }
        created.apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            // 1.36.2 (F3): autofill ALLOWED. The 1.15.0 line
            // `importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS`
            // ("No credential autofill into the WebView, ever") is
            // REVERSED here — under the user's full CEO permission
            // (2026-12-07 23:51 IST) — so saved passwords fill in
            // the browser. See APP_NOTES for the disclosure. The
            // default (AUTO) applies now that the line is gone; no
            // other autofill surface is touched.
            settings.javaScriptEnabled = true
            // JavaScript ON is a deliberate, narrow choice: normal
            // browsing only. NO addJavascriptInterface is ever added,
            // so page JS cannot call into the app.
            settings.domStorageEnabled = true
            // 1.24.0 (WhopClip parity): WhopClip sets
            // mediaPlaybackRequiresUserGesture = false in
            // setupBrowserTab, so pages behave like a real browser.
            settings.mediaPlaybackRequiresUserGesture = false
            // Full-website rendering (preview quality bar, §14):
            // images, viewport handling, zoom, and default caching, so
            // a page renders exactly like a real website. Multi-page
            // navigation comes from the shared client: http/https links
            // stay in this WebView, building real back/forward history.
            settings.loadsImagesAutomatically = true
            settings.blockNetworkImage = false
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            // 1.28.0 (scroll hardening): declare vertical scrolling
            // explicitly instead of relying on defaults — the
            // scrollbar shows and the view scrolls whenever its
            // content is taller than the viewport. No scrollable
            // parent or touch interceptor is added anywhere (the
            // Column stays non-scrollable), so gestures reach the
            // WebView untouched.
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            // 1.36.2 (F2): popups ON — desktop OAuth flows need
            // window.open, and the old `false` made "Sign in" a dead
            // tap. The popup opens in a new tab (onCreateWindow in
            // SharedWebChromeClient); a Google popup URL loads in
            // that tab with the WhopClip UA (1.36.17 — the old
            // Custom Tabs routing is gone).
            settings.javaScriptCanOpenWindowsAutomatically = true
            settings.setSupportMultipleWindows(true)
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.allowFileAccessFromFileURLs = false
            settings.allowUniversalAccessFromFileURLs = false
            settings.setGeolocationEnabled(false)
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.safeBrowsingEnabled = true
            // 1.15.0 (R0 Whop browser): desktop mode — desktop Chrome UA
            // + Client Hints (Sec-CH-UA-Mobile: ?0) so sites serve the
            // desktop bundle, not the mobile one (Whop LoginActivity
            // pattern). Applied AFTER the generic settings so the
            // desktop UA/metadata win. 1.39.0: the USER'S mode now —
            // desktop (default) or mobile (stock UA) from the persisted
            // pref, so a new tab opens in the mode the toggle chose.
            JarvisBrowserSetup.applyBrowserMode(
                this,
                JarvisPreferences(appContext).browserDesktopMode
            )
            webViewClient = SharedWebViewClient(tabId, isPopup)
            webChromeClient = SharedWebChromeClient(tabId)
            // R3.5: downloads are handled by JarvisBrowserFileHost
            // (DownloadManager → Downloads/Jarvis/). The listener is
            // set per tab here so every tab downloads the same way.
            setDownloadListener { url, userAgent, contentDisposition, mimeType, contentLength ->
                JarvisBrowserFileHost.download(appContext, url, userAgent, contentDisposition, mimeType, contentLength)
            }
            // 1.28.4 (G2): long-press on a link / image reports the
            // hit to the Browser tab's menu. The listener fires on
            // the UI thread, so the composable can update state
            // directly. Text selection keeps the WebView's native
            // menu (return false for text / unknown hits); links
            // and images consume the event (return true).
            setOnLongClickListener {
                val hit = hitTestResult ?: return@setOnLongClickListener false
                val target = when (hit.type) {
                    HitTestResult.SRC_ANCHOR_TYPE ->
                        BrowserLongPressTarget(linkUrl = hit.extra, imageUrl = null)
                    HitTestResult.IMAGE_TYPE ->
                        BrowserLongPressTarget(linkUrl = null, imageUrl = hit.extra)
                    HitTestResult.SRC_IMAGE_ANCHOR_TYPE ->
                        BrowserLongPressTarget(linkUrl = null, imageUrl = hit.extra)
                    else -> null
                }
                if (target == null || target.linkUrl.isNullOrBlank() && target.imageUrl.isNullOrBlank()) {
                    false
                } else {
                    JarvisBackgroundBrowser.onLongPress?.invoke(target)
                    true
                }
            }
        }
        return created
    }

    /**
     * 1.91.0 renderer-crash recovery: after onRenderProcessGone
     * the WebView is DEAD — loadUrl on it does nothing (the old
     * recovery left a blank page forever). Destroy it, create a
     * fresh WebView in the same tab slot (kind/task/purpose
     * kept), restore the crashed URL once. Loop-bound by
     * [BrowserRecovery1910]: max 2 recoveries/tab/5min.
     * Returns true when recovered.
     */
    fun recreateTabWebView(tabId: String, crashedUrl: String): Boolean {
        val idx = tabs.indexOfFirst { it.id == tabId }
        if (idx < 0) return false
        val now = System.currentTimeMillis()
        val times = recoveryTimesByTab.getOrPut(tabId) { mutableListOf() }
        if (!BrowserRecovery1910.shouldRecover(times, now)) return false
        times.add(now)
        val old = tabs[idx]
        // 2.3.7 L3: crash recovery WAHI profile me — guest tab
        // crash ke baad login profile par utarna suraksha tod
        // tha, ab band. Bahar ka URL restore nahi.
        val rec = EkStrip236.crashRecovery(
            EkStrip236.entryForTabKind(old.kind.name, tabId),
            crashedUrl, times.size - 1)
        if (!rec.recreate) {
            profileSach237 = rec.sach
            return false
        }
        val ctx = old.webView.context
        // B2: naya WebView pehle banao — guest profile fail
        // par null mile to recovery roko (login jar par guest
        // tab kabhi nahi), sach profileSach237 me.
        // 2.4.4 G1: guest popup crash par guest hi rahe —
        // kind se rec.profile login deta tha.
        val asalProfile = if (old.profile ==
            com.jarvis.autonomous.browser.EkBrowser235.GUEST_PROFILE)
            old.profile else rec.profile
        val fresh = createTabWebView(
            ctx.applicationContext, tabId, profile = asalProfile)
            ?: return false
        runCatching { (old.webView.parent as? ViewGroup)?.removeView(old.webView) }
        runCatching { old.webView.stopLoading() }
        runCatching { old.webView.destroy() }
        tabs[idx] = old.copy(webView = fresh, lastUsedMs = now)
        recoveryGeneration++
        tabsVersion++
        JarvisStateRepository.addDiagnostic(
            "browser", "EK_STRIP_CRASH_RECOVERY", rec.sach)
        val restoreUrl = rec.restoreUrl
        if (!restoreUrl.isNullOrBlank()) {
            runCatching { fresh.loadUrl(restoreUrl) }
        }
        persistTabsSoon(ctx)
        return true
    }

    /**
     * 1.91.0 memory trim: on system pressure, pause + cache-trim
     * every non-active tab (the active page the user is reading
     * is untouched). Renderer memory is the crash fuel on a
     * low-RAM phone; idle tabs holding it helps nobody.
     */
    fun onTrimMemory(level: Int) {
        if (level < android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) return
        for (tab in tabs) {
            if (tab.id == activeTabId) continue
            runCatching { tab.webView.onPause() }
            runCatching { tab.webView.clearCache(false) }
            if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
                runCatching { tab.webView.stopLoading() }
            }
        }
    }

    /** App-shutdown only. NEVER call from tab dispose / onRelease. */
    fun destroy() {
        for (tab in tabs.toList()) {
            runCatching { tab.webView.stopLoading() }
            runCatching { tab.webView.destroy() }
        }
        tabs.clear()
        savedTabStates.clear()
        activeTabId = null
        foregroundCallbacks = null
        pendingExtractions.clear()
        pendingScrollRestores.clear()
    }

    // -- Process-kill marker (FULL CHECK spec, notes §5) -------------------

    // B-M10: commit(), not apply(), for the pending-browse marker —
    // mark AND clear. apply() is async: a process kill in the gap
    // after browse() "cleared" the marker could resurrect a finished
    // browse as "interrupted" on the next launch (or lose a genuinely
    // pending one). commit() is synchronous and tiny; the cost is nil.
    private fun markPending(context: Context, url: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_PENDING_URL, url).commit()
    }

    private fun clearPendingIfMine(context: Context, url: String) {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        // B-M3: clear only if the marker is still OURS — never null
        // out another browse's marker (the cross-browse nulling bug).
        if (prefs.getString(KEY_PENDING_URL, null) == url) {
            prefs.edit().remove(KEY_PENDING_URL).commit()
        }
    }

    /**
     * Returns the URL of a browse that was still pending when the
     * process died, and clears the marker (single report — it must not
     * repeat on every later launch). Returns null when nothing was
     * interrupted. The engine calls this on the next user interaction
     * after a restart; a non-null result means: speak
     * "Browsing ruk gaya, dobara koshish karun?" and re-browse ONLY on
     * the user's yes — never fabricate the missing answer.
     */
    fun takeInterruptedBrowse(context: Context): String? {
        val prefs = context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val url = prefs.getString(KEY_PENDING_URL, null)
        if (url != null) {
            prefs.edit().remove(KEY_PENDING_URL).commit()
        }
        return url
    }

    // -- Background mode (a) ----------------------------------------------

    /**
     * Background browse (mode a). Suspends until the result is ready.
     *
     * Exact pipeline: normalise -> mark pending -> load -> onPageFinished
     * -> 800 ms settle delay (late JS) -> evaluateJavascript
     * `document.title` + `document.body.innerText.slice(0, 2000)` ->
     * whitespace-collapsed, truncated to 2000 chars -> COMPLETED.
     * Overall [timeoutMs] default 30_000 ms; on timeout the result is
     * FAILED (never partial-fabricated text). Cancellation while the
     * process is alive is converted to INTERRUPTED_PROCESS_KILLED on
     * purpose, so the engine can speak the interrupted line instead of
     * silently dropping the job.
     */
    suspend fun browse(
        context: Context,
        rawUrl: String,
        timeoutMs: Long = 30_000L,
        searchMode: Boolean = false,
        // 1.34.0 (multitask §1.1): the tab to browse in. A
        // background task passes its OWN background tab id — the
        // active (user-visible) tab is never navigated by
        // background work. Null = the active tab (the old path,
        // kept for foreground callers). The per-tab mutex serialises
        // browses on THIS tab only; different tabs browse in
        // parallel (the old global browseMutex is gone).
        tabId: String? = null
    ): BrowserPageResult {
        // 2.4.3 L2: activeTab throw (tabs khaali + profile
        // fail) FAILED vaada todta tha — getOrNull, null
        // par FAILED + profile sach line, crash nahi.
        val tab = if (tabId != null) tabById(tabId)
            else runCatching { activeTab(context) }.getOrNull()
        if (tab == null) {
            return BrowserPageResult(
                url = rawUrl,
                status = BrowserBrowseStatus.FAILED,
                errorMessage = profileSach237.ifBlank {
                    "Browser tab band ho gaya — dobara bolo to phir se kholunga."
                }
            )
        }
        return tabMutex(tab.id).withLock {
        val url = normalizeBrowserUrl(rawUrl)
        if (url.isEmpty()) {
            return@withLock BrowserPageResult(
                url = rawUrl,
                status = BrowserBrowseStatus.FAILED,
                errorMessage = "Khaali ya blocked URL — sirf http/https pages allowed hain."
            )
        }
        // 3c (D3): a URL the user aborted stays blocked for this
        // process (foreground tab loads bypass this guard — only
        // background browse() is gated).
        if (captchaBlocked.any { urlsEqualIgnoringPreviewNonce(it, url) }) {
            return@withLock BrowserPageResult(
                url = url,
                status = BrowserBrowseStatus.FAILED,
                errorMessage = "User ne is task ko rok diya tha — dobara kholne ke liye Browser tab se kholo."
            )
        }
        // 3c (D3): a URL whose captcha is still waiting returns
        // CAPTCHA at once — no reload, no retry loop while the user
        // solves. A dismissed card re-shows (fresh 60s window, same
        // task); a timed-out card stays timed-out until the user
        // reopens it ([Abhi solve karo]); SOLVED/ABORTED clears the
        // wait and the load proceeds normally.
        val wait = captchaWaiting.entries
            .firstOrNull { urlsEqualIgnoringPreviewNonce(it.key, url) }?.value
        if (wait != null) {
            val state = JarvisStateRepository.captchaAssist.value
            if (state?.taskId == wait.taskId) {
                when (state.status) {
                    CaptchaStatus.ACTIVE, CaptchaStatus.TIMED_OUT -> {
                        return@withLock BrowserPageResult(
                            url = url,
                            status = BrowserBrowseStatus.CAPTCHA,
                            errorMessage = "Captcha — ${state.site} par madad chahiye. Browser tab me solve karo."
                        )
                    }
                    CaptchaStatus.SOLVED, CaptchaStatus.ABORTED -> {
                        captchaWaiting.remove(wait.url)
                    }
                }
            } else {
                // Dismissed ([Baad me]): re-show the canvas with a
                // fresh window, same task — the hub counts this as
                // the next assist for the task (cap 3).
                val reShownState = CaptchaAssistState(
                    taskId = wait.taskId, site = wait.site, taskName = wait.taskName, url = wait.url,
                    screenshotB64 = null, receivedAtMs = System.currentTimeMillis(),
                    status = CaptchaStatus.ACTIVE, source = CaptchaSource.LOCAL_WEBVIEW,
                    assistCount = (state?.takeIf { it.taskId == wait.taskId }?.assistCount ?: 0) + 1
                )
                JarvisStateRepository.setCaptchaAssist(reShownState)
                // 1.44.0 (Browser agent P1 — captcha HUD surfacing):
                // a re-shown card re-surfaces too (deduped by
                // taskId + the 3-assist budget in the policy).
                publishCaptchaHudNudge(reShownState)
                HubWsClient.instance?.sendCaptchaDetected(wait.taskId, wait.site, wait.taskName, null)
                return@withLock BrowserPageResult(
                    url = url,
                    status = BrowserBrowseStatus.CAPTCHA,
                    errorMessage = "Captcha — ${wait.site} par madad chahiye. Browser tab me solve karo."
                )
            }
        }
        markPending(context, url)
        val result: BrowserPageResult = try {
            withContext(Dispatchers.Main) {
                withTimeoutOrNull(timeoutMs) { loadAndExtract(url, context, searchMode, tab) }
                    ?: BrowserPageResult(
                        url = url,
                        status = BrowserBrowseStatus.FAILED,
                        errorMessage = "Timeout: page $timeoutMs ms me load nahi hui."
                    )
            }
        } catch (ce: CancellationException) {
            BrowserPageResult(
                url = url,
                status = BrowserBrowseStatus.INTERRUPTED_PROCESS_KILLED,
                errorMessage = "Browse job beech me ruk gaya."
            )
        } catch (e: Exception) {
            // 2.4.2 P2-4: "Unknown error" band — class+wajah.
            BrowserPageResult(
                url = url,
                status = BrowserBrowseStatus.FAILED,
                errorMessage = com.jarvis.autonomous.agent
                    .Generic242.wajahLine("Browse", e)
            )
        }
        clearPendingIfMine(context, url)
        if (result.status != BrowserBrowseStatus.COMPLETED) {
            runCatching { tab.webView.stopLoading() }
        }
        // B-M3: only clear OUR pending slot — a newer browse (queued
        // behind the per-tab mutex) must keep its own extraction alive.
        if (pendingExtractions[tab.id]?.url == url) {
            pendingExtractions.remove(tab.id)
        }
        tab.lastUsedMs = System.currentTimeMillis()
        result
    }
    }

    /**
     * 1.33.0 — background search: same mutex / timeout / captcha
     * handling as [browse], but the extraction pulls search-result
     * cards (title/url/snippet) instead of only page text. The
     * result's [BrowserPageResult.searchResultsJson] carries the
     * raw JSON array; the engine ranks it and composes the answer.
     */
    suspend fun browseSearch(
        context: Context,
        rawUrl: String,
        timeoutMs: Long = 30_000L,
        // 1.34.0 (multitask §1.1): the task's own background tab (null = active tab, old path).
        tabId: String? = null
    ): BrowserPageResult = browse(context, rawUrl, timeoutMs, searchMode = true, tabId = tabId)

    private suspend fun loadAndExtract(url: String, context: Context, searchMode: Boolean = false, tab: BrowserTab? = null): BrowserPageResult {
        val webView = tab?.webView ?: obtainWebView(context)
        val tabId = tab?.id ?: tabs.firstOrNull { it.webView == webView }?.id ?: ""
        val deferred = CompletableDeferred<BrowserPageResult>()
        val pending = PendingExtraction(tabId, url, deferred, searchMode)
        pendingExtractions[tabId] = pending
        // B-M3: the already-loaded shortcut compares ignoring the
        // preview ?v= nonce — a preview page at "...?v=3" IS the page
        // the browse asked for, not a different URL to re-fetch.
        if (urlsEqualIgnoringPreviewNonce(webView.url, url)) {
            // Already loaded (e.g. foreground tab showed it): extract
            // without reloading.
            startExtraction(webView, pending)
        } else {
            // 1.36.17: WhopClip sign-in UA for a Google sign-in
            // URL (belt-and-braces — shouldOverrideUrlLoading
            // applies it too); a non-sign-in URL restores desktop.
            JarvisBrowserSetup.ensureSignInMode(webView, url)
            webView.loadUrl(url)
        }
        return deferred.await()
    }

    /** Fails the pending browse when the displayed URL is no longer
     *  the requested one (nonce-ignored: a preview "?v=" bump is not a
     *  navigation). Compares against the EFFECTIVE url (1.36.2 F7) —
     *  an accepted login redirect updated it to the final URL.
     *  Returns true when it failed the browse (caller stops), false
     *  when the URL is still ours. */
    private fun failIfUrlMoved(webView: WebView, pending: PendingExtraction, why: String): Boolean {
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

    private fun startExtraction(webView: WebView, pending: PendingExtraction) {
        if (!pending.extractionStarted.compareAndSet(false, true)) return
        scope.launch {
            delay(800L)
            if (pending.deferred.isCompleted) return@launch
            // B-C4: re-check the URL immediately before EACH
            // evaluateJavascript — a navigation during the settle
            // delay must never let us extract the NEW page's text
            // under the OLD page's URL.
            if (failIfUrlMoved(
                    webView, pending,
                    "Page extraction se pehle badal gayi — galat page ka text nahi liya."
                )
            ) {
                return@launch
            }
            // 3c (D3): captcha check BEFORE extracting — a challenge
            // page has no readable content; extracting it would be
            // fabricated text. Auto-solve (if gated in) runs inside
            // handleCaptchaFound; true = it cleared the challenge,
            // so extraction continues in this same browse.
            // (1.36.2 F7: the effective URL — the page actually
            // showing after an accepted login redirect.)
            val challenge = checkCaptcha(webView, pending.effectiveUrl)
            when (com.jarvis.autonomous.agent.Captcha243
                .faisla(challenge)) {
                // 2.4.3 L2: jaanch fail = FAILED + partial
                // sach, captcha card/daava nahi (purana
                // handleCaptchaFound "Captcha aaya hai"
                // bina saboot bolta tha).
                com.jarvis.autonomous.agent.Captcha243.Faisla
                    .JAANCH_FAIL -> {
                    pending.deferred.complete(
                        BrowserPageResult(
                            url = pending.effectiveUrl,
                            status = BrowserBrowseStatus.FAILED,
                            errorMessage = com.jarvis.autonomous
                                .agent.Captcha243.jaanchFailLine()
                        )
                    )
                    return@launch
                }
                // Asal captcha: visible card rasta kayam,
                // silent auto-solve kabhi nahi.
                com.jarvis.autonomous.agent.Captcha243.Faisla
                    .CAPTCHA -> {
                    if (!handleCaptchaFound(
                            webView, pending, challenge)) {
                        return@launch
                    }
                }
                com.jarvis.autonomous.agent.Captcha243.Faisla
                    .NONE -> Unit
            }
            try {
                val title = evaluateJs(webView, "document.title", pending.effectiveUrl)
                if (failIfUrlMoved(
                        webView, pending,
                        "Page title nikaalte waqt badal gayi — galat page ka text nahi liya."
                    )
                ) {
                    return@launch
                }
                val rawText = evaluateJs(
                    webView,
                    "document.body ? document.body.innerText.slice(0, 2000) : ''",
                    pending.effectiveUrl
                )
                if (failIfUrlMoved(
                        webView, pending,
                        "Page text nikaalte waqt badal gayi — galat page ka text nahi liya."
                    )
                ) {
                    return@launch
                }
                val cleaned = rawText.replace(Regex("\\s+"), " ").trim().take(2000)
                // B-M4: empty title AND empty text is FAILED, never a
                // COMPLETED result with an empty chat answer.
                if (title.isBlank() && cleaned.isBlank()) {
                    pending.deferred.complete(
                        BrowserPageResult(
                            url = pending.effectiveUrl,
                            status = BrowserBrowseStatus.FAILED,
                            errorMessage = "Page khaali mili — na title mila, na padhne layak text."
                        )
                    )
                    return@launch
                }
                // 1.33.0 (search mode): extract result cards from
                // the results page — bounded retries (one consent
                // click, then one scroll) inside this browse's
                // timeout. Empty cards + real page text is still
                // COMPLETED: the engine falls back to the page
                // text, or fails honestly when nothing is relevant.
                val searchJson = if (pending.searchMode) {
                    extractSearchCards(webView, pending, cleaned)
                } else ""
                if (pending.deferred.isCompleted) return@launch
                // 1.36.5 (Page Data) / 1.36.11 (unified): collect
                // the page's full structured data — the SAME data
                // the Data dialog shows (one source of truth).
                // The search-cards JSON rides along so the dialog's
                // Search results section actually shows them
                // (1.36.5 collected without it — the section was
                // always empty). Best-effort: a failed collection
                // leaves pageDataJson "" and the browse still
                // COMPLETES on its text.
                val pageInventory = runCatching {
                    collectPageInventory(webView, pending.effectiveUrl, searchJson)
                }.getOrNull()
                if (pending.deferred.isCompleted) return@launch
                pending.deferred.complete(
                    BrowserPageResult(
                        url = pending.effectiveUrl,
                        title = title,
                        mainText = cleaned,
                        searchResultsJson = searchJson,
                        pageDataJson = pageInventory?.toJson() ?: "",
                        // B-L3: loopback preview pages are exempt from
                        // the non-HTTPS warning.
                        isNonHttps = isNonHttpsUrl(pending.effectiveUrl) && !isLoopbackUrl(pending.effectiveUrl),
                        status = BrowserBrowseStatus.COMPLETED
                    )
                )
            } catch (e: Exception) {
                pending.deferred.complete(
                    BrowserPageResult(
                        url = pending.effectiveUrl,
                        status = BrowserBrowseStatus.FAILED,
                        // 2.4.2 P2-4: generic band, class+wajah.
                        errorMessage = com.jarvis.autonomous.agent
                            .Generic242.wajahLine("Extraction", e)
                    )
                )
            }
        }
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
    private suspend fun extractSearchCards(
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

    private suspend fun evaluateJs(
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

    // -- The single shared client (foreground + background dispatch) -----

    private class SharedWebViewClient(
        private val tabId: String,
        // 1.36.2 (F2): true when this tab was opened as a popup
        // (window.open). Its first Google sign-in load is routed
        // to Custom Tabs and the tab is closed (see onPageStarted).
        private val isPopup: Boolean = false
    ) : WebViewClient() {
        // 1.27.0 (B4): the main-frame URL, tracked from
        // onPageStarted (main frame only, by API contract) and
        // from main-frame navigations in
        // shouldOverrideUrlLoading. onPageFinished fires for
        // sub-frames too — only a finish matching this (or the
        // WebView's current URL, which covers redirect hops)
        // may move currentUrl. Per-tab: each tab owns its own
        // client instance (see createTabWebView).
        private var mainFrameUrl: String? = null

        // 1.36.2 (F5c): the last finished main-frame URL — the
        // login detector compares it with the new finish (left a
        // login path -> landed elsewhere with cookies).
        private var lastFinishedMainFrameUrl: String? = null

        // 1.36.2 (F6a): the Google URL the redirect guard already
        // offered once — a repeat load of the same URL must not
        // re-open Custom Tabs in a loop. Reset when a non-Google
        // main-frame URL starts.
        private var lastGoogleOfferUrl: String? = null

        // 1.36.18 (bug catcher): the URL the renderer-crash
        // auto-reload already reloaded once — a second crash on
        // the same URL must not reload again (crash loop). Reset
        // in onPageStarted when a different URL starts.
        private var rendererReloadedUrl: String? = null

        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val target = request?.url?.toString() ?: return false
            val scheme = request.url?.scheme?.lowercase() ?: ""
            // http/https stay INSIDE the app (return false). The
            // non-http(s) branch below (1.36.2 F4) routes intent://
            // and OAuth callbacks instead of blanket-blocking them;
            // tel:/mailto: stay blocked (deliberate).
            if (scheme == "http" || scheme == "https") {
                // 1.36.17 — WhopClip sign-in mode (replaces the
                // 1.33.1 Custom Tabs routing): a Google sign-in
                // URL loads INSIDE this WebView with the WhopClip
                // UA (stock mobile UA, "; wv" stripped) instead of
                // opening Chrome. Main frame only: a sub-frame
                // sign-in URL is not a user sign-in, and the UA
                // switch is per-WebView. Any other main-frame URL
                // restores the desktop UA.
                if (request?.isForMainFrame == true) {
                    // 1.36.18 (bug catcher): record the navigation
                    // step for the ACTIVE tab only (background tabs
                    // are not watched). ensureSession starts a new
                    // session for a fresh navigation; a URL change
                    // inside an open session is a redirect hop of
                    // the same flow. The UA mode is read AFTER
                    // ensureSignInMode — it is the mode the page
                    // actually loads with.
                    val previousMainFrameUrl = mainFrameUrl
                    view?.let { JarvisBrowserSetup.ensureSignInMode(it, target) }
                    if (tabId == JarvisBackgroundBrowser.activeTabId()) {
                        val uaMode = if (view != null && JarvisBrowserSetup.isWhopClipMode(view)) "WhopClip (mobile, '; wv' stripped)" else "Desktop"
                        val startedNew = BrowserFlowTracer.ensureSession(target, uaMode)
                        if (startedNew) {
                            BrowserFlowTracer.addStep("Navigation", target, FlowStepStatus.OK)
                            BrowserFlowTracer.addStep("UA mode", uaMode, FlowStepStatus.OK)
                        } else if (previousMainFrameUrl != null && target != previousMainFrameUrl) {
                            BrowserFlowTracer.addStep("Redirect", "$previousMainFrameUrl -> $target", FlowStepStatus.INFO)
                        }
                    }
                    mainFrameUrl = target
                }
                return false
            }
            // 1.36.2 (F4): non-http(s) schemes. The old code blocked
            // every one with "Blocked link" — OAuth flows that
            // redirect to a custom scheme or intent:// failed.
            when (val route = BrowserSignInPolicy.classifyNonHttpScheme(target)) {
                is BrowserSignInPolicy.NonHttpScheme.Blocked -> {
                    foregroundCallbacks?.onError("Blocked link (sirf http/https khulte hain): $target")
                    return true
                }
                is BrowserSignInPolicy.NonHttpScheme.IntentScheme -> {
                    // intent:// — parse and forward to the target
                    // app. When no app handles it, open the
                    // browser fallback URL the intent carried.
                    val context = view?.context
                    var launched = false
                    if (context != null) {
                        launched = runCatching {
                            val intent = Intent.parseUri(target, Intent.URI_INTENT_SCHEME)
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            context.startActivity(intent)
                            true
                        }.getOrDefault(false)
                        if (!launched && route.fallbackUrl != null) {
                            view?.loadUrl(route.fallbackUrl)
                            launched = true
                        }
                    }
                    if (!launched) {
                        foregroundCallbacks?.onError("Is link ko kholne wala app nahi mila: $target")
                    }
                    return true
                }
                is BrowserSignInPolicy.NonHttpScheme.AppDeepLink -> {
                    // jarvis:// — our own deep link: route back
                    // into the app (manifest VIEW filter, 1.36.1).
                    val context = view?.context
                    val launched = context != null && runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                        true
                    }.getOrDefault(false)
                    if (!launched) {
                        foregroundCallbacks?.onError("App link nahi khul paya: $target")
                    }
                    return true
                }
                is BrowserSignInPolicy.NonHttpScheme.ExternalApp -> {
                    // Any other custom scheme — an installed app
                    // may own it (e.g. an OAuth provider's app).
                    val context = view?.context
                    val launched = context != null && runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        context.startActivity(intent)
                        true
                    }.getOrDefault(false)
                    if (!launched) {
                        foregroundCallbacks?.onError("Is scheme ko kholne wala app nahi mila: $target")
                    }
                    return true
                }
            }
        }

        // 1.27.0 (B4): onPageStarted fires for the main frame
        // only — this is the authoritative main-frame URL for
        // the onPageFinished gate below.
        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            if (url != null) {
                // 1.36.18 (bug catcher): the URL before this load,
                // for the Redirect step (mainFrameUrl is overwritten
                // on the next line).
                val previousMainFrameUrl = mainFrameUrl
                mainFrameUrl = url
                // 1.36.17 — WhopClip sign-in mode (replaces the
                // 1.36.2 F6a Custom Tabs catch): a redirect can land
                // on accounts.google.com WITHOUT
                // shouldOverrideUrlLoading firing (meta-refresh / JS
                // redirect / popup initial load). The sign-in now
                // stays in the WebView: switch the UA to WhopClip
                // mode. The load already started with the old UA, so
                // reload once (guarded by lastGoogleOfferUrl — one
                // reload per URL, never a loop) so Google sees the
                // WhopClip UA. A non-sign-in URL restores the
                // desktop UA. No Chrome, no Custom Tabs.
                if (view != null && GoogleSignInGuard.isGoogleSignInUrl(url)) {
                    val wasWhopClip = JarvisBrowserSetup.isWhopClipMode(view)
                    JarvisBrowserSetup.ensureSignInMode(view, url)
                    if (!wasWhopClip && url != lastGoogleOfferUrl) {
                        lastGoogleOfferUrl = url
                        // 1.36.18 (bug catcher): the UA reload is a
                        // step of the flow — the re-fire of
                        // onPageStarted with the same URL adds no
                        // step of its own.
                        if (tabId == JarvisBackgroundBrowser.activeTabId()) {
                            BrowserFlowTracer.addStep("UA reload", "Google sign-in — WhopClip UA se dobara load: $url", FlowStepStatus.INFO)
                        }
                        view.loadUrl(url)
                    }
                } else {
                    lastGoogleOfferUrl = null
                    view?.let { JarvisBrowserSetup.ensureSignInMode(it, url) }
                }
                // 1.36.18 (bug catcher): the load-start step. This
                // fires for navigations that bypass
                // shouldOverrideUrlLoading (JS / meta redirects,
                // popup initial loads) — the redirect hop is
                // recorded here; a fresh navigation starts a new
                // session. The UA mode is read AFTER
                // ensureSignInMode above.
                if (tabId == JarvisBackgroundBrowser.activeTabId()) {
                    val uaMode = if (view != null && JarvisBrowserSetup.isWhopClipMode(view)) "WhopClip (mobile, '; wv' stripped)" else "Desktop"
                    val startedNew = BrowserFlowTracer.ensureSession(url, uaMode)
                    if (startedNew) {
                        BrowserFlowTracer.addStep("Load started", url, FlowStepStatus.OK)
                    } else if (previousMainFrameUrl != null && url != previousMainFrameUrl) {
                        BrowserFlowTracer.addStep("Redirect", "$previousMainFrameUrl -> $url", FlowStepStatus.INFO)
                    }
                    if (url != rendererReloadedUrl) rendererReloadedUrl = null
                }
            }
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            val webView = view ?: return
            val finishedUrl = url ?: webView.url ?: return
            // 1.27.0 (B4): onPageFinished fires for sub-frames
            // too — only a finish whose URL is the tracked
            // main-frame URL (or the WebView's current URL,
            // which covers redirect hops whose final URL differs
            // from the started one) may move currentUrl. A
            // sub-frame finish must never move it.
            if (finishedUrl == mainFrameUrl || finishedUrl == webView.url) {
                foregroundCallbacks?.onUrlChanged(finishedUrl)
                // 1.34.0 (multitask §2.1/§2.3): navigation commit —
                // history + tab persist (fire-and-forget; the 30 s
                // timer is the backstop, this is the cheap
                // per-navigation save). Consecutive-duplicate
                // history entries collapse in the store.
                val ctx = webView.context
                recordHistory(ctx, finishedUrl, webView.title ?: "", tabId)
                persistTabsSoon(ctx)
                // 1.36.2 (F5a): flush cookies directly here — not
                // only inside saveTabsNow's runCatching (F5b), so a
                // flush never waits on the next tab-save trigger.
                runCatching { JarvisCookieLogin.flushAll() }
                // 1.36.2 (F5c): login detection — the previous
                // finished page was a login page, this page is not,
                // and the cookie jar has cookies for this host: the
                // login just landed. Flush now (not on the 30 s
                // timer) and confirm once. Cookie VALUES never leave
                // the store and are never shown.
                val leftLogin = lastFinishedMainFrameUrl?.let {
                    BrowserSignInPolicy.isLoginPath(it)
                } == true
                if (leftLogin && !BrowserSignInPolicy.isLoginPath(finishedUrl) &&
                    JarvisCookieLogin.hasSessionCookies(finishedUrl)
                ) {
                    JarvisCookieLogin.flush()
                    foregroundCallbacks?.onError("Login save ho gaya — cookies permanent hain.")
                    // 1.51.0 (P1-2): login capture — offer once to
                    // save this site's login in the encrypted vault
                    // (the offer gate lives in BrowserLoginCapture;
                    // Google hosts and OTP/reset pages never get an
                    // offer). The user types the credentials once
                    // into a masked dialog; the page's password
                    // fields are never scraped.
                    BrowserLoginCapture.offerIfNew(ctx, lastFinishedMainFrameUrl, finishedUrl)
                }
                lastFinishedMainFrameUrl = finishedUrl
                // 1.51.0 (P1-3): auto-login — a login page that just
                // finished, for the ACTIVE tab only, with saved
                // credentials + auto-login ON + no live session:
                // fill + submit it (one attempt per host per
                // session; OTP/captcha stop the driver). Silent
                // when the gate says skip — a login page must not
                // nag. Google hosts never reach the driver.
                if (BrowserSignInPolicy.isLoginPath(finishedUrl) &&
                    tabId == JarvisBackgroundBrowser.activeTabId()
                ) {
                    scope.launch {
                        AutoLoginRunner.maybeAutoLoginForeground(
                            webView,
                            finishedUrl,
                            { message -> foregroundCallbacks?.onError(message) }
                        )
                    }
                }
                // 1.36.18 (bug catcher): the load-finished step
                // plus the render check 1.2 s later — the exact
                // diagnostic for the vc 99 blank sign-in page.
                // The check reads ONLY a visible-text LENGTH and
                // whether the sign-in input exists in the DOM —
                // never page content, never a cookie value. The
                // delayed check verifies the URL has not moved on
                // (a redirect hop's finish is skipped that way)
                // and the tab is still the active one.
                if (tabId == JarvisBackgroundBrowser.activeTabId()) {
                    BrowserFlowTracer.addStep("Load finished", (webView.title?.takeIf { it.isNotBlank() } ?: "(no title)") + " — " + finishedUrl, FlowStepStatus.OK)
                    webView.postDelayed({
                        if (webView.url != finishedUrl) return@postDelayed
                        if (tabId != JarvisBackgroundBrowser.activeTabId()) return@postDelayed
                        webView.evaluateJavascript(
                            "(function(){try{var t=(document.documentElement.innerText||'').trim().length;var f=!!document.getElementById('identifierId');return t+'|'+(f?'1':'0');}catch(e){return 'ERR';}})()",
                            { raw ->
                                val value = raw?.trim()?.removeSurrounding("\"") ?: return@evaluateJavascript
                                if (value == "ERR") return@evaluateJavascript
                                val parts = value.split("|")
                                val textLen = parts.getOrNull(0)?.toIntOrNull() ?: return@evaluateJavascript
                                val hasForm = parts.getOrNull(1) == "1"
                                val isSignIn = GoogleSignInGuard.isGoogleSignInUrl(finishedUrl)
                                if (textLen == 0) {
                                    BrowserFlowTracer.addStep("Render check", "Blank page — visible text 0 chars" + if (isSignIn) ", sign-in form " + if (hasForm) "DOM me hai" else "DOM me nahi mila" else "", FlowStepStatus.FAIL)
                                } else if (isSignIn && !hasForm) {
                                    BrowserFlowTracer.addStep("Render check", "Sign-in form nahi mila — page text $textLen chars, form DOM me nahi hai", FlowStepStatus.FAIL)
                                } else {
                                    BrowserFlowTracer.addStep("Render check", "Page render hua — visible text $textLen chars" + if (isSignIn) ", sign-in form dikh raha hai" else "", FlowStepStatus.OK)
                                }
                                BrowserFlowTracer.finishSession()
                            }
                        )
                    }, 1200L)
                }
                // 1.34.0 (multitask §2.2): scroll restore — JS
                // scrollTo after the load settles, one retry if
                // the page lazy-loads and the first attempt lands
                // short. Then stop (no scroll-loop).
                pendingScrollRestores.remove(tabId)?.let { (sx, sy) ->
                    webView.evaluateJavascript("window.scrollTo($sx,$sy)", null)
                    scope.launch {
                        delay(1500L)
                        runCatching { webView.evaluateJavascript("window.scrollTo($sx,$sy)", null) }
                    }
                }
            }
            val pending = pendingExtractions[tabId] ?: return
            // 1.36.2 (F7): login-redirect acceptance — a login
            // redirect whose final URL is same-host as the request
            // AND either side is a login path is accepted: the
            // pending URL is updated to the final URL instead of
            // FAILED. Anything else keeps the exact-URL gate below
            // (a same-host redirect with no login flag still fails).
            if (finishedUrl != pending.effectiveUrl &&
                BrowserSignInPolicy.acceptLoginRedirect(pending.effectiveUrl, finishedUrl)
            ) {
                pending.effectiveUrl = finishedUrl
            }
            // B-C4: extract ONLY when the finished URL IS the requested
            // main-frame URL. onPageFinished also fires for sub-frames
            // and for intermediate redirect hops — the old code took
            // the FIRST finish and extracted whatever page happened to
            // be showing, which could be an iframe or a redirect
            // intermediate under the requested URL's name. A redirect
            // whose final URL differs from the request therefore ends
            // as a timeout FAILED, never as wrong-page text.
            if (finishedUrl != pending.effectiveUrl) return
            startExtraction(webView, pending)
        }

        /** Completes the pending browse as FAILED, if still open. */
        private fun failPending(pending: PendingExtraction?, message: String) {
            if (pending == null) return
            pending.deferred.complete(
                BrowserPageResult(
                    url = pending.url,
                    status = BrowserBrowseStatus.FAILED,
                    errorMessage = message
                )
            )
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            if (request?.isForMainFrame != true) return
            val raw = error?.description?.toString() ?: "Page load error"
            val pending = pendingExtractions[tabId]
            // B-L3: a real-http load blocked by the manifest's
            // usesCleartextTraffic=false surfaces its specific cause
            // (ERR_CLEARTEXT_NOT_PERMITTED), not a generic error. Any
            // other error keeps its own message — it must not be
            // mislabelled as a cleartext block.
            val message = if (raw.contains("CLEARTEXT", ignoreCase = true)) {
                cleartextBlockedMessage(pending?.url ?: "")
            } else {
                raw
            }
            foregroundCallbacks?.onError(message)
            failPending(pending, message)
            // 1.36.18 (bug catcher): the load error IS the failure
            // point — record it with its error code (the most
            // useful diagnostic bit; the old code only kept the
            // description) and close the session.
            if (tabId == JarvisBackgroundBrowser.activeTabId()) {
                val code = error?.errorCode ?: 0
                BrowserFlowTracer.addStep("Load error", "$message (code $code) — ${request?.url}", FlowStepStatus.FAIL)
                BrowserFlowTracer.finishSession()
            }
        }

        // B-M4: an HTTP error status (404/500/...) is a FAILED browse
        // with its status — the old code had no override, so a 404
        // page could extract its "Not Found" body as a COMPLETED
        // answer.
        override fun onReceivedHttpError(
            view: WebView?,
            request: WebResourceRequest?,
            errorResponse: WebResourceResponse?
        ) {
            if (request?.isForMainFrame != true) return
            val code = errorResponse?.statusCode ?: 0
            val message = "Page HTTP error ke saath fail hui (status $code) — content load nahi hua."
            foregroundCallbacks?.onError(message)
            failPending(pendingExtractions[tabId], message)
            // 1.36.18 (bug catcher): the HTTP status is the failure
            // point — record it and close the session.
            if (tabId == JarvisBackgroundBrowser.activeTabId()) {
                BrowserFlowTracer.addStep("HTTP status", "HTTP $code — ${request?.url}", FlowStepStatus.FAIL)
                BrowserFlowTracer.finishSession()
            }
        }

        // B-M4: an SSL failure is FAILED with a clear message, and the
        // load is cancelled — never proceeded past.
        override fun onReceivedSslError(
            view: WebView?,
            handler: SslErrorHandler?,
            error: android.net.http.SslError?
        ) {
            handler?.cancel()
            val message = "SSL certificate error — ye page secure nahi hai, isliye load cancel kar diya gaya."
            foregroundCallbacks?.onError(message)
            failPending(pendingExtractions[tabId], message)
            // 1.36.18 (bug catcher): the SSL error is the failure
            // point — record it with its primary error code and
            // close the session.
            if (tabId == JarvisBackgroundBrowser.activeTabId()) {
                BrowserFlowTracer.addStep("SSL error", "Certificate error (primary error ${error?.primaryError ?: -1}) — load cancel kar diya gaya — ${view?.url}", FlowStepStatus.FAIL)
                BrowserFlowTracer.finishSession()
            }
        }

        // B-M4: a dead renderer is FAILED, not a silent blank page.
        // Returning true tells WebView the app handled the crash.
        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            // 1.91.0: the renderer is dead and so is this
            // WebView — the old code loadUrl'd the corpse and
            // left a blank page. Recreate the tab's WebView and
            // restore the crashed URL (loop-bound), for ANY tab,
            // not only the active one.
            val crashedUrl = view?.url ?: mainFrameUrl ?: ""
            val recovered = JarvisBackgroundBrowser.recreateTabWebView(tabId, crashedUrl)
            val message = BrowserRecovery1910.crashLine(recovered, crashedUrl)
            foregroundCallbacks?.onError(message)
            failPending(pendingExtractions[tabId], message)
            if (tabId == JarvisBackgroundBrowser.activeTabId()) {
                BrowserFlowTracer.addStep(
                    "Renderer crash",
                    "Renderer ${if (detail?.didCrash() == true) "crash ho gaya" else "kill ho gaya"} — $crashedUrl",
                    FlowStepStatus.FAIL
                )
                BrowserFlowTracer.addStep(
                    "Auto-recovery",
                    if (recovered) "Naya WebView bana ke page restore kiya — $crashedUrl"
                    else "Recovery limit hit — crash loop rok diya",
                    FlowStepStatus.INFO
                )
            }
            return true
        }
    }

    private class SharedWebChromeClient(private val tabId: String = "") : WebChromeClient() {
        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            foregroundCallbacks?.onProgress(newProgress)
        }

        override fun onReceivedTitle(view: WebView?, title: String?) {
            if (!title.isNullOrBlank()) {
                foregroundCallbacks?.onTitle(title)
            }
        }

        // 1.36.2 (F2): popup windows (window.open) open in a NEW
        // tab — desktop OAuth flows need them, and the old code
        // disabled them entirely (a dead tap on "Sign in"). The
        // popup URL is NOT available here (the transport carries
        // only the WebView), so the Google guard runs at the popup
        // tab's first main-frame load (SharedWebViewClient
        // .onPageStarted, isPopup) — see F6. The tab is created
        // synchronously: onCreateWindow must hand a WebView to the
        // transport before returning (no async option exists); a
        // popup is rare, and the freeze risk is the same as the old
        // synchronous "+" path.
        override fun onCreateWindow(
            view: WebView?,
            isDialog: Boolean,
            isUserGesture: Boolean,
            resultMsg: Message?
        ): Boolean {
            val transport = resultMsg?.obj as? WebView.WebViewTransport
            if (transport == null || view == null) {
                // Chup false nahi — sach line + diagnostic.
                profileSach237 = PopupTab244.failLine("transport")
                JarvisStateRepository.addDiagnostic(
                    "browser", "POPUP_TRANSPORT_NULL",
                    "popup transport/parent nahi mila, popup roka")
                return false
            }
            val context = view.context
            // 2.4.4 G1: parent tab ka profile hi popup ka —
            // guest (hidden) tab ka popup LOGIN jar me khul
            // jata tha (fail-open). Parent pehchan: tabId se
            // tab, warna WebView profile; jaanch-fail par
            // popup band sach ke saath, default jar nahi.
            val parentTab = tabs.firstOrNull { it.id == tabId }
                ?: tabs.firstOrNull { it.webView === view }
            val parentProfile = parentTab?.profile
                ?: runCatching {
                    if (androidx.webkit.WebViewFeature
                            .isFeatureSupported(
                                androidx.webkit.WebViewFeature
                                    .MULTI_PROFILE))
                        androidx.webkit.WebViewCompat
                            .getProfile(view).name
                    else "default"
                }.getOrNull()
            val popupProfile = PopupTab244
                .popupProfile(parentProfile)
            if (popupProfile == null) {
                profileSach237 = PopupTab244.failLine("profile")
                JarvisStateRepository.addDiagnostic(
                    "browser", "POPUP_PROFILE_JAANCH_FAIL",
                    "parent profile jaanch fail, popup roka")
                return false
            }
            // Hidden/background parent ka popup peeche hi
            // khule (user ka active tab na chhine); guest
            // popup background + guest profile, persist nahi.
            val peeche = parentTab != null &&
                parentTab.kind != BrowserTabKind.FOREGROUND
            val popupTab = newTab(
                context, isPopup = true,
                profile = popupProfile,
                activate = !peeche,
                kind = if (peeche) BrowserTabKind.BACKGROUND
                    else BrowserTabKind.FOREGROUND,
                taskId = if (peeche) parentTab?.taskId else null
            ) ?: return false
            transport.webView = popupTab.webView
            resultMsg.sendToTarget()
            return true
        }

        // 2.1.0 F-28: site popup band kare to khaali tab na bache.
        override fun onCloseWindow(window: WebView?) {
            JarvisStateRepository.addDiagnostic(
                "browser", "POPUP_CLOSE", "Site ne popup tab band kiya.")
            window?.let { w ->
                runCatching { JarvisBackgroundBrowser.closeTabByWebView(w) }
                    .onFailure {
                        JarvisStateRepository.addDiagnostic(
                            "browser", "POPUP_CLOSE_FAIL",
                            "Popup tab band nahi hua: ${it.message}")
                    }
            }
        }

        // 1.15.0 (R0): permission prompts are denied silently — the
        // shared WebView must never pop a system permission UI while
        // the user is browsing (camera/mic/geolocation are not part
        // of browsing; a mid-browse prompt is a failure mode).
        override fun onPermissionRequest(request: PermissionRequest) {
            com.jarvis.autonomous.browser.JarvisBrowserSetup
                .handlePermissionDeny("camera/mic", request.origin?.toString())
            request.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(
            origin: String,
            callback: GeolocationPermissions.Callback
        ) {
            callback.invoke(origin, false, false)
        }

        // B-M4: console errors are wired to their own channel (F5).
        // The old client sent them through onError into the load
        // error text, where they could suppress the watchdog stall
        // error. Non-error console levels stay silent — noise.
        override fun onConsoleMessage(message: ConsoleMessage?): Boolean {
            val text = message?.message() ?: return super.onConsoleMessage(message)
            if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                // 2.1.0: preview console gadbadi pakdo — fix loop
                // ka khana (ProjectBundle2100.consoleFixPrompt).
                if (com.jarvis.autonomous.data.ProjectBundle2100
                        .isConsoleError("ERROR", text)) {
                    JarvisStateRepository.addDiagnostic(
                        "website", "PREVIEW_CONSOLE",
                        "Preview console error: ${text.take(300)}")
                }
                foregroundCallbacks?.onConsoleError("Page console error: $text")
                // 1.36.18 (bug catcher): the console error is the
                // exact reason a page renders blank — record it
                // with its source + line (INFO, never a session
                // failure by itself; it becomes the reason when
                // the render check fails). Active tab only.
                if (tabId.isNotBlank() && tabId == JarvisBackgroundBrowser.activeTabId()) {
                    val source = message.sourceId()?.takeIf { it.isNotBlank() } ?: ""
                    val where = if (source.isNotBlank()) " ($source:${message.lineNumber()})" else ""
                    BrowserFlowTracer.addStep("Console error", text.take(300) + where, FlowStepStatus.INFO)
                }
            }
            return true
        }

        // File upload from the WebView is disabled: the chooser is
        // cancelled outright, never shown.
        override fun onShowFileChooser(
            view: WebView?,
            filePathCallback: ValueCallback<Array<Uri>>?,
            fileChooserParams: FileChooserParams?
        ): Boolean {
            // R3.5: the foreground host (MainActivity) owns the
            // system picker — a WebView on the application context
            // cannot launch one itself.
            val host = JarvisBrowserFileHost.fileChooserHost
            if (host != null && host.openChooser(filePathCallback, fileChooserParams)) {
                return true
            }
            // No foreground host (background/headless): fall back to
            // a file the user pre-supplied via the bridge (Trained
            // tab / JobEngine upload step arms it; the user picks the
            // file in the app); otherwise cancel and the user picks
            // the file in the app instead.
            val pending = JarvisUploadBridge.takePendingUri()
            if (pending != null) {
                filePathCallback?.onReceiveValue(arrayOf(pending))
                return true
            }
            filePathCallback?.onReceiveValue(null)
            return true
        }

        // JS dialogs are suppressed: the shared WebView runs on the
        // application context, so no Activity dialog is ever attempted.
        override fun onJsAlert(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?
        ): Boolean {
            com.jarvis.autonomous.browser.JarvisBrowserSetup.handleJsAlert(message, result)
            return true
        }

        override fun onJsConfirm(
            view: WebView?,
            url: String?,
            message: String?,
            result: JsResult?
        ): Boolean {
            com.jarvis.autonomous.browser.JarvisBrowserSetup.handleJsConfirm(message, result)
            return true
        }

        override fun onJsPrompt(
            view: WebView?,
            url: String?,
            message: String?,
            defaultValue: String?,
            result: JsPromptResult?
        ): Boolean {
            com.jarvis.autonomous.browser.JarvisBrowserSetup.handleJsPrompt(message, result)
            return true
        }
    }
}

// ---------------------------------------------------------------------------
// Shared rendering-engine composable (preview decision 2026-11-02)
// ---------------------------------------------------------------------------

/**
 * THE shared rendering component: both the Browser tab ([BrowserScreen])
 * and the Projects localhost preview render through this composable,
 * which borrows the single shared WebView from
 * [JarvisBackgroundBrowser.obtainWebView]. That is what makes the
 * preview and the browser the same engine — same settings (full HTML +
 * CSS + JS, DOM storage, images, viewport, zoom), same client (links
 * stay in-app, multi-page history), same instance.
 *
 * Constraint the coordinator must respect: only ONE JarvisWebView may
 * be composed at a time. Tab switching (`when (selectedTab)`) already
 * guarantees this — exactly one tab is composed. If two ever coexisted,
 * they would fight over the single View instance and the last
 * registered foreground callbacks would win. The callbacks registered
 * here are keyed on the lifecycle owner only, so they must capture
 * nothing but stable state (remembered holders and state setters) —
 * which is exactly what [BrowserScreen] passes.
 *
 * Lifecycle: onResume/onPause follow the ACTIVITY lifecycle only, so
 * background extraction keeps running across tab switches. Disposal
 * clears callbacks but NEVER destroys the shared WebView (it must
 * survive for the next tab visit, for background mode, and for the
 * "Open in Browser" handoff).
 *
 * No-reload rule: [targetUrl] is loaded ONLY when it differs from
 * `webView.url`. A page already rendered (background browse, Projects
 * preview, or a tab return) is therefore shown instantly, never
 * re-fetched.
 */
@Composable
fun JarvisWebView(
    targetUrl: String,
    modifier: Modifier = Modifier,
    onTitle: (String) -> Unit = {},
    onProgress: (Int) -> Unit = {},
    onUrlChanged: (String) -> Unit = {},
    onError: (String) -> Unit = {},
    // 1.28.1 (F5): console errors ride their own channel — never
    // the load-error channel (see ForegroundCallbacks).
    onConsoleError: (String) -> Unit = {},
    onWebViewReady: (WebView) -> Unit = {},
    /**
     * R3.4: re-key the hosted WebView when this changes (the Browser
     * tab passes the active tab id — switching tabs disposes this
     * AndroidView and the factory hosts the new active tab's
     * WebView, without reloading it). Callers that share one
     * WebView (Projects preview) leave it "".
     */
    tabKey: String = ""
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val holder = remember { arrayOfNulls<WebView>(1) }

    DisposableEffect(lifecycleOwner) {
        JarvisBackgroundBrowser.setForegroundCallbacks(
            ForegroundCallbacks(
                onProgress = onProgress,
                onTitle = onTitle,
                onUrlChanged = onUrlChanged,
                onError = onError,
                onConsoleError = onConsoleError
            )
        )
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> holder[0]?.onResume()
                Lifecycle.Event.ON_PAUSE -> holder[0]?.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            JarvisBackgroundBrowser.setForegroundCallbacks(null)
        }
    }

    // R3.4: keyed on tabKey — a tab switch disposes this AndroidView
    // and the factory hosts the new active tab's WebView (the old
    // tab's WebView stays alive in the registry, unloaded).
    key(tabKey) {
        AndroidView(
            factory = { ctx ->
                // 1.22.0: WebView creation can throw (provider
                // unavailable, or a crash-loop restart left it
                // unusable). The old code let that throw out of the
                // factory, which kills the whole composition — the
                // tab goes blank (or the app crashes). Catch it:
                // host a plain View and report the failure, so the
                // tab shows an error text instead of blank. The
                // next tab switch retries the real WebView.
                var factoryError: Throwable? = null
                val shared = runCatching {
                    JarvisBackgroundBrowser.obtainWebView(ctx)
                }.onFailure { e ->
                    factoryError = e
                    // 1.27.0 (B5): the fallback used to swallow
                    // the cause — log it, so a dead WebView
                    // provider is diagnosable instead of a bare
                    // "Browser nahi khul paya".
                    JarvisStateRepository.addDiagnostic(
                        "browser", "WEBVIEW_FACTORY_FAILED",
                        "WebView factory failed: ${e.message ?: e.javaClass.simpleName}"
                    )
                }.getOrNull()
                if (shared == null) {
                    val fallback = View(ctx)
                    fallback.post {
                        // 2.4.3 L2: asal wajah line (profile/
                    // generic), generic ek shabd nahi.
                    onError(com.jarvis.autonomous.agent
                        .BrowserError243.browserErrorLine(
                            timedOut = false,
                            profileSach = JarvisBackgroundBrowser
                                .profileSach237,
                            error = factoryError))
                    }
                    holder[0] = null
                    fallback
                } else {
                    (shared.parent as? ViewGroup)?.removeView(shared)
                    // 1.4.7 (C): a truly fresh tab (no target, WebView never
                    // loaded) opens on Google — the old blank tab loaded
                    // nothing at all. An already-loaded page (e.g. a
                    // Projects preview) is never clobbered: this fires only
                    // when the shared WebView has no URL yet.
                    if (targetUrl.isBlank() && shared.url.isNullOrBlank()) {
                        shared.loadUrl(GOOGLE_HOME_URL)
                    }
                    holder[0] = shared
                    onWebViewReady(shared)
                    shared
                }
            },
            update = { view ->
                // 1.22.0: the factory may host a fallback View (see
                // above) — only drive it when it really is a WebView.
                val webView = view as? WebView ?: return@AndroidView
                // 1.28.1 (F4/G6): the 1.24.0 update-block Google
                // retry is REMOVED. It re-issued the Google load
                // on every recomposition while progress == 0, so a
                // slow first load never progressed — each
                // recomposition restarted it. The load is covered
                // twice without it: the factory above fires it once,
                // F6 loads it unconditionally at the end of setup,
                // and the watchdog fresh-tab branch reloads after
                // 5 s if it never starts. Nothing here re-issues
                // a load any more.
                holder[0] = webView
                onWebViewReady(webView)
                // B-M3: load only when the target really differs, ignoring
                // the preview ?v= nonce — a nonce bump alone must not
                // reload the Browser tab's page.
                if (targetUrl.isNotBlank() && !urlsEqualIgnoringPreviewNonce(webView.url, targetUrl)) {
                    webView.loadUrl(targetUrl)
                }
                // B-L11: when no target is set (fresh tab) but the shared
                // WebView already shows a page (e.g. a preview loaded
                // before this tab opened), report it so the URL bar is
                // never empty while a page is on screen. Posted (not
                // called inline) so no state is written during
                // composition; the callback sets the tab's target, so this
                // fires once and converges.
                if (targetUrl.isBlank() && !webView.url.isNullOrBlank()) {
                    val shown = webView.url!!
                    webView.post { onUrlChanged(shown) }
                }
            },
        onRelease = {
            // Shared instance survives tab switches: no destroy,
            // no pause here (pause follows the activity lifecycle).
        },
        modifier = modifier.background(Color.White) // 1.68.0: white kept — WebView content (content, not chrome)
    )
    }
}

// ---------------------------------------------------------------------------
// Foreground tab screen (mode b + standalone manual browsing)
// ---------------------------------------------------------------------------

/**
 * Browser tab (1.15.0, redesign R0): System WebView ONLY.
 *
 * Gecko was removed fully in 1.15.0 (redesign R0 — its bridge never
 * connected, and the APK was 234 MB). There is no engine switch any
 * more: this function IS the browser tab — [WebViewBrowserScreen] is
 * called directly, desktop mode on, same shared WebView as before.
 * The old `browserEngine` preference is left unread in
 * JarvisPreferences (harmless stale key, documented there).
 * MainActivity calls this function unchanged.
 */
@Composable
/**
 * 1.39.0: [onBrowserFullscreenChanged] reports the Browser tab's
 * fullscreen state to MainActivity — when the browser is fullscreen
 * the activity hides its TopAppBar too, so the page fills the whole
 * app window (no app chrome at all). Defaults to a no-op.
 */
fun BrowserScreen(
    browserHost: BrowserHostState? = null,
    onBrowserFullscreenChanged: (Boolean) -> Unit = {}
) {
    WebViewBrowserScreen(browserHost, onBrowserFullscreenChanged)
}

/**
 * Browser tab (WebView engine). Works fully standalone — the user types
 * a URL, browses and navigates with no engine involvement at all.
 *
 * @param browserHost shared holder from the coordinator, or null for a
 * standalone instance (manual browsing only, no engine tab-switch).
 *
 * Coordinator entry point: [BrowserHostState.loadUrl] (foreground load
 * + tab switch) and [BrowserHostState.showLoadedPage] (already-loaded
 * page, no reload). See the integration notes for the wiring.
 */
@Composable
private fun WebViewBrowserScreen(
    browserHost: BrowserHostState? = null,
    onBrowserFullscreenChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current

    // --- ALL state declarations FIRST (kotlin_prepush_checks: every
    // callback below only captures variables declared above). The tab
    // itself is built on JarvisWebView (shared engine); lifecycle and
    // foreground callbacks live inside that composable.
    //
    // 1.28.0 (blank-tab fix, step 1): NO WebView/DWebView is ever
    // constructed inside remember/composition any more. 1.27.0 called
    // ensureFirstTab() in a remember at the top of this function and
    // the DWebView constructor stalled on the provider load, so the
    // first composition never completed and the whole tab — chrome
    // included — stayed blank (diagnosis M1). The first tab is now
    // created in the LaunchedEffect below, AFTER the first
    // composition commits, so the chrome always renders first.
    val host = browserHost ?: remember { BrowserHostState() }
    val prefs = remember { JarvisPreferences(context) }
    val hostUrl = host.foregroundUrl
    var urlInput by remember { mutableStateOf(hostUrl ?: "") }
    // 1.28.2: has the user typed a URL / tapped Go / navigated away
    // from the home page yet? The URL bar stays EMPTY until this is
    // true — Google loads as the home page, but google.com must not
    // sit pre-filled in the bar (user order 2026-12-04). Reset on
    // every fresh tab ("+") and derived from the shown tab on a
    // switch/close, so a fresh home tab never pre-fills either.
    var userNavigated by remember { mutableStateOf(false) }
    var currentUrl by remember { mutableStateOf(hostUrl ?: "") }
    var pageTitle by remember { mutableStateOf("") }
    var progress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf("") }
    // 1.28.1 (F5): console errors live here, NOT in errorMessage —
    // a page-JS error must never suppress the watchdog stall error.
    var consoleErrorMessage by remember { mutableStateOf("") }
    // 1.28.1 (F7): when the last user navigation was issued, for the
    // NAVIGATE_NO_PROGRESS diagnostic (progress still 0, 15 s after
    // navigateTo). Reset on every navigation; logged at most once
    // per navigation.
    var lastNavigateMs by remember { mutableLongStateOf(0L) }
    var navigateNoProgressLogged by remember { mutableStateOf(false) }
    // 1.28.1 (F2): scope for the "+" new-tab creation, which runs
    // off the main thread with a timeout (G5).
    val scope = rememberCoroutineScope()
    var statusMessage by remember { mutableStateOf("") }
    // Plain holder, not state: the shared WebView instance is read by
    // buttons without needing recomposition.
    val webViewHolder = remember { arrayOfNulls<WebView>(1) }
    // 1.28.0 (fullscreen, user order): default TRUE — the Browser
    // tab opens fullscreen. Per-tab remember state, NOT a persisted
    // pref, so a bad state can never trap the user on a blank
    // fullscreen after a restart. Exit returns to the chrome layout
    // below. 1.39.0: in fullscreen the activity TopAppBar hides too
    // (reported via onBrowserFullscreenChanged), so the page fills
    // the whole app window; the floating "Sun raha hoon" pill is
    // untouched (a separate system overlay window). The bottom tab
    // bar is gone in 1.39.0 — it moved into the hamburger drawer.
    var isFullscreen by remember { mutableStateOf(true) }
    // 1.39.0: Desktop/Mobile mode — persisted pref (default desktop,
    // the 1.15.0 behaviour). The toggle in the button row flips this,
    // applies the mode to the active WebView, and reloads the page
    // (a UA change only takes effect on reload).
    var desktopMode by remember { mutableStateOf(prefs.browserDesktopMode) }
    // 2.3.3 Lane-2: lane switcher haalat — Tumhara browser /
    // Jarvis lane (login profile) / Guest (AI Mode). Har lane ka
    // aakhri page bacha rehta hai (BrowserLane233.State); label
    // session sach bolta hai. Koi poll/fetch nahi — lane ki
    // haalat sirf tap/composition par ek baar padhi jati hai.
    var laneState233 by remember {
        mutableStateOf(BrowserLane233.State())
    }
    var laneSach233 by remember { mutableStateOf("") }
    // 2.3.6 ek body-host: borrowed lane WebView yahi screen me
    var borrowedLaneWv by remember {
        mutableStateOf<android.webkit.WebView?>(null) }
    val borrowedLaneState236 = rememberUpdatedState(borrowedLaneWv)
    DisposableEffect(Unit) {
        onDispose {
            // Screen chhodo to lane container me wapas — orphan nahi
            borrowedLaneState236.value?.let {
                OwnLaneEngine.returnLaneView(it) }
        }
    }
    // Tab strip overlay in fullscreen, behind the tabs button.
    var showTabStripOverlay by remember { mutableStateOf(false) }
    // 1.28.0 (step 1): while the first tab is being created the
    // chrome shows "Browser taiyaar ho raha hai…" instead of a
    // white area; if creation fails the chrome shows the failure
    // with a Retry button (step 2). Never a white area, no message.
    var browserPreparing by remember { mutableStateOf(true) }
    var browserCreateFailed by remember { mutableStateOf(false) }
    var createAttempt by remember { mutableIntStateOf(0) }
    // 1.28.4 (G2): the long-press target the menu dialog shows
    // (null = no menu). Set by the JarvisBackgroundBrowser
    // onLongPress callback wired below.
    var longPressTarget by remember { mutableStateOf<BrowserLongPressTarget?>(null) }
    // 1.28.4 (G4): find-in-page bar state. findMatchText is
    // "3/12" while matches exist, "0 matches" when none, "" when
    // no search is active.
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var findMatchText by remember { mutableStateOf("") }

    // 1.39.0: report fullscreen to MainActivity (TopAppBar hide).
    // Fires on first composition too (isFullscreen defaults true),
    // so the browser opens with no app chrome.
    LaunchedEffect(isFullscreen) {
        onBrowserFullscreenChanged(isFullscreen)
    }

    // 1.27.0 (B1/B3): one place that resets the watchdog clock
    // on a new load event — a fresh navigation, a tab switch,
    // or a new tab all restart the stall timers and re-arm the
    // one auto-retry. `started` is true once the tab's load
    // has actually begun (false for a fresh, never-loaded tab).
    // 1.28.0 (finding 19): the clock itself lives in
    // BrowserHostState so it survives composition — this fun is
    // just the screen-side shorthand.
    // Declared BEFORE navigateTo: a local fun may only be
    // called after its declaration point.
    fun resetWatchdog(started: Boolean) {
        host.resetWatchdogClock(started)
    }

    // --- Helpers (after the state they mutate).
    // 2.3.7 L3: dikh raha WebView (borrowed lane pehle) +
    // control faisla ek jagah — controls user tab par chupke
    // na jayein jab lane dikh raha ho.
    fun shownWv237(): android.webkit.WebView? =
        borrowedLaneWv ?: webViewHolder[0]

    fun stripEntry237(): EkStrip236.Entry =
        EkStrip236.entryForLane(
            laneState233.selected,
            JarvisBackgroundBrowser.activeTabId())

    fun control237(control: String): Boolean {
        // M3: automationRunning sirf EXECUTING_STEP nahi —
        // THINKING, chalta browser job, chalta lane kaam bhi.
        val state237 = JarvisStateRepository.agentState.value
        val ctl = EkStrip236.controlDecision(
            stripEntry237(), control,
            automationRunning =
                state237 == com.jarvis.autonomous.data
                    .AgentRunState.EXECUTING_STEP ||
                state237 == com.jarvis.autonomous.data
                    .AgentRunState.THINKING ||
                com.jarvis.autonomous.browser.JarvisJobEngine
                    .currentJobInfo() != null ||
                OwnLaneEngine.kuchChalRahaHai())
        if (!ctl.allowed) {
            statusMessage = ctl.sach
            return false
        }
        if (ctl.pauseAutomation) {
            // M3: user control jeeta — chalti automation
            // asal me ruke (STOP signal) + sach dikhe, chup
            // takraav nahi. Naya kaam user ke kehne par hi.
            com.jarvis.autonomous.agent.StopSignal.requestStop()
            if (ctl.sach.isNotBlank()) statusMessage = ctl.sach
        }
        return true
    }

    fun navigateTo(raw: String) {
        // 1.4.7 (C): search text goes to Google (see
        // browserTargetForInput); URLs/domains load as before.
        val normalized = browserTargetForInput(raw)
        if (normalized.isEmpty()) {
            statusMessage = "Ye URL nahi khol sakta — sirf http/https pages allowed hain."
            return
        }
        // 2.3.7 L3 hook1: lane dikh raha ho to navigate lane
        // me hi, EkStrip faisle se — user tab peeche nahi
        // badlega, lane ajnabee site par nahi jayega.
        val entry237 = stripEntry237()
        val nav237 = EkStrip236.navigateDecision(
            entry237, normalized)
        if (!nav237.allowed) {
            statusMessage = nav237.sach
            return
        }
        if (entry237 is EkStrip236.Entry.LaneTab) {
            val laneWv = borrowedLaneWv
            if (laneWv == null) {
                statusMessage =
                    "Lane abhi dikh nahi raha bhai — chip tap karke kholo."
                return
            }
            JarvisBrowserSetup.ensureSignInMode(
                laneWv, normalized)
            laneWv.loadUrl(normalized)
            statusMessage = ""
            return
        }
        // 1.36.17 — a Google sign-in URL typed in the bar loads
        // in the WebView with the WhopClip UA (no Chrome
        // redirect). The UA switch runs in
        // shouldOverrideUrlLoading too; ensureSignInMode here is
        // belt-and-braces for the loadUrl path.
        // 1.28.2: the user typed / tapped Go — from here the bar
        // tracks the page (the initial home load is the only arrival
        // that must leave it empty).
        userNavigated = true
        urlInput = normalized
        currentUrl = normalized
        errorMessage = ""
        consoleErrorMessage = ""
        statusMessage = ""
        // 1.28.1 (F1/G3): a new navigation restarts the stall
        // timers and re-arms the one auto-retry — with loadStarted
        // FALSE (load not yet evidenced). The old resetWatchdog(true)
        // asserted the load had started on the *intent* to load, so
        // a navigation whose load never began could never trip the
        // watchdog: progress pinned at 0, no error, no retry, forever.
        // The first progress event (or URL arrival) flips it true.
        resetWatchdog(false)
        // 1.28.1 (F7): stamp the navigation for NAVIGATE_NO_PROGRESS.
        lastNavigateMs = System.currentTimeMillis()
        navigateNoProgressLogged = false
        // B-M3: a manual navigation is a tab navigation — the host
        // records it (no tab switch; this tab is already showing).
        host.reportDisplayedUrl(normalized)
        val existing = webViewHolder[0]
        if (existing != null && !urlsEqualIgnoringPreviewNonce(existing.url, normalized)) {
            // 1.36.17: WhopClip sign-in UA for a Google sign-in
            // URL; a non-sign-in URL restores the USER'S mode
            // (desktop by default — 1.39.0).
            JarvisBrowserSetup.ensureSignInMode(existing, normalized)
            existing.loadUrl(normalized)
        }
    }

    // 1.39.0: Desktop/Mobile toggle — flips the persisted pref,
    // applies the mode to the active WebView, and reloads the page
    // (a UA change only takes effect on reload). A Google sign-in
    // page keeps the WhopClip UA via ensureSignInMode on reload —
    // the toggle never breaks a sign-in. Declared AFTER navigateTo
    // and BEFORE the layout that calls it (declaration order).
    fun toggleDesktopMode() {
        // 2.3.7 L3: lane par desktop control band + sach.
        if (!control237("desktop")) return
        val newMode = !desktopMode
        desktopMode = newMode
        prefs.browserDesktopMode = newMode
        val webView = webViewHolder[0]
        if (webView != null) {
            JarvisBrowserSetup.applyBrowserMode(webView, newMode)
            webView.reload()
        }
        statusMessage = if (newMode) "Desktop mode ON — page reload ho raha hai."
        else "Mobile mode ON — page reload ho raha hai."
    }

    // 2.3.3 Lane-2: lane switcher asal kaam. USER = yehi Browser
    // tab (page/session jaisa hai waisa). JARVIS/GUEST = wahi
    // OwnLaneEngine lane full-screen show-only
    // (openLaneFullScreen — band karne par lane/session zinda,
    // destroy kabhi nahi); lane pehli baar bane to provider ka
    // asal page load hota hai, khaali screen nahi. Jo page lane
    // me khula hai wahi HUD mini-screen par jata hai
    // (setMiniScreenUrl). Captcha aaye to lane saamne hai, user
    // khud solve karega — auto-solve kabhi nahi, password/OTP
    // yahan padha/save nahi hota.
    fun switchLane233(to: BrowserLane233.Lane) {
        // 2.3.4: Flow/ChatGPT alag chip — jaane wali lane ka
        // page usi provider/mode ki lane se (generic, har chip
        // apna page bachata hai, dusri lane ka nahi).
        val fromProvider =
            BrowserLane233.providerFor(laneState233.selected)
        val fromMode =
            BrowserLane233.modeFor(laneState233.selected)
        val fromUrl = if (fromProvider == null || fromMode == null)
            currentUrl
        else OwnLaneEngine.lanesMap()[
            OwnBrainPolicy.laneKey(fromProvider, fromMode)]?.url
        laneState233 = BrowserLane233.switch(
            laneState233, to, fromUrl)
        val provider = BrowserLane233.providerFor(to)
        val mode = BrowserLane233.modeFor(to)
        if (provider == null || mode == null) {
            borrowedLaneWv?.let { OwnLaneEngine.returnLaneView(it) }
            borrowedLaneWv = null
            laneSach233 = BrowserLane233.sachLabel(
                to, prefs.brainLoggedIn, laneOpen = true,
                currentUrl = currentUrl)
            JarvisStateRepository.setMiniScreenUrl(
                BrowserLane233.miniScreenUrl(currentUrl))
            return
        }
        scope.launch {
            runCatching {
                SigninCoordinator.unwrapActivity(context)
                    ?.let { JarvisBrain.init(it) }
            }
            val wv = runCatching {
                OwnLaneEngine.lane(provider, mode)
            }.getOrNull()
            val laneUrl = wv?.url?.takeIf { it.isNotBlank() }
            if (wv != null && laneUrl == null) {
                val home = OwnBrainPolicy.providerUrl(provider)
                runCatching { wv.loadUrl(home) }
            }
            val shownUrl = laneUrl
                ?: BrowserLane233.urlFor(laneState233, to)
                    .ifBlank { OwnBrainPolicy.providerUrl(provider) }
            laneSach233 = BrowserLane233.sachLabel(
                to, prefs.brainLoggedIn,
                laneOpen = wv != null, currentUrl = shownUrl)
            JarvisStateRepository.setMiniScreenUrl(
                BrowserLane233.miniScreenUrl(shownUrl))
            // 2.3.6 ek strip + ek body-host: lane wahi screen me
            // borrowed; borrow fail to purana full-screen fallback
            // + sach (khaali strip kabhi nahi). Lane destroy nahi.
            val borrowed = if (wv != null) runCatching {
                OwnLaneEngine.borrowLaneView(
                    OwnBrainPolicy.laneKey(provider, mode))
            }.getOrNull() else null
            if (borrowed != null) {
                val purana = borrowedLaneWv
                borrowedLaneWv = borrowed
                if (purana != null && purana !== borrowed) {
                    OwnLaneEngine.returnLaneView(purana)
                }
            } else if (!OwnLaneEngine.openLaneFullScreen(provider, mode)) {
                statusMessage = "Lane nahi khuli bhai — " +
                    "app khula rakho, phir tap karo. HUD mini-screen " +
                    "par page bhej diya hai."
            } else {
                statusMessage = "Lane alag full-screen khuli (borrow fail) — band karke wapas aao."
            }
        }
    }

    // 1.28.0 (step 2): one retry path for both failure shapes.
    // If tab creation itself failed, re-run creation (the
    // creation effect below re-fires on createAttempt); otherwise
    // reload the current target (Google for a fresh tab) and
    // re-arm the watchdog. The error row's Retry button, the
    // creation-failure view and the fullscreen overlay all call
    // this. Declared BEFORE TabStripRow and the effects: a local
    // fun may only be called after its declaration point.
    fun retryBrowser() {
        if (browserCreateFailed) {
            browserCreateFailed = false
            browserPreparing = true
            errorMessage = ""
            consoleErrorMessage = ""
            createAttempt++
        } else {
            errorMessage = ""
            consoleErrorMessage = ""
            // 1.28.1 (F1/G3): same as navigateTo — the retry is a
            // load *attempt*, not evidence the load started.
            resetWatchdog(false)
            val target = if (currentUrl.isBlank()) GOOGLE_HOME_URL else currentUrl
            webViewHolder[0]?.loadUrl(target)
        }
    }

    // 1.28.1 (F6 — the WhopClip lesson): ONE unconditional load path.
    // When the Browser tab is first set up with a fresh tab, load
    // Google at the end of setup — gated ONLY on the active tab's
    // WebView having no URL yet (never clobber a loaded page),
    // exactly like the AndroidView factory does. No targetUrl /
    // progress / watchdog predicate: if the gates miss, nothing ever
    // loads and nothing says so — this line makes "never loads"
    // impossible the way WhopClip's setupBrowserTab does.
    // Idempotent: a second call finds the URL already set. Called
    // from the creation effect (both the fresh-tab and the
    // return-visit path) after the tab exists.
    fun maybeLoadGoogleHome() {
        if (currentUrl.isNotBlank()) return
        val webView = JarvisBackgroundBrowser.activeTabDWebView(context) ?: return
        if (webView.url.isNullOrBlank()) {
            webView.loadUrl(GOOGLE_HOME_URL)
            JarvisStateRepository.addDiagnostic(
                "browser", "GOOGLE_HOME_LOAD",
                "Unconditional Google load on fresh tab (F6)"
            )
        }
    }

    // 1.28.4 (G2): copy a link / image URL from the long-press
    // menu. Foreground clipboard write — no permission needed.
    // The menu closes on every outcome; the status line says what
    // happened instead of leaving the user guessing.
    fun copyTextToClipboard(text: String, label: String) {
        runCatching {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("JarvisLink", text))
            statusMessage = "$label copy ho gaya."
        }.onFailure {
            statusMessage = "Copy nahi hua."
        }
        longPressTarget = null
    }

    // 1.28.4 (G4): run the current find query on the active tab's
    // WebView. A blank query clears the highlights instead of
    // searching for nothing.
    fun applyFindQuery() {
        if (!control237("find")) return
        val webView = shownWv237() ?: return
        if (findQuery.isBlank()) {
            webView.clearMatches()
            findMatchText = ""
        } else {
            webView.findAllAsync(findQuery)
        }
    }

    // 1.28.4 (G4): close the find bar and clear the highlights.
    fun closeFindBar() {
        // Lane par find band hai — lane ke matches chhuo mat.
        if (stripEntry237() is EkStrip236.Entry.UserTab) {
            shownWv237()?.clearMatches()
        }
        findQuery = ""
        findMatchText = ""
        showFindBar = false
    }

    // Shared WebView callbacks — one definition, used by both the
    // fullscreen and the chrome layout (only one JarvisWebView is
    // ever composed at a time).
    val onWebProgress: (Int) -> Unit = { value ->
        progress = value
        // 1.27.0 (B1/B3): every progress event is load activity —
        // a moving load never trips the watchdog. A finished load
        // re-arms the one auto-retry for the next navigation.
        host.noteWatchdogActivity(started = value > 0)
        if (value >= 100) {
            host.clearWatchdogRetry()
        }
    }
    val onWebUrlChanged: (String) -> Unit = { arrived ->
        currentUrl = arrived
        // 1.28.2: gate the bar fill — the initial Google home load
        // must NOT pre-fill the field (user order 2026-12-04). The
        // bar stays empty until the user types or navigates.
        if (shouldFillUrlBar(arrived, userNavigated)) {
            urlInput = arrived
        }
        // A non-home arrival is a real navigation (link tap,
        // redirect) — the bar tracks the page from here on.
        if (!isGoogleHomeUrl(arrived)) {
            userNavigated = true
        }
        // 1.27.0: a successful load clears a stale error.
        errorMessage = ""
        // 1.28.1 (F5): a console error belongs to the page that
        // produced it — a new page clears it too.
        consoleErrorMessage = ""
        // 1.27.0 (B1/B3): a finished navigation is load activity
        // and re-arms the one auto-retry.
        host.noteWatchdogActivity()
        host.clearWatchdogRetry()
        // B-M3: link clicks, redirects, back/forward — every
        // displayed-page change is recorded in the host.
        host.reportDisplayedUrl(arrived)
        val current = webViewHolder[0]
        if (current != null) {
            canGoBack = current.canGoBack()
            canGoForward = current.canGoForward()
        }
    }

    // Tab-strip inputs (read once here so both layouts share them).
    // 1.34.0 (multitask §2.2): live + saved tab states — a saved
    // tab shows in the strip and restores on tap (lazy restore).
    val tabsVersion = JarvisBackgroundBrowser.tabsVersion
    val browserTabs = remember(tabsVersion) { JarvisBackgroundBrowser.listTabStates() }
    val activeTabId = JarvisBackgroundBrowser.activeTabId()
    // 1.34.0 (multitask §2.3): History dialog state.
    var showHistory by remember { mutableStateOf(false) }
    var historyConfirmClear by remember { mutableStateOf(false) }
    // 1.36.2 (F5e): Cookies dialog state — read-only count for
    // the current site + "Clear site cookies" with confirm.
    // Cookie VALUES are never read, shown, or sent anywhere.
    var showCookies by remember { mutableStateOf(false) }
    var cookiesConfirmClear by remember { mutableStateOf(false) }
    var cookieCount by remember { mutableStateOf(0) }
    // 1.51.0 (P1-1/P1-2): Saved logins vault dialog state + the
    // pending login-save offer (raised by the F5c hook via
    // BrowserLoginCapture). The offer dialog renders outside the
    // Tabs overlay so it appears whenever a login lands.
    var showVault by remember { mutableStateOf(false) }
    val pendingOfferHost by BrowserLoginCapture.pendingOfferHost.collectAsState()
    // The ONE save path for both dialogs: encrypted vault write
    // (values never logged); on success the foreground auto-login
    // is re-armed for the site and the status line confirms.
    val saveLogin: (String, String, String, Boolean) -> Boolean =
        { siteHost, user, pass, auto ->
            val ok = CredentialVault.save(context, siteHost, user, pass, auto)
            if (ok) {
                AutoLoginRunner.clearAttempted(siteHost)
                statusMessage = "Login save ho gaya (encrypted) — agli baar Jarvis khud login karega."
            }
            ok
        }
    // 1.36.5 (Page Data) / 1.36.11 (unified): Data dialog state.
    // pageInventory is the last collected PageInventory for the
    // active tab (null = never collected); pageInventoryLoading
    // while a collect is in flight; pageInventoryRaw toggles
    // Tree / Raw JSON. Display-only — the JSON is never spoken
    // or posted to chat.
    var showPageInventory by remember { mutableStateOf(false) }
    var pageInventoryLoading by remember { mutableStateOf(false) }
    var pageInventory by remember { mutableStateOf<PageInventory?>(null) }
    var pageInventoryQuery by remember { mutableStateOf("") }
    var pageInventoryRaw by remember { mutableStateOf(false) }

    // R3.4: tab strip (max 5 live). Chip = switch to that tab; × =
    // close it; + = new tab. The chip label is the tab's live
    // title (or host); the active tab gets a ● prefix. The
    // WebView below re-keys on the active tab id, so switching
    // swaps the hosted WebView without reloading the page.
    // One definition, used by the chrome layout and by the
    // fullscreen overlay row.
    @Composable
    fun TabStripRow() {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            for (tab in browserTabs) {
                val liveTab = JarvisBackgroundBrowser.tabById(tab.tabId)
                // Samajhdar P3: the strip names the tab's purpose
                // first — which work this tab belongs to.
                val label = (tab.purpose.takeIf { it.isNotBlank() }
                    ?: tab.title.takeIf { it.isNotBlank() }
                    ?: tab.url.let { hostOfUrl(it) }
                    ?: "Naya tab").take(14)
                val isActive = tab.tabId == activeTabId
                OutlinedButton(
                    onClick = {
                        if (liveTab == null) {
                            // Saved tab — restore on tap (lazy restore).
                            JarvisBackgroundBrowser.restoreSavedTab(context, tab.tabId)
                            if (tab.url.isNotBlank()) {
                                currentUrl = tab.url
                                userNavigated = !isGoogleHomeUrl(tab.url)
                                urlInput = if (userNavigated) tab.url else ""
                            }
                            return@OutlinedButton
                        }
                        JarvisBackgroundBrowser.switchTab(tab.tabId)
                        val shown = liveTab.webView.url
                        if (!shown.isNullOrBlank()) {
                            currentUrl = shown
                            // 1.28.2: a switch to a fresh home tab must
                            // not pre-fill the bar; a switch to a real
                            // page shows that page's URL.
                            userNavigated = !isGoogleHomeUrl(shown)
                            urlInput = if (userNavigated) shown else ""
                        }
                        // 1.27.0 (B1/B3): a switch is a load event
                        // for the new tab — sync the progress bar
                        // to the tab's real progress (a loaded tab
                        // must never trip the watchdog) and restart
                        // the stall timers.
                        progress = liveTab.webView.progress
                        resetWatchdog(liveTab.webView.progress > 0)
                    }
                ) {
                    Text(
                        (if (isActive) "● " else "") + label,
                        fontSize = 11.sp
                    )
                }
                if (browserTabs.size > 1) {
                    OutlinedButton(
                        onClick = {
                            // 2.3.7 L3: kaam wala/hidden tab x se
                            // band nahi — sach dikhao.
                            val close237 =
                                EkStrip236.closeDecision(
                                    EkStrip236.entryForTabKind(
                                        tab.kind.name, tab.tabId))
                            if (!close237.allowed) {
                                statusMessage = close237.sach
                                return@OutlinedButton
                            }
                            JarvisBackgroundBrowser.closeTab(tab.tabId)
                            val shown = JarvisBackgroundBrowser.activeTabUrl()
                            currentUrl = shown ?: ""
                            // 1.28.2: same gate as a switch — a home tab
                            // leaves the bar empty.
                            userNavigated = shown != null && !isGoogleHomeUrl(shown)
                            urlInput = if (userNavigated) shown ?: "" else ""
                            // 1.27.0 (B1/B3): same as a switch — the
                            // newly active tab restarts the timers.
                            val active = JarvisBackgroundBrowser.activeTabDWebView(context)
                            progress = active?.progress ?: 0
                            resetWatchdog((active?.progress ?: 0) > 0)
                        }
                    ) {
                        Text("×", fontSize = 11.sp)
                    }
                }
            }
            // 2.3.7 L3 hook3: ek hi Row me asal bani lane ke
            // chip stripModel se (hidden kabhi nahi, lane x
            // nahi). User tab upar wale loop se (saved/task
            // label kayam); lane chip tap switchLane233.
            // Top lane Row pehli-baar lane kholne ke liye
            // kayam hai — stripModel sirf bani lane dikhata
            // hai, wo hata dein to lane pehli baar khule hi
            // nahi (partial naam se report me).
            val chips237 = EkStrip236.stripModel(
                browserTabs.map { t ->
                    t.tabId to (t.purpose.ifBlank { t.title })
                },
                OwnLaneEngine.laneKeys(),
                stripEntry237())
            for (chip in chips237) {
                val laneEntry = chip.entry as?
                    EkStrip236.Entry.LaneTab ?: continue
                val lane237 = when (
                    laneEntry.provider.lowercase()) {
                    "gemini" -> BrowserLane233.Lane.JARVIS
                    "flow" -> BrowserLane233.Lane.FLOW
                    "chatgpt" -> BrowserLane233.Lane.CHATGPT
                    else -> BrowserLane233.Lane.GUEST
                }
                if (chip.active) {
                    Button(onClick = { switchLane233(lane237) }) {
                        Text("● " + chip.label, fontSize = 11.sp)
                    }
                } else {
                    OutlinedButton(
                        onClick = { switchLane233(lane237) }) {
                        Text(chip.label, fontSize = 11.sp)
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    // The 5-live-tab cap is checked synchronously so
                    // the user still gets the cap line (newTab returns
                    // null for the cap too, and the creation below
                    // cannot tell the two nulls apart).
                    if (JarvisBackgroundBrowser.listTabs().size >= JarvisBackgroundBrowser.MAX_TABS) {
                        statusMessage = "5 live tabs — baaki saved hain, tap karte hi khul jayenge."
                        return@OutlinedButton
                    }
                    // 1.28.1 (F2/G5): a new tab's WebView is created
                    // OFF the main thread with a timeout — the old
                    // synchronous newTab() on "+" could freeze the
                    // app (or crash it) on a faulty provider with
                    // no guard at all. State updates run only after
                    // the tab exists; a failure shows a status
                    // message instead of a freeze.
                    scope.launch {
                        val result = createTabOffMainThread {
                            JarvisBackgroundBrowser.newTab(context)
                        }
                        val created = result.tab
                        if (created == null) {
                            statusMessage = "Naya tab nahi khul paya — dobara try karo."
                        } else {
                            currentUrl = ""
                            urlInput = ""
                            // 1.28.2: fresh tab — its Google home load
                            // must not pre-fill the bar either.
                            userNavigated = false
                            statusMessage = ""
                            // 1.27.0 (B1/B3): a fresh tab has no load
                            // yet — the watchdog fires after ~5 s if
                            // the initial Google load never starts.
                            resetWatchdog(false)
                        }
                    }
                }
            ) {
                Text("+", fontSize = 14.sp)
            }
            // 1.34.0 (multitask §2.3): History — newest-first list,
            // tap to open, long-press to delete one, Clear all with
            // confirm. On-device only, never synced.
            OutlinedButton(
                onClick = { showHistory = true }
            ) {
                Text("History", fontSize = 11.sp)
            }
            // 1.36.2 (F5e): Cookies — how many cookies this site
            // has stored (count only, values never shown) + a
            // "Clear site cookies" escape hatch for a stuck login.
            OutlinedButton(
                onClick = {
                    cookieCount = JarvisCookieLogin.cookieCount(currentUrl)
                    cookiesConfirmClear = false
                    showCookies = true
                }
            ) {
                Text("Cookies", fontSize = 11.sp)
            }
            // 1.51.0 (P1-1): Saved logins — the encrypted
            // credential vault (list, per-site auto-login toggle,
            // delete, add). Values are never shown.
            OutlinedButton(
                onClick = { showVault = true }
            ) {
                Text("Saved logins", fontSize = 11.sp)
            }
            // 1.36.5 (Page Data): show the current page's full
            // structured JSON — the SAME data the agent works
            // with (one source of truth). Display-only: the JSON
            // is never spoken or posted to chat.
            OutlinedButton(
                onClick = {
                    val active = JarvisBackgroundBrowser.activeTabDWebView(context)
                    if (active == null) {
                        statusMessage = "Pehle ek tab kholo — Data tabhi dikhega jab page khula ho."
                        return@OutlinedButton
                    }
                    pageInventoryQuery = ""
                    pageInventoryRaw = false
                    pageInventoryLoading = true
                    showPageInventory = true
                    scope.launch {
                        val liveUrl = JarvisBackgroundBrowser.activeTabUrl() ?: currentUrl
                        pageInventory = JarvisBackgroundBrowser.collectPageInventory(active, liveUrl)
                            ?: JarvisBackgroundBrowser.latestPageInventory(
                                JarvisBackgroundBrowser.activeTabId() ?: ""
                            )
                        pageInventoryLoading = false
                    }
                }
            ) {
                Text("Data", fontSize = 11.sp)
            }
        }
    }

    // 1.34.0 (multitask §2.3): the History dialog.
    @Composable
    fun HistoryDialog() {
        val entries = remember(showHistory) { JarvisBackgroundBrowser.loadHistoryEntries() }
        val closed = remember(showHistory) { JarvisBackgroundBrowser.loadRecentlyClosed() }
        var entryList by remember(showHistory) { mutableStateOf(entries) }
        AlertDialog(
            onDismissRequest = { showHistory = false },
            title = { Text("History — sirf is phone par") },
            text = {
                Column {
                    if (closed.isNotEmpty()) {
                        Text("Haal me band kiye gaye tab:", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        for (tab in closed) {
                            TextButton(
                                onClick = {
                                    JarvisBackgroundBrowser.reopenClosedTab(context, tab.tabId)
                                    showHistory = false
                                }
                            ) {
                                Text((tab.title.ifBlank { hostOfUrl(tab.url) ?: tab.url }).take(40), fontSize = 12.sp)
                            }
                        }
                    }
                    if (entryList.isEmpty()) {
                        Text("Koi history nahi hai.", fontSize = 12.sp)
                    } else {
                        for (entry in entryList) {
                            TextButton(
                                onClick = {
                                    val active = JarvisBackgroundBrowser.activeTabDWebView(context)
                                    if (active != null) {
                                        active.loadUrl(entry.url)
                                        currentUrl = entry.url
                                        userNavigated = !isGoogleHomeUrl(entry.url)
                                        urlInput = if (userNavigated) entry.url else ""
                                    }
                                    showHistory = false
                                }
                            ) {
                                Text((entry.title.ifBlank { hostOfUrl(entry.url) ?: entry.url }).take(40), fontSize = 12.sp)
                            }
                        }
                    }
                    Text(
                        "History sirf is phone par rehti hai — kabhi sync nahi hoti.",
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (historyConfirmClear) {
                            JarvisBackgroundBrowser.clearHistory()
                            entryList = emptyList()
                            historyConfirmClear = false
                        } else {
                            historyConfirmClear = true
                        }
                    }
                ) {
                    Text(if (historyConfirmClear) "Pakka saaf kar dun?" else "Clear all", fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showHistory = false }) {
                    Text("Band karo", fontSize = 12.sp)
                }
            }
        )
    }

    // 1.36.2 (F5e): the Cookies dialog — read-only COUNT for the
    // current site (values are never read or shown) + "Clear site
    // cookies" for a stuck login. Clearing expires the site's
    // cookies, so that site logs OUT; path-scoped cookies outside
    // "/" may survive (a documented limit).
    @Composable
    fun CookiesDialog() {
        val site = hostOfUrl(currentUrl) ?: currentUrl
        AlertDialog(
            onDismissRequest = { showCookies = false },
            title = { Text("Cookies — $site") },
            text = {
                Column {
                    Text(
                        "Is site ke $cookieCount cookies save hain. Cookies permanent hain — app band ho, phone restart ho, ya update aaye, login bana rehta hai.",
                        fontSize = 12.sp
                    )
                    Text(
                        "Cookie values kabhi dikhayi nahi jati, aur kabhi phone se bahar nahi jati.",
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (cookiesConfirmClear) {
                            val cleared = JarvisCookieLogin.clearSiteCookies(currentUrl)
                            cookieCount = JarvisCookieLogin.cookieCount(currentUrl)
                            cookiesConfirmClear = false
                            statusMessage = if (cleared > 0) {
                                "$cleared cookies saaf kar diye — is site se logout ho gaya."
                            } else {
                                "Is site ke koi cookies nahi mile."
                            }
                        } else {
                            cookiesConfirmClear = true
                        }
                    }
                ) {
                    Text(if (cookiesConfirmClear) "Pakka saaf kar dun?" else "Clear site cookies", fontSize = 12.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCookies = false }) {
                    Text("Band karo", fontSize = 12.sp)
                }
            }
        )
    }

    // 1.36.5 (Page Data): the JSON inspector dialog — the full
    // structured JSON of the current page, Tree or Raw, with
    // search + copy + refresh. Display-only: no chat post, no
    // speak call, no hub sync, no Store write references
    // pageInventory anywhere. Form VALUES are never shown (the
    // model never collects them — BrowserPageInventory.kt).
    @Composable
    fun PageInventoryDialog() {
        val data = pageInventory
        val host = hostOfUrl(currentUrl) ?: currentUrl
        var expanded by remember { mutableStateOf(setOf("page", "headings", "links", "text")) }
        var copied by remember { mutableStateOf(false) }
        val query = pageInventoryQuery.trim()
        val q = query.lowercase()
        fun matches(s: String) = q.isBlank() || s.lowercase().contains(q)
        val collectedText = remember(data?.collectedAtMs) {
            data?.let {
                java.text.SimpleDateFormat("HH:mm:ss, d MMM yyyy", java.util.Locale.getDefault())
                    .format(java.util.Date(it.collectedAtMs))
            } ?: ""
        }
        // Filtered rows — a search query hides non-matching
        // sections entirely and auto-expands the matching ones.
        val metaEntries = data?.meta?.entries?.filter { matches(it.key + " " + it.value) } ?: emptyList()
        val headingRows = data?.headings?.filter { matches(it.text) } ?: emptyList()
        val linkRows = data?.links?.filter { matches(it.text + " " + it.href) } ?: emptyList()
        val imageRows = data?.images?.filter { matches(it.alt + " " + it.src) } ?: emptyList()
        val formRows = data?.forms?.filter { f ->
            matches(
                f.action + " " + f.method + " " + f.fields.joinToString(" ") {
                    it.label + " " + it.name + " " + it.type + " " + it.id
                }
            )
        } ?: emptyList()
        val buttonRows = data?.buttons?.filter { matches(it.text) } ?: emptyList()
        val tableRows = data?.tables?.filter { t ->
            matches(t.headers.joinToString(" ") + " " + t.rows.flatten().joinToString(" "))
        } ?: emptyList()
        val searchCards = data?.let {
            BrowserSearchAnswer.parseSearchResultsJson(it.searchResultsJson)
                .filter { c -> matches(c.title + " " + c.url + " " + c.snippet) }
        } ?: emptyList()
        val textMatches = data?.let { matches(it.text) } ?: false

        @Composable
        fun Section(key: String, label: String, content: @Composable () -> Unit) {
            val isOpen = q.isNotBlank() || key in expanded
            TextButton(
                onClick = {
                    expanded = if (key in expanded) expanded - key else expanded + key
                }
            ) {
                Text(
                    (if (isOpen) "▾ " else "▸ ") + label,
                    fontSize = 12.sp, fontWeight = FontWeight.Bold
                )
            }
            if (isOpen) content()
        }

        AlertDialog(
            onDismissRequest = { showPageInventory = false },
            title = { Text("Page Data — $host") },
            text = {
                Column {
                    OutlinedTextField(
                        value = pageInventoryQuery,
                        onValueChange = { pageInventoryQuery = it },
                        label = { Text("Search — heading, link, text…", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { pageInventoryRaw = false }) {
                            Text(
                                "Tree", fontSize = 12.sp,
                                fontWeight = if (!pageInventoryRaw) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                        TextButton(onClick = { pageInventoryRaw = true }) {
                            Text(
                                "Raw JSON", fontSize = 12.sp,
                                fontWeight = if (pageInventoryRaw) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                    if (pageInventoryLoading) {
                        Text("Page data nikaal raha hoon…", fontSize = 12.sp)
                    } else if (data == null) {
                        Text("Page data nahi mila — Refresh dabao.", fontSize = 12.sp)
                    } else if (pageInventoryRaw) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            Text(data.toJson(pretty = true), fontSize = 11.sp)
                        }
                    } else {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            Section("page", "Page") {
                                Text("URL: ${data.url}", fontSize = 11.sp)
                                if (data.title.isNotBlank()) {
                                    Text("Title: ${data.title}", fontSize = 11.sp)
                                }
                                Text("Collected: $collectedText", fontSize = 11.sp)
                            }
                            if (metaEntries.isNotEmpty()) Section("meta", "Meta (${metaEntries.size})") {
                                for ((k, v) in metaEntries) {
                                    Text("$k: $v", fontSize = 11.sp)
                                }
                            }
                            if (headingRows.isNotEmpty()) Section("headings", "Headings (${headingRows.size})") {
                                for (h in headingRows) {
                                    Text("H${h.level} — ${h.text}", fontSize = 11.sp)
                                }
                            }
                            if (linkRows.isNotEmpty()) Section("links", "Links (${linkRows.size})") {
                                for (l in linkRows) {
                                    Text(
                                        "${l.text.ifBlank { "(no text)" }} → ${l.href.take(100)}",
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            if (imageRows.isNotEmpty()) Section("images", "Images (${imageRows.size})") {
                                for (im in imageRows) {
                                    Text(
                                        "${im.alt.ifBlank { "(no alt)" }} — ${im.src.take(100)}",
                                        fontSize = 11.sp
                                    )
                                }
                            }
                            if (formRows.isNotEmpty()) Section("forms", "Forms (${formRows.size})") {
                                for (f in formRows) {
                                    Text(
                                        "${f.method.uppercase()} ${f.action.take(100)} (${f.fields.size} fields)",
                                        fontSize = 11.sp, fontWeight = FontWeight.Bold
                                    )
                                    for (fd in f.fields) {
                                        val shown = fd.label.ifBlank { fd.name.ifBlank { "(no name)" } }
                                        Text(
                                            "  • $shown " +
                                                "(${fd.type.ifBlank { "text" }}" +
                                                (if (fd.required) ", required" else "") +
                                                (if (fd.hidden) ", hidden" else "") +
                                                (if (fd.placeholder.isNotBlank()) ", \"${fd.placeholder.take(40)}\"" else "") +
                                                ")",
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                            if (buttonRows.isNotEmpty()) Section("buttons", "Buttons (${buttonRows.size})") {
                                for (b in buttonRows) {
                                    Text("[${b.index}] ${b.text}", fontSize = 11.sp)
                                }
                            }
                            if (tableRows.isNotEmpty()) Section("tables", "Tables (${tableRows.size})") {
                                for (t in tableRows) {
                                    if (t.headers.isNotEmpty()) {
                                        Text(
                                            t.headers.joinToString(" | "),
                                            fontSize = 11.sp, fontWeight = FontWeight.Bold
                                        )
                                    }
                                    for (row in t.rows) {
                                        Text(row.joinToString(" | "), fontSize = 11.sp)
                                    }
                                }
                            }
                            if (textMatches && data.text.isNotBlank()) Section("text", "Text (${data.text.length} chars)") {
                                Text(
                                    data.text.take(2000) +
                                        if (data.text.length > 2000) "… (aur ${data.text.length - 2000} chars — Raw JSON me pura hai)" else "",
                                    fontSize = 11.sp
                                )
                            }
                            if (searchCards.isNotEmpty()) Section("search", "Search results (${searchCards.size})") {
                                for (c in searchCards) {
                                    Text("${c.title} — ${c.url.take(80)}", fontSize = 11.sp)
                                }
                            }
                            if (q.isNotBlank() && metaEntries.isEmpty() && headingRows.isEmpty() &&
                                linkRows.isEmpty() && imageRows.isEmpty() && formRows.isEmpty() &&
                                buttonRows.isEmpty() && tableRows.isEmpty() && searchCards.isEmpty() && !textMatches
                            ) {
                                Text("Kuch nahi mila — \"$query\" page data me nahi hai.", fontSize = 12.sp)
                            }
                        }
                    }
                    if (copied) {
                        Text("Copy ho gaya.", fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        val active = JarvisBackgroundBrowser.activeTabDWebView(context)
                        if (active != null) {
                            copied = false
                            pageInventoryLoading = true
                            scope.launch {
                                val liveUrl = JarvisBackgroundBrowser.activeTabUrl() ?: currentUrl
                                pageInventory = JarvisBackgroundBrowser.collectPageInventory(active, liveUrl)
                                    ?: JarvisBackgroundBrowser.latestPageInventory(
                                        JarvisBackgroundBrowser.activeTabId() ?: ""
                                    )
                                pageInventoryLoading = false
                            }
                        }
                    }) {
                        Text("Refresh", fontSize = 12.sp)
                    }
                    TextButton(onClick = {
                        val json = data?.toJson(pretty = true) ?: ""
                        if (json.isNotBlank()) {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("JarvisPageData", json))
                            copied = true
                        }
                    }) {
                        Text("Copy JSON", fontSize = 12.sp)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showPageInventory = false }) {
                    Text("Band karo", fontSize = 12.sp)
                }
            }
        )
    }

    // B-M3: the Browser tab's visibility is host state the engine's
    // background-browse guard reads (W1's part consumes it).
    DisposableEffect(host) {
        host.isBrowserTabVisible = true
        onDispose {
            host.isBrowserTabVisible = false
        }
    }

    // 1.28.4 (G2): the tab WebViews report long-press hits here;
    // cleared on dispose so a dead screen never gets a menu.
    DisposableEffect(Unit) {
        JarvisBackgroundBrowser.onLongPress = { longPressTarget = it }
        onDispose { JarvisBackgroundBrowser.onLongPress = null }
    }

    // 1.28.4 (G4): attach the find listener when the bar opens —
    // match counts arrive here ("3/12", or "0 matches").
    LaunchedEffect(showFindBar) {
        val webView = webViewHolder[0]
        if (showFindBar && webView != null) {
            webView.setFindListener { activeMatchOrdinal, numberOfMatches, isDoneCounting ->
                if (isDoneCounting) {
                    findMatchText = if (numberOfMatches == 0) {
                        "0 matches"
                    } else {
                        "${activeMatchOrdinal + 1}/$numberOfMatches"
                    }
                }
            }
        }
    }

    // 1.28.4 (G4): debounce the query — typing does not re-search
    // per keystroke. A blank query clears the highlights.
    LaunchedEffect(findQuery) {
        if (!showFindBar) return@LaunchedEffect
        delay(300)
        applyFindQuery()
    }

    // 1.28.4 (G4): a tab switch ends the find session — the new
    // tab's WebView has no matches to highlight.
    LaunchedEffect(activeTabId) {
        if (showFindBar) closeFindBar()
    }

    // --- Engine-driven URL changes (foreground mode b).
    LaunchedEffect(hostUrl) {
        if (hostUrl != null && hostUrl != currentUrl) {
            urlInput = hostUrl
            currentUrl = hostUrl
        }
    }

    // 2.3.3 Lane-2: Browser tab khula hai aur user lane chuni
    // hai to jo page yahan khula hai wahi HUD mini-screen par —
    // page badalte hi mini-screen bhi wahi (koi poll nahi,
    // sirf currentUrl badlav par). Jarvis/guest lane chuni ho
    // to mini-screen usi lane ka page dikhata rahe, yahan se
    // overwrite nahi.
    LaunchedEffect(currentUrl, laneState233.selected) {
        if (laneState233.selected == BrowserLane233.Lane.USER) {
            JarvisStateRepository.setMiniScreenUrl(
                BrowserLane233.miniScreenUrl(currentUrl))
        }
    }

    // 1.28.0 (step 6): first-composition marker — "Column never
    // composed" vs "WebView never attached" vs "page never loaded"
    // are distinguishable from diagnostics.jsonl alone.
    // 1.28.1 (F3/G4): the watchdog clock starts HERE (first
    // composition), not at app start — the old clock was born with
    // BrowserHostState, so a tab composed minutes after launch
    // could have its 5 s fresh-tab window already spent.
    LaunchedEffect(Unit) {
        host.resetWatchdogClock(false)
        JarvisStateRepository.addDiagnostic(
            "browser", "BROWSER_TAB_COMPOSED",
            "Browser tab composed (fullscreen=$isFullscreen)"
        )
    }

    // 1.28.0 (step 1): first-tab creation, OFF the composition
    // path. Runs after the first composition commits, so the
    // chrome (heading, tab strip, URL bar, buttons, hint, error)
    // is already on screen before any WebView constructor runs.
    // NEVER construct a WebView/DWebView inside remember or
    // composition again: the provider load can stall the main
    // thread and the first composition never completes (the
    // 1.27.0 fully-blank tab — diagnosis M1). A tab may already
    // exist (return visit, or the AndroidView factory's own
    // runCatching path created one) — then there is nothing to
    // do. A failure is surfaced in the chrome (step 2), never a
    // white area with no message.
    LaunchedEffect(createAttempt) {
        if (JarvisBackgroundBrowser.listTabs().isNotEmpty()) {
            browserPreparing = false
            browserCreateFailed = false
            // 1.28.1 (F6): tabs already exist (return visit) but the
            // active tab never loaded anything — load Google now.
            maybeLoadGoogleHome()
            return@LaunchedEffect
        }
        val startMs = System.currentTimeMillis()
        JarvisStateRepository.addDiagnostic(
            "browser", "WEBVIEW_CREATE_START",
            "First tab creation started"
        )
        // 1.28.1 (F2): creation runs OFF the main thread with a
        // 15 s timeout (createTabOffMainThread) — a provider stall
        // degrades to the chrome error + Retry instead of freezing
        // the app on "Browser taiyaar ho raha hai…". A fast failure
        // falls back to the old main-thread call once; a timeout
        // never does.
        val result = createTabOffMainThread {
            JarvisBackgroundBrowser.ensureFirstTab(context)
        }
        val created = result.tab
        val tookMs = System.currentTimeMillis() - startMs
        JarvisStateRepository.addDiagnostic(
            "browser", "WEBVIEW_CREATE_END",
            "First tab creation finished in ${tookMs}ms"
        )
        if (result.timedOut) {
            JarvisStateRepository.addDiagnostic(
                "browser", "WEBVIEW_CREATE_TIMEOUT",
                "First tab creation timed out after ${WEBVIEW_CREATE_TIMEOUT_MS}ms (provider stall) — showing Retry, not freezing"
            )
        } else if (created == null) {
            JarvisStateRepository.addDiagnostic(
                "browser", "WEBVIEW_FACTORY_FAILED",
                "First tab creation failed: ${result.error?.message ?: result.error?.javaClass?.simpleName ?: "unknown"}"
            )
        }
        if (created == null) {
            browserCreateFailed = true
            browserPreparing = false
            // 2.4.3 L2: timeout/profile/generic asal wajah.
            errorMessage = com.jarvis.autonomous.agent
                .BrowserError243.browserErrorLine(
                    result.timedOut,
                    JarvisBackgroundBrowser.profileSach237,
                    result.error)
        } else {
            browserCreateFailed = false
            // 1.28.1 (F3): the watchdog clock restarts when the tab
            // actually exists — the 5 s fresh-tab window must not
            // start before there is a tab to load.
            host.resetWatchdogClock(false)
            // 1.28.1 (F6): unconditional Google load at the end of
            // setup — before the WebView is composed, so the
            // factory finds the URL already set.
            maybeLoadGoogleHome()
            browserPreparing = false
        }
    }

    // 1.27.0 (B1/B3): stall watchdog — polls once a second.
    // A fresh tab with no load after ~5 s, or a mid-load
    // (progress 1..99) with no activity for ~15 s, reloads
    // ONCE (Google for a fresh tab, the current URL
    // otherwise). A stall that survives the one auto-retry
    // shows a Hinglish error — the Retry button (and the Reload
    // button) loads the target again by hand. An error already
    // on screen (e.g. a failed load's specific message) is never
    // overwritten by the generic stall text.
    // 1.28.0 (finding 19): the error also fires when the reload
    // itself never starts — progress stays 0 with the one retry
    // already spent and no activity for 15 s. The clock lives in
    // BrowserHostState, so this survives the tab being composed
    // away and back.
    // 2.3.3 idle fetch 0: page pura load / stall error dikh
    // chuka = tick band, loop chalega hi nahi. Naya load
    // progress/loadStarted badlega, effect khud chalega.
    LaunchedEffect(progress, host.watchdogLoadStarted,
        host.watchdogReloaded, host.watchdogStalled) {
        while (com.jarvis.autonomous.agent.IdleFetch233
                .browserWatchdogTickMs(progress,
                    host.watchdogLoadStarted,
                    host.watchdogReloaded,
                    host.watchdogStalled) > 0L) {
            delay(1000)
            val nowMs = System.currentTimeMillis()
            if (BrowserWatchdog.shouldReload(
                    progress = progress,
                    nowMs = nowMs,
                    lastActivityMs = host.watchdogLastActivityMs,
                    loadStarted = host.watchdogLoadStarted,
                    alreadyReloaded = host.watchdogReloaded
                )
            ) {
                val target = if (currentUrl.isBlank()) GOOGLE_HOME_URL else currentUrl
                // 1.28.1 (F3/G4): the one auto-retry is spent ONLY
                // when a load was actually attempted. The old code
                // marked it reloaded even when webViewHolder[0] was
                // null (no WebView yet) — a phantom retry, consumed
                // with no load issued, leaving a real stall with
                // error-only and no auto-reload. With no holder the
                // clock keeps running and the reload fires as soon
                // as the tab exists.
                val holderView = webViewHolder[0]
                if (holderView != null) {
                    holderView.loadUrl(target)
                    host.markWatchdogReloaded()
                    // 1.28.1 (F7): the reload is a diagnostic event.
                    JarvisStateRepository.addDiagnostic(
                        "browser", "WATCHDOG_RELOAD",
                        "Watchdog auto-reload: $target (progress=$progress)"
                    )
                }
            }
            if (BrowserWatchdog.shouldShowStallError(
                    progress = progress,
                    nowMs = nowMs,
                    lastActivityMs = host.watchdogLastActivityMs,
                    alreadyReloaded = host.watchdogReloaded
                ) && !host.watchdogStalled && errorMessage.isBlank()
            ) {
                host.markWatchdogStalled()
                errorMessage = "Load atak gaya — Reload dabao."
                // 1.28.1 (F7): the stall error is a diagnostic event.
                JarvisStateRepository.addDiagnostic(
                    "browser", "WATCHDOG_STALL_ERROR",
                    "Stall error shown (progress=$progress, reloaded=${host.watchdogReloaded})"
                )
            }
            // 1.28.1 (F7): a navigation whose load never starts is
            // distinguishable from a phantom retry: 15 s after
            // navigateTo with progress still 0, log it once. The
            // watchdog reload (5 s) and the stall error (after the
            // reload + 15 s silence) are separate markers, so
            // diagnostics.jsonl alone tells G3 from G4.
            if (lastNavigateMs != 0L && !navigateNoProgressLogged &&
                progress == 0 && nowMs - lastNavigateMs >= BrowserWatchdog.STALL_TIMEOUT_MS
            ) {
                navigateNoProgressLogged = true
                JarvisStateRepository.addDiagnostic(
                    "browser", "NAVIGATE_NO_PROGRESS",
                    "Progress still 0, 15 s after navigateTo ($currentUrl)"
                )
            }
        }
    }

    // 1.28.2 (Chrome-like layout, user order 2026-12-04): ONE layout
    // for both modes — a slim top bar in NORMAL FLOW at the top, and
    // the WebView filling ALL remaining space edge-to-edge below it.
    // The old fullscreen floating bar drew ON TOP of the page (it
    // covered the page's top rows), and the old chrome mode had 12 dp
    // padding + a tall header (title + hint + tab strip + URL bar +
    // 6-button row), so the page never reached the screen edges.
    // The bar is identical in both modes except the toggle button
    // (Exit in fullscreen, Fullscreen in chrome mode). 1.39.0: the
    // bottom tab bar is gone (hamburger drawer now) and in fullscreen
    // the activity TopAppBar hides too, so the page fills the whole
    // app window. The button row is horizontally scrollable (7 buttons
    // with the Desktop toggle added).
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(JarvisTheme.Cream)
    ) {
        // Slim top bar — in flow, never an overlay over the page.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(JarvisTheme.Cream)
                .padding(8.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Search ya URL", fontSize = 11.sp) },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { navigateTo(urlInput) })
                )
                Button(onClick = { navigateTo(urlInput) }) {
                    Text("Go")
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                OutlinedButton(
                    enabled = borrowedLaneWv?.canGoBack()
                        ?: canGoBack,
                    onClick = {
                        if (control237("back")) {
                            val webView = shownWv237()
                            if (webView != null &&
                                webView.canGoBack()) {
                                webView.goBack()
                            }
                        }
                    }
                ) { Text("Back", fontSize = 12.sp) }
                OutlinedButton(
                    enabled = borrowedLaneWv?.canGoForward()
                        ?: canGoForward,
                    onClick = {
                        if (control237("forward")) {
                            val webView = shownWv237()
                            if (webView != null &&
                                webView.canGoForward()) {
                                webView.goForward()
                            }
                        }
                    }
                ) { Text("Forward", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = {
                        if (control237("reload")) {
                            shownWv237()?.reload()
                        }
                    }
                ) { Text("Reload", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { showTabStripOverlay = !showTabStripOverlay }
                ) { Text("Tabs", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = {
                        // M3: khula find bar band karna hamesha;
                        // kholna control faisle se hi (lane par
                        // find bypass band).
                        if (showFindBar) {
                            closeFindBar()
                        } else if (control237("find")) {
                            showFindBar = true
                        }
                    }
                ) { Text("Find", fontSize = 12.sp) }
                // 1.39.0: Desktop/Mobile toggle — the label shows the
                // CURRENT mode; tap switches it (persisted, reloads
                // the page). Desktop is the default (1.15.0).
                OutlinedButton(
                    onClick = { toggleDesktopMode() }
                ) { Text(BrowserModePolicy.toggleLabel(desktopMode), fontSize = 12.sp) }
                if (isFullscreen) {
                    OutlinedButton(
                        onClick = {
                            showTabStripOverlay = false
                            isFullscreen = false
                        }
                    ) { Text("Exit", fontSize = 12.sp) }
                } else {
                    OutlinedButton(
                        // 1.28.0: back to the default fullscreen layout.
                        onClick = { isFullscreen = true }
                    ) { Text("Fullscreen", fontSize = 12.sp) }
                }
            }
            // 2.3.3 Lane-2 + 2.3.4: lane switcher — Tumhara /
            // Jarvis lane / Flow / ChatGPT / Guest alag chip,
            // ek hi jagah, session sach label ke saath.
            // Chuni lane Button (bhara), baaki Outlined.
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                BrowserLane233.Lane.values().forEach { lane ->
                    if (lane == laneState233.selected) {
                        Button(onClick = { switchLane233(lane) }) {
                            Text(BrowserLane233.chipLabel(lane),
                                fontSize = 12.sp)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { switchLane233(lane) }) {
                            Text(BrowserLane233.chipLabel(lane),
                                fontSize = 12.sp)
                        }
                    }
                }
            }
            Text(
                laneSach233.ifBlank {
                    BrowserLane233.sachLabel(
                        laneState233.selected, prefs.brainLoggedIn,
                        // 2.3.4: har chip (Flow/ChatGPT samet)
                        // ki laneOpen haalat usi provider/mode
                        // se — login jhooth kabhi nahi.
                        laneOpen = run {
                            val pr = BrowserLane233.providerFor(
                                laneState233.selected)
                            val md = BrowserLane233.modeFor(
                                laneState233.selected)
                            if (pr == null || md == null) true
                            else OwnBrainPolicy.laneKey(pr, md) in
                                OwnLaneEngine.laneKeys()
                        },
                        currentUrl = BrowserLane233.urlFor(
                            laneState233, laneState233.selected)
                            .ifBlank { currentUrl })
                },
                fontSize = 11.sp
            )
            // 2.3.7 L3 hook7: profile sach — fail line pehle,
            // warna cookie jar sach. Jhootha "ek jagah" nahi.
            val profileSach237 = listOf(
                JarvisBackgroundBrowser.profileSach237,
                OwnLaneEngine.lastLaneSach237,
            ).firstOrNull { it.isNotBlank() }
                ?: JarvisCookieLogin.sachLine()
            Text(profileSach237, fontSize = 11.sp)
            if (showTabStripOverlay) {
                TabStripRow()
                // 1.34.0 (multitask §2.3): History dialog.
                if (showHistory) {
                    HistoryDialog()
                }
                // 1.36.2 (F5e): Cookies dialog.
                if (showCookies) {
                    CookiesDialog()
                }
                // 1.36.5 (Page Data): JSON inspector dialog.
                if (showPageInventory) {
                    PageInventoryDialog()
                }
                // 1.28.2: Share + "Bahari browser" moved here — they
                // lived in the tall chrome-mode button row. Still
                // reachable (one tap behind Tabs), so the top bar
                // stays slim and Chrome-like. No feature removed.
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = {
                            val target = normalizeBrowserUrl(currentUrl)
                            if (target.isEmpty()) {
                                statusMessage = "Share karne ke liye pehle koi page kholo."
                            } else {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, target)
                                }
                                runCatching {
                                    context.startActivity(
                                        Intent.createChooser(send, "Page share karo")
                                    )
                                }.onFailure {
                                    statusMessage = "Share nahi khul paya."
                                }
                            }
                        }
                    ) { Text("Share", fontSize = 12.sp) }
                    OutlinedButton(
                        // OFF by default: this is the ONLY path out of the app,
                        // and it fires only on this explicit tap.
                        onClick = {
                            val target = normalizeBrowserUrl(currentUrl)
                            if (target.isEmpty()) {
                                statusMessage = "Bahari browser me kholne ke liye pehle koi page kholo."
                            } else {
                                val view = Intent(Intent.ACTION_VIEW, Uri.parse(target)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { context.startActivity(view) }
                                    .onFailure {
                                        statusMessage = "Bahari browser nahi khul paya."
                                    }
                            }
                        }
                    ) { Text("Bahari browser", fontSize = 12.sp) }
                }
            }
            // 1.51.0 (P1-1/P1-2): vault + save-offer dialogs. They
            // render OUTSIDE the Tabs overlay on purpose — the
            // offer must appear the moment a login lands, and the
            // vault must stay open even if the overlay closes.
            // Neither dialog ever displays a credential value.
            if (showVault) {
                CredentialVaultDialog(
                    onSave = saveLogin,
                    onClose = { showVault = false }
                )
            }
            pendingOfferHost?.let { offerHost ->
                SaveLoginOfferDialog(
                    host = offerHost,
                    onSave = saveLogin,
                    onDismiss = { BrowserLoginCapture.dismissOffer() }
                )
            }
            // 1.28.4 (G4): find-in-page bar — in flow, below the
            // buttons, never an overlay over the page. ↑ = previous
            // match, ↓ = next match, ✕ closes and clears highlights.
            if (showFindBar) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = findQuery,
                        onValueChange = { findQuery = it },
                        label = { Text("Page me dhoondho", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { applyFindQuery() })
                    )
                    if (findMatchText.isNotBlank()) {
                        Text(
                            findMatchText,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(top = 14.dp)
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            if (control237("find")) {
                                shownWv237()?.findNext(false)
                            }
                        }
                    ) { Text("↑", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = {
                            if (control237("find")) {
                                shownWv237()?.findNext(true)
                            }
                        }
                    ) { Text("↓", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = { closeFindBar() }
                    ) { Text("✕", fontSize = 12.sp) }
                }
            }
            if (progress < 100 && currentUrl.isNotBlank()) {
                LinearProgressIndicator(
                    progress = progress / 100f,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            // Non-HTTPS warning banner (item 11): shown for real http://
            // loads only — B-L3 exempts the loopback preview explicitly.
            // 1.28.2: now in both modes (the old fullscreen layout
            // never showed it).
            if (shouldWarnNonHttps(currentUrl)) {
                Text(
                    text = "⚠️ Ye page secure nahi hai (http, https nahi) — is par password, OTP ya payment mat daalo.",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Primary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(JarvisTheme.AmberTint)
                        .padding(8.dp)
                )
            }
            // The creation-failure body below already shows this
            // message with its own Retry — don't show it twice.
            if (errorMessage.isNotBlank() && !browserCreateFailed) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        errorMessage, fontSize = 13.sp, color = JarvisTheme.Error,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(onClick = { retryBrowser() }) {
                        Text("Retry", fontSize = 12.sp)
                    }
                }
            }
            // 1.28.1 (F5): console errors are their own channel —
            // shown here as a secondary line, never in the load
            // error text above, so they can never suppress the
            // watchdog stall error.
            if (consoleErrorMessage.isNotBlank()) {
                Text(
                    consoleErrorMessage, fontSize = 12.sp, color = JarvisTheme.Primary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            // 1.36.18 (bug catcher): the browser flow trace card —
            // shows when the current navigation FAILED: the exact
            // reason + the FULL WORKFLOW (every step, numbered) +
            // COPY (the whole trace, version + time + URL + UA) +
            // DISMISS + RETRY. The user copies it and sends it to
            // the parent for debugging — phone-first diagnostics,
            // no log pull needed.
            val flowSession by BrowserFlowTracer.currentSession.collectAsState()
            val flowSessionNow = flowSession
            val flowReason = flowSessionNow?.let { BrowserFlowTrace.failureReason(it) }
            if (flowSessionNow != null && flowReason != null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(JarvisTheme.ErrorTint)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "Browser flow — yahin fail hua",
                        fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        color = JarvisTheme.Error
                    )
                    Text(
                        flowReason, fontSize = 13.sp, color = JarvisTheme.Error,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        flowSessionNow.steps.forEachIndexed { i, step ->
                            val mark = when (step.status) {
                                FlowStepStatus.OK -> "✓"
                                FlowStepStatus.FAIL -> "✗"
                                FlowStepStatus.INFO -> "ℹ"
                            }
                            Text(
                                "${i + 1}. $mark ${step.name} — ${step.detail}",
                                fontSize = 12.sp,
                                color = if (step.status == FlowStepStatus.FAIL) JarvisTheme.Error else JarvisTheme.Ink,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(onClick = {
                            val timeText = SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.ENGLISH).apply {
                                timeZone = TimeZone.getDefault()
                            }.format(Date(flowSessionNow.startedAtMs))
                            val copyText = BrowserFlowTrace.toCopyText(flowSessionNow, timeText)
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Jarvis browser flow", copyText))
                            statusMessage = "Flow copy ho gaya — paste karke bhej sakte ho."
                        }) {
                            Text("Copy", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { BrowserFlowTracer.clear() }) {
                            Text("Dismiss", fontSize = 12.sp)
                        }
                        OutlinedButton(onClick = { retryBrowser() }) {
                            Text("Retry", fontSize = 12.sp)
                        }
                    }
                }
            }
            if (statusMessage.isNotBlank()) {
                Text(
                    statusMessage,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = JarvisTheme.Success
                )
            }
        }
        // Page body — ALL remaining space, edge-to-edge, no padding.
        // Definite height in both modes: weight(1f), never zero.
        if (browserCreateFailed) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    // 2.4.3 L2: body errorMessage se hi ek
                    // shabd (alag hardcoded generic band).
                    text = errorMessage.ifBlank {
                        com.jarvis.autonomous.agent
                            .BrowserError243.browserErrorLine(
                                timedOut = false,
                                profileSach =
                                    JarvisBackgroundBrowser
                                        .profileSach237,
                                error = null)
                    },
                    fontSize = 13.sp,
                    color = JarvisTheme.Error
                )
                OutlinedButton(onClick = { retryBrowser() }) {
                    Text("Retry", fontSize = 12.sp)
                }
            }
        } else if (browserPreparing) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Browser taiyaar ho raha hai…",
                    fontSize = 13.sp,
                    color = JarvisTheme.Ink
                )
            }
        } else {
            // Shared rendering engine — the same JarvisWebView the
            // Projects preview uses. Its update loads ONLY when the
            // target differs from webView.url — that equality check
            // is the no-reload mechanism for mode (b), for "Open in
            // Browser", and for tab returns.
            val laneWv = borrowedLaneWv
            if (laneWv != null) {
                key("lane-" + System.identityHashCode(laneWv)) {
                    AndroidView(
                        factory = { laneWv },
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                    )
                }
            } else JarvisWebView(
                targetUrl = currentUrl,
                tabKey = (activeTabId ?: "") + "#" + JarvisBackgroundBrowser.recoveryGeneration,
                onTitle = { pageTitle = it },
                onProgress = onWebProgress,
                onUrlChanged = onWebUrlChanged,
                onError = { errorMessage = it },
                onConsoleError = { consoleErrorMessage = it },
                onWebViewReady = { webViewHolder[0] = it },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        }
    }

    // 1.28.4 (G2): long-press menu for links / images. An image
    // link carries the IMAGE url only (HitTestResult does not
    // expose the anchor href), so it offers the image actions —
    // "open image link in new tab" is honestly unavailable.
    // "Open in new tab" uses the normal tab mechanism: the new tab
    // becomes active and the AndroidView update loads the URL (no
    // direct loadUrl call, so no double load). Downloads reuse
    // JarvisBrowserFileHost.download (DownloadManager →
    // Downloads/Jarvis/).
    val lpTarget = longPressTarget
    if (lpTarget != null) {
        val lpLink = lpTarget.linkUrl ?: ""
        val lpImage = lpTarget.imageUrl ?: ""
        AlertDialog(
            onDismissRequest = { longPressTarget = null },
            title = {
                Text(
                    if (lpTarget.isImage) "Image" else "Link",
                    fontSize = 14.sp
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        (if (lpTarget.isImage) lpImage else lpLink).take(120),
                        fontSize = 12.sp
                    )
                    if (lpTarget.isLink) {
                        TextButton(onClick = { copyTextToClipboard(lpLink, "Link") }) {
                            Text("Copy link", fontSize = 13.sp)
                        }
                        TextButton(onClick = {
                            longPressTarget = null
                            scope.launch {
                                val result = createTabOffMainThread {
                                    JarvisBackgroundBrowser.newTab(context)
                                }
                                if (result.tab == null) {
                                    statusMessage = "Naya tab nahi khul paya — 5 live tabs hain, baaki saved hain."
                                } else {
                                    currentUrl = lpLink
                                    urlInput = lpLink
                                    userNavigated = true
                                    resetWatchdog(false)
                                }
                            }
                        }) {
                            Text("Open in new tab", fontSize = 13.sp)
                        }
                        TextButton(onClick = {
                            longPressTarget = null
                            JarvisBrowserFileHost.download(context, lpLink, "", "", "", -1L)
                        }) {
                            Text("Download link", fontSize = 13.sp)
                        }
                    }
                    if (lpTarget.isImage) {
                        TextButton(onClick = {
                            longPressTarget = null
                            JarvisBrowserFileHost.download(context, lpImage, "", "", "", -1L)
                        }) {
                            Text("Save image", fontSize = 13.sp)
                        }
                        TextButton(onClick = {
                            longPressTarget = null
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, lpImage)
                            }
                            runCatching {
                                context.startActivity(
                                    Intent.createChooser(send, "Image share karo")
                                )
                            }.onFailure {
                                statusMessage = "Share nahi khul paya."
                            }
                        }) {
                            Text("Share image", fontSize = 13.sp)
                        }
                        TextButton(onClick = { copyTextToClipboard(lpImage, "Image URL") }) {
                            Text("Copy image URL", fontSize = 13.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { longPressTarget = null }) {
                    Text("Band karo", fontSize = 12.sp)
                }
            }
        )
    }
}
