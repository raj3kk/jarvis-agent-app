package com.jarvis.autonomous.agent

import com.jarvis.autonomous.agent.JarvisAgentEngine.ActionResult
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.65.0 — ActionExecutor: the ONE execution entry for the loop.
 * The fake `perform` lambda stands in for the engine's
 * executeDecisionAction dispatch; the tests prove the pre-act
 * gates (live re-check, RiskGuard, origin, taint, pacing) and
 * the outward log / stop summary — never the real dispatch.
 */
class ActionExecutorTest {

    private fun decision(
        action: String,
        nodeId: Int = -1,
        x: Int = -1,
        y: Int = -1,
        text: String = "",
        risk: String = "safe"
    ) = AgentDecision(
        reply = "",
        thought = "",
        action = action,
        nodeId = nodeId,
        x = x,
        y = y,
        text = text,
        risk = risk
    )

    private fun liveElement(id: Int, label: String, l: Int, t: Int, r: Int, b: Int) =
        LiveRecheck.LiveElement(id, label, l, t, r, b)

    private fun executor(
        origin: RunOrigin.Origin = RunOrigin.Origin.UI,
        taint: RiskGuard.RunTaint = RiskGuard.RunTaint(),
        calls: MutableList<String> = mutableListOf()
    ) = ActionExecutor(
        perform = { d, _ ->
            calls.add(d.action)
            ActionResult(true, "ok: ${d.action}")
        },
        origin = origin,
        taint = taint
    )

    @Test
    fun `tap on a live node runs the dispatch`() = runBlocking {
        val calls = mutableListOf<String>()
        val ex = executor(calls = calls)
        val fresh = listOf(liveElement(1, "Amit", 0, 0, 100, 50))
        val result = ex.execute(decision("TAP_NODE", nodeId = 1, text = "Amit"), null, 0, fresh, nowMs = 100_000L)
        assertTrue(result.ok)
        assertEquals(listOf("TAP_NODE"), calls)
    }

