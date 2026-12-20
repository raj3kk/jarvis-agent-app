package com.jarvis.autonomous.agent

/**
 * 2.3.0 jod (2026-12-19 21:36 IST) — Supervisor: kaam chalte hue
 * check kahin fasa to nahi, update rahe kya kiya/karega,
 * ruke to turant solution khud nikaal aage badhe.
 * Idle fetch 0 wala purana niyam kayam: check SIRF kaam
 * chalte hue, idle me kuch nahi chalega (battery/heat).
 * 2.4.3 L2 shabd sach: har second check screen par; app
 * peeche/screen band ho to 5 second antar (battery),
 * stuck pehchan me adhiktam 5s extra deri — partial
 * naam se. Behaviour wahi, sirf daava-shabd sach.
 * Live screen par likhna: status/transcript turant screen par.
 */
object WorkSupervisorPolicy {

    /** Check antar — sirf kaam chalte hue. */
    const val TICK_MS = 1_000L

    /** Itni der koi progress/partial nahi = fasa hua maano. */
    const val STUCK_AFTER_MS = 20_000L

    /** Idle me check bilkul nahi — fetch 0 niyam. */
    fun shouldTick(workRunning: Boolean): Boolean = workRunning

    fun isStuck(
        workRunning: Boolean, lastProgressMs: Long, nowMs: Long
    ): Boolean = workRunning && lastProgressMs > 0L &&
        nowMs - lastProgressMs >= STUCK_AFTER_MS

    enum class Solution {
        WAIT, HELPER_SALAH, RETRY_SAME_LANE, ALT_RASTA, SACH_BLOCKER
    }

    /**
     * Fasa to solution kram: pehle helper salah, phir usi lane
     * me dobara, phir alternative (fix routing tode bina), aakhir
     * sach blocker. Ek hi solution baar-baar nahi.
     */
    fun nextSolution(stuckCount: Int, work: BrainWork): Solution = when {
        stuckCount <= 0 -> Solution.WAIT
        stuckCount == 1 -> Solution.HELPER_SALAH
        stuckCount == 2 -> Solution.RETRY_SAME_LANE
        stuckCount == 3 && !FixedRoutingPolicy.isFixed(work) ->
            Solution.ALT_RASTA
        stuckCount == 3 -> Solution.RETRY_SAME_LANE
        else -> Solution.SACH_BLOCKER
    }

    /** Screen par live status — kya kiya, kya karega. */
    fun statusLine(
        work: BrainWork, elapsedMs: Long, stuck: Boolean,
        lastStep: String = ""
    ): String {
        val base = BrainMediaPolicy.statusLine(work, elapsedMs)
        return when {
            stuck && lastStep.isNotBlank() ->
                "$base — atka laga, solution nikaal raha hun: $lastStep"
            stuck -> "$base — atka laga, solution nikaal raha hun, khud dusra tareeka chalega"
            lastStep.isNotBlank() -> "$base — $lastStep"
            else -> base
        }
    }

    /**
     * Har cheez access khud se — par sensitive par confirm+STOP
     * gate kabhi band nahi hota (paisa/delete/send/OTP/password).
     */
    fun accessAllowed(surface: String, sensitive: Boolean, confirmed: Boolean): Boolean =
        if (sensitive) confirmed else surface.isNotBlank()

    /** Extraordinary fast: halka kaam queue me nahi, turant. */
    fun turantChale(work: BrainWork): Boolean =
        !Brain211Policy.queueYogya(work)
}
