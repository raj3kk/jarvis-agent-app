package com.jarvis.autonomous.agent

import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 2.3.6 L2 GameLoop alag: capture -> halka decide -> sensitive
 * gate -> act -> frame-diff verify. Deps injected taaki loop
 * hisaab test ho sake; engine asal capture/decide/act deta hai.
 * STOP har phase me check; speculation/ghera/pacing-Stop yahan
 * nahi. Budget khatm = sach rukna, extension khud nahi.
 */
class GameLoop(
    private val captureGray: suspend () -> IntArray?,
    private val decide: suspend (kadam: Int) -> String?,
    private val act: suspend (action: String) -> Boolean,
    private val isStopped: () -> Boolean,
    private val onKadam: (String) -> Unit = {},
    private val budget: GameLoopPolicy.Budget = GameLoopPolicy.Budget(),
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) {
    data class Result(val kadam: Int, val sach: String)

    suspend fun run(): Result {
        val start = nowMs()
        var kadam = 0
        val history = mutableListOf<Pair<String, FrameDiffPolicy.Verdict>>()
        var stuckChaalDi = false
        while (true) {
            GameLoopPolicy.budgetKhatm(kadam, nowMs() - start, budget)?.let {
                return Result(kadam, it)
            }
            if (!GameLoopPolicy.mayProceed(GameLoopPolicy.Phase.CAPTURE, isStopped())) {
                return Result(kadam, "STOP — game ruk gaya bhai ($kadam kadam).")
            }
            val pre1 = captureGray()
            delay(250)
            val pre2 = captureGray()
            if (!GameLoopPolicy.mayProceed(GameLoopPolicy.Phase.DECIDE, isStopped())) {
                return Result(kadam, "STOP — game ruk gaya bhai ($kadam kadam).")
            }
            // 2.3.7: decide deadline asal — atka decide loop ko
            // hamesha ke liye nahi rokega; timeout = stuck sach.
            val action = withTimeoutOrNull(
                GameLoopPolicy.DECIDE_DEADLINE_MS) { decide(kadam) }
                ?.trim()?.lowercase().orEmpty()
            if (action.isBlank() || action == "stuck") {
                return Result(kadam, "Game me aage ka kadam nahi mila bhai — ruk gaya ($kadam kadam).")
            }
            if (action == "done") {
                return Result(kadam, "Game kaam pura bhai ($kadam kadam).")
            }
            if (!GameLoopPolicy.mayProceed(GameLoopPolicy.Phase.ACT, isStopped())) {
                return Result(kadam, "STOP — kadam nahi lagaya ($kadam kadam).")
            }
            val ok = act(action)
            kadam++
            // 2.3.7: VERIFY phase me bhi STOP — band ke baad
            // capture/verify bhi nahi, turant sach rukna.
            if (!GameLoopPolicy.mayProceed(GameLoopPolicy.Phase.VERIFY, isStopped())) {
                return Result(kadam, "STOP — game ruk gaya bhai ($kadam kadam).")
            }
            delay(300)
            val post = captureGray()
            val verdict = FrameDiffPolicy.verdict(pre1, pre2, post)
            history.add(action to verdict)
            onKadam("Kadam $kadam: $action ${if (ok) "laga" else "fail"} — ${FrameDiffPolicy.sachLine(verdict)}")
            if (GameLoopPolicy.isStuck(history)) {
                if (stuckChaalDi) {
                    return Result(kadam, "Game atka hai bhai — dusri chaal ke baad bhi frame wahi. Ruk gaya, tum dekho.")
                }
                stuckChaalDi = true
                history.clear()
                delay(800)
            }
        }
    }
}
