package com.jarvis.autonomous.agent

import android.graphics.Bitmap
import android.view.Display
import com.jarvis.autonomous.service.JarvisAccessibilityService
import com.jarvis.autonomous.service.ScreenSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 2.3.7 L2: GameLoop ka asal caller (2.3.6 me caller 0 tha).
 * Poora loop: a11y screenshot capture (64x36 gray, engine wala
 * hi rasta) -> decide (hook deta hai: goal+kadam -> ek-line
 * action, GameLoopPolicy.parseAction format) -> paisa hit-label
 * gate har point par -> act (tap/swipe/multiGesture/
 * joystickReactive236 asal a11y dispatch) -> frame-diff verify
 * (GameLoop ke andar). STOP: bandKaro() ek-tap API + StopSignal
 * dono har phase me check; chalta gesture dispatch ke baad
 * cancel nahi hota (Android seema), agla kadam pakka rukta hai.
 * Sensitive point par act KABHI nahi — confirm bypass yahan
 * hai hi nahi; 3 baar sensitive aaye to loop sach ruk jata hai.
 */
object GameLoopRunner237 {

    private val running = AtomicBoolean(false)
    private val stopFlag = AtomicBoolean(false)
    @Volatile private var job: Job? = null
    @Volatile private var sensitiveRuke = 0

    fun isRunning(): Boolean = running.get()

    /** Ek-tap band: UI button / STOP shabd dono yahi bulayein.
     * Idempotent; sach line wapas. */
    fun bandKaro(): String {
        stopFlag.set(true)
        job?.cancel()
        return if (running.get()) "Game band kar diya bhai."
        else "Game chal hi nahi raha tha bhai."
    }

    /**
     * Ek-line hook se shuru. decide: (goal, kadam) -> action line
     * ("tap 500 600" aadi) ya "done"/"stuck"/null.
     * onLine: har kadam + antim sach line (bolna/dikhana hook ka).
     * Pehle se chal raha ho to dusra loop nahi khulta.
     */
    fun shuru(
        scope: CoroutineScope,
        goal: String,
        decide: suspend (goal: String, kadam: Int) -> String?,
        onLine: (String) -> Unit,
    ): String {
        if (!running.compareAndSet(false, true)) {
            return "Game pehle se chal raha hai bhai — pehle band karo."
        }
        stopFlag.set(false)
        sensitiveRuke = 0
        onLine(GameLoopPolicy.REFLEX_SACH)
        job = scope.launch {
            try {
                val loop = GameLoop(
                    captureGray = { captureGray() },
                    decide = { kadam -> decide(goal, kadam) },
                    act = { action -> act(action, onLine) },
                    isStopped = {
                        stopFlag.get() || StopSignal.isStopped()
                    },
                    onKadam = onLine,
                )
                onLine(loop.run().sach)
            } finally {
                // M8: purana finally naye loop ko na mare —
                // sirf apna job ho tabhi saaf karo.
                if (job === currentCoroutineContext()[Job]) {
                    running.set(false)
                    job = null
                }
            }
        }
        return "Game shuru bhai — band karna ho to ek tap/STOP."
    }

    /** Engine wala hi capture rasta (JarvisAgentEngine
     * captureGray236): a11y takeScreenshot -> 64x36 gray. */
    private suspend fun captureGray(): IntArray? = runCatching {
        val acc = JarvisAccessibilityService.instance
            ?: return@runCatching null
        val bmp = acc.captureScreenshotBitmap() ?: return@runCatching null
        val small = Bitmap.createScaledBitmap(bmp, 64, 36, true)
        val px = IntArray(64 * 36)
        small.getPixels(px, 0, 64, 0, 0, 64, 36)
        if (small !== bmp) small.recycle()
        bmp.recycle()
        FrameDiffPolicy.toGray(px)
    }.getOrNull()

