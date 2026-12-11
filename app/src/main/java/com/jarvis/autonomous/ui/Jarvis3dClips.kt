package com.jarvis.autonomous.ui

import com.jarvis.autonomous.data.AgentRunState
import com.jarvis.autonomous.data.PlaybackState

/**
 * 1.68.0 — 3D character clip resolution (pure Kotlin, no Android,
 * no Filament — so the kotlinc+JUnit harness can test it).
 *
 * The GLB (`jarvis_3d.glb`, bundled asset) carries exactly five
 * named animation clips: Blink, Bow, Idle, Speak, Wave. This file
 * is the ONLY place that maps live machine state onto those clips —
 * [Jarvis3DCharacter] drives the Filament Animator from what this
 * returns, and never invents a clip (there is no "listening" or
 * "thinking" clip — those states are the Idle clip, same as the
 * persona ring's state machine).
 *
 * Rules (spec §1.2):
 * - SPEAKING is true playback [PlaybackState.SPEAKING], never
 *   [AgentRunState.SPEAKING] (WAVE-2 rule, same as the ring) — the
 *   mouth opens only while audio really plays.
 * - IDLE / LISTENING / THINKING / EXECUTING_STEP / PREPARING /
 *   WAITING_USER_REPLY all resolve to the Idle clip (breathing).
 * - Blink is an overlay, not a base clip: the component plays it
 *   periodically (every ~4–6 s) over whatever base clip is running.
 * - Wave and Bow are one-shot gestures, decided by TRANSITIONS,
 *   not by steady state: Wave on the first turn of a session
 *   (greeting, once — [shouldWave]); Bow on task completion
 *   ([shouldBow] — the EXECUTING_STEP → IDLE transition, i.e. a
 *   task ran and finished; never on every reply).
 */
enum class Jarvis3dClip(val glbName: String, val loop: Boolean) {
    IDLE("Idle", loop = true),
    SPEAK("Speak", loop = true),
    BLINK("Blink", loop = false),
    WAVE("Wave", loop = false),
    BOW("Bow", loop = false);

    companion object {
        fun byGlbName(name: String): Jarvis3dClip? =
            entries.firstOrNull { it.glbName.equals(name, ignoreCase = true) }
    }
}

object Jarvis3dClipResolver {
    /**
     * The looping base clip for a steady (agent, playback) pair.
     * Blink / Wave / Bow are never returned here — they are
     * overlays / one-shots layered on top by the component.
     */
    fun baseClip(agentState: AgentRunState, playbackState: PlaybackState): Jarvis3dClip =
        if (playbackState == PlaybackState.SPEAKING) Jarvis3dClip.SPEAK
        else Jarvis3dClip.IDLE

    /**
     * Wave on greeting: the first LISTENING of a session, once.
     * [alreadyWaved] is the component's per-session flag (reset
     * when the component is created — a new Command-tab entry is
     * a new session for this purpose).
     */
    fun shouldWave(
        previousState: AgentRunState,
        newState: AgentRunState,
        alreadyWaved: Boolean
    ): Boolean =
        !alreadyWaved && previousState == AgentRunState.IDLE &&
            newState == AgentRunState.LISTENING

    /**
     * Bow on task completion: a task ran (EXECUTING_STEP) and the
     * engine came back to IDLE. A plain reply (THINKING → IDLE,
     * SPEAKING → IDLE) never bows — "thank you" turns that ran a
     * task are the only ones that do.
     */
    fun shouldBow(
        previousState: AgentRunState,
        newState: AgentRunState
    ): Boolean =
        previousState == AgentRunState.EXECUTING_STEP &&
            newState == AgentRunState.IDLE

    /** Next blink delay in ms — 4–6 s, never a fixed metronome stare. */
    fun nextBlinkDelayMs(random01: Double): Long =
        4_000L + (random01.coerceIn(0.0, 1.0) * 2_000L).toLong()

    /** Cross-fade length between clips (~300 ms, spec §1.2). */
    const val CROSS_FADE_MS: Long = 300L
}
