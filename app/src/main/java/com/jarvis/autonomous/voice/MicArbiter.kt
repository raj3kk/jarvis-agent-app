package com.jarvis.autonomous.voice

/**
 * 1.68.0 (§7.3) — the mic has exactly one owner at a time.
 *
 * Owners:
 * - LOOP: the always-on mic loop (AlwaysOnMicManager).
 * - CHAT_HOLD: hold-to-talk on the Command tab (one-shot recognizer).
 * - ONE_SHOT: the engine's single-reply listen (VoiceManager).
 * - LIVE_CAPTURE: the Live tab's AudioRecord (LiveStreamService).
 * - GEMINI_LIVE: the Gemini Live session (FGS-owned).
 * - CALL: call audio (Mika route — the call owns the mic for its
 *   whole duration and is never preempted by anything below).
 *
 * Rules (spec §7.3):
 * 1. `acquire(newOwner)` stops the current owner first,
 *    synchronously, then hands the mic over. No two
 *    SpeechRecognizer sessions and no SpeechRecognizer +
 *    AudioRecord pair are ever alive at once.
 * 2. `release(owner)` restores the previous owner ONLY if it was
 *    on before. A release never starts something the user had
 *    turned off.
 * 3. A second acquire of the SAME owner is a no-op with a
 *    diagnostic line (never a second session).
 * 4. CALL, GEMINI_LIVE and LIVE_CAPTURE are never preempted by
 *    another owner — a live call or live session is never killed
 *    from the chat tab. (GEMINI_LIVE is a special case: the loop
 *    is *suspended* for Live by the session's own snapshot
 *    (`pauseForLive` / `resumeFromLive`), not stopped — see the
 *    FGS control. The arbiter records the handover; it does not
 *    drive it.)
 *
 * Pure Kotlin: no Android imports, no repository access — the
 * hardware work is behind [MicControl], so the handover rules
 * are unit-testable with a fake control (see MicArbiterTest).
 * The FGS owns the one live instance; [MicArbiterHolder] is the
 * process-wide bridge for the LiveStreamService (a separate
 * service in the same process — it has no reference to the FGS).
 */
enum class MicOwner {
    LOOP,
    CHAT_HOLD,
    ONE_SHOT,
    LIVE_CAPTURE,
    GEMINI_LIVE,
    CALL
}

/**
 * The hardware side of the handover. Implemented by the FGS
 * (it owns micManager / voiceManager / the Live session).
 */
interface MicControl {
    /**
     * Stop the owner's live session synchronously. Returns false
     * when the owner cannot be stopped from the FGS at all
     * (LIVE_CAPTURE lives in LiveStreamService, CALL in the call
     * companion — the arbiter never stops those itself).
     */
    fun stopOwner(owner: MicOwner): Boolean

    /**
     * Restore an owner that was on before it was preempted.
     * Only LOOP is restorable from here (a one-shot is transient,
     * a Live session is resumed by its own snapshot path, a call
     * is never interrupted). Returns false when nothing was
     * restored.
     */
    fun restoreOwner(owner: MicOwner): Boolean
}

