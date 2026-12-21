package com.jarvis.autonomous.agent

import com.jarvis.autonomous.service.JarvisAccessibilityService

/**
 * 1.65.0-PRO (vc 130) — Mika §4.1: ActionExecutor, the ONE
 * execution entry for the agent loop.
 *
 * Every outward act in runAutonomousLoop flows through
 * [execute]: live re-check (§3.3) → RiskGuard combine (§3.7)
 * → origin capabilities (§4.1) → phone pacing (§3.5) → the
 * engine's execute-step dispatch (the existing `when`, now
 * invoked ONLY from here on the loop path) → verify-after-act
 * evidence + the outward-action log (StopSummary counts from
 * this log).
 *
 * The engine's `when` is NOT moved wholesale (a 13k-line
 * rewrite is not a release slice): it sits behind this entry
 * point, invoked through [perform]. The loop calls
 * [execute], never executeDecisionAction directly. Plan/skill
 * entry points that already pass checkExecutionGate keep their
 * own calls (recorded in APP_NOTES, not hidden).
 *
 * The model NEVER issues raw shell strings through here; the
 * helper is never involved in this path (Accessibility +
 * Shizuku hands only). A missing displayId on the hidden path
 * is a hard error, never a silent fallback to display 0.
 */
class ActionExecutor(
    /** The engine's execute-step dispatch (the `when`). */
    private val perform: suspend (AgentDecision, JarvisAccessibilityService?) -> JarvisAgentEngine.ActionResult,
    /** The run's origin (UI / CHANNEL / TRIGGER / CHILD). */
    private val origin: RunOrigin.Origin = RunOrigin.Origin.UI,
    /** The run's taint flag (outside text was read). */
    private val taint: RiskGuard.RunTaint = RiskGuard.RunTaint(),
    /**
     * 1.65.0 (gate/executor contract): true when the user already
     * confirmed THIS exact decision (the gate's confirm key). The
     * gate asks the voice question and records the key; the
     * executor is the last line, not a second question — a
     * confirmed step must never be stopped again here, or a
     * confirmed send/tap could never run. Defaults to false
     * (unconfirmed) for tests and non-loop callers.
     */
    private val isConfirmed: (AgentDecision) -> Boolean = { false },
    /**
     * 2.3.5 game mode: canvas screen (a11y element khaali) par
     * tap/swipe chalega — bounds + sensitive gate kayam,
     * normal mode me void-tap band purana wala hi.
     */
    private val gameMode: () -> Boolean = { false }
) {

    /** One outward action, as the StopSummary counts it. */
    data class OutwardEntry(val action: String, val label: String, val ok: Boolean)

    private val outwardLog = ArrayList<OutwardEntry>()
    private var lastOutwardAction: PhonePacingPolicy.OutwardAction? = null
    private var lastOutwardMs: Long = 0L

    /** Outward actions so far (the StopSummary count). */
    val outwardCount: Int get() = outwardLog.size

    /** The outward log (action + outcome only — never args, never content). */
    fun outwardLog(): List<OutwardEntry> = outwardLog.toList()

    sealed interface PreAct {
        /** Go: the act may run. */
        data object Go : PreAct
        /** Stop the step: nothing is done; the reason goes back to the model. */
        data class Stop(val reason: String) : PreAct
    }

    /**
     * The pre-act checks, in order. [freshElements] is the
     * JUST re-captured tree for [displayId] (the engine
     * re-captures before calling this — the re-check is only
     * as fresh as that capture).
     */
    fun preAct(
        d: AgentDecision,
        displayId: Int,
        freshElements: List<LiveRecheck.LiveElement>,
        nowMs: Long
    ): PreAct {
        // 1. Hidden path without a displayId is a hard error.
        if (displayId != SenseRound.MAIN_DISPLAY_ID && displayId < 0) {
            return PreAct.Stop("hidden-display run without a displayId — refused, never defaulted to display 0")
        }
        // 2. Live re-check (§3.3) for the act kinds that touch the screen.
        if (d.action in setOf("TAP_NODE", "TAP_XY", "TYPE_TEXT", "LONG_PRESS_XY", "SWIPE", "MULTI_TAP", "JOYSTICK")) {
            // 2.4.8: JOYSTICK point jaanch bhi — pehle sirf
            // TAP/LONG/SWIPE void-check hota tha. MULTI_TAP
            // points strokesJson me hain (x/y -1), uski jaanch
            // dispatch fresh band me hai, yahan nahi.
            if (d.action == "TAP_XY" || d.action == "LONG_PRESS_XY" ||
                d.action == "SWIPE" || d.action == "JOYSTICK") {
                val hit = LiveRecheck.pointInsideLiveElement(freshElements, d.x, d.y)
                if (hit == null) {
                    // 2.3.5: game canvas par element nahi hota —
                    // game mode me bounds-check hi shart hai
                    // (dispatch bounds reject karega), sensitive
                    // label wala gate neeche kayam hai.
                    // Sirf game mode me void point chalega;
                    // normal mode me element ke bahar tap band.
                    val canvasOk = gameMode() && d.x >= 0 && d.y >= 0 &&
                        !LiveHaathPolicy.sensitiveLabel(
                            "${d.text} ${d.appName}")
                    if (!canvasOk) {
                        return PreAct.Stop("PointRisk: (${d.x},${d.y}) lands on no live element — no tap into the void")
                    }
                }
                if (d.action == "TAP_NODE") {
                    // unreachable by construction (TAP_NODE has no x/y) — kept for symmetry.
                    @Suppress("UNUSED_VARIABLE")
                    val unused = hit
                }
            }
            if (d.action == "TAP_NODE" || d.action == "TYPE_TEXT") {
                val nodeId = if (d.action == "TAP_NODE") d.nodeId else -1
                if (nodeId > 0) {
                    val found = LiveRecheck.findTarget(
                        freshElements, nodeId, d.text, 0, 0, 0, 0
                    )
                    if (found is LiveRecheck.Recheck.Gone) {
                        return PreAct.Stop("LiveRecheck: ${found.reason}")
                    }
                }
            }
        }
        // 3. RiskGuard combine (§3.7): keyword + model declaration.
        // Screen-touch actions ONLY (tap/type) — the dedicated
        // send/pay/post actions (WHATSAPP_SEND, CALL, UPI_HELPER,
        // POST_SOCIAL) have their own voice-confirm path in the
        // gate; stopping them here would make a confirmed send
        // un-runnable (the model declares risk="send" on every
        // send, by the prompt's own rule). A tap/type the combine
        // flags stops so the model re-plans — unless the user
        // already confirmed this exact step in the gate.
        if (d.action in setOf("TAP_NODE", "TAP_XY", "TYPE_TEXT", "LONG_PRESS_XY", "SWIPE", "MULTI_TAP", "JOYSTICK") && !isConfirmed(d)) {
            // F2: screen par asal button label bhi — JOYSTICK/
            // SWIPE start+end hit-label fresh tree se (MULTI_TAP
            // points normalized hai, uska hit-label gate+dispatch
            // me asal size ke saath padha jata hai).
            // Checker C-M2: beech interpolation sample
            // (9 point), sirf start+end nahi.
            val hitLabels = if (d.action in setOf("JOYSTICK", "SWIPE")) {
                GesturePlanPolicy.segmentSample248(
                    d.x, d.y, d.endX, d.endY
                ).mapNotNull { (px, py) ->
                    LiveRecheck.pointInsideLiveElement(freshElements, px, py)?.label
                }.joinToString(" ")
            } else ""
            val keyword = RiskGuard.classify(
                "${d.text} ${d.appName} ${d.contact} $hitLabels")
            val combined = RiskGuard.combine(keyword, d.risk, d.deleteScope)
            if (combined.needsConfirm) {
                return PreAct.Stop("RiskGuard: ${combined.reason} — confirm card required first")
            }
        }
        // 4. Origin capabilities (§4.1): unattended runs are the strictest.
        val need = when (d.action) {
            "UPI_HELPER" -> RunOrigin.NeedKind.PAY
            "WHATSAPP_SEND", "REPLY_NOTIFICATION" -> RunOrigin.NeedKind.SEND_NEW
            "FILE_DELETE" -> RunOrigin.NeedKind.DELETE
            "POST_SOCIAL" -> RunOrigin.NeedKind.POST
            else -> null
        }
        if (need != null && !RunOrigin.allowed(origin, need)) {
            return PreAct.Stop(RunOrigin.parkReason(origin, need))
        }
        // 5. Taint (§3.7): a tainted run's send ALWAYS confirms —
        // unless the user already confirmed this exact send in the
        // gate (the gate's voice question IS the confirm; stopping
        // a confirmed send here would make it un-runnable).
        if (taint.sendNeedsConfirm() && d.action in setOf("WHATSAPP_SEND", "REPLY_NOTIFICATION") && !isConfirmed(d)) {
            return PreAct.Stop("Run is tainted (outside text was read) — send needs a confirm card first")
        }
        // 6. Phone pacing (§3.5): the gap is computed, never slept past.
        val outward = when (d.action) {
            "TAP_NODE", "TAP_XY", "LONG_PRESS_XY" -> PhonePacingPolicy.OutwardAction.TAP
            "TYPE_TEXT" -> PhonePacingPolicy.OutwardAction.TYPE
            "WHATSAPP_SEND", "REPLY_NOTIFICATION", "POST_SOCIAL", "CALL" -> PhonePacingPolicy.OutwardAction.SUBMIT
            "SCROLL", "SWIPE" -> PhonePacingPolicy.OutwardAction.SCROLL
            else -> null
        }
        if (outward != null) {
            // 2.1.3 G6: mode ke hisaab se pacing (tez kam, savdhaan zyada; 120ms floor policy me).
            val baseGap = PhonePacingPolicy.gapFor(lastOutwardAction ?: PhonePacingPolicy.OutwardAction.OTHER)
            val scaled = Skydive213Policy.scaledGapMs(baseGap, SessionModes213.speedMode)
            val remaining = if (lastOutwardMs <= 0L) 0L
                else (scaled - (nowMs - lastOutwardMs)).coerceAtLeast(0L)
            if (remaining > 0L) {
                return PreAct.Stop("Pacing: ${remaining}ms gap after the last outward action — wait, do not act yet")
            }
        }
        return PreAct.Go
    }

    /**
     * Execute one decision: pre-act checks, then the dispatch,
     * then the outward log. Returns the dispatch result, or a
     * failed ActionResult carrying the pre-act stop reason (the
     * model re-plans from it; nothing was touched).
     */
    suspend fun execute(
        d: AgentDecision,
        acc: JarvisAccessibilityService?,
        displayId: Int,
        freshElements: List<LiveRecheck.LiveElement>,
        nowMs: Long = System.currentTimeMillis()
    ): JarvisAgentEngine.ActionResult {
        when (val pre = preAct(d, displayId, freshElements, nowMs)) {
            is PreAct.Stop -> return JarvisAgentEngine.ActionResult(false, "ActionExecutor pre-act stop: ${pre.reason}")
            PreAct.Go -> Unit
        }
        val result = perform(d, acc)
        val outward = when (d.action) {
            "TAP_NODE", "TAP_XY", "LONG_PRESS_XY" -> PhonePacingPolicy.OutwardAction.TAP
            "TYPE_TEXT" -> PhonePacingPolicy.OutwardAction.TYPE
            "WHATSAPP_SEND", "REPLY_NOTIFICATION", "POST_SOCIAL", "CALL" -> PhonePacingPolicy.OutwardAction.SUBMIT
            "SCROLL", "SWIPE" -> PhonePacingPolicy.OutwardAction.SCROLL
            else -> null
        }
        if (outward != null) {
            lastOutwardAction = outward
            lastOutwardMs = nowMs
            outwardLog.add(OutwardEntry(d.action, d.action, result.ok))
            // 2.1.3 G3: stop-summary ke liye done steps (action naam hi, content nahi).
            if (result.ok) SessionModes213.lastDoneSteps =
                (SessionModes213.lastDoneSteps + d.action).takeLast(5)
        }
        return result
    }

    /** The StopSummary shape (§4.1): done / seen / outward count / unfinished, from the run record only. */
    fun stopSummary(done: List<String>, seen: String, unfinished: List<String>): String {
        val donePart = if (done.isEmpty()) "kuch nahi" else done.takeLast(5).joinToString("; ")
        val unfinishedPart = if (unfinished.isEmpty()) "kuch nahi" else unfinished.joinToString("; ")
        return "Ruk gaya — kiya: $donePart. Dekha: $seen. Bahari actions: $outwardCount. Adhoora: $unfinishedPart."
    }
}
