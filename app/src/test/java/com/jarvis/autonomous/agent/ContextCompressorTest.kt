package com.jarvis.autonomous.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.65.0 — ContextCompressor (Mika rules): fold to one line, never fold user/confirm/ask/hand-back, recover. */
class ContextCompressorTest {

    private fun turn(kind: String, text: String) =
        ContextCompressor.Turn(ContextCompressor.TurnKind.valueOf(kind), text)

    @Test fun `foldTurn strips coordinates and folds to one line`() {
        val out = ContextCompressor.foldTurn(turn("MODEL", "Tapped [3] at (500, 900) — Settings opened"))
        assertTrue(out.contains("Tapped [3]"))
        assertTrue(!out.contains("500"))
        assertTrue(out.contains("(…)"))
        assertTrue(!out.contains("\n"))
    }

    @Test fun `never-fold kinds stay verbatim`() {
        for (kind in listOf("USER", "CONFIRM", "ASK", "HAND_BACK")) {
            val compressed = ContextCompressor.compress(listOf(turn(kind, "exact text")))
            assertEquals(1, compressed.size)
            assertEquals("exact text", compressed[0].line)
            assertFalse(compressed[0].wasFolded)
        }
    }

    @Test fun `model turns fold, user turns do not`() {
        val turns = listOf(turn("MODEL", "Tapped [3] at (500, 900)"), turn("USER", "send this"))
        val compressed = ContextCompressor.compress(turns, keepFullFrom = 1)
        assertTrue(compressed[0].wasFolded)
        assertFalse(compressed[1].wasFolded)
        assertEquals("send this", compressed[1].line)
    }

    @Test fun `recover reinserts a missing never-fold turn`() {
        val original = listOf(
            turn("USER", "send this"),
            turn("MODEL", "sent"),
            turn("CONFIRM", "are you sure?")
        )
        val compressed = listOf(
            ContextCompressor.FoldedTurn("send this", wasFolded = false),
            ContextCompressor.FoldedTurn("[sent]", wasFolded = true)
        )
        val recovered = ContextCompressor.recover(compressed, original)
        assertEquals(3, recovered.size)
        assertEquals("are you sure?", recovered[2].line)
        assertFalse(recovered[2].wasFolded)
    }

    @Test fun `recover is a no-op when nothing is missing`() {
        val turns = listOf(turn("USER", "hi"), turn("MODEL", "hello"))
        val compressed = ContextCompressor.compress(turns)
        assertEquals(compressed, ContextCompressor.recover(compressed, turns))
    }
}
