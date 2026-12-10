package com.jarvis.autonomous.service

import android.os.Handler
import android.os.Looper
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import com.jarvis.autonomous.call.CallAudioSession
import com.jarvis.autonomous.data.CallPower
import com.jarvis.autonomous.data.JarvisPreferences
import com.jarvis.autonomous.data.JarvisStateRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 1.26.0 (power features) — the Telecom companion InCallService.
 *
 * What it does: gives Jarvis real `Call` objects for ITS OWN calls
 * only — dial / answer / end / mute / DTMF / speaker — WITHOUT
 * becoming the default phone app. Setup (Permissions tab, next to
 * the Shizuku card): `appops MANAGE_ONGOING_CALLS allow` + the
 * test-only `cmd telecom add-or-remove-call-companion-app` override
 * (lost on reboot / Telecom restart — re-applied on app start and
 * checked every 60 s while the Permissions tab is open).
 *
 * What it NEVER does (§6 rule 1 — the standing generic-only rule):
 * it never reads caller identity. Incoming calls are recognised by
 * their RINGING state only; `Call.details` (which carries the
 * handle/number) is NEVER read, and the system call log / contacts
 * are never queried. The call log shown in the Calls tab is
 * Jarvis's OWN log (calls Jarvis placed or answered) — never the
 * system call log.
 *
 * Direction logic (no number is ever read):
 * - RINGING → incoming, label is the constant "Incoming call".
 * - DIALING + a Jarvis dial within the last 60 s → Jarvis's
 *   outgoing, label is the number the user typed.
 * - DIALING + no recent Jarvis dial → the user dialled by hand
 *   from the Phone app — left to the system for handling, never
 *   tracked as a Jarvis call; the mic loop still pauses for its
 *   duration (1.27.0, R5 adjacent) and resumes on removal.
 * Only one Jarvis-handled call at a time; a second simultaneous
 * call is left to the system.
 *
 * Auto-answer: NONE by default. The companion never answers on
 * its own — the user taps Answer in the Calls tab, and only when
 * the "Jarvis talks" toggle is ON (which unlocks only after the
 * M0 audio probe passes). 1.64.0 adds an explicit auto-answer
 * preference (default OFF): only when the user turns it ON (and
 * talks is ON and the gate passed) does a ringing call get
 * answered automatically. The voice path for a Jarvis-handled
 * call in 1.64.0 is the clean tap (CallAudioSession, Mika route)
 * when it opens, else the speakerphone fallback — the mode is
 * shown honestly in the Calls tab.
 */
class JarvisCallCompanionService : InCallService() {

