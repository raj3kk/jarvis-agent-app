package com.jarvis.autonomous.ui

import android.view.Choreographer
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.android.filament.utils.ModelViewer
import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.JarvisStateRepository
import com.jarvis.autonomous.data.PlaybackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import kotlin.random.Random

/**
 * 1.68.0 — the 3D Jarvis character (Google Filament 1.75.1 +
 * gltfio + filament-utils, Apache-2.0).
 *
 * Renders the bundled GLB (`jarvis_3d.glb`, ~1 MB, the navy/gold
 * character approved 2026-12-11) in the same 150×175 dp box the 2D
 * persona used, with the same ring + pulse + label + tap behaviour.
 * Clip wiring comes from [Jarvis3dClipResolver] (pure, tested):
 * IDLE loop + periodic Blink overlay, SPEAKING (true playback) →
 * Speak loop, Wave once on the first greeting turn, Bow on task
 * completion (EXECUTING_STEP → IDLE). Cross-fade ~300 ms between
 * clips, never a hard cut mid-gesture.
 *
 * Lifecycle: one Filament engine per component lifetime (owned by
 * [ModelViewer]); rendering pauses when the Command tab is left
 * (composition disposes → the frame callback stops; the surface
 * detach listener inside ModelViewer destroys the engine — this
 * file deliberately does NOT call `destroy()` a second time, a
 * double destroy risks a native crash). GLB load runs on
 * Dispatchers.IO; the render callback is the standard Choreographer
 * pattern from the Filament samples.
 *
 * Fallback (hard rule): any load/init failure renders the 2D
 * persona ([JarvisPersonaAvatar]) in the same box — never a blank
 * box, never a crash. The fallback is silent in the UI but writes
 * one diagnostic line (`addDiagnostic("3d", "GLB_FALLBACK", …)`).
 * The next Command-tab entry retries the load (a fresh composition
 * is a fresh attempt).
 */
private enum class Jarvis3dLoadState { LOADING, LIVE, FALLBACK }

/** Per-component animation driver (plain class — no Compose). */
private class Jarvis3dDriver {
    @Volatile var viewer: ModelViewer? = null
    @Volatile var targetBase: Jarvis3dClip = Jarvis3dClip.IDLE
    private var clipIndex: Map<Jarvis3dClip, Int> = emptyMap()
    private var clipDuration: Map<Jarvis3dClip, Float> = emptyMap()
    private var active: Jarvis3dClip = Jarvis3dClip.IDLE
    private var activeStartNanos: Long = 0L
    private var previous: Jarvis3dClip? = null
    private var previousTimeSec: Float = 0f
    private var fadeStartNanos: Long = 0L
    private var nextBlinkNanos: Long = 0L
    private var hasWaved: Boolean = false
    private var lastState: AgentRunState = AgentRunState.IDLE
    /** Set by the component factory when ModelViewer init fails. */
    var viewerInitFailed: Boolean = false

    fun indexClips() {
        val animator = viewer?.animator ?: return
        val idx = HashMap<Jarvis3dClip, Int>()
        val dur = HashMap<Jarvis3dClip, Float>()
        for (i in 0 until animator.animationCount) {
            val clip = Jarvis3dClip.byGlbName(animator.getAnimationName(i)) ?: continue
            idx[clip] = i
            dur[clip] = animator.getAnimationDuration(i)
        }
        clipIndex = idx
        clipDuration = dur
        // The GLB is specified to carry all five clips; a missing
        // clip is a data defect, never a crash — the driver simply
        // never selects it (missing → fall back to Idle below).
        if (Jarvis3dClip.IDLE !in idx) {
            // No Idle clip at all: nothing sensible to play.
            clipIndex = emptyMap()
        }
    }

    fun onStateChanged(newState: AgentRunState, playbackState: PlaybackState) {
        targetBase = Jarvis3dClipResolver.baseClip(newState, playbackState)
        if (Jarvis3dClipResolver.shouldWave(lastState, newState, hasWaved)) {
            hasWaved = true
            playOneShot(Jarvis3dClip.WAVE)
        } else if (Jarvis3dClipResolver.shouldBow(lastState, newState)) {
            playOneShot(Jarvis3dClip.BOW)
        }
        lastState = newState
    }

