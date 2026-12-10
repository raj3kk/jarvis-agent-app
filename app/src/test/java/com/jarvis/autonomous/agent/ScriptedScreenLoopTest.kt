package com.jarvis.autonomous.agent

import android.graphics.Rect
import com.jarvis.autonomous.agent.JarvisAgentEngine.ActionResult
import com.jarvis.autonomous.service.ScreenElement
import com.jarvis.autonomous.service.ScreenSnapshot
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.65.0 (spec §8) — the scripted-screen loop test: the OPU
 * loop pieces composed over a scripted screen sequence, with NO
 * real Accessibility service and NO model. Screen A (chat list)
 * → tap a chat → screen B (chat open) → type → tap Send.
 * Each step senses the fresh screen, re-checks the target live,
 * then executes — a stale screen or a gone target stops the
 * step instead of acting into the void.
 *
 * NOTE: JVM unit test — Rect fields read 0 under the android.jar
 * stubs, so SoM coordinates are range-only here; the live
 * re-check uses LiveElement bounds (pure Kotlin, exact).
 */
class ScriptedScreenLoopTest {

    private fun element(
        id: Int,
        text: String,
        clickable: Boolean,
        editable: Boolean = false
    ) = ScreenElement(
        id = id,
        text = text,
        contentDesc = "",
        viewId = "",
        className = "android.widget.Button",
        isClickable = clickable,
        isEditable = editable,
        isScrollable = false,
        isPassword = false,
        centerX = 540,
        centerY = 100,
        bounds = Rect(0, 0, 1080, 200)
    )

    private fun snapshot(pkg: String, vararg elements: ScreenElement) = ScreenSnapshot(
        packageName = pkg,
        elements = elements.toList(),
        hasSensitivePaymentPrompt = false,
        formattedTree = "$pkg\n"
    )

    private fun live(id: Int, label: String, l: Int, t: Int, r: Int, b: Int) =
        LiveRecheck.LiveElement(id, label, l, t, r, b)

    @Test
    fun `chat list to sent message over two screens`() = runBlocking {
        val performed = mutableListOf<String>()
        val executor = ActionExecutor(
            perform = { d, _ ->
                performed.add(d.action)
                ActionResult(true, "ok: ${d.action}")
            },
            origin = RunOrigin.Origin.UI,
            taint = RiskGuard.RunTaint()
        )
        val now = 100_000L

        // Screen A: the chat list. Sense it, find Amit, tap him.
        val screenA = snapshot(
            "com.whatsapp",
            element(1, "Amit", clickable = true),
            element(2, "Priya", clickable = true)
        )
        val senseA = SenseRound.build(screenA)
        assertFalse(senseA.isBlank)
        assertEquals(2, senseA.somElements.size)
        val freshA = listOf(
            live(1, "Amit", 0, 0, 1080, 200),
            live(2, "Priya", 0, 200, 1080, 400)
        )
        val tapAmit = executor.execute(
            AgentDecision("", "", "TAP_NODE", nodeId = 1, text = "Amit"),
            null, 0, freshA, now
        )
        assertTrue(tapAmit.ok)

        // Screen B: Amit's chat is open — a DIFFERENT screen
        // (the skeleton changed), with a message box and Send.
        val screenB = snapshot(
            "com.whatsapp",
            element(1, "Type a message", clickable = true, editable = true),
            element(2, "Send", clickable = true)
        )
        val senseB = SenseRound.build(screenB)
        assertEquals(2, senseB.somElements.size)
        assertFalse(
            LiveRecheck.sameScreen(
                listOf("Amit", "Priya"),
                listOf("Type a message", "Send")
            )
        )
        val freshB = listOf(
            live(1, "Type a message", 0, 1700, 900, 1850),
            live(2, "Send", 900, 1700, 1080, 1850)
        )
        val type = executor.execute(
            AgentDecision("", "", "TYPE_TEXT", nodeId = 1, text = "hello"),
            null, 0, freshB, now + 500L
        )
        assertTrue(type.ok)
        val send = executor.execute(
            AgentDecision("", "", "TAP_XY", x = 990, y = 1775),
            null, 0, freshB, now + 1000L
        )
        assertTrue(send.ok)

        assertEquals(listOf("TAP_NODE", "TYPE_TEXT", "TAP_XY"), performed)
        val summary = executor.stopSummary(
            done = listOf("Amit's chat khola", "hello likha", "Send dabaya"),
            seen = "Amit's chat",
            unfinished = emptyList()
        )
        assertTrue(summary.contains("Amit's chat khola"))
        assertTrue(summary.contains("hello likha"))
    }

    @Test
    fun `a stale screen stops the tap instead of acting into the void`() = runBlocking {
        val performed = mutableListOf<String>()
        val executor = ActionExecutor(
            perform = { d, _ ->
                performed.add(d.action)
                ActionResult(true, "ok")
            },
            origin = RunOrigin.Origin.UI,
            taint = RiskGuard.RunTaint()
        )
        // The model decided from screen A, but the fresh capture
        // is screen B (the chat already closed) — Amit is gone.
        val freshB = listOf(live(9, "Chats", 0, 0, 1080, 200))
        val result = executor.execute(
            AgentDecision("", "", "TAP_NODE", nodeId = 1, text = "Amit"),
            null, 0, freshB, 100_000L
        )
        assertFalse(result.ok)
        assertTrue(result.summary.contains("LiveRecheck"))
        assertTrue(performed.isEmpty())
    }
}
