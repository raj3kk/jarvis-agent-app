package com.jarvis.autonomous.ui.overlay

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.jarvis.autonomous.R
import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.HudPermissionAnswer
import com.jarvis.autonomous.data.HudPermissionRequest
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Floating Jarvis overlay — 1.38.0 redesign: circle / square + HUD
 * controls.
 *
 * SHAPE (user spec 2026-12-09): the HUD is a CIRCLE by default (a small
 * icon showing the state emoji); TAP it -> it becomes a SQUARE
 * (expanded: status header + panel); any tap inside the square
 * (re)starts a 10-second countdown -> it shrinks back to a small circle
 * icon. While a permission request is pending (unanswered), the
 * auto-collapse timer is SUSPENDED. The collapse button shrinks it
 * immediately.
 *
 * BEHAVIOUR CHANGE (1.38.0): the circle tap no longer toggles the mic
 * (that was the 1.4.8 behaviour) — a tap cannot both expand the square
 * and toggle the mic. The mic ON/OFF toggle STAYS in the HUD, in the
 * square panel's mic row, arranged with the other controls.
 *
 * The square panel holds, in order: mic state + toggle, the permission
 * card (Allow / Allow all time / Deny — shown only while a request is
 * pending), the detail-fill section (the parked question + an input),
 * the command text input (send / speak), add document / photo / link
 * (Trained Jarvis ingestion — the pickers run in MainActivity, the
 * overlay only opens the app to the Trained tab), the mini-screen
 * (a WebView showing a page Jarvis loaded), the stored-text card
 * ("Memory me save ho gaya" — what Jarvis just remembered), the
 * transparency SeekBar, a plain-words status line, and collapse + hide.
 * The panel is a launcher into the app's flows — it never ingests or
 * executes anything itself.
 *
 * Window flags: circle = FLAG_NOT_FOCUSABLE (the circle never steals
 * touch/keyboard from the app under it). Square = the flag is REMOVED
 * so the EditTexts take focus + keyboard, and restored on collapse
 * (keyboard hidden, focus cleared).
 */