    private fun playOneShot(clip: Jarvis3dClip) {
        if (clip !in clipIndex) return
        startClip(clip)
    }

    private fun startClip(clip: Jarvis3dClip, nowNanos: Long = System.nanoTime()) {
        if (clip == active) return
        previous = active
        previousTimeSec = clipTimeSec(active, nowNanos)
        active = clip
        activeStartNanos = nowNanos
        fadeStartNanos = nowNanos
    }

    private fun clipTimeSec(clip: Jarvis3dClip, nowNanos: Long): Float {
        if (clip != active) return 0f
        val elapsed = (nowNanos - activeStartNanos).toDouble() / 1_000_000_000
        val duration = clipDuration[clip]?.toDouble() ?: 0.0
        return if (clip.loop && duration > 0.0) (elapsed % duration).toFloat()
        else elapsed.toFloat()
    }

    /** One Choreographer frame: advance the clip state, then render. */
    fun frame(nowNanos: Long) {
        val v = viewer ?: return
        val animator = v.animator ?: return
        if (clipIndex.isEmpty()) {
            v.render(nowNanos)
            return
        }
        // One-shot finished → back to the base clip.
        if (!active.loop) {
            val duration = clipDuration[active]?.toDouble() ?: 0.0
            val elapsed = (nowNanos - activeStartNanos).toDouble() / 1_000_000_000
            if (duration > 0.0 && elapsed >= duration) {
                val finished = active
                startClip(targetBase, nowNanos)
                if (finished == Jarvis3dClip.BLINK) {
                    nextBlinkNanos = nowNanos +
                        Jarvis3dClipResolver.nextBlinkDelayMs(Random.nextDouble()) * 1_000_000L
                }
            }
        } else if (active != targetBase) {
            // Base clip changed (e.g. IDLE → SPEAK) — switch, with
            // a cross-fade. One-shots are never interrupted by a
            // base change (they finish first, then the base applies).
            startClip(targetBase, nowNanos)
        }
        // Periodic blink overlay over a looping base clip.
        if (active.loop && nextBlinkNanos == 0L) {
            nextBlinkNanos = nowNanos +
                Jarvis3dClipResolver.nextBlinkDelayMs(Random.nextDouble()) * 1_000_000L
        }
        if (active.loop && Jarvis3dClip.BLINK in clipIndex && nowNanos >= nextBlinkNanos) {
            startClip(Jarvis3dClip.BLINK, nowNanos)
        }
        val idx = clipIndex[active] ?: clipIndex[Jarvis3dClip.IDLE] ?: return
        val timeSec = clipTimeSec(active, nowNanos)
        animator.applyAnimation(idx, timeSec)
        val prev = previous
        if (prev != null && prev != active) {
            val fadeMs = Jarvis3dClipResolver.CROSS_FADE_MS
            val alpha = ((nowNanos - fadeStartNanos).toDouble() / (fadeMs * 1_000_000.0))
                .coerceIn(0.0, 1.0).toFloat()
            val prevIdx = clipIndex[prev]
            if (prevIdx != null && alpha < 1f) {
                animator.applyCrossFade(prevIdx, previousTimeSec, alpha)
            } else {
                previous = null
            }
        }
        animator.updateBoneMatrices()
        v.render(nowNanos)
    }
}

