package com.jarvis.autonomous.ui.overlay

import android.content.Context
import com.jarvis.autonomous.R
import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.PlaybackState

/**
 * 1.68.0 — HUD 3D frames: pre-rendered frame sequences from the
 * same approved GLB as the Command-tab character
 * (`jarvis_3d.glb`), downscaled to HUD size and bundled as
 * drawables (38 frames, ~96 KB total — the full 168-frame set is
 * NOT bundled, only the HUD-sized sequences the pill needs).
 *
 * Source frames (`~/workspace/3d-preview/frames/`, 500×654 renders)
 * carry baked-in title/caption text; the bundled frames are a
 * deliberate square head-and-shoulders crop (x 100–400, y 120–420)
 * that cuts the text away and fixes the preview render's leg-crop
 * (the legs cropped at the shins there — the HUD circle is small,
 * so head-and-shoulders is the framing, not an accident).
 *
 * The frames replace the emoji circle ONLY. Drag, collapsed
 * FLAG_NOT_FOCUSABLE, the panel, the status-label truthfulness and
 * the stop button do not change. If a frame set fails to load, the
 * circle falls back to the current emoji — never a blank circle.
 * No Filament surface inside the HUD (that stays the fallback if
 * frames prove too stiff on the phone — §1.5).
 */
object Hud3dFrames {
    /** Frame cadence (~12 fps, matching the preview render). */
    const val FRAME_INTERVAL_MS: Long = 83L

    /** Blink overlay cadence: a blink cycle every ~4–6 s. */
    const val BLINK_EVERY_MIN_MS: Long = 4_000L
    const val BLINK_EVERY_MAX_MS: Long = 6_000L

    val IDLE: List<Int> = listOf(
        R.drawable.hud3d_idle_00, R.drawable.hud3d_idle_01,
        R.drawable.hud3d_idle_02, R.drawable.hud3d_idle_03,
        R.drawable.hud3d_idle_04, R.drawable.hud3d_idle_05,
        R.drawable.hud3d_idle_06, R.drawable.hud3d_idle_07
    )
    val BLINK: List<Int> = listOf(
        R.drawable.hud3d_blink_00, R.drawable.hud3d_blink_01,
        R.drawable.hud3d_blink_02, R.drawable.hud3d_blink_03,
        R.drawable.hud3d_blink_04, R.drawable.hud3d_blink_05
    )
    val SPEAK: List<Int> = listOf(
        R.drawable.hud3d_speak_00, R.drawable.hud3d_speak_01,
        R.drawable.hud3d_speak_02, R.drawable.hud3d_speak_03,
        R.drawable.hud3d_speak_04, R.drawable.hud3d_speak_05,
        R.drawable.hud3d_speak_06, R.drawable.hud3d_speak_07
    )
    val WAVE: List<Int> = listOf(
        R.drawable.hud3d_wave_00, R.drawable.hud3d_wave_01,
        R.drawable.hud3d_wave_02, R.drawable.hud3d_wave_03,
        R.drawable.hud3d_wave_04, R.drawable.hud3d_wave_05,
        R.drawable.hud3d_wave_06, R.drawable.hud3d_wave_07
    )
    val BOW: List<Int> = listOf(
        R.drawable.hud3d_bow_00, R.drawable.hud3d_bow_01,
        R.drawable.hud3d_bow_02, R.drawable.hud3d_bow_03,
        R.drawable.hud3d_bow_04, R.drawable.hud3d_bow_05,
        R.drawable.hud3d_bow_06, R.drawable.hud3d_bow_07
    )

    /** The looping base set for a steady state (same rule as the
     *  3D character: true playback SPEAKING → speak, else idle —
     *  listening / thinking / working are the idle set at a slower
     *  cadence, never an invented clip). */
    fun baseFrames(state: AgentRunState, playback: PlaybackState): List<Int> =
        if (playback == PlaybackState.SPEAKING) SPEAK else IDLE

    /** True when the bundled frames are present (one probe per set
     *  is enough — they ship or fail together). */
    fun available(context: Context): Boolean {
        val pkg = context.packageName
        return context.resources.getIdentifier("hud3d_idle_00", "drawable", pkg) != 0 &&
            context.resources.getIdentifier("hud3d_speak_00", "drawable", pkg) != 0 &&
            context.resources.getIdentifier("hud3d_blink_00", "drawable", pkg) != 0
    }
}