class FloatingJarvisOverlay(
    private val context: Context,
    private val onMicTap: () -> Unit,
    private val onStopTap: () -> Unit,
    private val onTextSend: (String) -> Unit = {},
    private val onSpeakText: (String) -> Unit = {},
    private val onAddDoc: () -> Unit = {},
    private val onAddImage: () -> Unit = {},
    private val onAddLink: () -> Unit = {},
    // 1.38.0: permission answer (request + one of the three options),
    // hide (user hides the HUD — the service persists it off), view
    // stored doc (open the Trained tab), alpha change (persist the
    // transparency), and the persisted starting alpha.
    private val onPermissionAnswer: (HudPermissionRequest, HudPermissionAnswer) -> Unit = { _, _ -> },
    private val onHide: () -> Unit = {},
    private val onViewStoredDoc: () -> Unit = {},
    private val onAlphaChanged: (Float) -> Unit = {},
    private val initialAlpha: Float = HudShapePolicy.DEFAULT_ALPHA
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var rootView: LinearLayout? = null
    private var circleView: TextView? = null
    private var circleContainer: FrameLayout? = null
    private var circleImageView: ImageView? = null
    // 1.68.0 (HUD 3D frames): the frame cycler state. The ImageView
    // shows the pre-rendered 3D frames; the emoji TextView stays as
    // the fallback (frames missing / load failure → emoji, never a
    // blank circle). The cycler runs in overlayScope, so hide()
    // cancels it with the scope.
    private var hudFrameJob: Job? = null
    private var hudFramesOn: Boolean = false
    private var hudBaseFrames: List<Int> = emptyList()
    private var hudBaseIndex: Int = 0
    private var hudOneShot: List<Int>? = null
    private var hudOneShotIndex: Int = 0
    private var hudNextBlinkMs: Long = 0L
    private var hudLastState: AgentRunState? = null
    private var hudWaved: Boolean = false
    private var squareContainer: LinearLayout? = null
    private var pillRow: LinearLayout? = null
    private var panelInput: EditText? = null
    private var panelStatusTextView: TextView? = null
    private var panelMicTextView: TextView? = null
    private var panelMicToggleView: TextView? = null
    private var statusTextView: TextView? = null
    private var stopButton: TextView? = null
    // 2.1.3 G3: circle haalat me bhi hamesha dikhta STOP.
    private var circleStopButton: TextView? = null
    private var overlayScope: CoroutineScope? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var currentShape = HudShapePolicy.Shape.CIRCLE
    private var timerJob: Job? = null

    // 1.38.0 sections.
    private var pendingPermission: HudPermissionRequest? = null
    private var permissionCard: LinearLayout? = null
    private var permissionTitleView: TextView? = null
    private var permissionDetailView: TextView? = null
    private var detailQuestionView: TextView? = null
    private var detailInput: EditText? = null
    private var miniScreenContainer: LinearLayout? = null
    private var miniScreenToggleView: TextView? = null
    private var miniScreenErrorView: TextView? = null
    private var miniScreenWebView: WebView? = null
    private var miniScreenUrlValue: String? = null
    private var miniScreenHiddenUrl: String? = null
    private var storedDocCard: LinearLayout? = null
    private var storedDocLineView: TextView? = null
    private var storedDocSnippetView: TextView? = null

    // 1.65.0 (Phone Control): a hidden-display run shows its
    // progress line here + the STOP button in the pill row (the
    // stop tap already reaches the engine's cancelActiveTask via
    // onStopTap — the engine posts the stop summary). The
    // 1-fps still preview of the hidden display rides in the
    // mini-screen WebView as a data URL (never a live stream —
    // one JPEG per second, latest frame only).
    private var hiddenRunLineView: TextView? = null
    // 2.0.4 HUD live status bar (HUD ke niche): current step +
    // subagent kaun kya kar raha; khali = GONE.
    private var liveBarView: TextView? = null
    private var hiddenRunLine: String? = null
    private var hiddenRunFrameBase64: String? = null

    @SuppressLint("ClickableViewAccessibility")
    fun show(expanded: Boolean = false) {
        if (rootView != null) {
            // Already shown — an expanded show is an expand request.
            if (expanded) expandToSquare()
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
            // B-L13: a denied overlay used to fail silently — the user
            // just saw no pill and no reason. Surface it on both
            // channels the app already has: the state log (visible in
            // Memory & Logs) and a notification.
            reportShowFailure("Overlay permission nahi mili.")
            return
        }

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 180
        }
        layoutParams = params

        // Root: vertical — the circle on top, the square below it.
        // Only one is visible at a time.
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            alpha = HudShapePolicy.clampAlpha(initialAlpha)
        }

        // The circle: a small icon showing the state emoji — 1.68.0:
        // the emoji TextView now shares a FrameLayout with an
        // ImageView that plays the pre-rendered 3D frames (same
        // oval, same size). Frames on → ImageView visible, emoji
        // hidden; frames off/failed → emoji, never a blank circle.
        val circle = TextView(context).apply {
            text = "🎙️"
            textSize = 22f
            gravity = Gravity.CENTER
            setPadding(24, 24, 24, 24)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                // 1.4.8: slightly transparent (was 0xE6 = 90%
                // opaque, now 0xB3 = 70%) — the HUD sits lighter
                // on screen, but the icon stays near-opaque so it
                // remains readable and the circle stays tappable
                // (never faded to invisible). The transparency
                // SeekBar multiplies the whole root on top of this.
                setColor(Color.parseColor("#B3000000"))
                setStroke(3, Color.parseColor("#ECD3B5"))
            }
        }
        val circleImage = ImageView(context).apply {
            visibility = View.GONE
            scaleType = ImageView.ScaleType.CENTER_CROP
            // Same oval + size as the emoji circle (72 dp — the
            // emoji circle is ~22sp text + 48 padding). The frame
            // JPEGs are square head-and-shoulders crops, so
            // CENTER_CROP fills the oval without distortion.
            val sizePx = (72 * context.resources.displayMetrics.density).toInt()
            layoutParams = FrameLayout.LayoutParams(sizePx, sizePx)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#B3000000"))
                setStroke(3, Color.parseColor("#ECD3B5"))
            }
        }
        val circleWrap = FrameLayout(context).apply {
            addView(circle)
            addView(circleImage)
        }

        // The square: the status header (pill row) + the panel.
        val square = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val pill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(20, 14, 24, 14)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 64f
                setColor(Color.parseColor("#B3000000"))
                setStroke(3, Color.parseColor("#ECD3B5"))
            }
        }

        val statusLabel = TextView(context).apply {
            text = "JARVIS Ready"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 12f
            maxWidth = 440
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(8, 0, 12, 0)
        }

        val collapseBtn = TextView(context).apply {
            text = "－"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 16f
            setPadding(12, 4, 8, 4)
            setOnClickListener { collapseToCircle() }
        }

        val stopBtn = TextView(context).apply {
            text = "⏹"
            setTextColor(Color.parseColor("#FF5252"))
            textSize = 16f
            setPadding(12, 4, 8, 4)
            visibility = View.GONE
            setOnClickListener {
                resetAutoCollapseTimer()
                onStopTap()
            }
        }

        pill.addView(statusLabel)
        pill.addView(collapseBtn)
        pill.addView(stopBtn)

        val panel = buildPanel()
        panel.visibility = View.VISIBLE

        square.addView(pill)
        // 2.3.2 A P1-5: panel scroll ho — chhoti screen/
        // landscape/keyboard par neeche ke control (transparency,
        // collapse, hide) pahunche hi nahi, ye band. Scroll
        // host screen ke 70% se bada nahi.
        val panelScroll = android.widget.ScrollView(context).apply {
            val maxH = (context.resources.displayMetrics
                .heightPixels * 0.7).toInt()
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, maxH)
            addView(panel)
        }
        square.addView(panelScroll)

        // 2.1.3 G3: circle ke neeche STOP pill — kaam chale to
        // hamesha dikhe, square khole bina ek tap me roke.
        val circleStop = TextView(context).apply {
            text = "⏹ STOP"
            setTextColor(Color.parseColor("#FF5252"))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(24, 10, 24, 10)
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 40f
                setColor(Color.parseColor("#E6000000"))
                setStroke(2, Color.parseColor("#FF5252"))
            }
            setOnClickListener { onStopTap() }
        }
        circleStopButton = circleStop
        root.addView(circleWrap)
        root.addView(circleStop)
        root.addView(square)
        // 2.0.4: live status bar HUD ke niche — circle ho ya
        // square, kaam chale to dikhe, khali ho to chhupa rahe.
        val liveBar = TextView(context).apply {
            text = ""
            textSize = 11f
            maxWidth = 560
            setTextColor(Color.parseColor("#ECD3B5"))
            setPadding(20, 12, 20, 12)
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 28f
                setColor(Color.parseColor("#CC000000"))
                setStroke(2, Color.parseColor("#ECD3B5"))
            }
        }
        liveBarView = liveBar
        root.addView(liveBar)

        runCatching {
            windowManager.addView(root, params)
            rootView = root
            circleView = circle
            circleContainer = circleWrap
            circleImageView = circleImage
            squareContainer = square
            pillRow = pill
            statusTextView = statusLabel
            stopButton = stopBtn
        }.onFailure {
            // B-L13: a failed addView must not leave a live status
            // scope collecting into a null view forever, and must not
            // fail silently either. Report, then return before the
            // scope below is launched.
            reportShowFailure("Overlay window add nahi ho paya: ${it.message ?: "unknown error"}")
            return
        }

        // Dragging: the circle AND the square's header (pill row)
        // drag; the panel's own taps must never drag it. A tap
        // (small movement) on the circle EXPANDS to the square; a
        // tap on the header just resets the auto-collapse timer.
        // (Attached after addView — attachDrag needs rootView set.)
        attachDrag(circleWrap) { expandToSquare() }
        attachDrag(pill) { resetAutoCollapseTimer() }

        overlayScope = CoroutineScope(SupervisorJob() + Dispatchers.Main).apply {
            // 2.0.4: HUD live bar turant update (kaam/subagent badle to).
            launch {
                JarvisStateRepository.hudLiveLines.collect { lines ->
                    val bar = liveBarView ?: return@collect
                    if (lines.isEmpty()) {
                        bar.visibility = View.GONE
                        bar.text = ""
                    } else {
                        bar.text = lines.joinToString("\n")
                        bar.visibility = View.VISIBLE
                    }
                }
            }
            launch {
                // 1.4.8: the HUD now also follows the LIVE mic
                // loop state (toggle + status need it) — agent
                // state alone cannot tell "mic OFF" from "idle".
                // WAVE-2 (§D-8) FIX for the 6-flow combine:
                // combine(agentState, …, playbackState) with six
                // typed flows does NOT resolve on this toolchain
                // (CI compileDebugKotlin: the call collapsed to
                // the vararg Array overload and inference failed
                // for every lambda parameter). So the five
                // original flows combine as before, and the
                // playback flow joins via the 2-flow
                // Flow.combine extension, which resolves
                // cleanly. Same collected values, same HUD call.
                combine(
                    JarvisStateRepository.agentState,
                    JarvisStateRepository.currentStepInfo,
                    JarvisStateRepository.micLoopEnabled,
                    JarvisStateRepository.micListening,
                    JarvisStateRepository.micReconnecting
                ) { state, step, loopOn, listening, reconnecting ->
                    Quint(state, step, loopOn, listening, reconnecting)
                }.combine(JarvisStateRepository.playbackState) { quint, playback ->
                    quint.copy(playback = playback)
                }.collect { (state, step, loopOn, listening, reconnecting, playback) ->
                    updateHudAppearance(state, step, loopOn, listening, reconnecting, playback)
                }
            }
        }

        // 1.68.0: HUD 3D frame cycler — started once, only when the
        // bundled frames exist. It reads hudBaseFrames/hudOneShot
        // (set by updateHudAppearance on every state change) and
        // advances ~12 fps. hide() cancels the scope, which cancels
        // this job too. A missing frame set is not an error — the
        // emoji circle stays (spec §1.5 fallback).
        if (Hud3dFrames.available(context)) {
            hudFramesOn = true
            hudBaseFrames = Hud3dFrames.IDLE
            hudNextBlinkMs = System.currentTimeMillis() + Hud3dFrames.BLINK_EVERY_MIN_MS
            hudFrameJob = overlayScope?.launch {
                while (true) {
                    advanceHudFrame()
                    delay(Hud3dFrames.FRAME_INTERVAL_MS)
                }
            }
        }

        // Initial shape: expanded when asked (auto-show), or when a
        // permission is already pending; otherwise the circle.
        if (expanded || pendingPermission != null) {
            applyDecision(
                HudShapePolicy.next(
                    HudShapePolicy.Shape.CIRCLE,
                    HudShapePolicy.ShapeEvent.CIRCLE_TAP,
                    pendingPermission != null
                )
            )
        } else {
            applyDecision(
                HudShapePolicy.ShapeDecision(HudShapePolicy.Shape.CIRCLE, false)
            )
        }
    }

    /** True when the overlay window is currently added. */
    fun isShown(): Boolean = rootView != null

    /** True when the HUD is currently in its square (expanded) shape. */
    fun isPanelOpen(): Boolean = currentShape == HudShapePolicy.Shape.SQUARE

    /** Expand to the square (auto-show path — the service calls this
     *  when Jarvis needs the user's attention). */
    fun expandToSquare() {
        applyDecision(
            HudShapePolicy.next(
                currentShape,
                HudShapePolicy.ShapeEvent.CIRCLE_TAP,
                pendingPermission != null
            )
        )
    }

    /** Shrink back to the circle immediately (collapse button). */
    fun collapseToCircle() {
        applyDecision(
            HudShapePolicy.next(
                currentShape,
                HudShapePolicy.ShapeEvent.COLLAPSE_TAP,
                pendingPermission != null
            )
        )
    }

    /**
     * Apply a shape decision from [HudShapePolicy]: set the visible
     * shape, the focus flags (square takes focus + keyboard, circle
     * never steals touch), and the auto-collapse timer.
     */
    private fun applyDecision(decision: HudShapePolicy.ShapeDecision) {
        currentShape = decision.shape
        circleContainer?.visibility =
            if (decision.shape == HudShapePolicy.Shape.CIRCLE) View.VISIBLE else View.GONE
        squareContainer?.visibility =
            if (decision.shape == HudShapePolicy.Shape.SQUARE) View.VISIBLE else View.GONE
        val params = layoutParams
        val root = rootView
        if (params != null && root != null) {
            if (decision.shape == HudShapePolicy.Shape.SQUARE) {
                params.flags = params.flags and
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                params.softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
            } else {
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.hideSoftInputFromWindow(root.windowToken, 0)
                panelInput?.clearFocus()
                detailInput?.clearFocus()
            }
            runCatching { windowManager.updateViewLayout(root, params) }
        }
        if (decision.timerRunning) startAutoCollapseTimer() else cancelAutoCollapseTimer()
        if (decision.shape == HudShapePolicy.Shape.SQUARE) maybeShowMiniScreen()
    }

    private fun startAutoCollapseTimer() {
        cancelAutoCollapseTimer()
        val scope = overlayScope ?: return
        timerJob = scope.launch {
            delay(HudShapePolicy.AUTO_COLLAPSE_MS)
            applyDecision(
                HudShapePolicy.next(
                    currentShape,
                    HudShapePolicy.ShapeEvent.TIMER_FIRED,
                    pendingPermission != null
                )
            )
        }
    }

    private fun cancelAutoCollapseTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    /** Any tap inside the square (re)starts the 10 s countdown. */
    private fun resetAutoCollapseTimer() {
        if (currentShape != HudShapePolicy.Shape.SQUARE) return
        applyDecision(
            HudShapePolicy.next(
                currentShape,
                HudShapePolicy.ShapeEvent.SQUARE_TAP,
                pendingPermission != null
            )
        )
    }

    /**
     * 1.38.0 — show / clear a pending permission request. A new
     * request auto-expands the square (the timer stays suspended
     * while it is unanswered). Clearing it (answered) restarts the
     * timer when the square is open.
     */
    fun setPendingPermission(request: HudPermissionRequest?) {
        val wasPending = pendingPermission != null
        pendingPermission = request
        if (request == null) {
            permissionCard?.visibility = View.GONE
            if (wasPending) {
                applyDecision(
                    HudShapePolicy.next(
                        currentShape,
                        HudShapePolicy.ShapeEvent.PERMISSION_ANSWERED,
                        false
                    )
                )
            }
            return
        }
        permissionTitleView?.text = request.title
        permissionDetailView?.text = request.detail
        permissionCard?.visibility = View.VISIBLE
        applyDecision(
            HudShapePolicy.next(
                currentShape,
                HudShapePolicy.ShapeEvent.PERMISSION_ARRIVED,
                true
            )
        )
    }

    /** 1.38.0 — show the detail Jarvis is waiting for (null = none). */
    fun setDetailQuestion(question: String?) {
        if (question.isNullOrBlank()) {
            detailQuestionView?.text = "Jarvis jab koi detail maangega, sawal yahan dikhega."
        } else {
            detailQuestionView?.text = "Jarvis ko ye detail chahiye:\n$question"
        }
    }

    /**
     * 1.65.0 — a hidden-display run's progress line (null = no
     * hidden run). Shown in the panel AND as the pill label, with
     * the STOP button forced visible: one tap cancels the run
     * (onStopTap → engine cancelActiveTask → stop summary). The
     * line is plain words ("WhatsApp me … kar raha hoon — aapki
     * screen free hai"), never coordinates or internals.
     */
    fun setHiddenRun(line: String?) {
        hiddenRunLine = line
        if (line.isNullOrBlank()) {
            hiddenRunLineView?.visibility = View.GONE
            hiddenRunFrameBase64 = null
            // The frame goes away with the run; the mini-screen
            // returns to whatever URL it was showing, if any.
            if (miniScreenUrlValue != null) showMiniScreen() else hideMiniScreen()
            return
        }
        hiddenRunLineView?.text = line
        hiddenRunLineView?.visibility = View.VISIBLE
        statusTextView?.text = line
        panelStatusTextView?.text = line
        stopButton?.visibility = View.VISIBLE
        circleStopButton?.visibility = View.VISIBLE
    }

    /**
     * 1.65.0 — the latest still frame of the hidden display as a
     * Base64 JPEG (null = clear). The caller throttles to ~1 fps;
     * the overlay renders the latest frame only, in the
     * mini-screen WebView as a data URL — never a live stream,
     * never a second WebView. A frame implies a hidden run is
     * active; a real mini-screen URL returns when the run ends.
     */
    fun setHiddenRunFrame(base64Jpeg: String?) {
        if (base64Jpeg.isNullOrBlank()) {
            hiddenRunFrameBase64 = null
            return
        }
        hiddenRunFrameBase64 = base64Jpeg
        val webView = ensureMiniScreenWebView() ?: return
        miniScreenContainer?.visibility = View.VISIBLE
        miniScreenToggleView?.text = "Chhupao"
        webView.loadDataWithBaseURL(
            null,
            "<html><body style=\"margin:0;background:#000\">" +
                "<img src=\"data:image/jpeg;base64,$base64Jpeg\" " +
                "style=\"width:100%;display:block\"/></body></html>",
            "text/html",
            "utf-8",
            null
        )
    }

    /**
     * 1.38.0 — the page Jarvis loaded/shows (null = none). Stored
     * here; auto-loaded when the square is open (and when it opens),
     * unless the user hid this URL with the mini-screen toggle.
     */
    fun setMiniScreenUrl(url: String?) {
        miniScreenUrlValue = url
        if (url == null) {
            miniScreenContainer?.visibility = View.GONE
            miniScreenToggleView?.text = "Dikhao"
            return
        }
        if (currentShape == HudShapePolicy.Shape.SQUARE) maybeShowMiniScreen()
    }

    /** 1.38.0 — show the doc Jarvis just stored (null = clear). */
    fun setLastIngestedDoc(view: JarvisStateRepository.IngestedDocView?) {
        if (view == null) {
            storedDocCard?.visibility = View.GONE
            return
        }
        storedDocLineView?.text = HudMemoryPolicy.formatSavedLine(view.title, view.chars, view.d1Note)
        storedDocSnippetView?.text = view.snippet
        storedDocCard?.visibility = View.VISIBLE
    }

    private fun maybeShowMiniScreen() {
        val url = miniScreenUrlValue ?: return
        if (url == miniScreenHiddenUrl) return
        showMiniScreen()
    }

    private fun showMiniScreen() {
        val url = miniScreenUrlValue ?: return
        miniScreenContainer?.visibility = View.VISIBLE
        miniScreenToggleView?.text = "Chhupao"
        val web = ensureMiniScreenWebView()
        if (web == null) {
            miniScreenErrorView?.visibility = View.VISIBLE
            miniScreenErrorView?.text = "Screen nahi khul paya"
            return
        }
        miniScreenErrorView?.visibility = View.GONE
        if (web.url != url) {
            runCatching { web.loadUrl(url) }
        }
    }

    private fun hideMiniScreen() {
        miniScreenContainer?.visibility = View.GONE
        miniScreenToggleView?.text = "Dikhao"
        miniScreenHiddenUrl = miniScreenUrlValue
    }

    /** Lazily create the mini-screen WebView (first use only). A
     *  failure returns null — the caller shows the honest error
     *  instead of crashing. */
    @SuppressLint("ClickableViewAccessibility", "SetJavaScriptEnabled")
    private fun ensureMiniScreenWebView(): WebView? {
        miniScreenWebView?.let { return it }
        val container = miniScreenContainer ?: return null
        val density = context.resources.displayMetrics.density
        return runCatching {
            WebView(context).apply {
                settings.javaScriptEnabled = true
                webViewClient = WebViewClient()
                setOnTouchListener { _, event ->
                    if (event.action == MotionEvent.ACTION_DOWN) resetAutoCollapseTimer()
                    false
                }
                layoutParams = LinearLayout.LayoutParams(
                    (300 * density).toInt(),
                    (380 * density).toInt()
                )
            }.also {
                container.addView(it)
                miniScreenWebView = it
            }
        }.getOrNull()
    }

    /** Drag + tap helper for the circle and the square header. A tap
     *  (small movement on release) runs [onTap]; a drag moves the
     *  whole HUD. */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachDrag(view: View, onTap: () -> Unit) {
        val params = layoutParams ?: return
        val root = rootView ?: return
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        view.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    // 2.3.2 A P1-5: drag bounds — HUD screen se
                    // bahar ghaseet ke khoye nahi.
                    val metrics = context.resources.displayMetrics
                    params.x = com.jarvis.autonomous.agent
                        .TaskCheckpoint232.clampHud(
                            initialX + (event.rawX - initialTouchX).toInt(),
                            metrics.widthPixels,
                            root.width.coerceAtLeast(1))
                    params.y = com.jarvis.autonomous.agent
                        .TaskCheckpoint232.clampHud(
                            initialY + (event.rawY - initialTouchY).toInt(),
                            metrics.heightPixels,
                            root.height.coerceAtLeast(1))
                    runCatching { windowManager.updateViewLayout(root, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val dx = abs(event.rawX - initialTouchX)
                    val dy = abs(event.rawY - initialTouchY)
                    if (dx < 15 && dy < 15) onTap()
                    true
                }
                else -> false
            }
        }
    }

    /**
     * Square panel: mic state + toggle, permission card, detail-fill,
     * text input (send / speak), add document / photo / link,
     * mini-screen, stored-text card, transparency, plain-words
     * status, collapse + hide. Built once in show().
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun buildPanel(): LinearLayout {
        val density = context.resources.displayMetrics.density
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 18, 24, 18)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 32f
                setColor(Color.parseColor("#E6000000"))
                setStroke(3, Color.parseColor("#ECD3B5"))
            }
            // Taps on empty panel space reset the 10 s countdown.
            // (Button taps reset it in their own click listeners;
            // inputs reset it via TextWatcher; the WebView via its
            // touch listener — a child that consumes the touch
            // never reaches this listener, so nothing double-fires.)
            setOnTouchListener { _, event ->
                if (event.action == MotionEvent.ACTION_DOWN) resetAutoCollapseTimer()
                false
            }
        }

        // Mic state + toggle.
        val micRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val micLabel = TextView(context).apply {
            text = "Mic: OFF"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(0, 0, 16, 0)
        }
        val micToggle = TextView(context).apply {
            text = "Mic ON karo"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(28, 14, 28, 14)
            background = panelButtonBackground("#B3000000")
            setOnClickListener {
                resetAutoCollapseTimer()
                onMicTap()
            }
        }
        micRow.addView(micLabel)
        micRow.addView(micToggle)
        panel.addView(micRow)

        // ---- 1.65.0: hidden-display run progress line (hidden until a run starts). ----
        val hiddenRunLine = TextView(context).apply {
            text = ""
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 14, 0, 0)
            visibility = View.GONE
        }
        panel.addView(hiddenRunLine)
        hiddenRunLineView = hiddenRunLine

        // ---- Permission card (hidden until a request arrives). ----
        val permCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, 14, 0, 0)
        }
        val permTitle = TextView(context).apply {
            text = "Permission chahiye"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 14f
            setPadding(0, 0, 0, 4)
        }
        val permDetail = TextView(context).apply {
            text = ""
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 12f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 0, 0, 10)
        }
        val permRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val allowBtn = TextView(context).apply {
            text = "Allow"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(24, 14, 24, 14)
            background = panelButtonBackground("#B32E7D32")
            setOnClickListener { answerPermission(HudPermissionAnswer.ALLOW_ONCE) }
        }
        val allowAllBtn = TextView(context).apply {
            text = "Allow all time"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(24, 14, 24, 14)
            background = panelButtonBackground("#B3000000")
            setOnClickListener { answerPermission(HudPermissionAnswer.ALLOW_ALL_TIME) }
        }
        val denyBtn = TextView(context).apply {
            text = "Deny"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(24, 14, 24, 14)
            background = panelButtonBackground("#B3B71C1C")
            setOnClickListener { answerPermission(HudPermissionAnswer.DENY) }
        }
        permRow.addView(allowBtn)
        permRow.addView(allowAllBtn)
        permRow.addView(denyBtn)
        permCard.addView(permTitle)
        permCard.addView(permDetail)
        permCard.addView(permRow)
        panel.addView(permCard)
        permissionCard = permCard
        permissionTitleView = permTitle
        permissionDetailView = permDetail

        // ---- Detail-fill: the question Jarvis is waiting for. ----
        val detailLabel = TextView(context).apply {
            text = "📝 Detail bharo"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(0, 14, 0, 4)
        }
        panel.addView(detailLabel)
        val detailQuestion = TextView(context).apply {
            text = "Jarvis jab koi detail maangega, sawal yahan dikhega."
            setTextColor(Color.parseColor("#B3ECD3B5"))
            textSize = 12f
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 0, 0, 8)
        }
        panel.addView(detailQuestion)
        detailQuestionView = detailQuestion
        val detailField = EditText(context).apply {
            hint = "Detail yahan likho…"
            setHintTextColor(Color.parseColor("#B3ECD3B5"))
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 14f
            maxLines = 4
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24f
                setColor(Color.parseColor("#FF000000"))
                setStroke(2, Color.parseColor("#B3ECD3B5"))
            }
            setPadding(24, 16, 24, 16)
            layoutParams = LinearLayout.LayoutParams(
                (260 * density).toInt(),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            addTextChangedListener(timerResetWatcher())
        }
        panel.addView(detailField)
        detailInput = detailField
        val detailSendBtn = TextView(context).apply {
            text = "Detail bhejo"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(28, 14, 28, 14)
            background = panelButtonBackground("#B3000000")
            setOnClickListener {
                resetAutoCollapseTimer()
                val text = detailField.text?.toString()?.trim().orEmpty()
                if (text.isNotBlank()) {
                    // The next user turn answers the parked question
                    // (the engine's existing mechanism) — the HUD
                    // just hands Jarvis the detail.
                    onTextSend(text)
                    detailField.setText("")
                }
            }
        }
        val detailSendRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 10, 0, 0)
        }
        detailSendRow.addView(detailSendBtn)
        panel.addView(detailSendRow)

        // Text input.
        val input = EditText(context).apply {
            hint = "Yahan likho…"
            setHintTextColor(Color.parseColor("#B3ECD3B5"))
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 14f
            maxLines = 4
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24f
                setColor(Color.parseColor("#FF000000"))
                setStroke(2, Color.parseColor("#B3ECD3B5"))
            }
            setPadding(24, 16, 24, 16)
            layoutParams = LinearLayout.LayoutParams(
                (260 * density).toInt(),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            addTextChangedListener(timerResetWatcher())
        }
        panel.addView(input)
        panelInput = input

        // Send / speak row.
        val sendRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 14, 0, 0)
        }
        val sendBtn = TextView(context).apply {
            text = "Bhejo"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(28, 14, 28, 14)
            background = panelButtonBackground("#B3000000")
            setOnClickListener {
                resetAutoCollapseTimer()
                val text = input.text?.toString()?.trim().orEmpty()
                if (text.isNotBlank()) {
                    onTextSend(text)
                    input.setText("")
                }
            }
        }
        val speakBtn = TextView(context).apply {
            text = "🔊 Bolo"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(28, 14, 28, 14)
            background = panelButtonBackground("#B3000000")
            setOnClickListener {
                resetAutoCollapseTimer()
                val text = input.text?.toString()?.trim().orEmpty()
                if (text.isNotBlank()) {
                    onSpeakText(text)
                    input.setText("")
                }
            }
        }
        sendRow.addView(sendBtn)
        sendRow.addView(speakBtn)
        panel.addView(sendRow)

        // Add document / photo / link row.
        val addRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 14, 0, 0)
        }
        val docBtn = TextView(context).apply {
            text = "＋ Document"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(24, 14, 24, 14)
            background = panelButtonBackground("#B3000000")
            setOnClickListener {
                resetAutoCollapseTimer()
                onAddDoc()
            }
        }
        val photoBtn = TextView(context).apply {
            text = "＋ Photo"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(24, 14, 24, 14)
            background = panelButtonBackground("#B3000000")
            setOnClickListener {
                resetAutoCollapseTimer()
                onAddImage()
            }
        }
        val linkBtn = TextView(context).apply {
            text = "＋ Link"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(24, 14, 24, 14)
            background = panelButtonBackground("#B3000000")
            setOnClickListener {
                resetAutoCollapseTimer()
                onAddLink()
            }
        }
        addRow.addView(docBtn)
        addRow.addView(photoBtn)
        addRow.addView(linkBtn)
        panel.addView(addRow)

        // ---- Mini-screen: the page Jarvis loaded/shows. ----
        val screenHeaderRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 14, 0, 0)
        }
        val screenLabel = TextView(context).apply {
            text = "📺 Screen"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(0, 0, 16, 0)
        }
        val screenToggle = TextView(context).apply {
            text = "Dikhao"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(24, 14, 24, 14)
            background = panelButtonBackground("#B3000000")
            setOnClickListener {
                resetAutoCollapseTimer()
                if (miniScreenContainer?.visibility == View.VISIBLE) {
                    hideMiniScreen()
                } else if (miniScreenUrlValue != null) {
                    showMiniScreen()
                }
            }
        }
        screenHeaderRow.addView(screenLabel)
        screenHeaderRow.addView(screenToggle)
        panel.addView(screenHeaderRow)
        miniScreenToggleView = screenToggle
        val screenContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, 10, 0, 0)
        }
        val screenError = TextView(context).apply {
            text = ""
            setTextColor(Color.parseColor("#FF8A65"))
            textSize = 12f
            visibility = View.GONE
        }
        screenContainer.addView(screenError)
        panel.addView(screenContainer)
        miniScreenContainer = screenContainer
        miniScreenErrorView = screenError

        // ---- Stored-text card ("Memory me save ho gaya"). ----
        val docCard = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(0, 14, 0, 0)
        }
        val docLine = TextView(context).apply {
            text = ""
            setTextColor(Color.parseColor("#A5D6A7"))
            textSize = 12f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        val docSnippet = TextView(context).apply {
            text = ""
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 12f
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 6, 0, 8)
        }
        val docViewBtn = TextView(context).apply {
            text = "Trained tab me dekho"
            setTextColor(Color.parseColor("#ECD3B5"))
            textSize = 13f
            setPadding(24, 14, 24, 14)
            background = panelButtonBackground("#B3000000")
            setOnClickListener {
                resetAutoCollapseTimer()
                onViewStoredDoc()
            }
        }
        docCard.addView(docLine)
        docCard.addView(docSnippet)
        docCard.addView(docViewBtn)
        panel.addView(docCard)
        storedDocCard = docCard
        storedDocLineView = docLine
        storedDocSnippetView = docSnippet

        // ---- Transparency (SeekBar, 0..100 -> alpha 0.4..1.0). ----
        val alphaLabel = TextView(context).apply {
            text = "Transparency"
            setTextColor(Color.parseColor("#B3ECD3B5"))
            textSize = 12f
            setPadding(0, 14, 0, 4)
        }
        panel.addView(alphaLabel)
        val alphaSeek = SeekBar(context).apply {
            max = 100
            progress = HudShapePolicy.seekFromAlpha(initialAlpha)
            layoutParams = LinearLayout.LayoutParams(
                (260 * density).toInt(),
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val alpha = HudShapePolicy.alphaFromSeek(progress)
                    rootView?.alpha = alpha
                    resetAutoCollapseTimer()
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) {
                    val alpha = HudShapePolicy.alphaFromSeek(seekBar?.progress ?: 100)
                    onAlphaChanged(alpha)
                }
            })
        }
        panel.addView(alphaSeek)

        // Plain-words status (same line as the pill).
        val status = TextView(context).apply {
            text = "JARVIS Ready"
            setTextColor(Color.parseColor("#B3ECD3B5"))
            textSize = 12f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, 14, 0, 0)
        }
        panel.addView(status)
        panelStatusTextView = status
        panelMicTextView = micLabel
        panelMicToggleView = micToggle

        // Collapse + hide.
        val bottomRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 14, 0, 0)
        }
        val collapseBtn = TextView(context).apply {
            text = "Band karo"
            setTextColor(Color.parseColor("#B3ECD3B5"))
            textSize = 12f
            setPadding(0, 0, 24, 0)
            setOnClickListener { collapseToCircle() }
        }
        val hideBtn = TextView(context).apply {
            text = "Chhupao"
            setTextColor(Color.parseColor("#B3ECD3B5"))
            textSize = 12f
            setPadding(0, 0, 0, 0)
            setOnClickListener {
                // Hiding is the user's choice — the service
                // persists the HUD off, so it stays hidden until
                // the user brings it back (Settings / notification).
                onHide()
            }
        }
        bottomRow.addView(collapseBtn)
        bottomRow.addView(hideBtn)
        panel.addView(bottomRow)

        return panel
    }

    /** Answer the pending permission with one of the three options. */
    private fun answerPermission(answer: HudPermissionAnswer) {
        val req = pendingPermission ?: return
        resetAutoCollapseTimer()
        onPermissionAnswer(req, answer)
        setPendingPermission(null)
    }

    /** Typing in either input resets the 10 s countdown. */
    private fun timerResetWatcher(): TextWatcher = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        override fun afterTextChanged(s: Editable?) {
            resetAutoCollapseTimer()
        }
    }

    private fun panelButtonBackground(colorHex: String): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 32f
            setColor(Color.parseColor(colorHex))
            setStroke(2, Color.parseColor("#ECD3B5"))
        }
    }

    private data class Quint(
        val state: AgentRunState,
        val step: String,
        val loopOn: Boolean,
        val listening: Boolean,
        val reconnecting: String?,
        val playback: com.jarvis.autonomous.data.PlaybackState =
            com.jarvis.autonomous.data.PlaybackState.IDLE
    )

    /** B-L13 failure channel: state log + notification, best effort
     *  (a missing notification permission must not throw here). */
    private fun reportShowFailure(reason: String) {
        JarvisStateRepository.addLog("Jarvis overlay nahi khul paya: $reason")
        // 1.4.2: the failure also lands in the diagnostics store
        // (area overlay) so the bug report can name it.
        JarvisStateRepository.addDiagnostic("overlay", "SHOW_FAILED", reason)
        runCatching {
            val channelId = "jarvis_overlay_channel"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    channelId,
                    "JARVIS Overlay",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Reports when the floating Jarvis overlay cannot be shown"
                }
                val nm = context.getSystemService(NotificationManager::class.java)
                nm.createNotificationChannel(channel)
                val notification = NotificationCompat.Builder(context, channelId)
                    .setSmallIcon(R.drawable.ic_jarvis_core)
                    .setContentTitle("JARVIS overlay nahi khula")
                    .setContentText(reason)
                    .setAutoCancel(true)
                    .build()
                nm.notify(1004, notification)
            }
        }
    }

    /**
     * 1.4.8: the HUD shows ONLY true states (user order
     * 22:15 IST: mic toggle + transparency + real status).
     * Non-IDLE agent states keep their existing mapping.
     * IDLE used to always read "JARVIS Ready", hiding whether
     * the mic was even on — now IDLE resolves through the
     * live mic flows: loop ON + listening = "Sun raha hoon",
     * loop ON + reconnecting = "Dobara jud raha hoon…",
     * loop ON + neither = "Mic ON — jud raha hai…"
     * (connecting), loop OFF = "Mic OFF — tap karo" (this
     * label IS the tap-to-start discoverability: the pill
     * itself tells the user the mic is off and tappable).
     * No state is invented: every branch reads a live flow.
     * R3.3: the panel's status + mic lines follow the same label.
     * 1.38.0: the icon now lives on the CIRCLE (the square header
     * shows the status text); the label text is unchanged.
     */
    private fun updateHudAppearance(
        state: AgentRunState,
        step: String,
        loopOn: Boolean,
        listening: Boolean,
        reconnecting: String?,
        playback: com.jarvis.autonomous.data.PlaybackState =
            com.jarvis.autonomous.data.PlaybackState.IDLE
    ) {
        val container = pillRow ?: return
        val bg = container.background as? GradientDrawable

        // WAVE-2 (§D-8): true playback wins over agentState
        // for speaking — agentState SPEAKING is set at speak
        // REQUEST time, so without this the HUD shows
        // "Bol raha hoon" through the whole connect gap.
        // 1.43.0 (D-1): ONE calm state while working — PREPARING /
        // THINKING / EXECUTING_STEP all show the same steady pill
        // ("Kaam chal raha hai", no step text). Speaking is the
        // result, not the process, so true playback SPEAKING above
        // and the agentState SPEAKING branch below stay.
        val (icon, label, borderColor, showStop) = when {
            playback == com.jarvis.autonomous.data.PlaybackState.SPEAKING ->
                Quad("🔊", step.ifBlank { "Bol raha hoon" }, "#00B0FF", true)
            playback == com.jarvis.autonomous.data.PlaybackState.PREPARING ||
                state == AgentRunState.THINKING ||
                state == AgentRunState.EXECUTING_STEP ->
                Quad("⚡", "Kaam chal raha hai", "#FFAB00", true)
            // 1.4.24-PRO step 3 (RC-D): task state stays truthful
            // during a task — THINKING / EXECUTING / SPEAKING
            // outrank the reconnecting pill. But a stale LISTENING
            // must NOT outrank it, so the reconnecting branch sits
            // above LISTENING (and above the live-listening green
            // branch): during a reconnect the pill shows yellow
            // "Dobara jud raha hoon…" even if agent state is
            // stale-LISTENING; when listening is truly live it
            // still shows green via `loopOn && listening`.
            state == AgentRunState.SPEAKING -> Quad("🔊", step.ifBlank { "Bol raha hoon" }, "#00B0FF", true)
            loopOn && reconnecting != null -> Quad("🟡", "Dobara jud raha hoon…", "#FFAB00", false)
            state == AgentRunState.LISTENING -> Quad("🟢", step.ifBlank { "Sun raha hoon" }, "#00E676", false)
            state == AgentRunState.WAITING_USER_REPLY -> Quad("❓", step.ifBlank { "Jawab ka intezar" }, "#00E676", true)
            loopOn && listening -> Quad("🟢", "Sun raha hoon", "#00E676", false)
            loopOn -> Quad("🎙️", "Mic ON — jud raha hai…", "#00E5FF", false)
            else -> Quad("🎙️", "Mic OFF — tap karo", "#00E5FF", false)
        }

        circleView?.text = icon
        statusTextView?.text = label
        stopButton?.visibility = if (showStop) View.VISIBLE else View.GONE
        // 2.1.3 G3: circle STOP bhi wahi haalat me dikhe.
        circleStopButton?.visibility =
            if (showStop && currentShape == HudShapePolicy.Shape.CIRCLE)
                View.VISIBLE else View.GONE
        bg?.setStroke(3, Color.parseColor(borderColor))
        // 1.68.0: the 3D frames follow the same state (the pill
        // label/border truthfulness above is unchanged — the frames
        // are the circle's face, not a second status).
        updateHudFrames(state, playback)
        // R3.3: the panel mirrors the pill's truthful label + the
        // mic state (the toggle label follows the loop, not the tap).
        panelStatusTextView?.text = label
        panelMicTextView?.text = if (loopOn) "Mic: ON" else "Mic: OFF"
        panelMicToggleView?.text = if (loopOn) "Mic OFF karo" else "Mic ON karo"
    }

    /**
     * 1.68.0 — HUD 3D frames: pick the frame set for the current
     * state (same rules as the Command-tab character) and show the
     * frame ImageView over the emoji. One-shot gestures fire on
     * transitions only: Wave on the first greeting turn, Bow on
     * task completion. Called from [updateHudAppearance] on every
     * state change; the cycler (started in show()) does the
     * per-frame advance.
     */
    private fun updateHudFrames(
        state: AgentRunState,
        playback: com.jarvis.autonomous.data.PlaybackState
    ) {
        if (!hudFramesOn) return
        val prev = hudLastState
        hudLastState = state
        if (prev == AgentRunState.IDLE && state == AgentRunState.LISTENING && !hudWaved) {
            hudWaved = true
            hudOneShot = Hud3dFrames.WAVE
            hudOneShotIndex = 0
        } else if (prev == AgentRunState.EXECUTING_STEP && state == AgentRunState.IDLE) {
            hudOneShot = Hud3dFrames.BOW
            hudOneShotIndex = 0
        }
        val base = Hud3dFrames.baseFrames(state, playback)
        if (base != hudBaseFrames) {
            hudBaseFrames = base
            hudBaseIndex = 0
        }
        if (circleImageView?.visibility != View.VISIBLE) {
            circleImageView?.visibility = View.VISIBLE
            circleView?.visibility = View.GONE
        }
    }

    /** One cycler tick (~12 fps): advance the one-shot, the blink
     *  overlay, or the looping base set. A frame that fails to load
     *  falls back to the emoji — never a blank circle. */
    private fun advanceHudFrame() {
        if (!hudFramesOn || currentShape != HudShapePolicy.Shape.CIRCLE) return
        val now = System.currentTimeMillis()
        val oneShot = hudOneShot
        val res = when {
            oneShot != null -> {
                val r = oneShot[hudOneShotIndex]
                hudOneShotIndex++
                if (hudOneShotIndex >= oneShot.size) {
                    hudOneShot = null
                    hudOneShotIndex = 0
                    if (oneShot === Hud3dFrames.BLINK) {
                        hudNextBlinkMs = now + Hud3dFrames.BLINK_EVERY_MIN_MS +
                            (Math.random() * (Hud3dFrames.BLINK_EVERY_MAX_MS - Hud3dFrames.BLINK_EVERY_MIN_MS)).toLong()
                    }
                }
                r
            }
            now >= hudNextBlinkMs && hudBaseFrames.isNotEmpty() -> {
                hudOneShot = Hud3dFrames.BLINK
                hudOneShotIndex = 1
                Hud3dFrames.BLINK[0]
            }
            hudBaseFrames.isNotEmpty() -> {
                val r = hudBaseFrames[hudBaseIndex]
                hudBaseIndex = (hudBaseIndex + 1) % hudBaseFrames.size
                r
            }
            else -> return
        }
        val ok = runCatching { circleImageView?.setImageResource(res) }.isSuccess
        if (!ok) showHudEmojiFallback()
    }

    /** Frames failed — back to the emoji circle, permanently for
     *  this overlay lifetime (the next show() retries). */
    private fun showHudEmojiFallback() {
        hudFramesOn = false
        hudFrameJob?.cancel()
        hudFrameJob = null
        circleImageView?.visibility = View.GONE
        circleView?.visibility = View.VISIBLE
    }

    private data class Quad(
        val icon: String,
        val label: String,
        val borderColor: String,
        val showStop: Boolean
    )

    fun hide() {
        cancelAutoCollapseTimer()
        overlayScope?.cancel()
        overlayScope = null
        currentShape = HudShapePolicy.Shape.CIRCLE
        pendingPermission = null
        miniScreenUrlValue = null
        miniScreenHiddenUrl = null
        panelInput?.clearFocus()
        detailInput?.clearFocus()
        runCatching { miniScreenWebView?.destroy() }
        miniScreenWebView = null
        rootView?.let { view ->
            runCatching { windowManager.removeView(view) }
        }
        rootView = null
        circleView = null
        circleContainer = null
        circleImageView = null
        hudFrameJob = null
        hudFramesOn = false
        hudOneShot = null
        hudLastState = null
        hudWaved = false
        squareContainer = null
        pillRow = null
    }
}