    companion object {
        @Volatile
        private var currentCall: Call? = null

        /**
         * The live service instance. setAudioRoute/setMuted are
         * InCallService INSTANCE methods (not Call methods, and not
         * companion methods) — the companion functions reach them
         * through this reference. Set in onCallAdded (the service
         * is alive whenever a call is tracked) and cleared in
         * onDestroy.
         */
        @Volatile
        private var serviceInstance: JarvisCallCompanionService? = null

        @Volatile
        private var talksEnabledCached: Boolean = false

        /**
         * 1.64.0: the live two-way audio session for the current
         * Jarvis-answered incoming call (null otherwise). Owned by
         * the companion; started on ACTIVE, stopped on call end.
         */
        @Volatile
        private var callSession: CallAudioSession? = null

        private val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        /**
         * 1.64.0: starts the clean-tap session for a Jarvis-answered
         * INCOMING call. No-op for outgoing / hand-dialled calls and
         * when talks is OFF or the M0 gate has not passed. On open
         * failure the call falls back to speakerphone honestly
         * (audioMode SPEAKERPHONE + a status line) instead of
         * claiming a clean tap.
         */
        fun startCallSession(context: android.content.Context) {
            if (callSession != null) return
            if (!talksEnabledCached) return
            val prefs = JarvisPreferences(context)
            if (!prefs.m0AudioGatePassed) return
            val session = CallAudioSession(
                context, prefs,
                requestMute = { muted -> setMutedCurrent(muted) },
                onSessionLost = {
                    onMain {
                        runCatching {
                            serviceInstance?.setAudioRoute(CallAudioState.ROUTE_SPEAKER)
                        }
                    }
                    JarvisStateRepository.updateCallState { it.copy(speaker = true) }
                }
            )
            callSession = session
            sessionScope.launch {
                val result = session.start()
                result.onFailure { e ->
                    callSession = null
                    runCatching { session.stop() }
                    onMain {
                        runCatching {
                            serviceInstance?.setAudioRoute(CallAudioState.ROUTE_SPEAKER)
                        }
                    }
                    JarvisStateRepository.updateCallState {
                        it.copy(
                            audioMode = CallPower.CallAudioMode.SPEAKERPHONE,
                            speaker = true,
                            audioStatus = "Clean tap nahi khula (${e.message?.take(120)}) — speakerphone par baat ho rahi hai."
                        )
                    }
                }
            }
        }

        /** 1.64.0: stops the live audio session (call end). */
        fun stopCallSession() {
            val session = callSession ?: return
            callSession = null
            sessionScope.launch { runCatching { session.stop() } }
        }

        /** 1.64.0: the user typed a reply in the Calls tab — speak it to the caller. */
        fun relayToCaller(text: String) {
            val session = callSession ?: return
            sessionScope.launch { runCatching { session.relayUserText(text) } }
        }

        /** 1.64.0: P10 echo test on the live call (10 s, downlink -> uplink). */
        fun startEchoTest() {
            callSession?.startEchoTest()
        }

        /** 1.64.0: true while a clean-tap session is live. */
        fun hasCallAudioSession(): Boolean = callSession != null

        /**
         * 1.26.0 (§6): the mic loop pauses while a Jarvis-handled
         * call is ACTIVE (the call's audio and the mic loop must
         * never fight over the mic), and resumes when the call
         * ends — but ONLY if Jarvis paused it (if the loop was
         * already off, it stays off; the user's tap starts it).
         * 1.27.0 (R5 adjacent): the same pause applies to ANY
         * call, not only Jarvis-handled ones — a hand-dialled
         * call pauses the loop too (tracked in [nonJarvisCall]
         * below); caller audio must never become turns.
         */
        @Volatile
        private var micPausedByCall: Boolean = false

        /**
         * 1.28.0 (F8d): every live call the companion has seen,
         * tracked by identity — including a second simultaneous
         * call that is left to the system (it still keeps the mic
         * paused). The mic resumes only when this set is empty.
         * Guarded by [liveCallsLock]: onCallAdded/onCallRemoved
         * run on the main thread, but pause/resume run from
         * service callbacks too.
         */
        private val liveCallsLock = Any()
        private val liveCalls = mutableSetOf<Call>()

        private fun trackLiveCall(call: Call) {
            synchronized(liveCallsLock) { liveCalls.add(call) }
        }

        private fun untrackLiveCall(call: Call) {
            synchronized(liveCallsLock) { liveCalls.remove(call) }
        }

        private fun liveCallCount(): Int = synchronized(liveCallsLock) { liveCalls.size }

        /**
         * 1.28.0 (F8c): the user turned the mic off by hand — the
         * companion's pause flag dies with it, so a later call-end
         * never resumes a mic the user deliberately stopped.
         * Called by the FGS on a user-initiated stop.
         */
        fun clearMicPausedByCall() {
            micPausedByCall = false
        }

        /**
         * 1.28.0 (F8b): AudioManager fallback — true while the
         * device audio mode is in-call. Lets any mic-loop guard
         * detect a live call the companion never saw (e.g. the
         * companion override was lost on reboot), WITHOUT
         * TelephonyManager or READ_PHONE_STATE (standing rule).
         * The FGS mic-start path deliberately does NOT gate on
         * this (mode can linger IN_CALL for ~1 s after the call
         * ends, which would swallow the companion's resume);
         * it is a diagnostic/guard input, not a start gate.
         */
        fun isInCallAudioMode(context: android.content.Context): Boolean {
            return runCatching {
                val audio = context.getSystemService(android.content.Context.AUDIO_SERVICE)
                    as android.media.AudioManager
                audio.mode == android.media.AudioManager.MODE_IN_CALL
            }.getOrDefault(false)
        }

        /**
         * 1.27.0 (R5 adjacent): a hand-dialled call (Phone app,
         * no recent Jarvis dial) — NOT Jarvis-handled (no Call
         * state, no log, no announce), but the mic loop still
         * pauses for its duration. Tracked separately from
         * [currentCall] so its removal resumes the loop. One at
         * a time, like [currentCall]: a second simultaneous call
         * is ignored (the first already paused the loop).
         */
        @Volatile
        private var nonJarvisCall: Call? = null

        private val mainHandler = Handler(Looper.getMainLooper())

        private fun onMain(action: () -> Unit) {
            if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post(action)
        }

        /** Sends a mic-loop action to the foreground service. */
        private fun sendMicAction(context: android.content.Context, action: String) {
            val intent = android.content.Intent(
                context, JarvisForegroundService::class.java
            ).apply { this.action = action }
            runCatching {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }

        /** Pause the mic loop for a Jarvis-handled call (if it was on). */
        private fun pauseMicForCall(context: android.content.Context) {
            if (JarvisStateRepository.micLoopEnabled.value) {
                micPausedByCall = true
                // 1.28.0 (F8c): mark the stop call-initiated — the
                // FGS must NOT clear the persisted mic flag for it
                // (the user never turned the mic off; the call just
                // paused it). A user mic-off sends the same action
                // WITHOUT this extra.
                val intent = android.content.Intent(
                    context, JarvisForegroundService::class.java
                ).apply {
                    action = JarvisForegroundService.ACTION_STOP_LISTENING
                    putExtra(JarvisForegroundService.EXTRA_CALL_INITIATED, true)
                }
                runCatching {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                        context.startForegroundService(intent)
                    } else {
                        context.startService(intent)
                    }
                }
            }
        }

        /** Resume the mic loop after a Jarvis-handled call (if Jarvis paused it). */
        private fun resumeMicAfterCall(context: android.content.Context) {
            // 1.28.0 (F8d): resume only when ZERO live calls
            // remain — the old check (currentCall/nonJarvisCall
            // null) missed a second simultaneous call left to the
            // system. Callers untrack their call before calling this.
            if (liveCallCount() > 0) return
            if (micPausedByCall) {
                micPausedByCall = false
                sendMicAction(context, JarvisForegroundService.ACTION_START_LISTENING)
            }
        }

        /**
         * Answer the current ringing call with Jarvis (only when
         * Jarvis talks is ON). Audio routing is NOT forced here:
         * the clean-tap session (started on ACTIVE) decides the
         * route — CLEAN_TAP keeps the system route, and only a
         * failed tap falls back to ROUTE_SPEAKER. The old code
         * forced the speaker on every answer; 1.64.0 stops doing
         * that so the tap is actually clean.
         */
        fun answerCurrent(): Boolean {
            val call = currentCall ?: return false
            if (!talksEnabledCached) return false
            if (call.state != Call.STATE_RINGING) return false
            onMain {
                runCatching {
                    call.answer(0)
                }
            }
            JarvisStateRepository.updateCallState {
                it.copy(audioMode = CallPower.CallAudioMode.NONE, speaker = false)
            }
            return true
        }

        /** End the current Jarvis-handled call. */
        fun endCurrent(): Boolean {
            val call = currentCall ?: return false
            onMain { runCatching { call.disconnect() } }
            return true
        }

        /**
         * 1.28.0 (Batch 8, C-A): hold the current ACTIVE call.
         * `Call.hold()` is a Call method like `answer`/`disconnect`
         * — no service instance needed. Returns false when there is
         * no current call or it is not ACTIVE.
         */
        fun holdCurrent(): Boolean {
            val call = currentCall ?: return false
            if (call.state != Call.STATE_ACTIVE) return false
            onMain { runCatching { call.hold() } }
            return true
        }

        /** 1.28.0 (Batch 8, C-A): un-hold the current held call. */
        fun unholdCurrent(): Boolean {
            val call = currentCall ?: return false
            if (call.state != Call.STATE_HOLDING) return false
            onMain { runCatching { call.unhold() } }
            return true
        }

        /** Mute / unmute the microphone on the current call. */
        fun setMutedCurrent(muted: Boolean): Boolean {
            currentCall ?: return false
            // setMuted is an InCallService instance method, not a
            // Call method — reached via the stored service instance.
            onMain { runCatching { serviceInstance?.setMuted(muted) } }
            JarvisStateRepository.updateCallState { it.copy(muted = muted) }
            return true
        }

        /** Route audio to the speaker (true) or the earpiece (false). */
        fun setSpeakerCurrent(speaker: Boolean): Boolean {
            val call = currentCall ?: return false
            onMain {
                runCatching {
                    // setAudioRoute is an InCallService instance
                    // method — reached via the stored service instance.
                    serviceInstance?.setAudioRoute(
                        if (speaker) CallAudioState.ROUTE_SPEAKER
                        else CallAudioState.ROUTE_EARPIECE
                    )
                }
            }
            JarvisStateRepository.updateCallState { it.copy(speaker = speaker) }
            return true
        }

        /** Play one DTMF tone (stopped after 250 ms). */
        fun sendDtmfCurrent(digit: Char): Boolean {
            val call = currentCall ?: return false
            if (call.state != Call.STATE_ACTIVE) return false
            onMain {
                runCatching {
                    call.playDtmfTone(digit)
                    mainHandler.postDelayed({ runCatching { call.stopDtmfTone() } }, 250)
                }
            }
            return true
        }

        /** True while Jarvis is handling a call (for the UI). */
        fun hasCurrentCall(): Boolean = currentCall != null
    }

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            val tracked = currentCall
            if (tracked == null || tracked != call) return
            when (state) {
                Call.STATE_ACTIVE -> {
                    val now = System.currentTimeMillis()
                    // §6: the mic loop pauses while Jarvis handles
                    // the call (call audio and the loop never share
                    // the mic); it resumes when the call ends.
                    pauseMicForCall(applicationContext)
                    JarvisStateRepository.updateCallState { s ->
                        if (s.status == CallPower.CallStatus.ACTIVE) s
                        else s.copy(
                            status = CallPower.CallStatus.ACTIVE,
                            startedAtMs = if (s.startedAtMs == 0L) now else s.startedAtMs
                        )
                    }
                    // 1.64.0: a Jarvis-answered INCOMING call gets
                    // the two-way audio session. Outgoing calls do
                    // not — the user is speaking on those, not Jarvis.
                    if (JarvisStateRepository.callState.value.direction ==
                        CallPower.CallDirection.INCOMING
                    ) {
                        startCallSession(applicationContext)
                    }
                }
                Call.STATE_DISCONNECTED -> finishCurrentCall(call)
                Call.STATE_DISCONNECTING -> Unit
                else -> Unit
            }
        }
    }

    override fun onCallAdded(call: Call) {
        super.onCallAdded(call)
        serviceInstance = this
        // 1.28.0 (F8d): count every live call, including a second
        // simultaneous one left to the system — it still keeps the
        // mic paused. A call that arrives already DISCONNECTED is
        // not live and is never counted.
        if (call.state != Call.STATE_DISCONNECTED) trackLiveCall(call)
        // One Jarvis-handled call at a time — a second simultaneous
        // call stays with the system.
        if (currentCall != null) return
        talksEnabledCached = runCatching {
            JarvisPreferences(applicationContext).jarvisTalksEnabled
        }.getOrDefault(false)

        when (call.state) {
            Call.STATE_RINGING -> {
                currentCall = call
                call.registerCallback(callCallback)
                // startedAtMs stays 0 until the call goes ACTIVE —
                // ring time is not talk time, so a rejected call
                // logs 0s instead of the ring duration.
                JarvisStateRepository.setCallState(
                    CallPower.JarvisCallState(
                        status = CallPower.CallStatus.RINGING,
                        direction = CallPower.CallDirection.INCOMING,
                        label = "Incoming call",
                        audioMode = CallPower.CallAudioMode.NONE,
                        startedAtMs = 0L
                    )
                )
                // 1.64.0: auto-answer is OFF by default. Only when
                // the user turned it ON (and talks is ON and the M0
                // gate passed) is a ringing call answered without a tap.
                val autoPrefs = runCatching { JarvisPreferences(applicationContext) }.getOrNull()
                if (talksEnabledCached && autoPrefs?.m0AudioGatePassed == true &&
                    autoPrefs.callAutoAnswerEnabled
                ) {
                    mainHandler.postDelayed({ answerCurrent() }, 500)
                }
            }
            Call.STATE_DIALING, Call.STATE_CONNECTING -> {
                // Jarvis's own outgoing call only — recognised by a
                // dial from the Calls tab within the last 60 s. A
                // hand-dialled call (no recent Jarvis dial) is left
                // to the system and never tracked as a Jarvis call —
                // but the mic loop still pauses for its duration
                // (1.27.0, R5 adjacent): the user is dialling, not
                // talking to Jarvis, and a missed/rejected call
                // still ends in onCallRemoved, which resumes.
                // Paused on add, not on ACTIVE: no callback is
                // registered for a non-Jarvis call, and the ring/
                // dial phase is not a time to take turns.
                val dialled = CallPower.recentOutgoingDial()
                if (dialled == null) {
                    if (nonJarvisCall == null) {
                        nonJarvisCall = call
                        pauseMicForCall(applicationContext)
                    }
                    return
                }
                currentCall = call
                call.registerCallback(callCallback)
                JarvisStateRepository.setCallState(
                    CallPower.JarvisCallState(
                        status = CallPower.CallStatus.DIALING,
                        direction = CallPower.CallDirection.OUTGOING,
                        label = dialled,
                        audioMode = CallPower.CallAudioMode.NONE,
                        startedAtMs = System.currentTimeMillis()
                    )
                )
            }
            Call.STATE_ACTIVE -> {
                // 1.28.0 (F8a): a call that arrives ALREADY ACTIVE
                // (the service bound mid-call, or the call was
                // answered before the companion bound) never saw
                // RINGING/DIALING here, so it was never tracked and
                // the mic loop never paused. Same split as the
                // DIALING branch: a recent Jarvis dial means it is
                // Jarvis's outgoing call; otherwise it is a
                // hand-dialled / hand-answered call — the mic still
                // pauses for its duration.
                val dialled = CallPower.recentOutgoingDial()
                if (dialled == null) {
                    if (nonJarvisCall == null) {
                        nonJarvisCall = call
                        pauseMicForCall(applicationContext)
                    }
                    return
                }
                currentCall = call
                call.registerCallback(callCallback)
                // The callback's STATE_ACTIVE handler never fires
                // for a call that is already ACTIVE (no state
                // change to report), so pause explicitly here —
                // otherwise the mic loop never pauses for it.
                pauseMicForCall(applicationContext)
                JarvisStateRepository.setCallState(
                    CallPower.JarvisCallState(
                        status = CallPower.CallStatus.ACTIVE,
                        direction = CallPower.CallDirection.OUTGOING,
                        label = dialled,
                        audioMode = CallPower.CallAudioMode.NONE,
                        startedAtMs = System.currentTimeMillis()
                    )
                )
            }
            else -> {
                // 1.28.0 (F8b): an unhandled state on add (e.g.
                // HOLDING, DISCONNECTED) — the mic is NOT paused
                // for this call. Say so visibly instead of
                // silently missing it; the AudioManager fallback
                // (isInCallAudioMode) lets the mic loop check
                // independently.
                JarvisStateRepository.addDiagnostic(
                    "call", "CALL_PAUSE_UNAVAILABLE",
                    "onCallAdded state=${call.state} not tracked — mic pause unavailable for this call"
                )
            }
        }
    }

    override fun onCallRemoved(call: Call) {
        super.onCallRemoved(call)
        // 1.28.0 (F8d): untrack first — finishCurrentCall resumes
        // via resumeMicAfterCall, which reads this count.
        untrackLiveCall(call)
        if (currentCall == call) finishCurrentCall(call)
        else if (nonJarvisCall == call) {
            // 1.27.0: a hand-dialled call ended — resume the mic
            // loop if Jarvis paused it for this call (the guard
            // in resumeMicAfterCall keeps the loop paused while
            // another tracked call is still live).
            nonJarvisCall = null
            resumeMicAfterCall(applicationContext)
        }
    }

    override fun onDestroy() {
        serviceInstance = null
        super.onDestroy()
    }

    private fun finishCurrentCall(call: Call) {
        if (currentCall != call) return
        runCatching { call.unregisterCallback(callCallback) }
        currentCall = null
        // 1.64.0: stop the audio session first — it closes the
        // pipes, stops the shell session and releases the mute lease.
        stopCallSession()
        // 1.28.0 (F8d): untrack here too (idempotent with
        // onCallRemoved) — a DISCONNECTED callback resumes the mic
        // at the earliest correct point instead of waiting for
        // the removal bookkeeping.
        untrackLiveCall(call)
        // §6: resume the mic loop if Jarvis paused it for this call.
        resumeMicAfterCall(applicationContext)
        val state = JarvisStateRepository.callState.value
        val durationSec = if (state.startedAtMs > 0) {
            (System.currentTimeMillis() - state.startedAtMs) / 1000
        } else 0L
        if (state.status != CallPower.CallStatus.IDLE && state.direction != null) {
            CallPower.appendCallLog(
                applicationContext,
                CallPower.CallLogEntry(
                    timeMs = System.currentTimeMillis(),
                    direction = state.direction,
                    label = state.label,
                    mode = state.audioMode,
                    durationSec = durationSec
                )
            )
        }
        JarvisStateRepository.setCallState(CallPower.JarvisCallState())
    }
}