class MicArbiter(
    private val control: MicControl,
    private val onDiagnostic: (String, String, String) -> Unit = { _, _, _ -> }
) {
    @Volatile
    private var current: MicOwner? = null

    // 1.75.0 (VOICE_FIX V2): previous owners are a STACK — a
    // LOOP -> CHAT_HOLD -> ONE_SHOT chain must restore LOOP at
    // the end, not lose it in a single slot.
    private val previousStack = ArrayDeque<MicOwner>()

    fun currentOwner(): MicOwner? = current

    fun previousOwner(): MicOwner? = previousStack.lastOrNull()

    /**
     * Owners that are never preempted by another owner's acquire.
     * A live call, a Gemini Live session, and a live-stream
     * capture all end on their own terms — never because the
     * chat tab wanted the mic.
     */
    private fun canPreempt(owner: MicOwner): Boolean = when (owner) {
        MicOwner.CALL, MicOwner.GEMINI_LIVE, MicOwner.LIVE_CAPTURE -> false
        MicOwner.LOOP, MicOwner.CHAT_HOLD, MicOwner.ONE_SHOT -> true
    }

    /**
     * Take the mic for [newOwner]. Stops the current owner first,
     * synchronously (rule 1). Returns true when [newOwner] now
     * owns the mic; false when the acquire was refused (same
     * owner already held, non-preemptible owner, or the stop
     * failed) — the caller must NOT start its session then.
     *
     * Special case: GEMINI_LIVE acquiring over LOOP does not stop
     * the loop through the control — the Live session suspends
     * it itself (`pauseForLive` snapshot) and resumes it on end.
     * The arbiter records the handover; the session drives it.
     */
    @Synchronized
    fun acquire(newOwner: MicOwner): Boolean {
        val cur = current
        if (cur == newOwner) {
            // 1.75.0 (VOICE_FIX V2/V5): same-owner acquire is
            // restart-ok, never a silent refusal — after an
            // install/recreation the arbiter can believe LOOP
            // owns the mic while the manager is dead; returning
            // false wedged the mic forever. The caller restarts
            // its session; no second session is created here.
            onDiagnostic(
                "mic", "ARBITER_ALREADY_HELD",
                "$newOwner already owns the mic — restart-ok (desync self-heal)."
            )
            return true
        }
        if (cur != null && !canPreempt(cur)) {
            onDiagnostic(
                "mic", "ARBITER_REFUSED",
                "$newOwner refused: $cur owns the mic and is not preemptible."
            )
            return false
        }
        if (cur != null) {
            val suspendsLoopForLive = cur == MicOwner.LOOP && newOwner == MicOwner.GEMINI_LIVE
            if (!suspendsLoopForLive) {
                if (!control.stopOwner(cur)) {
                    onDiagnostic(
                        "mic", "ARBITER_STOP_FAILED",
                        "Could not stop $cur — $newOwner refused."
                    )
                    return false
                }
            }
            if (cur !in previousStack) previousStack.addLast(cur)
        }
        current = newOwner
        return true
    }

    /**
     * Give the mic back. Stops [owner]'s session, then restores
     * the previous owner only if it was on before (rule 2).
     * Returns false when [owner] does not own the mic (no-op).
     * GEMINI_LIVE is not restored through the control — the Live
     * session resumes the loop from its own snapshot.
     */
    @Synchronized
    fun release(owner: MicOwner): Boolean {
        if (current != owner) return false
        control.stopOwner(owner)
        current = null
        // 1.75.0 (VOICE_FIX V2): walk the stack down — a
        // transient owner (CHAT_HOLD/ONE_SHOT) that cannot be
        // restored must not bury the LOOP beneath it.
        while (true) {
            val prev = previousStack.removeLastOrNull() ?: break
            val restored = if (owner == MicOwner.GEMINI_LIVE) {
                prev == MicOwner.LOOP
            } else {
                control.restoreOwner(prev)
            }
            if (restored) {
                current = prev
                break
            }
            if (owner != MicOwner.GEMINI_LIVE) {
                onDiagnostic(
                    "mic", "ARBITER_RESTORE_FAILED",
                    "$prev was on before but could not be restored — trying the owner beneath it."
                )
            }
        }
        return true
    }

    /**
     * Stop whatever owns the mic and restore nothing (mic-off).
     * Used by ACTION_STOP_LISTENING. Non-preemptible owners are
     * still stopped here — mic-off is the user's explicit stop,
     * and the caller stops Live out-of-band first (its own
     * handler), then abandons it below.
     */
    @Synchronized
    fun releaseAll(): Boolean {
        val cur = current ?: return false
        control.stopOwner(cur)
        current = null
        previousStack.clear()
        return true
    }

    /**
     * The owner was stopped out-of-band (Live stopped by its own
     * handler, a call ended in the companion) — forget it without
     * stopping or restoring anything. Abandoning the CURRENT
     * owner also forgets the previous one: with no current owner
     * there is nothing to restore on a later release.
     */
    @Synchronized
    fun abandon(owner: MicOwner) {
        if (current == owner) {
            current = null
            previousStack.clear()
        }
        previousStack.remove(owner)
    }
}

/**
 * Process-wide bridge to the FGS-owned [MicArbiter]. The FGS
 * sets it in onCreate; LiveStreamService (a separate service,
 * same process) reads it to arbitrate its AudioRecord capture.
 * Null before the FGS starts — callers then proceed
 * unarbitrated and log a diagnostic (never crash, never block).
 */
object MicArbiterHolder {
    @Volatile
    var arbiter: MicArbiter? = null
}