@Composable
fun Jarvis3DCharacter(
    state: AgentRunState,
    playbackState: PlaybackState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var loadState by remember { mutableStateOf(Jarvis3dLoadState.LOADING) }
    val driver = remember { Jarvis3dDriver() }
    val frameCallback = remember {
        object : Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                if (loadState != Jarvis3dLoadState.LIVE) return
                runCatching { driver.frame(frameTimeNanos) }
                if (loadState == Jarvis3dLoadState.LIVE) {
                    Choreographer.getInstance().postFrameCallback(this)
                }
            }
        }
    }

    // State → clip wiring (same state machine as the persona ring).
    LaunchedEffect(state, playbackState) {
        driver.onStateChanged(state, playbackState)
    }

    DisposableEffect(Unit) {
        Choreographer.getInstance().postFrameCallback(frameCallback)
        onDispose {
            Choreographer.getInstance().removeFrameCallback(frameCallback)
            // No viewer.destroy() here: ModelViewer's own surface
            // detach listener destroys the engine when the
            // SurfaceView leaves the window (a second destroy
            // risks a native crash). The callback stop above is
            // what pauses rendering when the tab is left.
        }
    }

    if (loadState != Jarvis3dLoadState.LIVE) {
        // LOADING (GLB parsing — 2D persona + pulse, never blank)
        // and FALLBACK (GLB/init failure — 2D persona, ring +
        // pulse, diagnostic logged). Same box, same tap.
        JarvisPersonaAvatar(state = state, onClick = onClick, playbackState = playbackState)
        return
    }

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val ringColor by androidx.compose.animation.animateColorAsState(
            targetValue = personaRingColor(state, playbackState),
            label = "persona_ring_3d"
        )
        val pulse = rememberPersonaPulseScale(state, playbackState)
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(width = 150.dp, height = 175.dp)
                .scale(pulse)
                .shadow(28.dp, RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
                .background(JarvisTheme.AureonMaroon)
                .border(3.dp, ringColor, RoundedCornerShape(28.dp))
                .clickable { onClick() }
        ) {
            AndroidView(
                factory = { ctx ->
                    SurfaceView(ctx).also { surfaceView ->
                        // No orbit manipulator: the avatar tap
                        // (start voice / stop task) must keep
                        // working — a gesture detector would
                        // swallow it. The camera is set once
                        // after the GLB loads (see below). A
                        // null viewer is recorded, not acted on
                        // here (no state writes during
                        // composition) — the load effect below
                        // turns it into FALLBACK + diagnostic.
                        val viewer = runCatching {
                            ModelViewer(surfaceView, manipulator = null)
                        }.getOrNull()
                        if (viewer == null) {
                            driver.viewerInitFailed = true
                        } else {
                            driver.viewer = viewer
                        }
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = personaLabelText(state, playbackState),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = JarvisTheme.DisplayFont,
            color = JarvisTheme.Ink
        )
    }

    // GLB load (once per composition): bytes on IO, Filament calls
    // on Main (the sample pattern — loadModelGlb is a scene call).
    LaunchedEffect(Unit) {
        val viewer = driver.viewer
        if (viewer == null) {
            if (driver.viewerInitFailed) {
                JarvisStateRepository.addDiagnostic(
                    "3d", "GLB_FALLBACK", "ModelViewer init failed"
                )
            }
            loadState = Jarvis3dLoadState.FALLBACK
            return@LaunchedEffect
        }
        val bytes = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open("jarvis_3d.glb").use { it.readBytes() }
            }.getOrNull()
        }
        if (bytes == null || bytes.isEmpty()) {
            JarvisStateRepository.addDiagnostic(
                "3d", "GLB_FALLBACK", "jarvis_3d.glb asset missing/empty"
            )
            loadState = Jarvis3dLoadState.FALLBACK
            return@LaunchedEffect
        }
        val ok = runCatching {
            val buffer: ByteBuffer = ByteBuffer.allocateDirect(bytes.size).apply {
                put(bytes)
                rewind()
            }
            viewer.autoPlayAnimations = false
            viewer.loadModelGlb(buffer)
            viewer.transformToUnitCube()
            // Fixed camera (no orbit manipulator): in front of the
            // unit-cube centre (0,0,-4), close enough that the
            // character fills the 150×175 box.
            viewer.camera.lookAt(0.0, 0.2, -0.5, 0.0, 0.0, -4.0, 0.0, 1.0, 0.0)
            driver.indexClips()
        }.isSuccess
        if (!ok) {
            JarvisStateRepository.addDiagnostic(
                "3d", "GLB_FALLBACK", "loadModelGlb/transform failed"
            )
            loadState = Jarvis3dLoadState.FALLBACK
            return@LaunchedEffect
        }
        loadState = Jarvis3dLoadState.LIVE
        Choreographer.getInstance().postFrameCallback(frameCallback)
    }
}
