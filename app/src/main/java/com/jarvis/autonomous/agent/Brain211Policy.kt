package com.jarvis.autonomous.agent

/**
 * 2.1.1-PRO vc176 — signin/fetch/queue jad fix (pure policy).
 * User report 2026-12-16 22:27 IST: signin teeno me nahi hota,
 * signin wala browser alag lagta hai; fetch bina matlab; queue
 * bina matlab.
 *
 * Jad saboot: HUD signin apna throwaway WebView banata tha (SDK
 * lanes se alag, attach bhi nahi, aakhir me destroy) jabki SDK
 * asal lane BrainEngine.lane(provider,"login") hai aur visible
 * login wahi use karta hai. Brain Test idle me bhi har second
 * state/attach fetch + khulte hi guest lane garam. Queue me
 * chat/decide jaisa halka kaam bhi bhaari ke peeche khada tha.
 */
object Brain211Policy {

    /** Signin kram — pehle Google (Gemini lane), phir teeno. */
    fun signinProviders(): List<String> =
        listOf("Gemini", "Flow", "ChatGPT")

    /** Asal SDK lane key — har provider apni login lane me. */
    fun signinLaneKey(provider: String): String = "$provider|login"

    /** Per-second tick sirf asal kaam/signin chalte hue; idle=0. */
    fun shouldTick(busy: Boolean, signinBusy: Boolean): Boolean =
        busy || signinBusy

    /** Section khulte hi lane garam/fetch kabhi nahi. */
    fun warmLaneOnOpen(): Boolean = false

    /**
     * Queue sirf bhaari user kaam ke liye (RAM/heat). Chat,
     * decide, live-info, executor halke hain — turant chalenge,
     * bhaari video ke peeche bina matlab nahi khade honge.
     */
    fun queueYogya(work: BrainWork): Boolean = when (work) {
        BrainWork.IMAGE, BrainWork.VIDEO, BrainWork.FILE,
        BrainWork.WEBSITE, BrainWork.CODE, BrainWork.LONGTERM,
        BrainWork.RESEARCH -> true
        BrainWork.CHAT, BrainWork.DECIDE, BrainWork.DETAILS,
        BrainWork.LIVE_INFO, BrainWork.EXECUTOR -> false
    }

    /** Saaf ek line; intezaar na ho to khaali (shor nahi). */
    fun positionLine(running: Int, waitingBefore: Int): String = when {
        running <= 0 && waitingBefore <= 0 -> ""
        waitingBefore <= 0 ->
            "Ek bhaari kaam chal raha hai bhai — ye uske baad agla hai."
        else ->
            "Queue me aage $waitingBefore kaam hai bhai — kram se chalega."
    }

    /** Pending kaam sirf taaza ho tab login par khud chale. */
    const val PENDING_FRESH_MS: Long = 30 * 60_000L

    fun pendingFresh(atMs: Long, nowMs: Long): Boolean =
        atMs > 0L && nowMs - atMs in 0..PENDING_FRESH_MS
}
