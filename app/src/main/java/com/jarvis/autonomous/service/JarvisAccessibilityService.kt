package com.jarvis.autonomous.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.ActivityOptions
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.util.Base64
import android.util.DisplayMetrics
import android.view.Display
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.jarvis.autonomous.agent.GesturePlanPolicy
import com.jarvis.autonomous.agent.SessionModes213
import com.jarvis.autonomous.agent.Skydive213Policy
import com.jarvis.autonomous.agent.StopSignal
import com.jarvis.autonomous.browser.BrowserUrlOpener
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import kotlin.coroutines.resume

data class ScreenElement(
    val id: Int,
    val text: String,
    val contentDesc: String,
    val viewId: String,
    val className: String,
    val isClickable: Boolean,
    val isEditable: Boolean,
    val isScrollable: Boolean,
    val isPassword: Boolean,
    val centerX: Int,
    val centerY: Int,
    val bounds: Rect
)

data class ScreenSnapshot(
    val packageName: String,
    val elements: List<ScreenElement>,
    val hasSensitivePaymentPrompt: Boolean,
    val formattedTree: String
)

class JarvisAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: JarvisAccessibilityService? = null
            private set

        /** 1.43.0 (F-7/F-3): UI-change event types — the screen-change signal. */
        val UI_CHANGE_EVENT_TYPES: Set<Int> = setOf(
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_VIEW_CLICKED,
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED,
            AccessibilityEvent.TYPE_VIEW_SELECTED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_ANNOUNCEMENT
        )
    }

    private val latestNodesMap = mutableMapOf<Int, AccessibilityNodeInfo>()
    private val latestElementsMap = mutableMapOf<Int, ScreenElement>()

    /**
     * 2.0.2 (vc167): element identity for [nodeId] in the LATEST
     * snapshot, or null. Callers must read this BEFORE taking a new
     * snapshot (capture renumbers ids) and re-resolve by identity —
     * a bare numeric id from an older snapshot taps whatever now
     * sits at that index.
     */
    fun elementForId(nodeId: Int): ScreenElement? = latestElementsMap[nodeId]

    /**
     * 2.3.2 D-7: (x, y) ke neeche wala sabse chhota element —
     * gate TAP_XY par asal button label padh sake. Latest
     * snapshot se hi; snapshot na ho to null (gate model text
     * par rahega, jhootha label nahi banega).
     */
    fun elementAt(x: Int, y: Int): ScreenElement? =
        latestElementsMap.values
            .filter { it.bounds.contains(x, y) }
            .minByOrNull {
                it.bounds.width().toLong() * it.bounds.height()
            }

    // 1.28.0 (F13): torch state, tracked via CameraManager's
    // TorchCallback — Android exposes no torch-state query, so
    // the callback is the only observable state. Registered
    // lazily on the first toggle (the service may never need
    // it); unregistered in onDestroy. Null until the first
    // callback fires (unknown, never treated as on/off).
    @Volatile
    private var torchState: Boolean? = null

    // 1.43.0 (F-7): last UI-change event time (see onAccessibilityEvent).
    @Volatile
    private var lastUiEventMs: Long = 0L
    @Volatile private var lastForegroundPkg: String = ""

    /** Milliseconds of the last UI-change event, or 0 when none arrived yet. */
    fun lastUiEventMs(): Long = lastUiEventMs

    @Volatile
    private var torchCallbackRegistered = false


    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torchState = enabled
        }
    }

    /** Last torch state reported by the system, or null if unknown. */
    fun isFlashlightOn(): Boolean? = torchState

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        JarvisStateRepository.setAccessibilityConnected(true)
        JarvisStateRepository.addLog("Accessibility Service Connected & Ready.")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Real-time window changes are captured on demand during agent loop
        // 1.43.0 (F-7/F-3): record the last UI-change event time —
        // the engine's waitForUiSettled + the F-3 freshness cache
        // read it to know whether the screen changed since a capture.
        if (event != null && event.eventType in UI_CHANGE_EVENT_TYPES) {
            lastUiEventMs = System.currentTimeMillis()
        }
        // 1.84.0 (vc149) B3: app-foreground trigger — sirf
        // package badle tab, apna package kabhi nahi. Budget
        // gate (cooldown/cap) ContextTriggerEngine me hai.
        if (event != null &&
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            val pkg = event.packageName?.toString().orEmpty()
            if (pkg.isNotBlank() && pkg != packageName && pkg != lastForegroundPkg) {
                lastForegroundPkg = pkg
                runCatching {
                    com.jarvis.autonomous.data.ContextTriggerEngine.onEvent(
                        applicationContext,
                        com.jarvis.autonomous.data.AutomationNeev.ContextKind.APP_FOREGROUND,
                        pkg
                    )
                }
            }
        }
    }

    override fun onInterrupt() {
        JarvisStateRepository.addLog("Accessibility Service Interrupted.")
    }

    override fun onDestroy() {
        instance = null
        if (torchCallbackRegistered) {
            runCatching {
                (getSystemService(Context.CAMERA_SERVICE) as? CameraManager)
                    ?.unregisterTorchCallback(torchCallback)
            }
            torchCallbackRegistered = false
        }
        JarvisStateRepository.setAccessibilityConnected(false)
        super.onDestroy()
    }

    /**
     * 1.65.0 (Phone Control — hidden display): the pixel size of
     * [displayId]'s display (the helper display reports its real
     * size; the main display is the phone's metrics). The
     * A-H1 range check and the scroll geometry both read this,
     * never the main display's size when acting on a virtual
     * display. Null when the display does not exist.
     */
    fun displaySize(displayId: Int): Pair<Int, Int>? {
        if (displayId == Display.DEFAULT_DISPLAY) {
            val m = resources.displayMetrics
            return m.widthPixels to m.heightPixels
        }
        val dm = getSystemService(DisplayManager::class.java) ?: return null
        val display = dm.getDisplay(displayId) ?: return null
        val metrics = DisplayMetrics()
        display.getRealMetrics(metrics)
        return metrics.widthPixels to metrics.heightPixels
    }

    /**
     * 1.65.0: a GestureDescription builder that targets
     * [displayId] (API 30+ `setDisplayId` — guarded, so API
     * 26–29 keeps the old main-display behaviour). A gesture
     * without setDisplayId lands on the MAIN display even when
     * the model meant the hidden one — that is exactly the
     * cross-display mis-tap the hidden-display loop must never
     * make.
     */
    private fun gestureBuilder(displayId: Int): GestureDescription.Builder {
        val builder = GestureDescription.Builder()
        if (displayId != Display.DEFAULT_DISPLAY &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
        ) {
            builder.setDisplayId(displayId)
        }
        return builder
    }

    /**
     * Captures the complete current screen hierarchy with indexed actionable nodes.
     *
     * 1.65.0: [displayId] scopes the capture. The default (main
     * display) keeps the old rootInActiveWindow path exactly.
     * A virtual display has no "active window" for this service,
     * so the capture reads [windows] filtered by displayId and
     * traverses each root on that display (the helper display
     * normally shows one app = one root).
     */
    fun captureScreenSnapshot(displayId: Int = Display.DEFAULT_DISPLAY): ScreenSnapshot {
        val roots: List<AccessibilityNodeInfo>
        val pkg: String
        if (displayId == Display.DEFAULT_DISPLAY) {
            val root = rootInActiveWindow
            if (root == null) {
                return ScreenSnapshot(
                    packageName = "unknown",
                    elements = emptyList(),
                    hasSensitivePaymentPrompt = false,
                    formattedTree = "Screen is currently empty or locked."
                )
            }
            roots = listOf(root)
            pkg = root.packageName?.toString() ?: "unknown"
        } else {
            val displayRoots = windows
                .filter { it.displayId == displayId }
                .mapNotNull { it.root }
            if (displayRoots.isEmpty()) {
                return ScreenSnapshot(
                    packageName = "unknown",
                    elements = emptyList(),
                    hasSensitivePaymentPrompt = false,
                    formattedTree = "Hidden display $displayId has no windows (helper down or display released)."
                )
            }
            roots = displayRoots
            pkg = displayRoots.firstOrNull()?.packageName?.toString() ?: "unknown"
        }
        latestNodesMap.clear()
        latestElementsMap.clear()

        val rawElements = mutableListOf<ScreenElement>()
        var nextId = 1

        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null || !node.isVisibleToUser) return

            val rect = Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() <= 0 || rect.height() <= 0) return

            val rawText = if (node.isPassword) {
                "[REDACTED_PASSWORD]"
            } else {
                node.text?.toString()?.trim()?.replace("\n", " ") ?: ""
            }
            val desc = node.contentDescription?.toString()?.trim()?.replace("\n", " ") ?: ""
            val viewId = node.viewIdResourceName?.substringAfterLast("/") ?: ""
            val cls = node.className?.toString()?.substringAfterLast(".") ?: "View"

            val clickable = node.isClickable || node.isLongClickable
            val editable = node.isEditable
            val scrollable = node.isScrollable

            val isMeaningful = rawText.isNotEmpty() || desc.isNotEmpty() || clickable || editable || scrollable

            if (isMeaningful && nextId <= 120) {
                val id = nextId++
                val element = ScreenElement(
                    id = id,
                    text = rawText.take(80),
                    contentDesc = desc.take(80),
                    viewId = viewId,
                    className = cls,
                    isClickable = clickable,
                    isEditable = editable,
                    isScrollable = scrollable,
                    isPassword = node.isPassword,
                    centerX = rect.centerX(),
                    centerY = rect.centerY(),
                    bounds = rect
                )
                rawElements.add(element)
                latestNodesMap[id] = node
                latestElementsMap[id] = element
            }

            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }

        for (r in roots) traverse(r)

        val sensitiveKeywords = listOf(
            "upi pin", "enter pin", "pay ₹", "send money", "confirm payment",
            "proceed to pay", "delete account", "uninstall"
        )
        val combinedScreenText = rawElements.joinToString(" ") { "${it.text} ${it.contentDesc}" }.lowercase()
        val hasSensitive = sensitiveKeywords.any { combinedScreenText.contains(it) }

        val sb = StringBuilder()
        sb.appendLine("Active App Package: $pkg")
        sb.appendLine("Screen Elements ([ID] Type | Text | Desc | Flags | Center(x,y)):")
        for (el in rawElements) {
            val flags = buildList {
                if (el.isClickable) add("CLICKABLE")
                if (el.isEditable) add("EDITABLE_INPUT")
                if (el.isScrollable) add("SCROLLABLE")
                if (el.isPassword) add("PASSWORD")
            }.joinToString(",")
            val labelPart = buildString {
                if (el.text.isNotEmpty()) append("text=\"${el.text}\" ")
                if (el.contentDesc.isNotEmpty()) append("desc=\"${el.contentDesc}\" ")
                if (el.viewId.isNotEmpty()) append("id=${el.viewId}")
            }.trim()
            sb.appendLine("[${el.id}] ${el.className} | $labelPart | [$flags] | (${el.centerX}, ${el.centerY})")
        }

        return ScreenSnapshot(
            packageName = pkg,
            elements = rawElements,
            hasSensitivePaymentPrompt = hasSensitive,
            formattedTree = sb.toString()
        )
    }

    /**
     * Taps a node by its [ID]. Falls back to coordinate gesture if node click returns false.
     * 1.65.0: [displayId] scopes the coordinate fallback (a node
     * click itself needs no display — the node came from the
     * display-scoped snapshot).
     */

    // 2.1.3 G1+G3: tap se pehle ghera dikhao, phir ruk kar STOP
    // ka mauka do. Sensitive screen par ghera nahi. STOP aa jaye
    // to action hota hi nahi (beech-gesture rok ka pehla darwaza).
    private suspend fun gheraBeforeAction(x: Int, y: Int): Boolean {
        if (StopSignal.isStopped()) return false
        val screenText = runCatching { latestElementsMap.values.joinToString(" ") { it.text + " " + it.contentDesc } }.getOrDefault("")
        val shown = TapCursorOverlay.showGhera(this, x, y, screenText)
        if (shown) delay(Skydive213Policy.gheraMs(SessionModes213.speedMode))
        return !StopSignal.isStopped()
    }

    /** 2.1.3 G2: model annotation note target par. */
    fun showAnnotationNote(text: String, x: Int, y: Int): Boolean {
        val screenText = runCatching { latestElementsMap.values.joinToString(" ") { it.text + " " + it.contentDesc } }.getOrDefault("")
        return TapCursorOverlay.showNote(this, text, x, y, screenText)
    }

    suspend fun tapNode(nodeId: Int, displayId: Int = Display.DEFAULT_DISPLAY): Boolean {
        val node = latestNodesMap[nodeId]
        val el = latestElementsMap[nodeId]
        if (el != null && !gheraBeforeAction(el.centerX, el.centerY)) return false
        if (node != null) {
            if (node.isClickable && node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                JarvisStateRepository.addLog("Clicked node [$nodeId] (${el?.text ?: el?.contentDesc})")
                return true
            }
            var parent = node.parent
            var depth = 0
            while (parent != null && depth < 4) {
                if (parent.isClickable && parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    JarvisStateRepository.addLog("Clicked parent of node [$nodeId]")
                    return true
                }
                parent = parent.parent
                depth++
            }
        }
        if (el != null) {
            return tapCoordinates(el.centerX, el.centerY, displayId)
        }
        return false
    }

    /**
     * Performs a physical tap gesture at (x, y).
     * A-H1: out-of-range coordinates are REJECTED, never coerced —
     * coercing a bad tap onto the screen edge taps the wrong thing.
     * 1.65.0: the range is the TARGET display's size, and the
     * gesture carries setDisplayId (API 30+) — a tap meant for
     * the hidden display must never land on the main screen.
     */
    suspend fun tapCoordinates(x: Int, y: Int, displayId: Int = Display.DEFAULT_DISPLAY): Boolean {
        val size = displaySize(displayId)
        if (size == null) {
            JarvisStateRepository.addLog("Tap rejected: display $displayId does not exist")
            return false
        }
        if (x < 0 || y < 0 || x > size.first || y > size.second) {
            JarvisStateRepository.addLog("Tap rejected: ($x, $y) out of range for display $displayId")
            return false
        }
        if (!gheraBeforeAction(x, y)) return false
        return tapCoordinatesInRange(x, y, displayId)
    }

    private suspend fun tapCoordinatesInRange(x: Int, y: Int, displayId: Int = Display.DEFAULT_DISPLAY): Boolean = suspendCancellableCoroutine { cont ->
        val safeX = x.toFloat()
        val safeY = y.toFloat()
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 90L)
        val gesture = gestureBuilder(displayId).addStroke(stroke).build()

        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    JarvisStateRepository.addLog("Tapped coordinates ($x, $y)")
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            },
            null
        )
        if (!dispatched && cont.isActive) cont.resume(false)
    }

    /**
     * Performs a long press at (x, y). Same A-H1 rule as taps:
     * out-of-range is rejected, never coerced.
     */
    suspend fun longPressCoordinates(x: Int, y: Int, displayId: Int = Display.DEFAULT_DISPLAY): Boolean {
        val size = displaySize(displayId)
        if (size == null) {
            JarvisStateRepository.addLog("Long-press rejected: display $displayId does not exist")
            return false
        }
        if (x < 0 || y < 0 || x > size.first || y > size.second) {
            JarvisStateRepository.addLog("Long-press rejected: ($x, $y) out of range for display $displayId")
            return false
        }
        if (!gheraBeforeAction(x, y)) return false
        return longPressCoordinatesInRange(x, y, displayId)
    }

    private suspend fun longPressCoordinatesInRange(x: Int, y: Int, displayId: Int = Display.DEFAULT_DISPLAY): Boolean = suspendCancellableCoroutine { cont ->
        val safeX = x.toFloat()
        val safeY = y.toFloat()
        val path = Path().apply { moveTo(safeX, safeY) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 850L)
        val gesture = gestureBuilder(displayId).addStroke(stroke).build()

        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    JarvisStateRepository.addLog("Long-pressed coordinates ($x, $y)")
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            },
            null
        )
        if (!dispatched && cont.isActive) cont.resume(false)
    }

    /**
     * Types text into a specific node [ID] or the first available editable field on screen.
     * 1.65.0: [displayId] scopes the focus fallback — on a
     * virtual display the focused input is searched in that
     * display's windows, never the main display's active window.
     */
    suspend fun typeText(nodeId: Int?, text: String, pressEnter: Boolean = true, displayId: Int = Display.DEFAULT_DISPLAY): Boolean {
        if (text.isBlank()) {
            JarvisStateRepository.addLog("Type failed: blank text rejected.")
            return false
        }
        var targetNode: AccessibilityNodeInfo? = if (nodeId != null && nodeId > 0) {
            latestNodesMap[nodeId]
        } else {
            null
        }

        if (targetNode == null) {
            // Find focused input or first editable node
            targetNode = if (displayId == Display.DEFAULT_DISPLAY) {
                rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            } else {
                windows.firstOrNull { it.displayId == displayId }?.root
                    ?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
            } ?: latestNodesMap.values.firstOrNull { it.isEditable }
        }

        if (targetNode == null) {
            JarvisStateRepository.addLog("Type failed: No editable input field found.")
            return false
        }

        // Tap/focus first
        targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (StopSignal.isStopped()) return false
        val success = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        if (pressEnter && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            targetNode.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }

        JarvisStateRepository.addLog("Typed \"$text\" into input field (success=$success)")
        return success
    }

    /**
     * Scrolls the screen in the requested direction ("DOWN", "UP", "LEFT", "RIGHT").
     * 1.65.0: [displayId] scopes the geometry + the gesture —
     * a scroll on the hidden display uses the hidden display's
     * size and setDisplayId, never the main screen's.
     */
    suspend fun scrollScreen(direction: String, displayId: Int = Display.DEFAULT_DISPLAY): Boolean {
        val size = displaySize(displayId) ?: return false
        val w = size.first
        val h = size.second
        val cx = w / 2
        val cy = h / 2

        return when (direction.uppercase()) {
            "DOWN", "NEXT" -> swipeCoordinates(cx, (h * 0.78).toInt(), cx, (h * 0.22).toInt(), 360L, displayId)
            "UP", "PREVIOUS" -> swipeCoordinates(cx, (h * 0.25).toInt(), cx, (h * 0.78).toInt(), 360L, displayId)
            "LEFT" -> swipeCoordinates((w * 0.85).toInt(), cy, (w * 0.15).toInt(), cy, 320L, displayId)
            "RIGHT" -> swipeCoordinates((w * 0.15).toInt(), cy, (w * 0.85).toInt(), cy, 320L, displayId)
            else -> swipeCoordinates(cx, (h * 0.75).toInt(), cx, (h * 0.25).toInt(), 360L, displayId)
        }
    }

    suspend fun swipeCoordinates(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Long = 350L,
        displayId: Int = Display.DEFAULT_DISPLAY
    ): Boolean {
        // 2.3.5 (Audit B §4.3): swipe me bhi bounds-reject +
        // STOP check — tap wala hi niyam, khaali jagah band.
        if (StopSignal.isStopped()) return false
        val size = displaySize(displayId) ?: return false
        fun inRange(x: Int, y: Int) =
            x in 0..size.first && y in 0..size.second
        if (!inRange(startX, startY) || !inRange(endX, endY)) {
            JarvisStateRepository.addLog(
                "Swipe rejected: ($startX,$startY)->($endX,$endY) " +
                    "out of range for display $displayId")
            return false
        }
        return swipeCoordinatesInRange(
            startX, startY, endX, endY,
            durationMs.coerceIn(80L, 2000L), displayId)
    }

    private suspend fun swipeCoordinatesInRange(
        startX: Int,
        startY: Int,
        endX: Int,
        endY: Int,
        durationMs: Long,
        displayId: Int
    ): Boolean = suspendCancellableCoroutine { cont ->
        val path = Path().apply {
            moveTo(startX.toFloat(), startY.toFloat())
            lineTo(endX.toFloat(), endY.toFloat())
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = gestureBuilder(displayId).addStroke(stroke).build()

        val dispatched = dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    JarvisStateRepository.addLog("Swiped ($startX,$startY) -> ($endX,$endY)")
                    if (cont.isActive) cont.resume(true)
                }

                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            },
            null
        )
        if (!dispatched && cont.isActive) cont.resume(false)
    }

    /** 2.3.6 L2 multi-touch: ek GestureDescription, kai stroke,
     * ek dispatch. Bounds-reject har point, STOP pehle check.
     * Dispatch ho gaya gesture beech me cancel API nahi — kul
     * duration policy 5s cap rakhta hai, STOP agla rokega. */
    suspend fun multiGesture(
        strokesPx: List<Triple<List<Pair<Int, Int>>, Long, Long>>,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): Boolean {
        if (StopSignal.isStopped() || strokesPx.isEmpty() || strokesPx.size > 4) return false
        val size = displaySize(displayId) ?: return false
        for ((points, _, _) in strokesPx) {
            if (points.isEmpty()) return false
            for ((x, y) in points) {
                if (x !in 0..size.first || y !in 0..size.second) return false
            }
        }
        return suspendCancellableCoroutine { cont ->
            val builder = gestureBuilder(displayId)
            for ((points, delayMs, durMs) in strokesPx) {
                val path = Path().apply {
                    moveTo(points.first().first.toFloat(), points.first().second.toFloat())
                    for ((x, y) in points.drop(1)) lineTo(x.toFloat(), y.toFloat())
                }
                builder.addStroke(GestureDescription.StrokeDescription(
                    path, delayMs.coerceAtLeast(0L), durMs.coerceIn(50L, 3000L)))
            }
            val dispatched = dispatchGesture(builder.build(),
                object : GestureResultCallback() {
                    override fun onCompleted(g: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }
                    override fun onCancelled(g: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                }, null)
            if (!dispatched && cont.isActive) cont.resume(false)
        }
    }

    /** 2.3.6 scripted joystick: centre->target hold drag. */
    suspend fun joystickDrag(
        cx: Int, cy: Int, ex: Int, ey: Int, holdMs: Long,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): Boolean = multiGesture(
        listOf(Triple(listOf(cx to cy, ex to ey), 0L, holdMs.coerceIn(50L, 3000L))),
        displayId)

    // 2.3.6 reactive joystick: continueStroke chain, segment
    // 80-120ms, ek samay ek in-flight, STOP = turant release.
    private var joystickStroke: GestureDescription.StrokeDescription? = null
    private var joystickLast: Pair<Int, Int>? = null

    suspend fun joystickHoldStart(x: Int, y: Int): Boolean {
        if (StopSignal.isStopped()) return false
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 100L, true)
        joystickStroke = stroke; joystickLast = x to y
        return dispatchStroke(stroke)
    }

    suspend fun joystickMoveTo(x: Int, y: Int): Boolean {
        val prev = joystickStroke ?: return false
        val last = joystickLast ?: return false
        if (StopSignal.isStopped()) { joystickRelease(); return false }
        val path = Path().apply {
            moveTo(last.first.toFloat(), last.second.toFloat())
            lineTo(x.toFloat(), y.toFloat())
        }
        // continueStroke: path start pichhle end se exact (platform shart)
        val next = prev.continueStroke(path, 0L, 100L, true)
        joystickStroke = next; joystickLast = x to y
        return dispatchStroke(next)
    }

    suspend fun joystickRelease(): Boolean {
        val prev = joystickStroke ?: return true
        val last = joystickLast ?: return true
        joystickStroke = null; joystickLast = null
        val path = Path().apply { moveTo(last.first.toFloat(), last.second.toFloat()) }
        val end = prev.continueStroke(path, 0L, 80L, false)
        return dispatchStroke(end)
    }

    /** 2.3.6 F3: reactive joystick asal rasta — hold start,
     * continueStroke segments (GesturePlanPolicy.reactiveSegments),
     * release. STOP beech me = turant release. Start dispatch hi
     * fail ho to scripted drag ek baar fallback (sach log ke saath);
     * beech segment fail ho to dobara nahi (aadha drag ho chuka). */
    suspend fun joystickReactive236(
        cx: Int, cy: Int, ex: Int, ey: Int, holdMs: Long,
    ): Boolean {
        if (StopSignal.isStopped()) return false
        val kadam = (holdMs / 100L).toInt().coerceIn(2, 12)
        val points = (0..kadam).map { i ->
            (cx + (ex - cx) * i / kadam) to (cy + (ey - cy) * i / kadam)
        }
        val segments = GesturePlanPolicy.reactiveSegments(points, 100L)
        if (!joystickHoldStart(cx, cy)) {
            JarvisStateRepository.addDiagnostic(
                "game", "JOYSTICK_REACTIVE_START_FAIL",
                "hold start fail — scripted drag fallback")
            return joystickDrag(cx, cy, ex, ey, holdMs)
        }
        for (seg in segments) {
            if (StopSignal.isStopped()) {
                joystickRelease()
                return false
            }
            if (!joystickMoveTo(seg.to.first, seg.to.second)) {
                joystickRelease()
                return false
            }
        }
        return joystickRelease()
    }

    private suspend fun dispatchStroke(
        stroke: GestureDescription.StrokeDescription,
    ): Boolean = suspendCancellableCoroutine { cont ->
        val gesture = gestureBuilder(Display.DEFAULT_DISPLAY).addStroke(stroke).build()
        val dispatched = dispatchGesture(gesture,
            object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    if (cont.isActive) cont.resume(true)
                }
                override fun onCancelled(g: GestureDescription?) {
                    if (cont.isActive) cont.resume(false)
                }
            }, null)
        if (!dispatched && cont.isActive) cont.resume(false)
    }

    /**
     *  Global system navigation actions.
     * 1.4.3 home-redirect hardening: (a) the action is recorded
     * to PERSISTED Diagnostics BEFORE it fires, so a "speaking
     * dikhte hi home" repro is decidable (NAV_EXEC present =
     * the agent pressed HOME on purpose, NOT a crash); (b) an
     * unknown target FAILS CLOSED (returns false + diagnostic)
     * instead of pressing BACK — the old else->BACK turned any
     * garbage target into a backgrounding press; (c) pre-P
     * LOCK_SCREEN/SCREENSHOT fallbacks to HOME are removed for
     * the same reason (a substitute HOME press is never what
     * the caller asked for).
     * 1.4.4 launch-bounce guard: HOME/BACK are BLOCKED until a
     * user command arrived this session AND first UI composed
     * (NAV_BLOCKED_STARTUP, never NAV_EXEC) — see
     * LaunchBounceCatcher.kt for the full launch reading guide
     * (LAUNCH_START without LAUNCH_UI = died during startup;
     * LAUNCH_UI then nothing = process killed; NAV_EXEC HOME
     * before any USER_CMD = startup agent action).
     */
    fun performSystemNavigation(navAction: String): Boolean {
        val target = navAction.uppercase()
        // 1.4.4 "back na ho" startup guard: until THIS activity
        // instance has composed UI AND a user command arrived
        // after THIS launch, NO agent path may press HOME or BACK
        // — a launch bounce must never be caused (or worsened) by
        // the agent itself. The window resets on every activity
        // launch (LaunchSession.onActivityLaunch); a pure
        // background voice task with the app never opened is not
        // blocked, because no reset happens without a launch.
        // Blocked attempts write NAV_BLOCKED_STARTUP and return
        // false; they NEVER silently succeed and NEVER write
        // NAV_EXEC (NAV_EXEC means "actually pressed"). The
        // hardware Back button is NOT affected — this guard
        // covers only the agent / accessibility path. After the
        // window lifts, normal in-task navigation works as before.
        if ((target == "HOME" || target == "BACK") &&
            !(com.jarvis.autonomous.data.LaunchSession.userCommandIssued &&
                com.jarvis.autonomous.data.LaunchSession.uiStable)
        ) {
            JarvisStateRepository.addDiagnostic(
                "nav", "NAV_BLOCKED_STARTUP",
                "Blocked $target at startup: userCommandIssued=" +
                    "${com.jarvis.autonomous.data.LaunchSession.userCommandIssued} " +
                    "uiStable=${com.jarvis.autonomous.data.LaunchSession.uiStable} " +
                    "— no user command yet this session, nothing pressed."
            )
            return false
        }
        JarvisStateRepository.addDiagnostic(
            "nav", "NAV_EXEC", "System navigation requested: $target"
        )
        val code = when (target) {
            "BACK" -> GLOBAL_ACTION_BACK
            "HOME" -> GLOBAL_ACTION_HOME
            "RECENTS" -> GLOBAL_ACTION_RECENTS
            "NOTIFICATIONS" -> GLOBAL_ACTION_NOTIFICATIONS
            "QUICK_SETTINGS" -> GLOBAL_ACTION_QUICK_SETTINGS
            "LOCK_SCREEN" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_LOCK_SCREEN else -1
            "SCREENSHOT" -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) GLOBAL_ACTION_TAKE_SCREENSHOT else -1
            else -> -1
        }
        if (code == -1) {
            JarvisStateRepository.addDiagnostic(
                "nav", "NAV_REJECTED",
                "Unknown or unsupported navigation target: $target — nothing pressed."
            )
            return false
        }
        val ok = performGlobalAction(code)
        JarvisStateRepository.addLog("Executed Global Action: $navAction (ok=$ok)")
        return ok
    }

    /**
     * Resolves an app name / package query to the package that
     * launchApp() would launch, or null when nothing matches.
     * 1.4.25-PRO Step 1C (1e): the quick-path open-app speak
     * verifies the post-launch snapshot against this package —
     * launchApp() itself only reports that an intent was fired.
     * The alias map and the fuzzy predicate below MIRROR
     * launchApp() exactly — if either changes, change both.
     */
    fun resolveAppPackage(appNameOrPackage: String): String? {
        val query = appNameOrPackage.trim().lowercase()
        if (query.isEmpty()) return null
        val pm = packageManager

        // Common aliases for popular Indian / global apps
        val aliasMap = mapOf(
            "whatsapp" to "com.whatsapp",
            "youtube" to "com.google.android.youtube",
            "instagram" to "com.instagram.android",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "spotify" to "com.spotify.music",
            "zomato" to "com.application.zomato",
            "swiggy" to "in.swiggy.android",
            "uber" to "com.ubercab",
            "ola" to "com.olacabs.customer",
            "phonepe" to "com.phonepe.app",
            "gpay" to "com.google.android.apps.nbu.paisa.user",
            "paytm" to "net.one97.paytm",
            "settings" to "com.android.settings"
        )

        aliasMap[query]?.let { mappedPkg ->
            if (pm.getLaunchIntentForPackage(mappedPkg) != null) return mappedPkg
        }

        // Search all launchable apps
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)

        return resolveInfos.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().lowercase()
            val pkg = info.activityInfo.packageName.lowercase()
            label == query || label.contains(query) || query.contains(label) || pkg.contains(query)
        }?.activityInfo?.packageName
    }

    /**
     * Finds and launches any installed Android app by fuzzy name or package name.
     * NOTE (1.4.25 Step 1C): the alias map and the fuzzy predicate
     * here mirror resolveAppPackage() exactly — change both together.
     */
    fun launchApp(appNameOrPackage: String): Boolean {
        val query = appNameOrPackage.trim().lowercase()
        if (query.isEmpty()) return false

        val pm = packageManager

        // Common aliases for popular Indian / global apps
        val aliasMap = mapOf(
            "whatsapp" to "com.whatsapp",
            "youtube" to "com.google.android.youtube",
            "instagram" to "com.instagram.android",
            "chrome" to "com.android.chrome",
            "gmail" to "com.google.android.gm",
            "maps" to "com.google.android.apps.maps",
            "spotify" to "com.spotify.music",
            "zomato" to "com.application.zomato",
            "swiggy" to "in.swiggy.android",
            "uber" to "com.ubercab",
            "ola" to "com.olacabs.customer",
            "phonepe" to "com.phonepe.app",
            "gpay" to "com.google.android.apps.nbu.paisa.user",
            "paytm" to "net.one97.paytm",
            "settings" to "com.android.settings"
        )

        aliasMap[query]?.let { mappedPkg ->
            val directIntent = pm.getLaunchIntentForPackage(mappedPkg)
            if (directIntent != null) {
                directIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(directIntent)
                JarvisStateRepository.addLog("Launched app via alias: $appNameOrPackage ($mappedPkg)")
                return true
            }
        }

        // Search all launchable apps
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val resolveInfos = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)

        val matched = resolveInfos.firstOrNull { info ->
            val label = info.loadLabel(pm).toString().lowercase()
            val pkg = info.activityInfo.packageName.lowercase()
            label == query || label.contains(query) || query.contains(label) || pkg.contains(query)
        }

        if (matched != null) {
            val targetPkg = matched.activityInfo.packageName
            val launchIntent = pm.getLaunchIntentForPackage(targetPkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launchIntent)
                JarvisStateRepository.addLog("Launched app: ${matched.loadLabel(pm)} ($targetPkg)")
                return true
            }
        }

        JarvisStateRepository.addLog("Could not find installed app matching: $appNameOrPackage")
        return false
    }

    /**
     * 1.65.0 (Phone Control — hidden display): the launcher
     * activity for [appNameOrPackage] (fuzzy name or package,
     * same alias map as resolveAppPackage/launchApp — change
     * all three together). Null when nothing launchable
     * matches. The helper's `am start --display` path uses the
     * same resolution; this is the app-side (Presentation)
     * equivalent.
     */
    fun resolveLauncherActivity(appNameOrPackage: String): android.content.ComponentName? {
        val pkg = resolveAppPackage(appNameOrPackage) ?: return null
        val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage(pkg)
        }
        val info = packageManager.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)
            .firstOrNull() ?: return null
        return android.content.ComponentName(pkg, info.activityInfo.name)
    }

    /**
     * 1.65.0: launch [appNameOrPackage] ON the virtual display
     * [displayId] (ActivityOptions.setLaunchDisplayId, API 26+).
     * False when the app cannot be resolved or the display does
     * not exist — the caller falls back to the helper's
     * `am start --display` path, never to the main display.
     */
    fun launchAppOnDisplay(appNameOrPackage: String, displayId: Int): Boolean {
        val component = resolveLauncherActivity(appNameOrPackage) ?: return false
        if (displaySize(displayId) == null) {
            JarvisStateRepository.addLog("Launch on display failed: display $displayId does not exist")
            return false
        }
        return runCatching {
            val intent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
                setComponent(component)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val options = ActivityOptions.makeBasic().apply {
                setLaunchDisplayId(displayId)
            }
            startActivity(intent, options.toBundle())
            JarvisStateRepository.addLog("Launched $appNameOrPackage on display $displayId")
            true
        }.onFailure {
            JarvisStateRepository.addLog("Launch on display failed: ${it.message}")
        }.getOrDefault(false)
    }

    /**
     * Hardware & Utility Controls (Flashlight, Volume, Phone Call, Alarm).
     */
    fun toggleFlashlight(enable: Boolean): Boolean {
        return runCatching {
            val camManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            // 1.28.0 (F13): register the torch-state callback once
            // so isFlashlightOn() reflects the system's state
            // (including a user quick-settings toggle).
            if (!torchCallbackRegistered) {
                runCatching {
                    camManager.registerTorchCallback(torchCallback, Handler(Looper.getMainLooper()))
                    torchCallbackRegistered = true
                }
            }
            val cameraId = camManager.cameraIdList.firstOrNull() ?: return false
            camManager.setTorchMode(cameraId, enable)
            JarvisStateRepository.addLog("Flashlight set to: $enable")
            true
        }.getOrDefault(false)
    }

    fun setMediaVolumePercent(percent: Int): Boolean {
        // A-H1: out-of-range volume is rejected, never coerced.
        if (percent !in 0..100) {
            JarvisStateRepository.addLog("Volume rejected: $percent% out of range")
            return false
        }
        return runCatching {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val target = ((percent / 100.0) * max).toInt()
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
            JarvisStateRepository.addLog("Volume set to $percent%")
            true
        }.getOrDefault(false)
    }

    /** Contact-lookup outcome (C-B13): the reason is distinguished,
     *  never collapsed into a bare null. error is null on success. */
    data class ContactLookupResult(
        val number: String?,
        val error: String?
    )

    /** Returns (success, reason): ok | contact_not_found |
     *  contact_ambiguous | permission_denied | dial_failed. A name
     *  that does not resolve is NEVER dialled as a tel: string. */
    fun makePhoneCallWithReason(nameOrNumber: String): Pair<Boolean, String> {
        var number = nameOrNumber.trim()
        if (number.isBlank()) return false to "contact_not_found"
        if (number.any { it.isLetter() }) {
            val lookup = lookupContactNumberDetailed(number)
            if (lookup.number == null) {
                return false to (lookup.error ?: "contact_not_found")
            }
            number = lookup.number
        }
        return try {
            val intent = Intent(Intent.ACTION_CALL).apply {
                data = Uri.parse("tel:$number")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            JarvisStateRepository.addLog("Initiated phone call to $number")
            true to "ok"
        } catch (se: SecurityException) {
            false to "permission_denied"
        } catch (e: Exception) {
            false to "dial_failed"
        }
    }

    /**
     * A-C3 contact matching: EXACT name match wins; otherwise a
     * SUBSTRING match counts only when it is UNIQUE. Zero matches
     * -> contact_not_found; two or more -> contact_ambiguous (the
     * caller must ask for disambiguation, never pick the first).
     * A SecurityException (contacts permission denied) is reported
     * distinctly, never as not-found.
     */
    fun lookupContactNumberDetailed(contactName: String): ContactLookupResult {
        val query = contactName.trim()
        if (query.isBlank()) return ContactLookupResult(null, "contact_not_found")
        return try {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val exact = mutableListOf<String>()
            val partial = mutableListOf<String>()
            contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx) ?: continue
                    val number = cursor.getString(numIdx) ?: continue
                    if (name.equals(query, ignoreCase = true)) {
                        exact.add(number)
                    } else if (name.contains(query, ignoreCase = true)) {
                        partial.add(number)
                    }
                }
            }
            val distinctExact = exact.distinct()
            if (distinctExact.size == 1) return ContactLookupResult(distinctExact[0], null)
            if (distinctExact.size > 1) return ContactLookupResult(null, "contact_ambiguous")
            val distinctPartial = partial.distinct()
            if (distinctPartial.size == 1) return ContactLookupResult(distinctPartial[0], null)
            if (distinctPartial.size > 1) return ContactLookupResult(null, "contact_ambiguous")
            ContactLookupResult(null, "contact_not_found")
        } catch (se: SecurityException) {
            ContactLookupResult(null, "permission_denied")
        } catch (e: Exception) {
            ContactLookupResult(null, "contact_not_found")
        }
    }

    fun setSystemAlarm(hour: Int, minute: Int, label: String): Boolean {
        return runCatching {
            val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                putExtra(AlarmClock.EXTRA_HOUR, hour)
                putExtra(AlarmClock.EXTRA_MINUTES, minute)
                putExtra(AlarmClock.EXTRA_MESSAGE, label)
                putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
            JarvisStateRepository.addLog("Alarm set for $hour:$minute ($label)")
            true
        }.getOrDefault(false)
    }

    /**
     * R3.1: Bitmap-returning screenshot (API 30+), shared by the
     * Base64 vision path below and by LiveScreenWatcher (ML Kit OCR
     * needs a Bitmap, not a JPEG string). The caller OWNS the
     * returned bitmap and must recycle() it. Max dimension 720 px —
     * enough for OCR, small enough for a 1–2 s still cadence.
     * Returns null on API < 30, on capture failure, or when the
     * AccessibilityService is not the active service.
     * 1.65.0: [displayId] scopes the capture (the hidden
     * display's frame for the SoM screenshot). The default keeps
     * the old main-display behaviour exactly. Note: the
     * helper's ImageReader is the primary hidden-display frame
     * source (10 fps); this overload is the fallback when the
     * helper is down but the display still exists.
     */
    suspend fun captureScreenshotBitmap(displayId: Int = Display.DEFAULT_DISPLAY): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    displayId,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            runCatching {
                                val hwBitmap = Bitmap.wrapHardwareBuffer(
                                    screenshot.hardwareBuffer,
                                    screenshot.colorSpace
                                )
                                screenshot.hardwareBuffer.close()
                                if (hwBitmap == null) {
                                    if (cont.isActive) cont.resume(null)
                                    return
                                }
                                val softBitmap = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                hwBitmap.recycle()

                                val maxDim = 720
                                val scale = (maxDim.toFloat() / maxOf(softBitmap.width, softBitmap.height)).coerceAtMost(1f)
                                val scaled = Bitmap.createScaledBitmap(
                                    softBitmap,
                                    (softBitmap.width * scale).toInt().coerceAtLeast(1),
                                    (softBitmap.height * scale).toInt().coerceAtLeast(1),
                                    true
                                )
                                if (scaled != softBitmap) softBitmap.recycle()
                                if (cont.isActive) cont.resume(scaled)
                            }.onFailure {
                                if (cont.isActive) cont.resume(null)
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    /**
     * Captures a live compressed JPEG screenshot (Base64) on Android 11+ (API 30+)
     * so Multimodal AI Vision (Gemini) can see photos, memes, custom game/Flutter UIs, or WebViews.
     * 1.65.0: [displayId] scopes the capture to the hidden display.
     */
    suspend fun captureScreenshotBase64(displayId: Int = Display.DEFAULT_DISPLAY): String? {
        val bitmap = captureScreenshotBitmap(displayId) ?: return null
        return runCatching {
            val baos = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 62, baos)
            bitmap.recycle()
            val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            JarvisStateRepository.addLog("Captured live screen vision frame (${b64.length / 1024} KB)")
            b64
        }.onFailure {
            runCatching { bitmap.recycle() }
        }.getOrNull()
    }

    /**
     * Opens an http(s) URL directly. A-C4 hardening: ANY other
     * scheme (upi:/tel:/sms:/intent:/javascript:/file:/...) is
     * blocked here, even if a caller bypassed the engine gate —
     * this function no longer opens deep links at all.
     */
    /**
     * 1.32.0 (BRW-2): a thin wrapper over [BrowserUrlOpener] —
     * the ACTION_VIEW logic lives there now (context-level, so
     * callers that need no Accessibility use it directly). A
     * bare domain ("google.com") is still normalised to
     * "https://google.com" first, as before.
     */
    fun openUrlOrDeepLink(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        val formatted = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val scheme = formatted.substringBefore("://").lowercase()
        if (scheme != "http" && scheme != "https") {
            JarvisStateRepository.addLog("URL blocked: non-http(s) scheme '$scheme'")
            return false
        }
        val ok = BrowserUrlOpener.openUrl(this, formatted)
        if (ok) JarvisStateRepository.addLog("Opened URL/DeepLink: $formatted")
        return ok
    }

    /**
     * Launches YouTube directly into search results for the given query so Jarvis can play a song/video in 1 tap.
     */
    fun searchYouTube(query: String): Boolean {
        return runCatching {
            val intent = Intent(Intent.ACTION_SEARCH).apply {
                setPackage("com.google.android.youtube")
                putExtra("query", query)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(packageManager) != null) {
                startActivity(intent)
            } else {
                val webIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(query)}")
                ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                startActivity(webIntent)
            }
            JarvisStateRepository.addLog("Opened YouTube search for: $query")
            true
        }.getOrDefault(false)
    }

    /**
     * Finds the first video result on a YouTube search-results screen.
     * Heuristic (YouTube UI changes, so this is best-effort, never a
     * blind tap): first clickable element below the search bar whose
     * row is tall/wide like a video thumbnail row, with a real title,
     * and not a chip/button like Search/Filter/Shorts/Home. Returns
     * null when no such row is found, so the caller can fall back to
     * asking the user instead of tapping the wrong thing.
     */
    suspend fun findFirstYouTubeVideo(): ScreenElement? {
        repeat(3) { attempt ->
            val snapshot = captureScreenSnapshot()
            val candidates = snapshot.elements.filter { el ->
                el.isClickable &&
                    el.centerY > 260 &&
                    el.bounds.height() > 110 &&
                    el.bounds.width() > 200 &&
                    (el.text.isNotBlank() || el.contentDesc.isNotBlank())
            }
            val skipWords = listOf(
                "search", "filter", "shorts", "home", "subscriptions",
                "library", "create", "you", "sign in", "voice search"
            )
            val picked = candidates.firstOrNull { el ->
                val label = "${el.text} ${el.contentDesc}".lowercase()
                skipWords.none { label.contains(it) }
            }
            if (picked != null) {
                JarvisStateRepository.addLog(
                    "First YouTube video found: '${picked.text.ifBlank { picked.contentDesc }}'"
                )
                return picked
            }
            if (attempt < 2) kotlinx.coroutines.delay(1800L)
        }
        return null
    }

    /**
     * Opens a WhatsApp chat for a contact/number and taps Send for the
     * given message. Contact names resolve through the phone book;
     * numbers go straight to wa.me. Returns false when the Send button
     * is not found — the chat stays open with the message prefilled,
     * so the user can tap Send themselves instead of losing the draft.
     * Callers must confirm with the user BEFORE invoking this: a sent
     * WhatsApp message cannot be unsent reliably.
     */
    suspend fun sendWhatsAppMessage(contactOrNumber: String, message: String): Boolean {
        if (message.isBlank()) return false
        // A-C3: an ambiguous name fails here — never send to the
        // first substring match, never fall back to another contact.
        var target = contactOrNumber.trim()
        if (target.any { it.isLetter() }) {
            val lookup = lookupContactNumberDetailed(target)
            if (lookup.number == null) {
                JarvisStateRepository.addLog(
                    "WhatsApp send failed: contact '$contactOrNumber' lookup=${lookup.error}"
                )
                return false
            }
            target = lookup.number
        }
        val digits = target.filter { it.isDigit() }.let {
            if (it.length > 10 && it.startsWith("91")) it.drop(2) else it
        }
        if (digits.length < 7) {
            JarvisStateRepository.addLog("WhatsApp send failed: contact '$contactOrNumber' not found in phone book")
            return false
        }
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://wa.me/91$digits?text=${Uri.encode(message)}")
        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        runCatching { startActivity(intent) }.onFailure { return false }
        // 1.4.7 (B): no blind 3000ms wait — the send-button poll
        // below re-snapshots itself (3 x 1800ms).
        repeat(3) { attempt ->
            val snapshot = captureScreenSnapshot()
            val sendButton = snapshot.elements.firstOrNull { el ->
                el.isClickable &&
                    (el.contentDesc.lowercase().contains("send") ||
                        el.viewId.lowercase().contains("send"))
            }
            if (sendButton != null) {
                val ok = tapNode(sendButton.id)
                JarvisStateRepository.addLog("WhatsApp message to $digits: send tapped=$ok")
                return ok
            }
            if (attempt < 2) kotlinx.coroutines.delay(1800L)
        }
        JarvisStateRepository.addLog("WhatsApp chat opened for $digits, Send button not found — message prefilled only")
        return false
    }

    /**
     * Controls background media playback (Spotify, YouTube Music, etc.) without switching apps.
     */
    fun controlMediaPlayback(command: String): Boolean {
        return runCatching {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val keyCode = when (command.uppercase()) {
                "NEXT" -> KeyEvent.KEYCODE_MEDIA_NEXT
                "PREVIOUS", "PREV" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                "PAUSE" -> KeyEvent.KEYCODE_MEDIA_PAUSE
                "PLAY" -> KeyEvent.KEYCODE_MEDIA_PLAY
                else -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            }
            val now = SystemClock.uptimeMillis()
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
            audio.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
            JarvisStateRepository.addLog("Dispatched Media Control: $command")
            true
        }.getOrDefault(false)
    }

    /**
     * 1.4.25-PRO Step 1B (1f): live music-active state, same
     * AudioManager access path as controlMediaPlayback — no new
     * permission. Observation only: it never starts, stops, or
     * changes playback. False on any error (unknown state reads
     * as "not playing", which callers treat as unverified, never
     * as a success).
     */
    fun isMusicActive(): Boolean {
        return runCatching {
            val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            audio.isMusicActive
        }.getOrDefault(false)
    }

    /**
     * Copies text to the Android system clipboard.
     */
    fun copyToClipboard(text: String): Boolean {
        return runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("JarvisClip", text))
            JarvisStateRepository.addLog("Copied text to clipboard (${text.take(30)})")
            true
        }.getOrDefault(false)
    }

    /**
     * 1.28.4 (G1) — Reads the Android system clipboard (foreground
     * only: Android 12+ blocks silent background reads, and
     * Android 13+ shows the system "pasted from clipboard" toast
     * — that is the platform, not a bug). Returns the plain text,
     * or null when the clipboard is empty, has no text, or cannot
     * be read. The text is NEVER logged or spoken back in full —
     * it can be a password or an OTP; only its length is recorded.
     */
    fun pasteFromClipboard(): String? {
        return runCatching {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            if (!cm.hasPrimaryClip()) return@runCatching null
            val clip = cm.primaryClip ?: return@runCatching null
            if (clip.itemCount == 0) return@runCatching null
            val text = clip.getItemAt(0)?.coerceToText(this)?.toString()
            if (text.isNullOrBlank()) {
                null
            } else {
                JarvisStateRepository.addLog("Clipboard se padha (${text.length} chars)")
                text
            }
        }.getOrNull()
    }
}