    /** Hit-label paisa gate: har point ke neeche ka sabse chhota
     * label (LiveHaathPolicy.hitLabel236, engine jaisa) +
     * payment prompt. Sensitive = true. */
    internal fun sensitiveHai(
        snap: ScreenSnapshot?, pointsPx: List<Pair<Int, Int>>,
    ): Boolean {
        // B3 fail-closed: snapshot na mile = jaanch nahi hui
        // = sensitive mano, tap dispatch kabhi nahi.
        if (snap == null) return true
        if (snap.hasSensitivePaymentPrompt) return true
        return pointsPx.any { (px, py) ->
            val hit = LiveHaathPolicy.hitLabel236(
                snap.elements
                    .filter { px in it.bounds.left..it.bounds.right &&
                        py in it.bounds.top..it.bounds.bottom }
                    .map { (it.text.ifBlank { it.contentDesc }) to
                        it.bounds.width().toLong() *
                        it.bounds.height() })
            LiveHaathPolicy.sensitiveLabel(hit)
        }
    }

    private suspend fun act(
        raw: String, onLine: (String) -> Unit,
    ): Boolean {
        val action = GameLoopPolicy.parseAction(raw) ?: run {
            onLine("Game kadam samajh nahi aaya bhai ($raw) — tap nahi lagaya.")
            return false
        }
        if (action is GameLoopPolicy.GameAction.Wait) {
            delay(1000)
            return true
        }
        val acc = JarvisAccessibilityService.instance ?: run {
            onLine("Accessibility band hai bhai — game kadam nahi lagega.")
            stopFlag.set(true)
            return false
        }
        val size = acc.displaySize(Display.DEFAULT_DISPLAY) ?: return false
        fun px(p: Pair<Int, Int>) =
            LiveHaathPolicy.toPx(p.first, size.first) to
                LiveHaathPolicy.toPx(p.second, size.second)
        val pointsPx = GameLoopPolicy.pointsOf(action).map(::px)
        if (pointsPx.any { it.first < 0 || it.second < 0 }) {
            onLine("Game coord screen ke bahar hai bhai — tap nahi lagaya.")
            return false
        }
        val snap = runCatching { acc.captureScreenSnapshot() }.getOrNull()
        // Checker C-M2: swipe/joystick beech sample bhi
        // sensitive jaanch me (sirf endpoints nahi).
        val sensitivePoints248 =
            if (pointsPx.size == 2 &&
                (action is GameLoopPolicy.GameAction.Swipe ||
                    action is
                        GameLoopPolicy.GameAction.Joystick))
                GesturePlanPolicy.segmentSample248(
                    pointsPx[0].first, pointsPx[0].second,
                    pointsPx[1].first, pointsPx[1].second)
            else pointsPx
        if (sensitiveHai(snap, sensitivePoints248)) {
            sensitiveRuke++
            onLine("Paisa/sensitive jagah dikhi bhai — game tap " +
                "nahi lagaya ($sensitiveRuke/3).")
            if (sensitiveRuke >= 3) stopFlag.set(true)
            return false
        }
        if (stopFlag.get() || StopSignal.isStopped()) return false
        val laga = when (action) {
            is GameLoopPolicy.GameAction.Tap ->
                acc.tapCoordinates(pointsPx[0].first, pointsPx[0].second)
            is GameLoopPolicy.GameAction.Swipe ->
                acc.swipeCoordinates(pointsPx[0].first, pointsPx[0].second,
                    pointsPx[1].first, pointsPx[1].second,
                    LiveHaathPolicy.swipeDurationMs(action.ms.toInt()))
            is GameLoopPolicy.GameAction.MultiTap ->
                acc.multiGesture(pointsPx.map {
                    Triple(listOf(it), 0L, action.holdMs)
                })
            is GameLoopPolicy.GameAction.Joystick ->
                acc.joystickReactive236(
                    pointsPx[0].first, pointsPx[0].second,
                    pointsPx[1].first, pointsPx[1].second,
                    action.holdMs)
            else -> false
        }
        // Safal kadam par sensitive ginati reset — pure
        // session me 3 cumulative par loop band nahi.
        if (laga) sensitiveRuke = 0
        return laga
    }
}
