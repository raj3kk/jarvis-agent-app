package com.jarvis.autonomous.voice

/**
 * 1.36.3-PRO: pure TTS listen gate — the hard restriction the user
 * ordered ("khud ka voice nhi sunne restriction lga do").
 *
 * The mic/recognizer is SUSPENDED while Jarvis speaks, and stays
 * suspended for a short tail gate after the speak ends, before
 * listening resumes. SpeexDSP AEC remains the second layer for
 * the listening window; the E1–E8 fingerprint gate remains the
 * third layer.
 *
 * Zero Android imports: the state machine is fully JVM-testable
 * (see TtsListenGateTest). The manager ([AlwaysOnMicManager])
 * owns the speaking flag and the session lifecycle; this class
 * owns ONLY the tail-window arithmetic, so the gate decision is
 * provable without a device.
 *
 * Semantics (all times are epoch ms, supplied by the caller so
 * tests are deterministic):
 * - [onSpeakStart]: a speak began — suspended until the speak
 *   ends. A speak starting inside the tail gate restarts the
 *   gate when it ends (the end stamp is re-written).
 * - [onSpeakEnd]: the speak ended — suspended until
 *   `nowMs + TTS_TAIL_GATE_MS`.
 * - [isSuspended]: true while speaking, or while inside the
 *   tail gate after a speak end. At exactly `end + gate` the
 *   gate is over (half-open interval).
 * - [delayUntilResumeMs]: -1 while speaking (no resume time
 *   exists yet); otherwise the ms until the gate ends, 0 once
 *   the gate has passed.
 *
 * Why 500 ms: `speakAndWait` returns only after the AudioTrack
 * marker at the last frame, so the playback buffer is drained;
 * what remains is physical speaker decay + room echo (typically
 * < 300 ms) plus recognizer session-start lag. 500 ms is
 * conservative. If the loop still fires on the phone, raise the
 * gate — the MIC_TAIL_GATE / MIC_RESUMED diagnostics will show
 * it.
 */
class TtsListenGate(
    private val tailGateMs: Long = TTS_TAIL_GATE_MS,
) {
    companion object {
        /** Tail gate after a speak ends before listening resumes. */
        const val TTS_TAIL_GATE_MS: Long = 500L
    }

    private var speakInProgress: Boolean = false
    private var lastSpeakEndMs: Long = 0L

    fun onSpeakStart() {
        speakInProgress = true
    }

    fun onSpeakEnd(nowMs: Long) {
        speakInProgress = false
        lastSpeakEndMs = nowMs
    }

    fun isSuspended(nowMs: Long): Boolean {
        if (speakInProgress) return true
        return nowMs < lastSpeakEndMs + tailGateMs
    }

    /**
     * Ms until listening may resume, or -1 while a speak is in
     * progress (no resume time exists yet). 0 once the gate has
     * passed.
     */
    fun delayUntilResumeMs(nowMs: Long): Long {
        if (speakInProgress) return -1L
        return (lastSpeakEndMs + tailGateMs - nowMs).coerceAtLeast(0L)
    }
}