    @Test
    fun `tap on a gone node is stopped before the dispatch`() = runBlocking {
        val calls = mutableListOf<String>()
        val ex = executor(calls = calls)
        val fresh = listOf(liveElement(2, "Other", 0, 0, 100, 50))
        val result = ex.execute(decision("TAP_NODE", nodeId = 1, text = "Amit"), null, 0, fresh, nowMs = 100_000L)
        assertFalse(result.ok)
        assertTrue(result.summary.contains("LiveRecheck"))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `tap into the void is stopped`() = runBlocking {
        val calls = mutableListOf<String>()
        val ex = executor(calls = calls)
        val fresh = listOf(liveElement(1, "Amit", 0, 0, 100, 50))
        val result = ex.execute(decision("TAP_XY", x = 500, y = 500), null, 0, fresh, nowMs = 100_000L)
        assertFalse(result.ok)
        assertTrue(result.summary.contains("PointRisk"))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `tap inside a live element runs`() = runBlocking {
        val calls = mutableListOf<String>()
        val ex = executor(calls = calls)
        val fresh = listOf(liveElement(1, "Amit", 0, 0, 100, 50))
        val result = ex.execute(decision("TAP_XY", x = 50, y = 25), null, 0, fresh, nowMs = 100_000L)
        assertTrue(result.ok)
        assertEquals(listOf("TAP_XY"), calls)
    }

    @Test
    fun `money text without a confirm is stopped by RiskGuard`() = runBlocking {
        val calls = mutableListOf<String>()
        val ex = executor(calls = calls)
        val result = ex.execute(
            decision("TAP_NODE", nodeId = 1, text = "Pay ₹500 now"),
            null, 0,
            listOf(liveElement(1, "Pay ₹500 now", 0, 0, 100, 50)),
            nowMs = 100_000L
        )
        assertFalse(result.ok)
        assertTrue(result.summary.contains("RiskGuard"))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `model-declared risk stops a tap even when the text looks safe`() = runBlocking {
        val calls = mutableListOf<String>()
        val ex = executor(calls = calls)
        val fresh = listOf(liveElement(1, "Send", 0, 0, 100, 50))
        val result = ex.execute(
            decision("TAP_XY", x = 50, y = 25, text = "Send", risk = "send"),
            null, 0, fresh, nowMs = 100_000L
        )
        assertFalse(result.ok)
        assertTrue(result.summary.contains("RiskGuard"))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `a send is NOT stopped by the RiskGuard combine - the gate owns the send confirm`() = runBlocking {
        val calls = mutableListOf<String>()
        val ex = executor(calls = calls)
        val result = ex.execute(
            decision("WHATSAPP_SEND", text = "hello", risk = "send"),
            null, 0, emptyList(), nowMs = 100_000L
        )
        assertTrue(result.ok)
        assertEquals(listOf("WHATSAPP_SEND"), calls)
    }

    @Test
    fun `a confirmed risky tap runs - the gate already asked`() = runBlocking {
        val calls = mutableListOf<String>()
        val ex = ActionExecutor(
            perform = { d, _ ->
                calls.add(d.action)
                ActionResult(true, "ok: ${d.action}")
            },
            origin = RunOrigin.Origin.UI,
            taint = RiskGuard.RunTaint(),
            isConfirmed = { true }
        )
        val fresh = listOf(liveElement(1, "Pay ₹500 now", 0, 0, 100, 50))
        val result = ex.execute(
            decision("TAP_NODE", nodeId = 1, text = "Pay ₹500 now"),
            null, 0, fresh, nowMs = 100_000L
        )
        assertTrue(result.ok)
        assertEquals(listOf("TAP_NODE"), calls)
    }

    @Test
    fun `a confirmed tainted send runs`() = runBlocking {
        val calls = mutableListOf<String>()
        val taint = RiskGuard.RunTaint().also { it.mark() }
        val ex = ActionExecutor(
            perform = { d, _ ->
                calls.add(d.action)
                ActionResult(true, "ok: ${d.action}")
            },
            origin = RunOrigin.Origin.UI,
            taint = taint,
            isConfirmed = { true }
        )
        val result = ex.execute(
            decision("WHATSAPP_SEND", text = "hello"),
            null, 0, emptyList(), nowMs = 100_000L
        )
        assertTrue(result.ok)
        assertEquals(listOf("WHATSAPP_SEND"), calls)
    }

    @Test
    fun `unattended run may not send to a new recipient`() = runBlocking {
        val calls = mutableListOf<String>()
        val ex = executor(origin = RunOrigin.Origin.TRIGGER, calls = calls)
        val result = ex.execute(
            decision("WHATSAPP_SEND", text = "hello"),
            null, 0, emptyList(), nowMs = 100_000L
        )
        assertFalse(result.ok)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `tainted run may not send without a confirm`() = runBlocking {
        val calls = mutableListOf<String>()
        val taint = RiskGuard.RunTaint().also { it.mark() }
        val ex = executor(taint = taint, calls = calls)
        val result = ex.execute(
            decision("WHATSAPP_SEND", text = "hello"),
            null, 0, emptyList(), nowMs = 100_000L
        )
        assertFalse(result.ok)
        assertTrue(result.summary.contains("tainted"))
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `second outward action inside the pacing gap is stopped`() = runBlocking {
        val calls = mutableListOf<String>()
        val ex = executor(calls = calls)
        val fresh = listOf(liveElement(1, "Amit", 0, 0, 100, 50))
        val first = ex.execute(decision("TAP_NODE", nodeId = 1, text = "Amit"), null, 0, fresh, nowMs = 100_000L)
        assertTrue(first.ok)
        // 400 ms tap gap: 100 ms later the next tap must wait.
        val second = ex.execute(decision("TAP_NODE", nodeId = 1, text = "Amit"), null, 0, fresh, nowMs = 100_100L)
        assertFalse(second.ok)
        assertTrue(second.summary.contains("Pacing"))
        assertEquals(1, calls.size)
    }

    @Test
    fun `outward log counts and stop summary names done and unfinished`() = runBlocking {
        val ex = executor()
        val fresh = listOf(liveElement(1, "Amit", 0, 0, 100, 50))
        ex.execute(decision("TAP_NODE", nodeId = 1, text = "Amit"), null, 0, fresh, nowMs = 100_000L)
        assertEquals(1, ex.outwardLog().size)
        val summary = ex.stopSummary(
            done = listOf("Amit's chat khola"),
            seen = "WhatsApp chat list",
            unfinished = listOf("message not sent")
        )
        assertTrue(summary.contains("Amit's chat khola"))
        assertTrue(summary.contains("WhatsApp chat list"))
        assertTrue(summary.contains("message not sent"))
    }
}
